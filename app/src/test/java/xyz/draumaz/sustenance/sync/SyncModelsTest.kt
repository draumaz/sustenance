package xyz.draumaz.sustenance.sync

import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Mass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import xyz.draumaz.sustenance.data.Metric
import java.time.Instant
import java.time.ZoneOffset

/**
 * JSON serialization, Health Connect record round-trips, and canonical sync-ID rules for
 * [SyncModels]. Runs under Robolectric because org.json is stubbed in plain JVM unit tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35], qualifiers = "en-rUS")
class SyncModelsTest {

    @Test
    fun `nutrition record round-trips through JSON preserving clientRecordId and nutrients`() {
        val start = Instant.parse("2026-12-19T12:00:00Z")
        val end = start.plusSeconds(1)
        val record = NutritionRecord(
            startTime = start,
            endTime = end,
            startZoneOffset = ZoneOffset.ofHours(-8),
            endZoneOffset = ZoneOffset.ofHours(-8),
            name = "Greek Yogurt (200g)",
            mealType = 1,
            energy = Energy.kilocalories(150.0),
            protein = Mass.grams(20.0),
            totalCarbohydrate = Mass.grams(8.0),
            totalFat = Mass.grams(4.0),
            dietaryFiber = Mass.grams(0.0),
            sugar = Mass.grams(6.0),
            saturatedFat = Mass.grams(2.5),
            sodium = Mass.milligrams(70.0),
            metadata = Metadata.manualEntry(clientRecordId = "sustenance:abc-123", clientRecordVersion = 2L),
        )

        val syncId = SyncModels.syncIdFor(record)
        assertEquals("sustenance:abc-123", syncId)

        val json = SyncModels.nutritionToJson(record)
        val restored = SyncModels.jsonToNutrition(syncId, 3L, json)
        assertNotNull(restored)
        assertEquals("Greek Yogurt (200g)", restored!!.name)
        assertEquals(150.0, restored.energy!!.inKilocalories, 0.01)
        assertEquals(20.0, restored.protein!!.inGrams, 0.01)
        assertEquals(8.0, restored.totalCarbohydrate!!.inGrams, 0.01)
        assertEquals(70.0, restored.sodium!!.inMilligrams, 0.01)
        assertEquals("sustenance:abc-123", restored.metadata.clientRecordId)
        assertEquals(3L, restored.metadata.clientRecordVersion)
    }

    @Test
    fun `total calories burned round-trips as autoRecorded so HC aggregates include it`() {
        val start = Instant.parse("2026-12-19T08:00:00Z")
        val end = Instant.parse("2026-12-19T09:00:00Z")
        val record = TotalCaloriesBurnedRecord(
            startTime = start,
            endTime = end,
            startZoneOffset = ZoneOffset.UTC,
            endZoneOffset = ZoneOffset.UTC,
            energy = Energy.kilocalories(312.5),
            metadata = Metadata.autoRecorded(device = Device(type = Device.TYPE_WATCH)),
        )

        val json = SyncModels.caloriesBurnedToJson(record)
        val restored = SyncModels.jsonToCaloriesBurned("hc:burn:fitbit:42", 1L, json)
        assertNotNull(restored)
        assertEquals(312.5, restored!!.energy.inKilocalories, 0.01)
        assertEquals("hc:burn:fitbit:42", restored.metadata.clientRecordId)
        assertEquals(Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED, restored.metadata.recordingMethod)
    }

    @Test
    fun `goals payload round-trips with timestamp`() {
        val goals = mapOf(Metric.FOOD to 2100f, Metric.PROTEIN to 140f, Metric.CARBS to 180f)
        val rec = SyncModels.goalsToSyncRecord(goals, 1_700_000_000_000L, "dev-1")
        assertEquals(SyncModels.GOALS_SYNC_ID, rec.syncId)
        assertEquals(SyncModels.RECORD_TYPE_GOALS, rec.recordType)

        val parsed = SyncModels.parseGoalsPayload(rec.payload!!)
        assertNotNull(parsed)
        assertEquals(1_700_000_000_000L, parsed!!.second)
        assertEquals(2100f, parsed.first[Metric.FOOD]!!, 0.01f)
        assertEquals(140f, parsed.first[Metric.PROTEIN]!!, 0.01f)
    }

    @Test
    fun `parsePullResponse handles active records and tombstones`() {
        val raw = """
            {
              "records": [
                {
                  "sync_id": "sustenance:1",
                  "record_type": "nutrition",
                  "payload": {"name": "Apple (150g)", "energy_kcal": 80},
                  "deleted": false,
                  "version": 2,
                  "origin_device_id": "dev-a",
                  "updated_at": "2026-12-19T12:00:00Z",
                  "seq": 10
                },
                {
                  "sync_id": "sustenance:2",
                  "record_type": "nutrition",
                  "deleted": true,
                  "version": 3,
                  "origin_device_id": "dev-a",
                  "updated_at": "2026-12-19T12:05:00Z",
                  "seq": 11
                }
              ],
              "next_seq": 11,
              "has_more": false
            }
        """.trimIndent()

        val resp = SyncModels.parsePullResponse(raw)
        assertEquals(11L, resp.nextSeq)
        assertFalse(resp.hasMore)
        assertEquals(2, resp.records.size)
        assertFalse(resp.records[0].deleted)
        assertTrue(resp.records[1].deleted)
    }
}
