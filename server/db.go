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
	db *sql.DB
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

	return &Store{db: db}, nil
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
			// Goals use last-write-wins by updated_at_epoch_ms so an older offline device
			// never clobbers a newer goal update.
			if rec.RecordType == RecordTypeGoals && existingDeleted == 0 {
				if goalsUpdatedMs(existingPayload) > goalsUpdatedMs(normPayload) {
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

func (s *Store) Pull(since int64, limit int, excludeDevice string) (records []SyncRecord, nextSeq int64, hasMore bool, err error) {
	if limit <= 0 || limit > 2000 {
		limit = 2000
	}
	excludeDevice = strings.TrimSpace(excludeDevice)

	rows, err := s.db.Query(`
		SELECT sync_id, record_type, payload_json, deleted, version, origin_device_id, updated_at, seq
		FROM records
		WHERE seq > ?
		ORDER BY seq ASC
		LIMIT ?
	`, since, limit+1)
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

func goalsUpdatedMs(payload string) int64 {
	var body struct {
		UpdatedAtEpochMs int64 `json:"updated_at_epoch_ms"`
	}
	if err := json.Unmarshal([]byte(payload), &body); err != nil {
		return 0
	}
	return body.UpdatedAtEpochMs
}
