package main

import (
	"compress/gzip"
	"crypto/subtle"
	_ "embed"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"strconv"
	"strings"
	"time"
)

//go:embed web/index.html
var dashboardHTML []byte

const maxPushBodyBytes = 16 << 20 // 16 MiB

type Server struct {
	store     *Store
	authToken string
	startedAt time.Time
	mux       *http.ServeMux
}

func NewServer(store *Store, authToken string) *Server {
	s := &Server{
		store:     store,
		authToken: authToken,
		startedAt: time.Now(),
		mux:       http.NewServeMux(),
	}
	s.mux.HandleFunc("GET /{$}", s.handleRoot)
	s.mux.HandleFunc("GET /health", s.handleHealth)
	s.mux.HandleFunc("GET /v1/ping", s.requireAuth(s.handlePing))
	s.mux.HandleFunc("GET /v1/dashboard", s.requireAuth(s.handleDashboard))
	s.mux.HandleFunc("GET /v1/calendar", s.requireAuth(s.handleCalendar))
	s.mux.HandleFunc("GET /v1/admin/overview", s.requireAuth(s.handleAdminOverview))
	s.mux.HandleFunc("GET /v1/admin/export", s.requireAuth(s.handleAdminExport))
	s.mux.HandleFunc("POST /v1/admin/vacuum", s.requireAuth(s.handleAdminVacuum))
	s.mux.HandleFunc("POST /v1/admin/purge-tombstones", s.requireAuth(s.handleAdminPurgeTombstones))
	s.mux.HandleFunc("POST /v1/sync/push", s.requireAuth(s.handlePush))
	s.mux.HandleFunc("GET /v1/sync/pull", s.requireAuth(s.handlePull))
	return s
}

type statusRecorder struct {
	http.ResponseWriter
	status int
}

func (r *statusRecorder) WriteHeader(code int) {
	r.status = code
	r.ResponseWriter.WriteHeader(code)
}

func (s *Server) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	rec := &statusRecorder{ResponseWriter: w, status: http.StatusOK}
	s.mux.ServeHTTP(rec, r)
	log.Printf("%s %s -> %d (%s)", r.Method, r.URL.Path, rec.status, r.RemoteAddr)
}

func (s *Server) requireAuth(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		header := r.Header.Get("Authorization")
		if !strings.HasPrefix(header, "Bearer ") {
			writeJSON(w, r, http.StatusUnauthorized, ErrorResponse{Error: "missing bearer token"})
			return
		}
		token := strings.TrimPrefix(header, "Bearer ")
		if subtle.ConstantTimeCompare([]byte(token), []byte(s.authToken)) != 1 {
			writeJSON(w, r, http.StatusUnauthorized, ErrorResponse{Error: "invalid bearer token"})
			return
		}
		next(w, r)
	}
}

func (s *Server) handleRoot(w http.ResponseWriter, _ *http.Request) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.WriteHeader(http.StatusOK)
	_, _ = w.Write(dashboardHTML)
}

func (s *Server) handleDashboard(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	dateStr := q.Get("date")
	tzOffset := 0
	if raw := q.Get("tz_offset"); raw != "" {
		v, err := strconv.Atoi(raw)
		if err != nil || v < -840 || v > 840 {
			writeJSON(w, r, http.StatusBadRequest, ErrorResponse{Error: "invalid tz_offset parameter"})
			return
		}
		tzOffset = v
	}
	dash, err := s.store.Dashboard(dateStr, tzOffset)
	if err != nil {
		writeJSON(w, r, http.StatusBadRequest, ErrorResponse{Error: err.Error()})
		return
	}
	writeJSON(w, r, http.StatusOK, dash)
}

func (s *Server) handleCalendar(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	monthStr := q.Get("month")
	tzOffset := 0
	if raw := q.Get("tz_offset"); raw != "" {
		v, err := strconv.Atoi(raw)
		if err != nil || v < -840 || v > 840 {
			writeJSON(w, r, http.StatusBadRequest, ErrorResponse{Error: "invalid tz_offset parameter"})
			return
		}
		tzOffset = v
	}
	cal, err := s.store.CalendarMonth(monthStr, tzOffset)
	if err != nil {
		writeJSON(w, r, http.StatusBadRequest, ErrorResponse{Error: err.Error()})
		return
	}
	writeJSON(w, r, http.StatusOK, cal)
}

func (s *Server) handleAdminOverview(w http.ResponseWriter, r *http.Request) {
	uptime := int64(time.Since(s.startedAt).Seconds())
	ov, err := s.store.AdminOverview(uptime)
	if err != nil {
		writeJSON(w, r, http.StatusInternalServerError, ErrorResponse{Error: err.Error()})
		return
	}
	writeJSON(w, r, http.StatusOK, ov)
}

func (s *Server) handleAdminExport(w http.ResponseWriter, r *http.Request) {
	records, err := s.store.ExportAllActive()
	if err != nil {
		writeJSON(w, r, http.StatusInternalServerError, ErrorResponse{Error: err.Error()})
		return
	}
	filename := fmt.Sprintf("sustenance-backup-%s.json", time.Now().UTC().Format("2006-01-02"))
	w.Header().Set("Content-Disposition", fmt.Sprintf("attachment; filename=%q", filename))
	writeJSON(w, r, http.StatusOK, map[string]any{
		"exported_at": time.Now().UTC().Format(time.RFC3339),
		"version":     ServerVersion,
		"count":       len(records),
		"records":     records,
	})
}

func (s *Server) handleAdminVacuum(w http.ResponseWriter, r *http.Request) {
	before, after, err := s.store.Vacuum()
	if err != nil {
		writeJSON(w, r, http.StatusInternalServerError, ErrorResponse{Error: err.Error()})
		return
	}
	writeJSON(w, r, http.StatusOK, map[string]int64{
		"before_bytes": before,
		"after_bytes":  after,
	})
}

func (s *Server) handleAdminPurgeTombstones(w http.ResponseWriter, r *http.Request) {
	purged, err := s.store.PurgeTombstones()
	if err != nil {
		writeJSON(w, r, http.StatusInternalServerError, ErrorResponse{Error: err.Error()})
		return
	}
	writeJSON(w, r, http.StatusOK, map[string]int64{
		"purged": purged,
	})
}

func (s *Server) handleHealth(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, r, http.StatusOK, map[string]string{
		"status":  "ok",
		"version": ServerVersion,
	})
}

func (s *Server) handlePing(w http.ResponseWriter, r *http.Request) {
	count, latestSeq, err := s.store.Stats()
	if err != nil {
		writeJSON(w, r, http.StatusInternalServerError, ErrorResponse{Error: err.Error()})
		return
	}
	writeJSON(w, r, http.StatusOK, PingResponse{
		Status:      "ok",
		Version:     ServerVersion,
		RecordCount: count,
		LatestSeq:   latestSeq,
	})
}

func (s *Server) handlePush(w http.ResponseWriter, r *http.Request) {
	var reader io.Reader = io.LimitReader(r.Body, maxPushBodyBytes)
	if strings.EqualFold(strings.TrimSpace(r.Header.Get("Content-Encoding")), "gzip") {
		gz, err := gzip.NewReader(reader)
		if err != nil {
			writeJSON(w, r, http.StatusBadRequest, ErrorResponse{Error: "invalid gzip body: " + err.Error()})
			return
		}
		defer gz.Close()
		reader = io.LimitReader(gz, maxPushBodyBytes)
	}
	var req PushRequest
	if err := json.NewDecoder(reader).Decode(&req); err != nil {
		writeJSON(w, r, http.StatusBadRequest, ErrorResponse{Error: "invalid JSON body: " + err.Error()})
		return
	}
	accepted, latestSeq, err := s.store.Push(req.DeviceID, req.Upserts, req.Deletes)
	if err != nil {
		writeJSON(w, r, http.StatusBadRequest, ErrorResponse{Error: err.Error()})
		return
	}
	writeJSON(w, r, http.StatusOK, PushResponse{
		Accepted:  accepted,
		LatestSeq: latestSeq,
	})
}

func (s *Server) handlePull(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	var since int64
	if raw := q.Get("since"); raw != "" {
		v, err := strconv.ParseInt(raw, 10, 64)
		if err != nil || v < 0 {
			writeJSON(w, r, http.StatusBadRequest, ErrorResponse{Error: "invalid since parameter"})
			return
		}
		since = v
	}
	limit := 500
	if raw := q.Get("limit"); raw != "" {
		v, err := strconv.Atoi(raw)
		if err != nil || v <= 0 {
			writeJSON(w, r, http.StatusBadRequest, ErrorResponse{Error: "invalid limit parameter"})
			return
		}
		limit = v
	}
	excludeDevice := q.Get("exclude_device")
	recordType := q.Get("record_type")

	records, nextSeq, hasMore, err := s.store.Pull(since, limit, excludeDevice, recordType)
	if err != nil {
		writeJSON(w, r, http.StatusInternalServerError, ErrorResponse{Error: err.Error()})
		return
	}
	writeJSON(w, r, http.StatusOK, PullResponse{
		Records: records,
		NextSeq: nextSeq,
		HasMore: hasMore,
	})
}

func writeJSON(w http.ResponseWriter, r *http.Request, status int, payload any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Add("Vary", "Accept-Encoding")
	if r != nullRequest && strings.Contains(r.Header.Get("Accept-Encoding"), "gzip") {
		w.Header().Set("Content-Encoding", "gzip")
		w.WriteHeader(status)
		gz := gzip.NewWriter(w)
		_ = json.NewEncoder(gz).Encode(payload)
		_ = gz.Close()
		return
	}
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}

var nullRequest *http.Request = nil
