package xyz.draumaz.sustenance

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import xyz.draumaz.sustenance.ui.SustenanceRoot
import xyz.draumaz.sustenance.ui.theme.SustenanceTheme

class MainActivity : ComponentActivity() {

    // Deep-link target from a widget tap; consumed once navigation happens.
    private var deepLinkMetric by mutableStateOf<String?>(null)
    private var openFastingSettings by mutableStateOf(false)
    private var sharedImages by mutableStateOf<List<Uri>?>(null)
    private var shouldLog by mutableStateOf(value = false)
    // The dynamic-colour preference, resolved under the splash screen (see below).
    private var dynamicColorResolved by mutableStateOf<Boolean?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        // Only on a fresh launch: after a configuration change (e.g. rotation) the launch intent
        // would otherwise re-open the camera or re-import shared images.
        if (savedInstanceState == null) handleIntent(intent)
        val app = application as SustenanceApp

        // Resolve the palette before the first frame: the splash stays up until DataStore has
        // answered, so the first composed frame is already the Monet (or brand) scheme instead
        // of flashing the brand palette and tweening across to Monet on screen. Collection
        // continues afterwards so the Settings toggle still live-switches (with its tween).
        if (savedInstanceState?.containsKey(STATE_DYNAMIC_COLOR) == true) {
            dynamicColorResolved = savedInstanceState.getBoolean(STATE_DYNAMIC_COLOR)
        }
        splashScreen.setKeepOnScreenCondition { dynamicColorResolved == null }
        lifecycleScope.launch {
            val first = withTimeoutOrNull(2_000) { app.settings.dynamicColor.first() } ?: false
            dynamicColorResolved = first
            app.settings.dynamicColor.collect { dynamicColorResolved = it }
        }

        setContent {
            val dynamicColor = dynamicColorResolved
            if (dynamicColor != null) {
                SustenanceTheme(dynamicColor = dynamicColor) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        SustenanceRoot(
                            manager = app.healthConnect,
                            goalsRepo = app.goals,
                            settingsRepo = app.settings,
                            deepLinkMetric = deepLinkMetric,
                            openFastingSettings = openFastingSettings,
                            sharedImageUris = sharedImages,
                            launchLog = shouldLog,
                            onDeepLinkConsumed = {
                                deepLinkMetric = null
                                openFastingSettings = false
                            },
                            onSharedImagesConsumed = { sharedImages = null },
                            onLogConsumed = { shouldLog = false }
                        )
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Rotation recreates the activity; restoring the resolved palette keeps the splash
        // from reappearing just to re-resolve the same value.
        dynamicColorResolved?.let { outState.putBoolean(STATE_DYNAMIC_COLOR, it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        openFastingSettings = intent.action == ACTION_OPEN_FASTING_SETTINGS
        deepLinkMetric = intent.getStringExtra(EXTRA_METRIC)

        if (intent.action == ACTION_LOG) {
            shouldLog = true
        }

        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("image/") == true) {
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let {
                        sharedImages = listOf(it)
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                if (intent.type?.startsWith("image/") == true) {
                    sharedImages = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                }
            }
        }
    }

    companion object {
        const val EXTRA_METRIC = "xyz.draumaz.sustenance.extra.METRIC"
        const val ACTION_OPEN_FASTING_SETTINGS = "xyz.draumaz.sustenance.action.OPEN_FASTING_SETTINGS"
        const val ACTION_LOG = "xyz.draumaz.sustenance.action.LOG"
        private const val STATE_DYNAMIC_COLOR = "xyz.draumaz.sustenance.state.DYNAMIC_COLOR"
    }
}
