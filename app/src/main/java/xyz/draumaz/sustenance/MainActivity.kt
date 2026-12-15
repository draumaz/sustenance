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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import xyz.draumaz.sustenance.ui.SustenanceRoot
import xyz.draumaz.sustenance.ui.theme.SustenanceTheme

class MainActivity : ComponentActivity() {

    // Deep-link target from a metric widget tap; consumed once navigation happens.
    private var deepLinkMetric by mutableStateOf<String?>(null)
    private var sharedImages by mutableStateOf<List<Uri>?>(null)
    private var shouldLog by mutableStateOf(value = false)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        // Only on a fresh launch: after a configuration change (e.g. rotation) the launch intent
        // would otherwise re-open the camera or re-import shared images.
        if (savedInstanceState == null) handleIntent(intent)
        val app = application as SustenanceApp
        setContent {
            val dynamicColor by app.settings.dynamicColor.collectAsStateWithLifecycle(initialValue = false)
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
                        sharedImageUris = sharedImages,
                        launchLog = shouldLog,
                        onDeepLinkConsumed = { deepLinkMetric = null },
                        onSharedImagesConsumed = { sharedImages = null },
                        onLogConsumed = { shouldLog = false }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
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
        const val ACTION_LOG = "xyz.draumaz.sustenance.action.LOG"
    }
}
