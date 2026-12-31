package xyz.draumaz.sustenance.data

import android.app.Application
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
