package xyz.draumaz.sustenance.sync

import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import org.json.JSONArray
import org.json.JSONObject
import xyz.draumaz.sustenance.data.Metric
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToLong

object SyncModels {
    const val RECORD_TYPE_NUTRITION = "nutrition"
    const val RECORD_TYPE_TOTAL_CALORIES_BURNED = "total_calories_burned"
    const val RECORD_TYPE_WEIGHT = "weight"
    const val RECORD_TYPE_GOALS = "goals"
    const val RECORD_TYPE_SETTINGS = "settings"
    const val GOALS_SYNC_ID = "sustenance:goals"
    const val SETTINGS_SYNC_ID = "sustenance:settings"
    const val DAILY_BURN_PREFIX = "sustenance:burn:day:"

    /**
     * Builds a single coalesced daily [TotalCaloriesBurnedRecord] sync payload for [date].
     * Timestamps stay strictly within the local calendar day (never spanning midnight) so Health
     * Connect always includes the record in daily aggregate queries.
     */
    fun dailyBurnToSyncRecord(
        date: LocalDate,
        kcal: Double,
        zone: ZoneId = ZoneId.systemDefault(),
        deviceId: String,
        now: Instant = Instant.now(),
    ): SyncRecord {
        val today = now.atZone(zone).toLocalDate()
        val dayStart = date.atTime(0, 1).atZone(zone).toInstant()
        val dayEnd = date.atTime(23, 59).atZone(zone).toInstant()
        val start = if (date == today && now.isBefore(dayStart)) {
            date.atStartOfDay(zone).toInstant()
        } else {
            dayStart
        }
        val end = if (date == today) {
            val clamped = if (now.isAfter(dayEnd)) dayEnd else now
            if (clamped.isAfter(start)) clamped else start.plusSeconds(1)
        } else {
            dayEnd
        }
        // Round to 0.1 kcal so trivial floating-point jitter doesn't cause redundant server bumps.
        val roundedKcal = (kcal * 10.0).roundToLong() / 10.0
        val payload = JSONObject().apply {
            put("start_time", start.toString())
            put("end_time", end.toString())
            put("start_zone_offset", zone.rules.getOffset(start).id)
            put("end_zone_offset", zone.rules.getOffset(end).id)
            put("energy_kcal", roundedKcal)
        }
        return SyncRecord(
            syncId = "$DAILY_BURN_PREFIX$date",
            recordType = RECORD_TYPE_TOTAL_CALORIES_BURNED,
            payload = payload,
            deleted = false,
            version = 1L,
            originDeviceId = deviceId,
            updatedAt = now.toString(),
        )
    }

    /**
     * Canonical cross-device identifier for a Health Connect [record]. Records created by
     * Sustenance (or pulled from the server) keep their stable clientRecordId; third-party
     * records get a deterministic ID scoped by type, origin package and HC record ID.
     */
    fun syncIdFor(record: Record): String {
        val clientId = record.metadata.clientRecordId?.trim()
        if (!clientId.isNullOrEmpty() && (clientId.startsWith("sustenance:") || clientId.startsWith("hc:"))) {
            return clientId
        }
        val origin = record.metadata.dataOrigin.packageName
        val hcId = record.metadata.id
        return when (record) {
            is NutritionRecord -> "hc:nutrition:$origin:$hcId"
            is TotalCaloriesBurnedRecord -> "hc:burn:$origin:$hcId"
            is WeightRecord -> "hc:weight:$origin:$hcId"
            else -> "hc:other:$origin:$hcId"
        }
    }

    fun recordTypeFor(record: Record): String? = when (record) {
        is NutritionRecord -> RECORD_TYPE_NUTRITION
        is TotalCaloriesBurnedRecord -> RECORD_TYPE_TOTAL_CALORIES_BURNED
        is WeightRecord -> RECORD_TYPE_WEIGHT
        else -> null
    }

    fun toSyncRecord(record: Record, deviceId: String): SyncRecord? {
        val type = recordTypeFor(record) ?: return null
        val payload = when (record) {
            is NutritionRecord -> nutritionToJson(record)
            is TotalCaloriesBurnedRecord -> caloriesBurnedToJson(record)
            is WeightRecord -> weightToJson(record)
            else -> return null
        }
        return SyncRecord(
            syncId = syncIdFor(record),
            recordType = type,
            payload = payload,
            deleted = false,
            version = record.metadata.clientRecordVersion.coerceAtLeast(1L),
            originDeviceId = deviceId,
            updatedAt = record.metadata.lastModifiedTime.toString(),
        )
    }

    fun goalsToSyncRecord(goals: Map<Metric, Float>, updatedAtEpochMs: Long, deviceId: String): SyncRecord {
        val goalsObj = JSONObject()
        goals.forEach { (metric, value) -> goalsObj.put(metric.key, value.toDouble()) }
        val payload = JSONObject()
            .put("updated_at_epoch_ms", updatedAtEpochMs)
            .put("goals", goalsObj)
        return SyncRecord(
            syncId = GOALS_SYNC_ID,
            recordType = RECORD_TYPE_GOALS,
            payload = payload,
            deleted = false,
            version = 1L,
            originDeviceId = deviceId,
            updatedAt = Instant.ofEpochMilli(updatedAtEpochMs.coerceAtLeast(0L)).toString(),
        )
    }

    fun parseGoalsPayload(payload: JSONObject): Pair<Map<Metric, Float>, Long>? {
        val updatedAt = payload.optLong("updated_at_epoch_ms", 0L)
        val obj = payload.optJSONObject("goals") ?: return null
        val map = mutableMapOf<Metric, Float>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val metric = Metric.fromKey(key) ?: continue
            val value = obj.optDouble(key, Double.NaN)
            if (!value.isNaN()) map[metric] = value.toFloat()
        }
        return if (map.isEmpty()) null else map to updatedAt
    }

    fun settingsToSyncRecord(settingsObj: JSONObject, updatedAtEpochMs: Long, deviceId: String): SyncRecord {
        val payload = JSONObject()
            .put("updated_at_epoch_ms", updatedAtEpochMs)
            .put("settings", settingsObj)
        return SyncRecord(
            syncId = SETTINGS_SYNC_ID,
            recordType = RECORD_TYPE_SETTINGS,
            payload = payload,
            deleted = false,
            version = 1L,
            originDeviceId = deviceId,
            updatedAt = Instant.ofEpochMilli(updatedAtEpochMs.coerceAtLeast(0L)).toString(),
        )
    }

    fun parseSettingsPayload(payload: JSONObject): Pair<JSONObject, Long>? {
        val updatedAt = payload.optLong("updated_at_epoch_ms", 0L)
        val obj = payload.optJSONObject("settings") ?: return null
        return obj to updatedAt
    }

    fun nutritionToJson(r: NutritionRecord): JSONObject = JSONObject().apply {
        put("start_time", r.startTime.toString())
        put("end_time", r.endTime.toString())
        r.startZoneOffset?.let { put("start_zone_offset", it.id) }
        r.endZoneOffset?.let { put("end_zone_offset", it.id) }
        r.name?.let { put("name", it) }
        put("meal_type", r.mealType)
        r.energy?.let { put("energy_kcal", it.inKilocalories) }
        r.protein?.let { put("protein_g", it.inGrams) }
        r.totalCarbohydrate?.let { put("total_carbohydrate_g", it.inGrams) }
        r.totalFat?.let { put("total_fat_g", it.inGrams) }
        r.dietaryFiber?.let { put("dietary_fiber_g", it.inGrams) }
        r.sugar?.let { put("sugar_g", it.inGrams) }
        r.saturatedFat?.let { put("saturated_fat_g", it.inGrams) }
        r.sodium?.let { put("sodium_mg", it.inMilligrams) }
    }

    fun jsonToNutrition(syncId: String, version: Long, json: JSONObject): NutritionRecord? {
        val start = runCatching { Instant.parse(json.getString("start_time")) }.getOrNull() ?: return null
        val end = runCatching { Instant.parse(json.getString("end_time")) }.getOrNull() ?: start.plusSeconds(1)
        val startOffset = json.optString("start_zone_offset").takeIf { it.isNotEmpty() }
            ?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }
        val endOffset = json.optString("end_zone_offset").takeIf { it.isNotEmpty() }
            ?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }

        fun optNonNegDouble(key: String): Double? =
            if (json.has(key) && !json.isNull(key)) json.optDouble(key, Double.NaN).takeIf { !it.isNaN() }?.coerceAtLeast(0.0) else null

        return NutritionRecord(
            startTime = start,
            endTime = if (end.isAfter(start)) end else start.plusSeconds(1),
            startZoneOffset = startOffset,
            endZoneOffset = endOffset,
            name = if (json.has("name") && !json.isNull("name")) json.optString("name") else null,
            mealType = json.optInt("meal_type", 0),
            energy = optNonNegDouble("energy_kcal")?.let { Energy.kilocalories(it) },
            protein = optNonNegDouble("protein_g")?.let { Mass.grams(it) },
            totalCarbohydrate = optNonNegDouble("total_carbohydrate_g")?.let { Mass.grams(it) },
            totalFat = optNonNegDouble("total_fat_g")?.let { Mass.grams(it) },
            dietaryFiber = optNonNegDouble("dietary_fiber_g")?.let { Mass.grams(it) },
            sugar = optNonNegDouble("sugar_g")?.let { Mass.grams(it) },
            saturatedFat = optNonNegDouble("saturated_fat_g")?.let { Mass.grams(it) },
            sodium = optNonNegDouble("sodium_mg")?.let { Mass.milligrams(it) },
            metadata = Metadata.manualEntry(
                clientRecordId = syncId,
                clientRecordVersion = maxOf(version, System.currentTimeMillis()),
            ),
        )
    }

    fun caloriesBurnedToJson(r: TotalCaloriesBurnedRecord): JSONObject = JSONObject().apply {
        put("start_time", r.startTime.toString())
        put("end_time", r.endTime.toString())
        r.startZoneOffset?.let { put("start_zone_offset", it.id) }
        r.endZoneOffset?.let { put("end_zone_offset", it.id) }
        put("energy_kcal", r.energy.inKilocalories)
    }

    fun jsonToCaloriesBurned(syncId: String, version: Long, json: JSONObject): TotalCaloriesBurnedRecord? {
        val start = runCatching { Instant.parse(json.getString("start_time")) }.getOrNull() ?: return null
        val end = runCatching { Instant.parse(json.getString("end_time")) }.getOrNull() ?: return null
        if (!end.isAfter(start)) return null
        val kcal = json.optDouble("energy_kcal", Double.NaN).takeIf { !it.isNaN() && it >= 0.0 } ?: return null
        val startOffset = json.optString("start_zone_offset").takeIf { it.isNotEmpty() }
            ?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }
        val endOffset = json.optString("end_zone_offset").takeIf { it.isNotEmpty() }
            ?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }

        // Auto-recorded (not manual): Health Connect excludes manual entries from calorie aggregates.
        return TotalCaloriesBurnedRecord(
            startTime = start,
            endTime = end,
            startZoneOffset = startOffset,
            endZoneOffset = endOffset,
            energy = Energy.kilocalories(kcal),
            metadata = Metadata.autoRecorded(
                device = Device(type = Device.TYPE_UNKNOWN),
                clientRecordId = syncId,
                clientRecordVersion = maxOf(version, System.currentTimeMillis()),
            ),
        )
    }

    fun weightToJson(r: WeightRecord): JSONObject = JSONObject().apply {
        put("time", r.time.toString())
        r.zoneOffset?.let { put("zone_offset", it.id) }
        put("weight_kg", r.weight.inKilograms)
    }

    fun jsonToWeight(syncId: String, version: Long, json: JSONObject): WeightRecord? {
        val time = runCatching { Instant.parse(json.getString("time")) }.getOrNull() ?: return null
        val kg = json.optDouble("weight_kg", Double.NaN).takeIf { !it.isNaN() && it > 0.0 } ?: return null
        val offset = json.optString("zone_offset").takeIf { it.isNotEmpty() }
            ?.let { runCatching { ZoneOffset.of(it) }.getOrNull() }
        return WeightRecord(
            time = time,
            zoneOffset = offset,
            weight = Mass.kilograms(kg),
            metadata = Metadata.autoRecorded(
                device = Device(type = Device.TYPE_UNKNOWN),
                clientRecordId = syncId,
                clientRecordVersion = maxOf(version, System.currentTimeMillis()),
            ),
        )
    }

    fun encodePushRequest(deviceId: String, upserts: List<SyncRecord>, deletes: List<SyncDelete>): JSONObject =
        JSONObject().apply {
            put("device_id", deviceId)
            put("upserts", JSONArray().apply {
                upserts.forEach { rec ->
                    put(JSONObject().apply {
                        put("sync_id", rec.syncId)
                        put("record_type", rec.recordType)
                        put("payload", rec.payload ?: JSONObject())
                        put("deleted", false)
                        put("version", rec.version)
                        put("updated_at", rec.updatedAt)
                    })
                }
            })
            put("deletes", JSONArray().apply {
                deletes.forEach { del ->
                    put(JSONObject().apply {
                        put("sync_id", del.syncId)
                        put("record_type", del.recordType)
                        put("deleted_at", del.deletedAt)
                    })
                }
            })
        }

    fun parsePullResponse(text: String): PullResponse {
        val root = JSONObject(text)
        val arr = root.optJSONArray("records") ?: JSONArray()
        val list = mutableListOf<SyncRecord>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list += SyncRecord(
                syncId = obj.getString("sync_id"),
                recordType = obj.getString("record_type"),
                payload = obj.optJSONObject("payload"),
                deleted = obj.optBoolean("deleted", false),
                version = obj.optLong("version", 1L),
                originDeviceId = obj.optString("origin_device_id", ""),
                updatedAt = obj.optString("updated_at", ""),
                seq = obj.optLong("seq", 0L),
            )
        }
        return PullResponse(
            records = list,
            nextSeq = root.optLong("next_seq", 0L),
            hasMore = root.optBoolean("has_more", false),
        )
    }

    fun parsePushResponse(text: String): PushResponse {
        val root = JSONObject(text)
        return PushResponse(
            accepted = root.optInt("accepted", 0),
            latestSeq = root.optLong("latest_seq", 0L),
        )
    }

    fun parsePingResponse(text: String): PingResponse {
        val root = JSONObject(text)
        return PingResponse(
            status = root.optString("status", ""),
            version = root.optString("version", ""),
            recordCount = root.optLong("record_count", 0L),
            latestSeq = root.optLong("latest_seq", 0L),
        )
    }
}

data class SyncRecord(
    val syncId: String,
    val recordType: String,
    val payload: JSONObject?,
    val deleted: Boolean = false,
    val version: Long = 1L,
    val originDeviceId: String = "",
    val updatedAt: String = "",
    val seq: Long = 0L,
)

data class SyncDelete(
    val syncId: String,
    val recordType: String,
    val deletedAt: String = Instant.now().toString(),
)

data class PushResponse(val accepted: Int, val latestSeq: Long)

data class PullResponse(val records: List<SyncRecord>, val nextSeq: Long, val hasMore: Boolean)

data class PingResponse(val status: String, val version: String, val recordCount: Long, val latestSeq: Long)
