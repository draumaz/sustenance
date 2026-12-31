package xyz.draumaz.sustenance.sync

import android.content.Context
import android.util.Log
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import xyz.draumaz.sustenance.data.GoalCatalog
import xyz.draumaz.sustenance.data.GoalsRepository
import xyz.draumaz.sustenance.data.HealthConnectManager
import xyz.draumaz.sustenance.data.SettingsRepository
import xyz.draumaz.sustenance.widget.WidgetUpdateWorker
import java.time.LocalDate
import java.time.ZoneId

enum class SyncPhase { READING, PUSHING, PULLING }

data class SyncProgress(
    val phase: SyncPhase,
    val current: Int = 0,
    val total: Int? = null,
)

data class SyncStatus(
    val syncing: Boolean = false,
    val progress: SyncProgress? = null,
    val lastSyncEpochMs: Long = 0L,
    val lastError: String? = null,
)

data class SyncOutcome(
    val pushed: Int,
    val pulled: Int,
)

/**
 * Bidirectional Health Connect + Goals sync engine backed by the self-hosted Docker server.
 * Serialized with a [Mutex] so manual taps, post-log triggers and background workers never overlap.
 */
class ServerSyncManager(
    private val context: Context,
    private val healthConnect: HealthConnectManager,
    private val goals: GoalsRepository,
    private val settings: SettingsRepository,
) {
    val state = SyncStateStore(context)
    private val mutex = Mutex()

    @Volatile
    private var activeSyncJob: Job? = null

    private val _status = MutableStateFlow(
        SyncStatus(
            syncing = false,
            lastSyncEpochMs = state.lastSyncEpochMs,
            lastError = state.lastSyncError,
        )
    )
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    /** Called by [HealthConnectManager.deleteRecord] right before deleting a nutrition row locally. */
    fun onLocalNutritionDeleting(hcRecordId: String) {
        val mapped = state.lookupByHcId(hcRecordId)
        if (mapped != null) {
            state.queuePendingDelete(mapped.first, mapped.second)
            state.removeHcMapping(hcRecordId)
        }
    }

    /** Verifies connectivity and auth token without mutating any local or remote records. */
    suspend fun testConnection(url: String, token: String): Result<PingResponse> =
        SyncApiClient(url, token).ping().onSuccess {
            state.lastSyncError = null
            _status.value = _status.value.copy(lastError = null)
        }

    /** Resets sync cursors so the next sync performs a full history push & pull. */
    fun resetSyncState() {
        state.resetCursors()
        _status.value = _status.value.copy(lastError = null)
    }

    /** Cancels any in-flight manual or immediate background sync. */
    fun cancelSync() {
        activeSyncJob?.cancel()
        ServerSyncWorker.cancelImmediate(context)
    }

    /**
     * Runs an incremental sync only if at least [minIntervalMs] has elapsed since the last
     * successful sync. Used on app resume so brief app switches don't burn battery or network.
     */
    suspend fun syncIfStale(minIntervalMs: Long = 60_000L): Result<SyncOutcome> {
        val last = state.lastSyncEpochMs
        if (last > 0L && System.currentTimeMillis() - last < minIntervalMs) {
            return Result.success(SyncOutcome(0, 0))
        }
        return syncNow()
    }

    /** Runs one push → pull cycle if sync is enabled and configured. */
    suspend fun syncNow(): Result<SyncOutcome> = mutex.withLock {
        val enabled = settings.syncServerEnabled.first()
        val url = settings.syncServerUrl.first().trim()
        val token = settings.syncServerToken.first().trim()
        if (!enabled || url.isEmpty() || token.isEmpty()) {
            return Result.success(SyncOutcome(0, 0))
        }

        activeSyncJob = currentCoroutineContext()[Job]
        _status.value = _status.value.copy(
            syncing = true,
            progress = SyncProgress(SyncPhase.READING),
            lastError = null,
        )
        return try {
            val outcome = withContext(Dispatchers.IO) {
                val client = SyncApiClient(url, token)
                val granted = runCatching { healthConnect.grantedPermissions() }.getOrDefault(emptySet())
                var initialExtraPulled = 0
                if (settings.syncServerGoalsEnabled.first() && settings.syncServerGoalsNeedsPull.first()) {
                    // Always prefer existing server goals when a device first syncs or turns on goals sync.
                    val remote = client.pull(
                        since = 0L,
                        limit = 10,
                        excludeDevice = "",
                        recordType = SyncModels.RECORD_TYPE_GOALS,
                    ).getOrThrow()
                    val activeGoals = remote.records.lastOrNull { !it.deleted && it.payload != null }
                    if (activeGoals?.payload != null) {
                        SyncModels.parseGoalsPayload(activeGoals.payload)?.let { (map, updatedMs) ->
                            if (goals.applySyncedGoals(map, updatedMs, force = true)) {
                                initialExtraPulled++
                                healthConnect.notifyExternalChange()
                            }
                        }
                    }
                    settings.markSyncServerGoalsPulled()
                }
                if (settings.syncServerSettingsEnabled.first() && settings.syncServerSettingsNeedsPull.first()) {
                    // Always prefer existing server settings when a device turns on settings sync;
                    // only seed the server with local settings if none exist remotely yet.
                    val remote = client.pull(
                        since = 0L,
                        limit = 10,
                        excludeDevice = "",
                        recordType = SyncModels.RECORD_TYPE_SETTINGS,
                    ).getOrThrow()
                    val activeSettings = remote.records.lastOrNull { !it.deleted && it.payload != null }
                    if (activeSettings?.payload != null) {
                        SyncModels.parseSettingsPayload(activeSettings.payload)?.let { (obj, updatedMs) ->
                            if (settings.applySyncedSettings(obj, updatedMs, initialPull = true)) {
                                initialExtraPulled++
                            }
                        }
                        settings.markSyncServerSettingsInitialized(stampIfUnset = false)
                    } else {
                        settings.markSyncServerSettingsInitialized(stampIfUnset = true)
                    }
                }
                val (pushed, pushLatestSeq) = pushLocalChanges(client, granted)
                val targetSeq = pushLatestSeq ?: client.ping().getOrNull()?.latestSeq
                val pulled = initialExtraPulled + pullRemoteChanges(client, granted, targetSeq)
                SyncOutcome(pushed = pushed, pulled = pulled)
            }

            val now = System.currentTimeMillis()
            state.lastSyncEpochMs = now
            state.lastSyncError = null
            _status.value = SyncStatus(syncing = false, progress = null, lastSyncEpochMs = now, lastError = null)

            if (outcome.pulled > 0) {
                WidgetUpdateWorker.enqueue(context)
            }
            Result.success(outcome)
        } catch (e: CancellationException) {
            _status.value = _status.value.copy(syncing = false, progress = null)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Sync failed", e)
            val msg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Sync failed"
            state.lastSyncError = msg
            _status.value = _status.value.copy(syncing = false, progress = null, lastError = msg)
            Result.failure(e)
        } finally {
            activeSyncJob = null
        }
    }

    private suspend fun pushLocalChanges(client: SyncApiClient, granted: Set<String>): Pair<Int, Long?> {
        val deviceId = state.deviceId
        val readableTypes = buildSet {
            if (HealthPermission.getReadPermission(NutritionRecord::class) in granted) add(NutritionRecord::class)
            if (HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class) in granted) add(TotalCaloriesBurnedRecord::class)
            if (HealthPermission.getReadPermission(WeightRecord::class) in granted) add(WeightRecord::class)
        }

        val upserts = mutableListOf<SyncRecord>()
        val deletes = state.pendingDeletes().toMutableList()
        val mappingsToSave = mutableListOf<Triple<String, String, String>>()
        var nextToken: String? = state.hcChangesToken

        if (readableTypes.isNotEmpty()) {
            val hasHistory = HealthConnectManager.PERMISSION_READ_HISTORY in granted
            val canReadNutrition = NutritionRecord::class in readableTypes
            val canReadBurn = TotalCaloriesBurnedRecord::class in readableTypes
            val canReadWeight = WeightRecord::class in readableTypes
            val zone = ZoneId.systemDefault()
            val currentToken = state.hcChangesToken
            if (currentToken == null) {
                // First sync or after reset: request token first so concurrent writes aren't missed,
                // then scan all nutrition logs, weight entries, and coalesced daily calorie-burn totals.
                nextToken = healthConnect.requestSyncChangesToken(readableTypes)
                if (canReadNutrition) {
                    val all = healthConnect.readAllRecordsForSync(NutritionRecord::class, hasHistory)
                    collectForPush(all, deviceId, upserts, mappingsToSave)
                }
                if (canReadWeight) {
                    val all = healthConnect.readAllRecordsForSync(WeightRecord::class, hasHistory)
                    collectForPush(all, deviceId, upserts, mappingsToSave)
                }
                if (canReadBurn) {
                    val dailyBurns = healthConnect.readDailyBurnTotalsForSync(hasHistory) { days ->
                        _status.value = _status.value.copy(
                            progress = SyncProgress(SyncPhase.READING, current = upserts.size + days),
                        )
                    }
                    if (dailyBurns.isNotEmpty() && healthConnect.syncCaloriesWritePermission in granted) {
                        // Clean up any previously echoed Sustenance burn buckets on devices that
                        // already have their own native watch/fitness burn sources.
                        try {
                            healthConnect.deleteSyncedRecords(
                                TotalCaloriesBurnedRecord::class,
                                emptyList(),
                                dailyBurns.keys.map { "${SyncModels.DAILY_BURN_PREFIX}$it" },
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                        }
                    }
                    dailyBurns.forEach { (date, kcal) ->
                        upserts += SyncModels.dailyBurnToSyncRecord(date, kcal, zone, deviceId)
                    }
                }
            } else {
                var token: String = currentToken
                var expired = false
                val changedBurnDates = mutableSetOf<LocalDate>()
                do {
                    val resp = healthConnect.getSyncChanges(token)
                    if (resp.changesTokenExpired) {
                        expired = true
                        break
                    }
                    val changedDirect = mutableListOf<Record>()
                    resp.changes.forEach { change ->
                        when (change) {
                            is UpsertionChange -> when (val rec = change.record) {
                                is NutritionRecord -> changedDirect += rec
                                is WeightRecord -> changedDirect += rec
                                is TotalCaloriesBurnedRecord -> {
                                    // Skip daily burn buckets pulled from another device to avoid echo loops.
                                    val cid = rec.metadata.clientRecordId.orEmpty()
                                    if (!cid.startsWith(SyncModels.DAILY_BURN_PREFIX)) {
                                        changedBurnDates += rec.startTime.atZone(zone).toLocalDate()
                                    }
                                }
                            }
                            is DeletionChange -> {
                                val mapped = state.lookupByHcId(change.recordId)
                                if (mapped != null) {
                                    deletes += SyncDelete(syncId = mapped.first, recordType = mapped.second)
                                    state.removeHcMapping(change.recordId)
                                }
                            }
                        }
                    }
                    collectForPush(changedDirect, deviceId, upserts, mappingsToSave)
                    token = resp.nextChangesToken
                } while (resp.hasMore)

                if (expired) {
                    nextToken = healthConnect.requestSyncChangesToken(readableTypes)
                    if (canReadNutrition) {
                        val all = healthConnect.readAllRecordsForSync(NutritionRecord::class, hasHistory)
                        collectForPush(all, deviceId, upserts, mappingsToSave)
                    }
                    if (canReadWeight) {
                        val all = healthConnect.readAllRecordsForSync(WeightRecord::class, hasHistory)
                        collectForPush(all, deviceId, upserts, mappingsToSave)
                    }
                    if (canReadBurn) {
                        val dailyBurns = healthConnect.readDailyBurnTotalsForSync(hasHistory)
                        dailyBurns.forEach { (date, kcal) ->
                            upserts += SyncModels.dailyBurnToSyncRecord(date, kcal, zone, deviceId)
                        }
                    }
                } else {
                    if (canReadBurn && changedBurnDates.isNotEmpty()) {
                        healthConnect.readDailyBurnTotalsForDates(changedBurnDates).forEach { (date, kcal) ->
                            upserts += SyncModels.dailyBurnToSyncRecord(date, kcal, zone, deviceId)
                        }
                    }
                    nextToken = token
                }
            }
        }

        // Optionally push local goals when goals sync is enabled and goals have been customized;
        // server is idempotent and uses last-write-wins by updated_at_epoch_ms.
        if (settings.syncServerGoalsEnabled.first()) {
            val (goalsMap, rawUpdatedMs) = goals.goalsSnapshot()
            val goalsUpdatedMs = if (rawUpdatedMs == 0L && goalsMap != GoalCatalog.defaults) {
                // Goals customized before sync existed had no timestamp; stamp them so they push.
                goals.stampIfUnset()
            } else {
                rawUpdatedMs
            }
            if (goalsUpdatedMs > 0L) {
                upserts += SyncModels.goalsToSyncRecord(goalsMap, goalsUpdatedMs, deviceId)
            }
        }

        // Optionally push non-secret app settings when the user opted into settings sync.
        if (settings.syncServerSettingsEnabled.first()) {
            val (settingsObj, settingsUpdatedMs) = settings.syncableSettingsSnapshot()
            if (settingsUpdatedMs > 0L) {
                upserts += SyncModels.settingsToSyncRecord(settingsObj, settingsUpdatedMs, deviceId)
            }
        }

        var accepted = 0
        var latestSeq: Long? = null
        if (upserts.isNotEmpty() || deletes.isNotEmpty()) {
            val distinctDeletes = deletes.distinctBy { it.syncId }
            val totalToPush = upserts.size + distinctDeletes.size
            var sent = 0
            _status.value = _status.value.copy(
                progress = SyncProgress(SyncPhase.PUSHING, current = 0, total = totalToPush),
            )
            // Chunk large initial history pushes so payloads stay well under the server's 16 MiB cap.
            val upsertChunks = if (upserts.isEmpty()) listOf(emptyList()) else upserts.chunked(PUSH_BATCH_SIZE)
            upsertChunks.forEachIndexed { idx, chunk ->
                val delChunk = if (idx == upsertChunks.lastIndex) distinctDeletes else emptyList()
                val resp = client.push(SyncModels.encodePushRequest(deviceId, chunk, delChunk)).getOrThrow()
                accepted += resp.accepted
                latestSeq = resp.latestSeq
                sent += chunk.size + delChunk.size
                _status.value = _status.value.copy(
                    progress = SyncProgress(SyncPhase.PUSHING, current = sent, total = totalToPush),
                )
            }
            state.clearPendingDeletes(distinctDeletes.map { it.syncId }.toSet())
        }

        state.rememberHcMappings(mappingsToSave)
        if (nextToken != null) {
            state.hcChangesToken = nextToken
        }
        return accepted to latestSeq
    }

    private fun collectForPush(
        records: List<Record>,
        deviceId: String,
        upserts: MutableList<SyncRecord>,
        mappings: MutableList<Triple<String, String, String>>,
    ) {
        for (record in records) {
            val syncRec = SyncModels.toSyncRecord(record, deviceId) ?: continue
            upserts += syncRec
            // Map NutritionRecords and WeightRecords locally so deletions propagate; calorie-burn
            // history can exceed 100k watch samples and is coalesced by calendar day instead.
            if (record is NutritionRecord || record is WeightRecord) {
                mappings += Triple(record.metadata.id, syncRec.syncId, syncRec.recordType)
            }
        }
    }

    private suspend fun pullRemoteChanges(client: SyncApiClient, granted: Set<String>, targetSeq: Long?): Int {
        val deviceId = state.deviceId
        val canWriteNutrition = HealthPermission.getWritePermission(NutritionRecord::class) in granted
        val canWriteBurn = healthConnect.syncCaloriesWritePermission in granted
        val canWriteWeight = healthConnect.syncWeightWritePermission in granted
        val syncGoalsEnabled = settings.syncServerGoalsEnabled.first()
        val syncSettingsEnabled = settings.syncServerSettingsEnabled.first()

        val startSeq = state.lastPullSeq
        var cursor = startSeq
        val totalSeqSpan = targetSeq?.let { (it - startSeq).coerceAtLeast(0L) }?.takeIf { it > 0L }?.toInt()
        var totalPulled = 0

        _status.value = _status.value.copy(
            progress = SyncProgress(SyncPhase.PULLING, current = 0, total = totalSeqSpan),
        )

        do {
            val page = client.pull(since = cursor, limit = PULL_PAGE_SIZE, excludeDevice = deviceId).getOrThrow()
            val nutritionUpserts = mutableListOf<NutritionRecord>()
            val burnUpserts = mutableListOf<TotalCaloriesBurnedRecord>()
            val weightUpserts = mutableListOf<WeightRecord>()
            val nutritionDeleteClientIds = mutableListOf<String>()
            val nutritionDeleteHcIds = mutableListOf<String>()
            val burnDeleteClientIds = mutableListOf<String>()
            val burnDeleteHcIds = mutableListOf<String>()
            val weightDeleteClientIds = mutableListOf<String>()
            val weightDeleteHcIds = mutableListOf<String>()
            var goalsChanged = false

            for (rec in page.records) {
                when (rec.recordType) {
                    SyncModels.RECORD_TYPE_NUTRITION -> {
                        if (!canWriteNutrition) continue
                        if (rec.deleted) {
                            nutritionDeleteClientIds += rec.syncId
                            nutritionDeleteHcIds += state.findHcIdsForSyncId(rec.syncId)
                        } else {
                            // Never duplicate a third-party record that already lives locally on this device.
                            if (rec.syncId.startsWith("hc:") && state.findHcIdsForSyncId(rec.syncId).isNotEmpty()) continue
                            rec.payload?.let { SyncModels.jsonToNutrition(rec.syncId, rec.version, it) }
                                ?.let { nutritionUpserts += it }
                        }
                    }
                    SyncModels.RECORD_TYPE_TOTAL_CALORIES_BURNED -> {
                        if (!canWriteBurn) continue
                        if (rec.deleted) {
                            burnDeleteClientIds += rec.syncId
                            burnDeleteHcIds += state.findHcIdsForSyncId(rec.syncId)
                        } else {
                            if (rec.syncId.startsWith("hc:") && state.findHcIdsForSyncId(rec.syncId).isNotEmpty()) continue
                            rec.payload?.let { SyncModels.jsonToCaloriesBurned(rec.syncId, rec.version, it) }
                                ?.let { burnUpserts += it }
                        }
                    }
                    SyncModels.RECORD_TYPE_WEIGHT -> {
                        if (!canWriteWeight) continue
                        if (rec.deleted) {
                            weightDeleteClientIds += rec.syncId
                            weightDeleteHcIds += state.findHcIdsForSyncId(rec.syncId)
                        } else {
                            if (rec.syncId.startsWith("hc:") && state.findHcIdsForSyncId(rec.syncId).isNotEmpty()) continue
                            rec.payload?.let { SyncModels.jsonToWeight(rec.syncId, rec.version, it) }
                                ?.let { weightUpserts += it }
                        }
                    }
                    SyncModels.RECORD_TYPE_GOALS -> {
                        if (syncGoalsEnabled && !rec.deleted && rec.payload != null) {
                            SyncModels.parseGoalsPayload(rec.payload)?.let { (map, updatedMs) ->
                                if (goals.applySyncedGoals(map, updatedMs)) goalsChanged = true
                            }
                        }
                    }
                    SyncModels.RECORD_TYPE_SETTINGS -> {
                        if (syncSettingsEnabled && !rec.deleted && rec.payload != null) {
                            SyncModels.parseSettingsPayload(rec.payload)?.let { (obj, updatedMs) ->
                                if (settings.applySyncedSettings(obj, updatedMs)) goalsChanged = true
                            }
                        }
                    }
                }
            }

            if (nutritionUpserts.isNotEmpty()) healthConnect.upsertSyncedRecords(nutritionUpserts)
            if (burnUpserts.isNotEmpty()) healthConnect.replaceSyncedDailyBurnRecords(burnUpserts)
            if (weightUpserts.isNotEmpty()) healthConnect.upsertSyncedRecords(weightUpserts)
            if (nutritionDeleteClientIds.isNotEmpty() || nutritionDeleteHcIds.isNotEmpty()) {
                healthConnect.deleteSyncedRecords(NutritionRecord::class, nutritionDeleteHcIds, nutritionDeleteClientIds)
            }
            if (burnDeleteClientIds.isNotEmpty() || burnDeleteHcIds.isNotEmpty()) {
                healthConnect.deleteSyncedRecords(TotalCaloriesBurnedRecord::class, burnDeleteHcIds, burnDeleteClientIds)
            }
            if (weightDeleteClientIds.isNotEmpty() || weightDeleteHcIds.isNotEmpty()) {
                healthConnect.deleteSyncedRecords(WeightRecord::class, weightDeleteHcIds, weightDeleteClientIds)
            }
            if (goalsChanged) {
                healthConnect.notifyExternalChange()
            }

            totalPulled += nutritionUpserts.size + burnUpserts.size + weightUpserts.size +
                nutritionDeleteClientIds.size + burnDeleteClientIds.size + weightDeleteClientIds.size +
                if (goalsChanged) 1 else 0

            cursor = page.nextSeq
            state.lastPullSeq = cursor
            val seqDone = (cursor - startSeq).coerceAtLeast(0L).toInt()
            _status.value = _status.value.copy(
                progress = SyncProgress(
                    phase = SyncPhase.PULLING,
                    current = if (totalSeqSpan != null) seqDone else totalPulled,
                    total = totalSeqSpan,
                ),
            )
        } while (page.hasMore)

        return totalPulled
    }

    companion object {
        private const val TAG = "ServerSyncManager"
        private const val PUSH_BATCH_SIZE = 500
        private const val PULL_PAGE_SIZE = 2000
    }
}
