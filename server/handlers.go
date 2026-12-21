package main

import (
	"crypto/subtle"
	"encoding/json"
	"io"
	"log"
	"net/http"
	"strconv"
	"strings"
)

const maxPushBodyBytes = 16 << 20 // 16 MiB

type Server struct {
	store     *Store
	authToken string
	mux       *http.ServeMux
}

func NewServer(store *Store, authToken string) *Server {
	s := &Server{
		store:     store,
		authToken: authToken,
		mux:       http.NewServeMux(),
	}
	s.mux.HandleFunc("GET /{$}", s.handleRoot)
	s.mux.HandleFunc("GET /health", s.handleHealth)
	s.mux.HandleFunc("GET /v1/ping", s.requireAuth(s.handlePing))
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
			writeJSON(w, http.StatusUnauthorized, ErrorResponse{Error: "missing bearer token"})
			return
		}
		token := strings.TrimPrefix(header, "Bearer ")
		if subtle.ConstantTimeCompare([]byte(token), []byte(s.authToken)) != 1 {
			writeJSON(w, http.StatusUnauthorized, ErrorResponse{Error: "invalid bearer token"})
			return
		}
		next(w, r)
	}
}

func (s *Server) handleRoot(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, map[string]string{
		"service": "sustenance-sync-server",
		"status":  "ok",
		"version": ServerVersion,
	})
}

func (s *Server) handleHealth(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, map[string]string{
		"status":  "ok",
		"version": ServerVersion,
	})
}

func (s *Server) handlePing(w http.ResponseWriter, _ *http.Request) {
	count, latestSeq, err := s.store.Stats()
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, ErrorResponse{Error: err.Error()})
		return
	}
	writeJSON(w, http.StatusOK, PingResponse{
		Status:      "ok",
		Version:     ServerVersion,
		RecordCount: count,
		LatestSeq:   latestSeq,
	})
}

func (s *Server) handlePush(w http.ResponseWriter, r *http.Request) {
	body := io.LimitReader(r.Body, maxPushBodyBytes)
	var req PushRequest
	if err := json.NewDecoder(body).Decode(&req); err != nil {
		writeJSON(w, http.StatusBadRequest, ErrorResponse{Error: "invalid JSON body: " + err.Error()})
		return
	}
	accepted, latestSeq, err := s.store.Push(req.DeviceID, req.Upserts, req.Deletes)
	if err != nil {
		writeJSON(w, http.StatusBadRequest, ErrorResponse{Error: err.Error()})
		return
	}
	writeJSON(w, http.StatusOK, PushResponse{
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
			writeJSON(w, http.StatusBadRequest, ErrorResponse{Error: "invalid since parameter"})
			return
		}
		since = v
	}
	limit := 500
	if raw := q.Get("limit"); raw != "" {
		v, err := strconv.Atoi(raw)
		if err != nil || v <= 0 {
			writeJSON(w, http.StatusBadRequest, ErrorResponse{Error: "invalid limit parameter"})
			return
		}
		limit = v
	}
	excludeDevice := q.Get("exclude_device")

	records, nextSeq, hasMore, err := s.store.Pull(since, limit, excludeDevice)
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, ErrorResponse{Error: err.Error()})
		return
	}
	writeJSON(w, http.StatusOK, PullResponse{
		Records: records,
		NextSeq: nextSeq,
		HasMore: hasMore,
	})
}

func writeJSON(w http.ResponseWriter, status int, payload any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}
