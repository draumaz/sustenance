package xyz.draumaz.sustenance.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.data.CaffeineLog
import xyz.draumaz.sustenance.data.SettingsRepository
import xyz.draumaz.sustenance.data.Tabletka
import xyz.draumaz.sustenance.util.runCatchingCancellable
import java.text.NumberFormat
import java.util.Date

/** Own the prompt across rotation. No reads, refreshes or sync imports trigger a dose. */
internal class CaffeineViewModel(
    context: Context,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val app = context.applicationContext as Application
    private val tabletka = Tabletka(app)
    val messages = SnackbarHostState()
    var pending by mutableStateOf<CaffeineLog?>(null)
        private set

    fun foodSaved(log: CaffeineLog) {
        viewModelScope.launch {
            if (!tabletka.available()) return@launch
            val auto = runCatchingCancellable { settings.autoLogCaffeine.first() }.getOrDefault(false)
            if (auto) send(log) else pending = log
        }
    }

    fun respond(accept: Boolean) {
        val log = pending ?: return
        pending = null
        if (accept) viewModelScope.launch { send(log) }
    }

    private suspend fun send(log: CaffeineLog) {
        when (tabletka.send(log)) {
            Tabletka.Result.SAVED -> Unit
            Tabletka.Result.FAILED -> messages.showSnackbar(app.getString(R.string.tabletka_failed))
            Tabletka.Result.NOTIFICATIONS_BLOCKED -> {
                val result = messages.showSnackbar(
                    app.getString(R.string.tabletka_notifications_off),
                    actionLabel = app.getString(R.string.tabletka_notifications_settings),
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) {
                    runCatchingCancellable {
                        app.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, tabletka.target)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        }
    }

    companion object {
        fun factory(context: Context, settings: SettingsRepository) = viewModelFactory {
            initializer { CaffeineViewModel(context, settings) }
        }
    }
}

@Composable
internal fun CaffeinePrompt(log: CaffeineLog, respond: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { respond(false) },
        title = { Text(stringResource(R.string.tabletka_prompt)) },
        text = {
            Text(stringResource(
                if (log.estimated) R.string.tabletka_estimate else R.string.tabletka_amount,
                log.food, NumberFormat.getNumberInstance().format(log.mg),
                DateFormat.getTimeFormat(LocalContext.current).format(Date.from(log.time)),
            ))
        },
        confirmButton = {
            TextButton(onClick = { respond(true) }) { Text(stringResource(R.string.tabletka_log)) }
        },
        dismissButton = {
            TextButton(onClick = { respond(false) }) { Text(stringResource(R.string.goal_setup_skip)) }
        },
    )
}
