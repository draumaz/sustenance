package main

import "encoding/json"

const (
	ServerVersion = "1.0.0"

	RecordTypeNutrition           = "nutrition"
	RecordTypeTotalCaloriesBurned = "total_calories_burned"
	RecordTypeGoals               = "goals"
)

func isValidRecordType(t string) bool {
	switch t {
	case RecordTypeNutrition, RecordTypeTotalCaloriesBurned, RecordTypeGoals:
		return true
	default:
		return false
	}
}

type SyncRecord struct {
	SyncID         string          `json:"sync_id"`
	RecordType     string          `json:"record_type"`
	Payload        json.RawMessage `json:"payload,omitempty"`
	Deleted        bool            `json:"deleted"`
	Version        int64           `json:"version"`
	OriginDeviceID string          `json:"origin_device_id,omitempty"`
	UpdatedAt      string          `json:"updated_at"`
	Seq            int64           `json:"seq,omitempty"`
}

type SyncDelete struct {
	SyncID     string `json:"sync_id"`
	RecordType string `json:"record_type"`
	DeletedAt  string `json:"deleted_at,omitempty"`
}

type PushRequest struct {
	DeviceID string       `json:"device_id"`
	Upserts  []SyncRecord `json:"upserts"`
	Deletes  []SyncDelete `json:"deletes"`
}

type PushResponse struct {
	Accepted  int   `json:"accepted"`
	LatestSeq int64 `json:"latest_seq"`
}

type PullResponse struct {
	Records []SyncRecord `json:"records"`
	NextSeq int64        `json:"next_seq"`
	HasMore bool         `json:"has_more"`
}

type PingResponse struct {
	Status      string `json:"status"`
	Version     string `json:"version"`
	RecordCount int64  `json:"record_count"`
	LatestSeq   int64  `json:"latest_seq"`
}

type ErrorResponse struct {
	Error string `json:"error"`
}
