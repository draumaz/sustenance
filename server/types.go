package main

import "encoding/json"

const (
	ServerVersion = "1.0.0"

	RecordTypeNutrition           = "nutrition"
	RecordTypeTotalCaloriesBurned = "total_calories_burned"
	RecordTypeWeight              = "weight"
	RecordTypeGoals               = "goals"
	RecordTypeSettings            = "settings"
)

func isValidRecordType(t string) bool {
	switch t {
	case RecordTypeNutrition, RecordTypeTotalCaloriesBurned, RecordTypeWeight, RecordTypeGoals, RecordTypeSettings:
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

type DashboardMeal struct {
	SyncID       string  `json:"sync_id"`
	Name         string  `json:"name"`
	StartTime    string  `json:"start_time"`
	Calories     float64 `json:"calories"`
	Protein      float64 `json:"protein"`
	Carbs        float64 `json:"carbs"`
	Fat          float64 `json:"fat"`
	Fiber        float64 `json:"fiber"`
	Sugar        float64 `json:"sugar"`
	SaturatedFat float64 `json:"saturated_fat"`
	Sodium       float64 `json:"sodium"`
}

type DashboardResponse struct {
	Date            string             `json:"date"`
	Totals          map[string]float64 `json:"totals"`
	PriorTotals     map[string]float64 `json:"prior_totals"`
	Goals           map[string]float64 `json:"goals"`
	DerivedFoodGoal *float64           `json:"derived_food_goal,omitempty"`
	Meals           []DashboardMeal    `json:"meals"`
	RecordCount     int64              `json:"record_count"`
	LatestSeq       int64              `json:"latest_seq"`
	ServerVersion   string             `json:"server_version"`
}

type CalendarResponse struct {
	Month string   `json:"month"`
	Days  []string `json:"days"`
}

type AdminTypeStat struct {
	RecordType string `json:"record_type"`
	Active     int64  `json:"active"`
	Deleted    int64  `json:"deleted"`
}

type AdminDeviceStat struct {
	DeviceID    string `json:"device_id"`
	RecordCount int64  `json:"record_count"`
	LastSeq     int64  `json:"last_seq"`
	LastSeenAt  string `json:"last_seen_at"`
}

type AdminEvent struct {
	Seq            int64  `json:"seq"`
	SyncID         string `json:"sync_id"`
	RecordType     string `json:"record_type"`
	Deleted        bool   `json:"deleted"`
	Version        int64  `json:"version"`
	OriginDeviceID string `json:"origin_device_id"`
	UpdatedAt      string `json:"updated_at"`
	Preview        string `json:"preview"`
}

type AdminOverviewResponse struct {
	ServerVersion  string            `json:"server_version"`
	UptimeSeconds  int64             `json:"uptime_seconds"`
	DbPath         string            `json:"db_path"`
	DbSizeBytes    int64             `json:"db_size_bytes"`
	LatestSeq      int64             `json:"latest_seq"`
	TotalActive    int64             `json:"total_active"`
	TotalDeleted   int64             `json:"total_deleted"`
	ByType         []AdminTypeStat   `json:"by_type"`
	Devices        []AdminDeviceStat `json:"devices"`
	RecentEvents   []AdminEvent      `json:"recent_events"`
}
