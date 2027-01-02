package xyz.draumaz.sustenance.data

import android.app.Application
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class SettingsRestoreTest {
    @Test
    fun `Tabletka consent defaults to ask and stays on this device`() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = SettingsRepository(app)
        assertFalse(settings.autoLogCaffeine.first())
        settings.applySyncedSettings(JSONObject().put("auto_log_caffeine", true), 1L, initialPull = true)
        assertFalse(settings.autoLogCaffeine.first())
        settings.setAutoLogCaffeine(true)
        assertTrue(SettingsRepository(app).autoLogCaffeine.first())
        assertFalse(settings.syncableSettingsSnapshot().first.has("auto_log_caffeine"))
        settings.setAutoLogCaffeine(false)
        assertFalse(settings.autoLogCaffeine.first())
    }

    @Test
    fun `fasting switch preserves manual limit and restores old and automatic settings`() = runBlocking {
        val settings = SettingsRepository(RuntimeEnvironment.getApplication())
        val initial = JSONObject().put("calorie_fast_kcal", 0).put("fasting_goal_hours", 16)
            .put("fast_breaking_calories", 0)
        settings.applySyncedSettings(initial, 1L, initialPull = true)
        assertFalse(settings.calorieFastRule.first().enabled)
        settings.applySyncedSettings(JSONObject().put("calorie_fast_kcal", 1800), 1L, initialPull = true)
        assertTrue(settings.calorieFastRule.first().enabled)
        settings.setCalorieFastEnabled(false)
        val disabled = settings.syncableSettingsSnapshot().first
        settings.setCalorieFastEnabled(true)
        settings.setCalorieFastKcal(0)
        val auto = settings.syncableSettingsSnapshot().first
        settings.applySyncedSettings(disabled, 2L, initialPull = true)
        assertEquals(CalorieFastRule(1800, 16f, enabled = false), settings.calorieFastRule.first())
        settings.applySyncedSettings(auto, 3L, initialPull = true)
        assertEquals(CalorieFastRule(0, 16f, enabled = true), settings.calorieFastRule.first())
    }

    @Test
    fun `calorie fast is opt in and syncs the rule without a device timer`() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = SettingsRepository(app)
        assertEquals(0, settings.calorieFastRule.first().kcal)
        settings.setCalorieFastKcal(1850)
        settings.setFastingGoalHours(14.5f)
        settings.setFastBreakingCalories(100)
        val saved = settings.syncableSettingsSnapshot().first
        settings.setCalorieFastKcal(0)
        settings.setFastingGoalHours(12f)
        settings.setFastBreakingCalories(20)
        settings.applySyncedSettings(saved, 10L, initialPull = true)
        assertEquals(CalorieFastRule(1850, 14.5f, fastBreakingCalories = 100), SettingsRepository(app).calorieFastRule.first())
        settings.applySyncedSettings(JSONObject().put("dynamic_color", true), 11L)
        assertEquals(1850, settings.calorieFastRule.first().kcal)
    }

    @Test
    fun `initial settings restore completes both pending and deferred goal setup`() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = SettingsRepository(app)
        val payload = JSONObject().put("dynamic_color", true)
        settings.setGoalSetupPending(true)
        assertTrue(settings.applySyncedSettings(payload, 20L, initialPull = true))
        assertFalse(settings.goalSetupPending.first())

        settings.finishGoalSetup(deferred = true)
        assertTrue(settings.applySyncedSettings(payload, 10L, initialPull = true))
        assertFalse(SettingsRepository(app).goalSetupDeferred.first())
    }

    @Test
    fun `empty restore and incremental updates leave the goal reminder alone`() = runBlocking {
        val settings = SettingsRepository(RuntimeEnvironment.getApplication())
        settings.finishGoalSetup(deferred = true)
        assertFalse(settings.applySyncedSettings(JSONObject(), 10L, initialPull = true))
        assertTrue(settings.goalSetupDeferred.first())
        assertTrue(settings.applySyncedSettings(JSONObject().put("dynamic_color", false), 20L))
        assertTrue(settings.goalSetupDeferred.first())
    }
}
