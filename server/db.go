package main

import (
	"bytes"
	"database/sql"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	_ "modernc.org/sqlite"
)

type Store struct {
	db     *sql.DB
	dbPath string
}

func OpenStore(dbPath string) (*Store, error) {
	if dbPath != ":memory:" {
		if dir := filepath.Dir(dbPath); dir != "" && dir != "." {
			if err := os.MkdirAll(dir, 0o755); err != nil {
				return nil, fmt.Errorf("create db dir: %w", err)
			}
		}
	}

	db, err := sql.Open("sqlite", dbPath)
	if err != nil {
		return nil, fmt.Errorf("open sqlite: %w", err)
	}
	// SQLite handles one writer cleanly when serialized through a single connection pool slot.
	db.SetMaxOpenConns(1)

	if _, err := db.Exec(`
		PRAGMA journal_mode=WAL;
		PRAGMA busy_timeout=5000;
		PRAGMA synchronous=NORMAL;
		CREATE TABLE IF NOT EXISTS meta (
			key TEXT PRIMARY KEY,
			value TEXT NOT NULL
		);
		INSERT OR IGNORE INTO meta(key, value) VALUES ('seq', '0');
		CREATE TABLE IF NOT EXISTS records (
			sync_id TEXT PRIMARY KEY,
			record_type TEXT NOT NULL,
			payload_json TEXT NOT NULL DEFAULT '{}',
			deleted INTEGER NOT NULL DEFAULT 0,
			version INTEGER NOT NULL DEFAULT 1,
			origin_device_id TEXT NOT NULL,
			updated_at TEXT NOT NULL,
			seq INTEGER NOT NULL UNIQUE
		);
		CREATE INDEX IF NOT EXISTS idx_records_seq ON records(seq);
	`); err != nil {
		_ = db.Close()
		return nil, fmt.Errorf("init schema: %w", err)
	}

	return &Store{db: db, dbPath: dbPath}, nil
}

func (s *Store) Close() error {
	return s.db.Close()
}

func (s *Store) Stats() (recordCount int64, latestSeq int64, err error) {
	if err := s.db.QueryRow(`SELECT COUNT(*) FROM records WHERE deleted = 0`).Scan(&recordCount); err != nil {
		return 0, 0, err
	}
	var seqStr string
	if err := s.db.QueryRow(`SELECT value FROM meta WHERE key = 'seq'`).Scan(&seqStr); err != nil {
		return 0, 0, err
	}
	latestSeq, err = strconv.ParseInt(seqStr, 10, 64)
	return recordCount, latestSeq, err
}

func (s *Store) Push(deviceID string, upserts []SyncRecord, deletes []SyncDelete) (accepted int, latestSeq int64, err error) {
	deviceID = strings.TrimSpace(deviceID)
	if deviceID == "" {
		return 0, 0, errors.New("device_id is required")
	}

	tx, err := s.db.Begin()
	if err != nil {
		return 0, 0, err
	}
	defer func() {
		if err != nil {
			_ = tx.Rollback()
		}
	}()

	var seqStr string
	if err = tx.QueryRow(`SELECT value FROM meta WHERE key = 'seq'`).Scan(&seqStr); err != nil {
		return 0, 0, err
	}
	seq, err := strconv.ParseInt(seqStr, 10, 64)
	if err != nil {
		return 0, 0, err
	}

	nowISO := time.Now().UTC().Format(time.RFC3339Nano)

	for _, rec := range upserts {
		rec.SyncID = strings.TrimSpace(rec.SyncID)
		if rec.SyncID == "" {
			return 0, 0, errors.New("upsert missing sync_id")
		}
		if !isValidRecordType(rec.RecordType) {
			return 0, 0, fmt.Errorf("unsupported record_type: %q", rec.RecordType)
		}
		normPayload, normErr := normalizeJSON(rec.Payload)
		if normErr != nil {
			return 0, 0, fmt.Errorf("invalid payload for %s: %w", rec.SyncID, normErr)
		}
		updatedAt := strings.TrimSpace(rec.UpdatedAt)
		if updatedAt == "" {
			updatedAt = nowISO
		}

		var existingPayload string
		var existingDeleted int
		var existingVersion int64
		rowErr := tx.QueryRow(
			`SELECT payload_json, deleted, version FROM records WHERE sync_id = ?`,
			rec.SyncID,
		).Scan(&existingPayload, &existingDeleted, &existingVersion)

		exists := rowErr == nil
		if rowErr != nil && !errors.Is(rowErr, sql.ErrNoRows) {
			return 0, 0, rowErr
		}

		if exists {
			if existingDeleted == 0 && existingPayload == normPayload {
				// Idempotent re-push of the exact same record; leave seq untouched.
				continue
			}
			// Goals and app settings use last-write-wins by updated_at_epoch_ms so an older
			// offline device never clobbers a newer update.
			if (rec.RecordType == RecordTypeGoals || rec.RecordType == RecordTypeSettings) && existingDeleted == 0 {
				if payloadUpdatedMs(existingPayload) > payloadUpdatedMs(normPayload) {
					continue
				}
			}
		}

		nextVersion := existingVersion + 1
		if rec.Version > nextVersion {
			nextVersion = rec.Version
		}
		if nextVersion < 1 {
			nextVersion = 1
		}
		seq++

		_, err = tx.Exec(`
			INSERT INTO records (sync_id, record_type, payload_json, deleted, version, origin_device_id, updated_at, seq)
			VALUES (?, ?, ?, 0, ?, ?, ?, ?)
			ON CONFLICT(sync_id) DO UPDATE SET
				record_type = excluded.record_type,
				payload_json = excluded.payload_json,
				deleted = 0,
				version = excluded.version,
				origin_device_id = excluded.origin_device_id,
				updated_at = excluded.updated_at,
				seq = excluded.seq
		`, rec.SyncID, rec.RecordType, normPayload, nextVersion, deviceID, updatedAt, seq)
		if err != nil {
			return 0, 0, err
		}
		accepted++
	}

	for _, del := range deletes {
		del.SyncID = strings.TrimSpace(del.SyncID)
		if del.SyncID == "" {
			return 0, 0, errors.New("delete missing sync_id")
		}
		if !isValidRecordType(del.RecordType) {
			return 0, 0, fmt.Errorf("unsupported record_type in delete: %q", del.RecordType)
		}
		deletedAt := strings.TrimSpace(del.DeletedAt)
		if deletedAt == "" {
			deletedAt = nowISO
		}

		var existingDeleted int
		var existingVersion int64
		rowErr := tx.QueryRow(
			`SELECT deleted, version FROM records WHERE sync_id = ?`,
			del.SyncID,
		).Scan(&existingDeleted, &existingVersion)

		exists := rowErr == nil
		if rowErr != nil && !errors.Is(rowErr, sql.ErrNoRows) {
			return 0, 0, rowErr
		}
		if exists && existingDeleted == 1 {
			continue
		}

		nextVersion := existingVersion + 1
		if nextVersion < 1 {
			nextVersion = 1
		}
		seq++

		_, err = tx.Exec(`
			INSERT INTO records (sync_id, record_type, payload_json, deleted, version, origin_device_id, updated_at, seq)
			VALUES (?, ?, '{}', 1, ?, ?, ?, ?)
			ON CONFLICT(sync_id) DO UPDATE SET
				record_type = excluded.record_type,
				payload_json = '{}',
				deleted = 1,
				version = excluded.version,
				origin_device_id = excluded.origin_device_id,
				updated_at = excluded.updated_at,
				seq = excluded.seq
		`, del.SyncID, del.RecordType, nextVersion, deviceID, deletedAt, seq)
		if err != nil {
			return 0, 0, err
		}
		accepted++
	}

	if _, err = tx.Exec(`UPDATE meta SET value = ? WHERE key = 'seq'`, strconv.FormatInt(seq, 10)); err != nil {
		return 0, 0, err
	}
	if err = tx.Commit(); err != nil {
		return 0, 0, err
	}
	return accepted, seq, nil
}

func (s *Store) Pull(since int64, limit int, excludeDevice string, recordType string) (records []SyncRecord, nextSeq int64, hasMore bool, err error) {
	if limit <= 0 || limit > 2000 {
		limit = 2000
	}
	excludeDevice = strings.TrimSpace(excludeDevice)
	recordType = strings.TrimSpace(recordType)

	var rows *sql.Rows
	if recordType != "" {
		rows, err = s.db.Query(`
			SELECT sync_id, record_type, payload_json, deleted, version, origin_device_id, updated_at, seq
			FROM records
			WHERE seq > ? AND record_type = ?
			ORDER BY seq ASC
			LIMIT ?
		`, since, recordType, limit+1)
	} else {
		rows, err = s.db.Query(`
			SELECT sync_id, record_type, payload_json, deleted, version, origin_device_id, updated_at, seq
			FROM records
			WHERE seq > ?
			ORDER BY seq ASC
			LIMIT ?
		`, since, limit+1)
	}
	if err != nil {
		return nil, since, false, err
	}
	defer rows.Close()

	records = make([]SyncRecord, 0)
	nextSeq = since
	scanned := 0

	for rows.Next() {
		var r SyncRecord
		var payloadStr string
		var deletedInt int
		if err := rows.Scan(&r.SyncID, &r.RecordType, &payloadStr, &deletedInt, &r.Version, &r.OriginDeviceID, &r.UpdatedAt, &r.Seq); err != nil {
			return nil, since, false, err
		}
		scanned++
		if scanned > limit {
			hasMore = true
			break
		}
		nextSeq = r.Seq
		if excludeDevice != "" && r.OriginDeviceID == excludeDevice {
			continue
		}
		r.Deleted = deletedInt != 0
		if !r.Deleted {
			r.Payload = json.RawMessage(payloadStr)
		}
		records = append(records, r)
	}
	if err := rows.Err(); err != nil {
		return nil, since, false, err
	}
	return records, nextSeq, hasMore, nil
}

func normalizeJSON(raw json.RawMessage) (string, error) {
	if len(bytes.TrimSpace(raw)) == 0 {
		return "{}", nil
	}
	var obj any
	if err := json.Unmarshal(raw, &obj); err != nil {
		return "", err
	}
	canonical, err := json.Marshal(obj)
	if err != nil {
		return "", err
	}
	return string(canonical), nil
}

func payloadUpdatedMs(payload string) int64 {
	var body struct {
		UpdatedAtEpochMs int64 `json:"updated_at_epoch_ms"`
	}
	if err := json.Unmarshal([]byte(payload), &body); err != nil {
		return 0
	}
	return body.UpdatedAtEpochMs
}

var defaultGoals = map[string]float64{
	"total_calories":  2000,
	"food":            2000,
	"caloric_balance": 0,
	"protein":         50,
	"carbs":           225,
	"fat":             65,
	"saturated_fat":   13,
	"sodium":          1500,
	"sugar":           25,
	"fiber":           28,
}

type nutritionPayload struct {
	StartTime         string   `json:"start_time"`
	Name              string   `json:"name"`
	EnergyKcal        *float64 `json:"energy_kcal"`
	ProteinG          *float64 `json:"protein_g"`
	TotalCarbohydrate *float64 `json:"total_carbohydrate_g"`
	TotalFatG         *float64 `json:"total_fat_g"`
	DietaryFiberG     *float64 `json:"dietary_fiber_g"`
	SugarG            *float64 `json:"sugar_g"`
	SaturatedFatG     *float64 `json:"saturated_fat_g"`
	SodiumMg          *float64 `json:"sodium_mg"`
}

type burnPayload struct {
	StartTime  string  `json:"start_time"`
	EnergyKcal float64 `json:"energy_kcal"`
}

func (s *Store) Dashboard(dateStr string, tzOffsetMinutes int) (*DashboardResponse, error) {
	loc := time.FixedZone("client", tzOffsetMinutes*60)
	nowLocal := time.Now().In(loc)
	targetDate := time.Date(nowLocal.Year(), nowLocal.Month(), nowLocal.Day(), 0, 0, 0, 0, loc)
	if strings.TrimSpace(dateStr) != "" {
		parsed, err := time.ParseInLocation("2006-01-02", strings.TrimSpace(dateStr), loc)
		if err != nil {
			return nil, fmt.Errorf("invalid date %q (expected YYYY-MM-DD)", dateStr)
		}
		targetDate = parsed
	}
	targetKey := targetDate.Format("2006-01-02")
	priorKey := targetDate.AddDate(0, 0, -1).Format("2006-01-02")
	todayKey := nowLocal.Format("2006-01-02")

	// Track burn totals over [targetDate-6d .. targetDate] for projectedDayBurn on today.
	burnByDay := make(map[string]float64)
	windowStart := targetDate.AddDate(0, 0, -6)
	windowEnd := targetDate.AddDate(0, 0, 1)

	totals := map[string]float64{
		"total_calories": 0, "food": 0, "caloric_balance": 0,
		"protein": 0, "carbs": 0, "fat": 0, "fiber": 0,
		"sugar": 0, "saturated_fat": 0, "sodium": 0,
	}
	priorTotals := map[string]float64{
		"total_calories": 0, "food": 0, "caloric_balance": 0,
		"protein": 0, "carbs": 0, "fat": 0, "fiber": 0,
		"sugar": 0, "saturated_fat": 0, "sodium": 0,
	}
	goals := make(map[string]float64, len(defaultGoals))
	for k, v := range defaultGoals {
		goals[k] = v
	}
	meals := make([]DashboardMeal, 0)

	rows, err := s.db.Query(`SELECT sync_id, record_type, payload_json FROM records WHERE deleted = 0`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	val := func(p *float64) float64 {
		if p == nil {
			return 0
		}
		return *p
	}

	for rows.Next() {
		var syncID, recType, payload string
		if err := rows.Scan(&syncID, &recType, &payload); err != nil {
			return nil, err
		}
		switch recType {
		case RecordTypeGoals:
			var g struct {
				Goals map[string]float64 `json:"goals"`
			}
			if json.Unmarshal([]byte(payload), &g) == nil {
				for k, v := range g.Goals {
					goals[k] = v
				}
			}
		case RecordTypeNutrition:
			var n nutritionPayload
			if json.Unmarshal([]byte(payload), &n) != nil {
				continue
			}
			ts, err := time.Parse(time.RFC3339Nano, n.StartTime)
			if err != nil {
				continue
			}
			dayKey := ts.In(loc).Format("2006-01-02")
			if dayKey == targetKey {
				cal := val(n.EnergyKcal)
				p := val(n.ProteinG)
				c := val(n.TotalCarbohydrate)
				f := val(n.TotalFatG)
				fib := val(n.DietaryFiberG)
				sug := val(n.SugarG)
				sat := val(n.SaturatedFatG)
				sod := val(n.SodiumMg)
				totals["food"] += cal
				totals["protein"] += p
				totals["carbs"] += c
				totals["fat"] += f
				totals["fiber"] += fib
				totals["sugar"] += sug
				totals["saturated_fat"] += sat
				totals["sodium"] += sod
				name := strings.TrimSpace(n.Name)
				if name == "" {
					name = "Logged food"
				}
				meals = append(meals, DashboardMeal{
					SyncID: syncID, Name: name, StartTime: ts.In(loc).Format(time.RFC3339),
					Calories: cal, Protein: p, Carbs: c, Fat: f, Fiber: fib,
					Sugar: sug, SaturatedFat: sat, Sodium: sod,
				})
			} else if dayKey == priorKey {
				priorTotals["food"] += val(n.EnergyKcal)
				priorTotals["protein"] += val(n.ProteinG)
				priorTotals["carbs"] += val(n.TotalCarbohydrate)
				priorTotals["fat"] += val(n.TotalFatG)
				priorTotals["fiber"] += val(n.DietaryFiberG)
				priorTotals["sugar"] += val(n.SugarG)
				priorTotals["saturated_fat"] += val(n.SaturatedFatG)
				priorTotals["sodium"] += val(n.SodiumMg)
			}
		case RecordTypeTotalCaloriesBurned:
			var b burnPayload
			if json.Unmarshal([]byte(payload), &b) != nil {
				continue
			}
			ts, err := time.Parse(time.RFC3339Nano, b.StartTime)
			if err != nil {
				continue
			}
			localTs := ts.In(loc)
			if !localTs.Before(windowStart) && localTs.Before(windowEnd) {
				burnByDay[localTs.Format("2006-01-02")] += b.EnergyKcal
			}
		}
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}

	totals["total_calories"] = burnByDay[targetKey]
	priorTotals["total_calories"] = burnByDay[priorKey]
	totals["caloric_balance"] = totals["total_calories"] - totals["food"]
	priorTotals["caloric_balance"] = priorTotals["total_calories"] - priorTotals["food"]

	// Derive Food goal from Caloric Balance goal (matching HealthConnectManager.foodGoalForBalance).
	var derivedFoodGoal *float64
	if balGoal := goals["caloric_balance"]; balGoal != 0 {
		energyForGoal := totals["total_calories"]
		if targetKey == todayKey {
			var sum float64
			var count int
			for i := 1; i <= 6; i++ {
				if v := burnByDay[targetDate.AddDate(0, 0, -i).Format("2006-01-02")]; v > 0 {
					sum += v
					count++
				}
			}
			if count > 0 {
				if avg := sum / float64(count); avg > energyForGoal {
					energyForGoal = avg
				}
			}
		}
		if energyForGoal > 0 {
			fg := energyForGoal - balGoal
			if fg < 0 {
				fg = 0
			}
			derivedFoodGoal = &fg
		}
	}

	// Sort meals newest first.
	for i := 0; i < len(meals); i++ {
		for j := i + 1; j < len(meals); j++ {
			if meals[j].StartTime > meals[i].StartTime {
				meals[i], meals[j] = meals[j], meals[i]
			}
		}
	}

	recordCount, latestSeq, err := s.Stats()
	if err != nil {
		return nil, err
	}
	return &DashboardResponse{
		Date:            targetKey,
		Totals:          totals,
		PriorTotals:     priorTotals,
		Goals:           goals,
		DerivedFoodGoal: derivedFoodGoal,
		Meals:           meals,
		RecordCount:     recordCount,
		LatestSeq:       latestSeq,
		ServerVersion:   ServerVersion,
	}, nil
}

func (s *Store) CalendarMonth(monthStr string, tzOffsetMinutes int) (*CalendarResponse, error) {
	loc := time.FixedZone("client", tzOffsetMinutes*60)
	nowLocal := time.Now().In(loc)
	monthStart := time.Date(nowLocal.Year(), nowLocal.Month(), 1, 0, 0, 0, 0, loc)
	if strings.TrimSpace(monthStr) != "" {
		parsed, err := time.ParseInLocation("2006-01", strings.TrimSpace(monthStr), loc)
		if err != nil {
			return nil, fmt.Errorf("invalid month %q (expected YYYY-MM)", monthStr)
		}
		monthStart = parsed
	}
	monthEnd := monthStart.AddDate(0, 1, 0)
	monthKey := monthStart.Format("2006-01")

	rows, err := s.db.Query(`SELECT payload_json FROM records WHERE deleted = 0 AND record_type = ?`, RecordTypeNutrition)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	daySet := make(map[string]struct{})
	for rows.Next() {
		var payload string
		if err := rows.Scan(&payload); err != nil {
			return nil, err
		}
		var n nutritionPayload
		if json.Unmarshal([]byte(payload), &n) != nil {
			continue
		}
		ts, err := time.Parse(time.RFC3339Nano, n.StartTime)
		if err != nil {
			continue
		}
		localTs := ts.In(loc)
		if !localTs.Before(monthStart) && localTs.Before(monthEnd) {
			daySet[localTs.Format("2006-01-02")] = struct{}{}
		}
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}

	days := make([]string, 0, len(daySet))
	for d := range daySet {
		days = append(days, d)
	}
	for i := 0; i < len(days); i++ {
		for j := i + 1; j < len(days); j++ {
			if days[j] < days[i] {
				days[i], days[j] = days[j], days[i]
			}
		}
	}
	return &CalendarResponse{Month: monthKey, Days: days}, nil
}

func (s *Store) AdminOverview(uptimeSeconds int64) (*AdminOverviewResponse, error) {
	_, latestSeq, err := s.Stats()
	if err != nil {
		return nil, err
	}

	var dbSize int64
	if s.dbPath != "" && s.dbPath != ":memory:" {
		if st, err := os.Stat(s.dbPath); err == nil {
			dbSize = st.Size()
		}
	}

	// Counts by record_type
	byType := make([]AdminTypeStat, 0)
	var totalActive, totalDeleted int64
	rows, err := s.db.Query(`
		SELECT record_type,
		       SUM(CASE WHEN deleted = 0 THEN 1 ELSE 0 END),
		       SUM(CASE WHEN deleted = 1 THEN 1 ELSE 0 END)
		FROM records
		GROUP BY record_type
		ORDER BY record_type ASC
	`)
	if err != nil {
		return nil, err
	}
	for rows.Next() {
		var st AdminTypeStat
		if err := rows.Scan(&st.RecordType, &st.Active, &st.Deleted); err != nil {
			rows.Close()
			return nil, err
		}
		totalActive += st.Active
		totalDeleted += st.Deleted
		byType = append(byType, st)
	}
	rows.Close()

	// Connected devices
	devices := make([]AdminDeviceStat, 0)
	dRows, err := s.db.Query(`
		SELECT origin_device_id, COUNT(*), MAX(seq), MAX(updated_at)
		FROM records
		GROUP BY origin_device_id
		ORDER BY MAX(seq) DESC
	`)
	if err != nil {
		return nil, err
	}
	for dRows.Next() {
		var d AdminDeviceStat
		if err := dRows.Scan(&d.DeviceID, &d.RecordCount, &d.LastSeq, &d.LastSeenAt); err != nil {
			dRows.Close()
			return nil, err
		}
		devices = append(devices, d)
	}
	dRows.Close()

	// Recent 25 events
	events := make([]AdminEvent, 0, 25)
	eRows, err := s.db.Query(`
		SELECT seq, sync_id, record_type, payload_json, deleted, version, origin_device_id, updated_at
		FROM records
		ORDER BY seq DESC
		LIMIT 25
	`)
	if err != nil {
		return nil, err
	}
	for eRows.Next() {
		var ev AdminEvent
		var payload string
		var delInt int
		if err := eRows.Scan(&ev.Seq, &ev.SyncID, &ev.RecordType, &payload, &delInt, &ev.Version, &ev.OriginDeviceID, &ev.UpdatedAt); err != nil {
			eRows.Close()
			return nil, err
		}
		ev.Deleted = delInt != 0
		ev.Preview = eventPreview(ev.RecordType, payload, ev.Deleted)
		events = append(events, ev)
	}
	eRows.Close()

	return &AdminOverviewResponse{
		ServerVersion: ServerVersion,
		UptimeSeconds: uptimeSeconds,
		DbPath:        s.dbPath,
		DbSizeBytes:   dbSize,
		LatestSeq:     latestSeq,
		TotalActive:   totalActive,
		TotalDeleted:  totalDeleted,
		ByType:        byType,
		Devices:       devices,
		RecentEvents:  events,
	}, nil
}

func eventPreview(recType, payload string, deleted bool) string {
	if deleted {
		return "deleted"
	}
	switch recType {
	case RecordTypeNutrition:
		var n nutritionPayload
		if json.Unmarshal([]byte(payload), &n) == nil {
			kcal := 0.0
			if n.EnergyKcal != nil {
				kcal = *n.EnergyKcal
			}
			name := strings.TrimSpace(n.Name)
			if name == "" {
				name = "Food"
			}
			return fmt.Sprintf("%s · %.0f kcal", name, kcal)
		}
	case RecordTypeTotalCaloriesBurned:
		var b burnPayload
		if json.Unmarshal([]byte(payload), &b) == nil {
			return fmt.Sprintf("%.0f kcal burned", b.EnergyKcal)
		}
	case RecordTypeWeight:
		var w struct {
			WeightKg float64 `json:"weight_kg"`
		}
		if json.Unmarshal([]byte(payload), &w) == nil && w.WeightKg > 0 {
			return fmt.Sprintf("%.1f kg", w.WeightKg)
		}
	case RecordTypeGoals:
		return "Daily goals"
	case RecordTypeSettings:
		return "App settings"
	}
	return ""
}

func (s *Store) ExportAllActive() ([]SyncRecord, error) {
	rows, err := s.db.Query(`
		SELECT sync_id, record_type, payload_json, version, origin_device_id, updated_at, seq
		FROM records
		WHERE deleted = 0
		ORDER BY seq ASC
	`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := make([]SyncRecord, 0)
	for rows.Next() {
		var r SyncRecord
		var payload string
		if err := rows.Scan(&r.SyncID, &r.RecordType, &payload, &r.Version, &r.OriginDeviceID, &r.UpdatedAt, &r.Seq); err != nil {
			return nil, err
		}
		r.Payload = json.RawMessage(payload)
		out = append(out, r)
	}
	return out, rows.Err()
}

func (s *Store) Vacuum() (beforeBytes int64, afterBytes int64, err error) {
	if s.dbPath != "" && s.dbPath != ":memory:" {
		if st, statErr := os.Stat(s.dbPath); statErr == nil {
			beforeBytes = st.Size()
		}
	}
	if _, err = s.db.Exec(`PRAGMA wal_checkpoint(TRUNCATE); VACUUM;`); err != nil {
		return beforeBytes, beforeBytes, err
	}
	if s.dbPath != "" && s.dbPath != ":memory:" {
		if st, statErr := os.Stat(s.dbPath); statErr == nil {
			afterBytes = st.Size()
		}
	}
	return beforeBytes, afterBytes, nil
}

func (s *Store) PurgeTombstones() (int64, error) {
	res, err := s.db.Exec(`DELETE FROM records WHERE deleted = 1`)
	if err != nil {
		return 0, err
	}
	return res.RowsAffected()
}
