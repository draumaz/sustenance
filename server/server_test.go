package main

import (
	"bytes"
	"compress/gzip"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
)

func newTestServer(t *testing.T) *Server {
	t.Helper()
	store, err := OpenStore(":memory:")
	if err != nil {
		t.Fatalf("OpenStore: %v", err)
	}
	t.Cleanup(func() { _ = store.Close() })
	return NewServer(store, "test-secret")
}

func doReq(t *testing.T, srv http.Handler, method, path, token string, body any) *httptest.ResponseRecorder {
	t.Helper()
	var buf bytes.Buffer
	if body != nil {
		if err := json.NewEncoder(&buf).Encode(body); err != nil {
			t.Fatalf("encode body: %v", err)
		}
	}
	req := httptest.NewRequest(method, path, &buf)
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	req.Header.Set("Content-Type", "application/json")
	rec := httptest.NewRecorder()
	srv.ServeHTTP(rec, req)
	return rec
}

func TestHealthAndAuth(t *testing.T) {
	srv := newTestServer(t)

	res := doReq(t, srv, "GET", "/health", "", nil)
	if res.Code != http.StatusOK {
		t.Fatalf("expected 200 on /health, got %d", res.Code)
	}

	res = doReq(t, srv, "GET", "/v1/ping", "", nil)
	if res.Code != http.StatusUnauthorized {
		t.Fatalf("expected 401 without token, got %d", res.Code)
	}

	res = doReq(t, srv, "GET", "/v1/ping", "wrong", nil)
	if res.Code != http.StatusUnauthorized {
		t.Fatalf("expected 401 with wrong token, got %d", res.Code)
	}

	res = doReq(t, srv, "GET", "/v1/ping", "test-secret", nil)
	if res.Code != http.StatusOK {
		t.Fatalf("expected 200 on /v1/ping, got %d", res.Code)
	}
}

func TestPushPullIdempotencyExcludeAndDelete(t *testing.T) {
	srv := newTestServer(t)

	// Device A pushes one nutrition record and one calorie-burn record.
	pushReq := PushRequest{
		DeviceID: "device-a",
		Upserts: []SyncRecord{
			{
				SyncID:     "sustenance:meal-1",
				RecordType: RecordTypeNutrition,
				Payload:    json.RawMessage(`{"name":"Oats (100g)","energy_kcal":350}`),
				Version:    1,
			},
			{
				SyncID:     "hc:burn:fitbit:99",
				RecordType: RecordTypeTotalCaloriesBurned,
				Payload:    json.RawMessage(`{"energy_kcal":2100}`),
				Version:    1,
			},
		},
	}
	res := doReq(t, srv, "POST", "/v1/sync/push", "test-secret", pushReq)
	if res.Code != http.StatusOK {
		t.Fatalf("push failed: %d %s", res.Code, res.Body.String())
	}
	var pushResp PushResponse
	_ = json.NewDecoder(res.Body).Decode(&pushResp)
	if pushResp.Accepted != 2 || pushResp.LatestSeq != 2 {
		t.Fatalf("unexpected pushResp: %+v", pushResp)
	}

	// Re-pushing identical payload is idempotent and does not bump seq.
	res = doReq(t, srv, "POST", "/v1/sync/push", "test-secret", pushReq)
	_ = json.NewDecoder(res.Body).Decode(&pushResp)
	if pushResp.Accepted != 0 || pushResp.LatestSeq != 2 {
		t.Fatalf("expected idempotent push, got %+v", pushResp)
	}

	// Device A pulling with exclude_device=device-a gets 0 records, but cursor advances to 2.
	res = doReq(t, srv, "GET", "/v1/sync/pull?since=0&exclude_device=device-a", "test-secret", nil)
	var pullA PullResponse
	_ = json.NewDecoder(res.Body).Decode(&pullA)
	if len(pullA.Records) != 0 || pullA.NextSeq != 2 || pullA.HasMore {
		t.Fatalf("unexpected pullA: %+v", pullA)
	}

	// Device B pulls with limit=1 and pages through both records.
	res = doReq(t, srv, "GET", "/v1/sync/pull?since=0&limit=1&exclude_device=device-b", "test-secret", nil)
	var pullB1 PullResponse
	_ = json.NewDecoder(res.Body).Decode(&pullB1)
	if len(pullB1.Records) != 1 || pullB1.NextSeq != 1 || !pullB1.HasMore {
		t.Fatalf("unexpected pullB1: %+v", pullB1)
	}

	res = doReq(t, srv, "GET", "/v1/sync/pull?since=1&limit=1&exclude_device=device-b", "test-secret", nil)
	var pullB2 PullResponse
	_ = json.NewDecoder(res.Body).Decode(&pullB2)
	if len(pullB2.Records) != 1 || pullB2.NextSeq != 2 || pullB2.HasMore {
		t.Fatalf("unexpected pullB2: %+v", pullB2)
	}

	// Device B deletes meal-1; Device A pulls the tombstone.
	delReq := PushRequest{
		DeviceID: "device-b",
		Deletes: []SyncDelete{
			{SyncID: "sustenance:meal-1", RecordType: RecordTypeNutrition},
		},
	}
	res = doReq(t, srv, "POST", "/v1/sync/push", "test-secret", delReq)
	if res.Code != http.StatusOK {
		t.Fatalf("delete push failed: %d", res.Code)
	}

	res = doReq(t, srv, "GET", "/v1/sync/pull?since=2&exclude_device=device-a", "test-secret", nil)
	var pullDel PullResponse
	_ = json.NewDecoder(res.Body).Decode(&pullDel)
	if len(pullDel.Records) != 1 || !pullDel.Records[0].Deleted || pullDel.Records[0].SyncID != "sustenance:meal-1" {
		t.Fatalf("expected tombstone for meal-1, got %+v", pullDel)
	}
}

func TestGoalsLastWriteWins(t *testing.T) {
	srv := newTestServer(t)

	// Newer goals pushed first.
	doReq(t, srv, "POST", "/v1/sync/push", "test-secret", PushRequest{
		DeviceID: "device-a",
		Upserts: []SyncRecord{{
			SyncID:     "sustenance:goals",
			RecordType: RecordTypeGoals,
			Payload:    json.RawMessage(`{"updated_at_epoch_ms":2000,"goals":{"food":1800}}`),
		}},
	})

	// Older goals pushed second must be ignored.
	res := doReq(t, srv, "POST", "/v1/sync/push", "test-secret", PushRequest{
		DeviceID: "device-b",
		Upserts: []SyncRecord{{
			SyncID:     "sustenance:goals",
			RecordType: RecordTypeGoals,
			Payload:    json.RawMessage(`{"updated_at_epoch_ms":1000,"goals":{"food":2500}}`),
		}},
	})
	var pushResp PushResponse
	_ = json.NewDecoder(res.Body).Decode(&pushResp)
	if pushResp.Accepted != 0 {
		t.Fatalf("expected stale goals update to be rejected, got accepted=%d", pushResp.Accepted)
	}

	// Settings also use last-write-wins by updated_at_epoch_ms.
	res = doReq(t, srv, "POST", "/v1/sync/push", "test-secret", PushRequest{
		DeviceID: "device-a",
		Upserts: []SyncRecord{{
			SyncID:     "sustenance:settings",
			RecordType: RecordTypeSettings,
			Payload:    json.RawMessage(`{"updated_at_epoch_ms":5000,"settings":{"keto_mode":true}}`),
		}},
	})
	if res.Code != http.StatusOK {
		t.Fatalf("settings push failed: %d", res.Code)
	}
	res = doReq(t, srv, "POST", "/v1/sync/push", "test-secret", PushRequest{
		DeviceID: "device-b",
		Upserts: []SyncRecord{{
			SyncID:     "sustenance:settings",
			RecordType: RecordTypeSettings,
			Payload:    json.RawMessage(`{"updated_at_epoch_ms":3000,"settings":{"keto_mode":false}}`),
		}},
	})
	_ = json.NewDecoder(res.Body).Decode(&pushResp)
	if pushResp.Accepted != 0 {
		t.Fatalf("expected stale settings update to be rejected, got accepted=%d", pushResp.Accepted)
	}
}

func TestGzipPushAndPull(t *testing.T) {
	srv := newTestServer(t)

	var gzBuf bytes.Buffer
	gzw := gzip.NewWriter(&gzBuf)
	_ = json.NewEncoder(gzw).Encode(PushRequest{
		DeviceID: "device-a",
		Upserts: []SyncRecord{{
			SyncID:     "sustenance:burn:day:2026-12-20",
			RecordType: RecordTypeTotalCaloriesBurned,
			Payload:    json.RawMessage(`{"energy_kcal":2250}`),
			Version:    1,
		}},
	})
	_ = gzw.Close()

	pushReq := httptest.NewRequest("POST", "/v1/sync/push", &gzBuf)
	pushReq.Header.Set("Authorization", "Bearer test-secret")
	pushReq.Header.Set("Content-Type", "application/json")
	pushReq.Header.Set("Content-Encoding", "gzip")
	pushReq.Header.Set("Accept-Encoding", "gzip")
	pushRec := httptest.NewRecorder()
	srv.ServeHTTP(pushRec, pushReq)
	if pushRec.Code != http.StatusOK {
		t.Fatalf("gzip push failed: %d %s", pushRec.Code, pushRec.Body.String())
	}
	if pushRec.Header().Get("Content-Encoding") != "gzip" {
		t.Fatalf("expected gzip push response")
	}

	pullReq := httptest.NewRequest("GET", "/v1/sync/pull?since=0&exclude_device=device-b", nil)
	pullReq.Header.Set("Authorization", "Bearer test-secret")
	pullReq.Header.Set("Accept-Encoding", "gzip")
	pullRec := httptest.NewRecorder()
	srv.ServeHTTP(pullRec, pullReq)
	if pullRec.Code != http.StatusOK || pullRec.Header().Get("Content-Encoding") != "gzip" {
		t.Fatalf("expected 200 gzip pull response, got %d %q", pullRec.Code, pullRec.Header().Get("Content-Encoding"))
	}
	gzr, err := gzip.NewReader(pullRec.Body)
	if err != nil {
		t.Fatalf("gzip reader: %v", err)
	}
	defer gzr.Close()
	var pulled PullResponse
	if err := json.NewDecoder(gzr).Decode(&pulled); err != nil {
		t.Fatalf("decode gzip pull: %v", err)
	}
	if len(pulled.Records) != 1 || pulled.Records[0].SyncID != "sustenance:burn:day:2026-12-20" {
		t.Fatalf("unexpected gzip pull: %+v", pulled)
	}
}

func TestDashboardEndpointAndHTML(t *testing.T) {
	srv := newTestServer(t)

	// Root serves the embedded M3E HTML dashboard.
	htmlRes := doReq(t, srv, "GET", "/", "", nil)
	if htmlRes.Code != http.StatusOK || !bytes.Contains(htmlRes.Body.Bytes(), []byte("<m3e-theme")) {
		t.Fatalf("expected M3E dashboard HTML on /, got %d", htmlRes.Code)
	}

	// Push one meal, one daily burn, and custom goals for 2026-12-20 UTC.
	doReq(t, srv, "POST", "/v1/sync/push", "test-secret", PushRequest{
		DeviceID: "pixel",
		Upserts: []SyncRecord{
			{
				SyncID:     "sustenance:meal-1",
				RecordType: RecordTypeNutrition,
				Payload:    json.RawMessage(`{"start_time":"2026-12-20T18:00:00Z","name":"Oats (100g)","energy_kcal":350,"protein_g":14,"total_carbohydrate_g":58,"total_fat_g":6,"dietary_fiber_g":8,"sugar_g":4,"saturated_fat_g":1,"sodium_mg":120}`),
			},
			{
				SyncID:     "sustenance:burn:day:2026-12-20",
				RecordType: RecordTypeTotalCaloriesBurned,
				Payload:    json.RawMessage(`{"start_time":"2026-12-20T08:00:00Z","energy_kcal":2100}`),
			},
			{
				SyncID:     "sustenance:goals",
				RecordType: RecordTypeGoals,
				Payload:    json.RawMessage(`{"updated_at_epoch_ms":1000,"goals":{"protein":120,"food":1800}}`),
			},
		},
	})

	res := doReq(t, srv, "GET", "/v1/dashboard?date=2026-12-20&tz_offset=0", "test-secret", nil)
	if res.Code != http.StatusOK {
		t.Fatalf("dashboard failed: %d %s", res.Code, res.Body.String())
	}
	var dash DashboardResponse
	if err := json.NewDecoder(res.Body).Decode(&dash); err != nil {
		t.Fatalf("decode dashboard: %v", err)
	}
	if dash.Totals["food"] != 350 || dash.Totals["total_calories"] != 2100 || dash.Totals["caloric_balance"] != 1750 {
		t.Fatalf("unexpected dashboard totals: %+v", dash.Totals)
	}
	if dash.Goals["protein"] != 120 || len(dash.Meals) != 1 {
		t.Fatalf("unexpected goals/meals: goals=%+v meals=%+v", dash.Goals, dash.Meals)
	}

	calRes := doReq(t, srv, "GET", "/v1/calendar?month=2026-12&tz_offset=0", "test-secret", nil)
	if calRes.Code != http.StatusOK {
		t.Fatalf("calendar failed: %d %s", calRes.Code, calRes.Body.String())
	}
	var cal CalendarResponse
	if err := json.NewDecoder(calRes.Body).Decode(&cal); err != nil {
		t.Fatalf("decode calendar: %v", err)
	}
	if cal.Month != "2026-12" || len(cal.Days) != 1 || cal.Days[0] != "2026-12-20" {
		t.Fatalf("unexpected calendar response: %+v", cal)
	}

	adminRes := doReq(t, srv, "GET", "/v1/admin/overview", "test-secret", nil)
	if adminRes.Code != http.StatusOK {
		t.Fatalf("admin overview failed: %d %s", adminRes.Code, adminRes.Body.String())
	}
	var ov AdminOverviewResponse
	if err := json.NewDecoder(adminRes.Body).Decode(&ov); err != nil {
		t.Fatalf("decode admin overview: %v", err)
	}
	if ov.TotalActive != 3 || len(ov.Devices) != 1 || len(ov.RecentEvents) != 3 {
		t.Fatalf("unexpected admin overview: %+v", ov)
	}
}
