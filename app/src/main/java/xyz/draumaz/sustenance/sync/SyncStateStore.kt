package xyz.draumaz.sustenance.sync

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

/**
 * Per-device sync cursor, ID map, and pending tombstones. Lives in its own SharedPreferences file
 * excluded from cloud backup / device transfer so each device keeps a distinct [deviceId] and
 * independent Health Connect changes token.
 */
class SyncStateStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    val deviceId: String
        get() = synchronized(lock) {
            prefs.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
                prefs.edit().putString(KEY_DEVICE_ID, it).apply()
            }
        }

    var lastPullSeq: Long
        get() = prefs.getLong(KEY_LAST_PULL_SEQ, 0L)
        set(value) { prefs.edit().putLong(KEY_LAST_PULL_SEQ, value).apply() }

    var hcChangesToken: String?
        get() = prefs.getString(KEY_HC_CHANGES_TOKEN, null)
        set(value) {
            prefs.edit().apply {
                if (value == null) remove(KEY_HC_CHANGES_TOKEN) else putString(KEY_HC_CHANGES_TOKEN, value)
            }.apply()
        }

    var lastSyncEpochMs: Long
        get() = prefs.getLong(KEY_LAST_SYNC_MS, 0L)
        set(value) { prefs.edit().putLong(KEY_LAST_SYNC_MS, value).apply() }

    var lastSyncError: String?
        get() = prefs.getString(KEY_LAST_SYNC_ERROR, null)
        set(value) {
            prefs.edit().apply {
                if (value == null) remove(KEY_LAST_SYNC_ERROR) else putString(KEY_LAST_SYNC_ERROR, value)
            }.apply()
        }

    /** Records an hcId -> (syncId, recordType) mapping so HC DeletionChanges can emit tombstones. */
    fun rememberHcMappings(entries: List<Triple<String, String, String>>) {
        if (entries.isEmpty()) return
        synchronized(lock) {
            val map = readMap()
            entries.forEach { (hcId, syncId, recordType) ->
                map.put(hcId, JSONObject().put("sync_id", syncId).put("record_type", recordType))
            }
            prefs.edit().putString(KEY_HC_MAP, map.toString()).apply()
        }
    }

    /** Looks up (syncId, recordType) for a local Health Connect record ID. */
    fun lookupByHcId(hcId: String): Pair<String, String>? = synchronized(lock) {
        val obj = readMap().optJSONObject(hcId) ?: return@synchronized null
        val syncId = obj.optString("sync_id").takeIf { it.isNotEmpty() } ?: return@synchronized null
        val type = obj.optString("record_type").takeIf { it.isNotEmpty() } ?: return@synchronized null
        syncId to type
    }

    /** Finds any local HC record IDs previously mapped to [syncId]. */
    fun findHcIdsForSyncId(syncId: String): List<String> = synchronized(lock) {
        val map = readMap()
        val out = mutableListOf<String>()
        val keys = map.keys()
        while (keys.hasNext()) {
            val hcId = keys.next()
            if (map.optJSONObject(hcId)?.optString("sync_id") == syncId) {
                out += hcId
            }
        }
        out
    }

    fun removeHcMapping(hcId: String) = synchronized(lock) {
        val map = readMap()
        if (map.has(hcId)) {
            map.remove(hcId)
            prefs.edit().putString(KEY_HC_MAP, map.toString()).apply()
        }
    }

    fun queuePendingDelete(syncId: String, recordType: String) = synchronized(lock) {
        val arr = readPendingDeletesArray()
        for (i in 0 until arr.length()) {
            if (arr.optJSONObject(i)?.optString("sync_id") == syncId) return@synchronized
        }
        arr.put(JSONObject()
            .put("sync_id", syncId)
            .put("record_type", recordType)
            .put("deleted_at", Instant.now().toString()))
        prefs.edit().putString(KEY_PENDING_DELETES, arr.toString()).apply()
    }

    fun pendingDeletes(): List<SyncDelete> = synchronized(lock) {
        val arr = readPendingDeletesArray()
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            SyncDelete(
                syncId = o.getString("sync_id"),
                recordType = o.getString("record_type"),
                deletedAt = o.optString("deleted_at", Instant.now().toString()),
            )
        }
    }

    fun clearPendingDeletes(pushedSyncIds: Set<String>) = synchronized(lock) {
        if (pushedSyncIds.isEmpty()) return@synchronized
        val arr = readPendingDeletesArray()
        val remaining = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("sync_id") !in pushedSyncIds) remaining.put(o)
        }
        prefs.edit().putString(KEY_PENDING_DELETES, remaining.toString()).apply()
    }

    /** Resets cursors and ID map so the next sync performs a clean full history push & pull. */
    fun resetCursors() = synchronized(lock) {
        prefs.edit()
            .putLong(KEY_LAST_PULL_SEQ, 0L)
            .remove(KEY_HC_CHANGES_TOKEN)
            .remove(KEY_LAST_SYNC_ERROR)
            .remove(KEY_HC_MAP)
            .apply()
    }

    private fun readMap(): JSONObject {
        val raw = prefs.getString(KEY_HC_MAP, "{}") ?: "{}"
        // Guard against legacy pre-coalescing maps that stored 100k+ calorie-burn entries.
        if (raw.length > 512_000) {
            prefs.edit().remove(KEY_HC_MAP).apply()
            return JSONObject()
        }
        return runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
    }

    private fun readPendingDeletesArray(): JSONArray =
        runCatching { JSONArray(prefs.getString(KEY_PENDING_DELETES, "[]") ?: "[]") }.getOrElse { JSONArray() }

    companion object {
        private const val PREFS_NAME = "sustenance_sync_state"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_LAST_PULL_SEQ = "last_pull_seq"
        private const val KEY_HC_CHANGES_TOKEN = "hc_changes_token"
        private const val KEY_LAST_SYNC_MS = "last_sync_ms"
        private const val KEY_LAST_SYNC_ERROR = "last_sync_error"
        private const val KEY_HC_MAP = "hc_to_sync_map"
        private const val KEY_PENDING_DELETES = "pending_deletes"
    }
}
