@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package xyz.draumaz.sustenance.ui.settings

import xyz.draumaz.sustenance.ui.theme.legibleAgainst
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import xyz.draumaz.sustenance.ui.components.ExpressiveShapes
import xyz.draumaz.sustenance.ui.components.ShapeBadge

import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import android.content.Intent
import android.provider.Settings
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Scale
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import android.widget.Toast
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import xyz.draumaz.sustenance.util.AiAnalyzers
import xyz.draumaz.sustenance.util.AiModelCatalog
import xyz.draumaz.sustenance.util.AiProviders
import xyz.draumaz.sustenance.util.GeminiErrorKind
import xyz.draumaz.sustenance.util.GeminiManager
import xyz.draumaz.sustenance.util.GeminiQuotaException
import xyz.draumaz.sustenance.util.ProviderQuotaException
import xyz.draumaz.sustenance.util.geminiErrorKind
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import kotlin.math.roundToInt
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.data.BingeCheckMode
import xyz.draumaz.sustenance.ui.components.ReadableGutter
import xyz.draumaz.sustenance.ui.components.isExpandedWindow
import xyz.draumaz.sustenance.ui.components.PaneMargin
import xyz.draumaz.sustenance.ui.components.rememberPaneSplit
import xyz.draumaz.sustenance.data.VerificationStatus
import xyz.draumaz.sustenance.data.WeightUnit
import xyz.draumaz.sustenance.BuildConfig
import xyz.draumaz.sustenance.data.SettingsRepository
import xyz.draumaz.sustenance.data.parseDecimal
import xyz.draumaz.sustenance.data.parseTimeOfDay
import xyz.draumaz.sustenance.ui.SettingsViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.core.net.toUri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import xyz.draumaz.sustenance.sync.ServerSyncWorker
import xyz.draumaz.sustenance.sync.SyncPhase
import java.text.Collator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val AUTHOR_URL = "https://github.com/draumaz"
private const val REPO_URL = "https://github.com/draumaz/sustenance"
private const val KOFI_URL = "https://ko-fi.com/draumaz"

private data class SettingsSectionEntry(
    val id: String,
    val title: String,
    val content: @Composable () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsRepo: SettingsRepository,
    fastingLimit: Int?,
    bottomInset: Dp,
    onManagePermissions: () -> Unit,
    onEditGoals: () -> Unit,
    onBack: () -> Unit = {},
    scrollTo: String? = null,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext as xyz.draumaz.sustenance.SustenanceApp
    val scope = rememberCoroutineScope()
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(settingsRepo))
    val dynamicColor by vm.dynamicColor.collectAsStateWithLifecycle()
    val goalSetupDeferred by settingsRepo.goalSetupDeferred.collectAsStateWithLifecycle(initialValue = null)

    // Sync and self-hosted AI may independently need access to a LAN server.
    val localNetworkPerm = "android.permission.ACCESS_LOCAL_NETWORK"
    fun needsNetworkPermission() = Build.VERSION.SDK_INT >= 37 &&
        androidx.core.content.ContextCompat.checkSelfPermission(context, localNetworkPerm) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
    val localNetworkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // The notification settings alone can be on while Android blocks the app's notifications:
    // settings come back from a backup but runtime grants don't, and the user can turn them off
    // in system settings. Workers' notify() calls are then dropped silently, so both toggles show
    // on only when a notification could actually be posted, re-checked on every resume.
    var notificationsAllowed by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    LifecycleResumeEffect(Unit) {
        notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose { }
    }
    var pendingNotificationTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val target = pendingNotificationTarget
        pendingNotificationTarget = null
        if (isGranted) {
            when (target) {
                "fasting" -> vm.setFastingNotificationsEnabled(true)
                "caloric_balance" -> vm.setCaloricBalanceNotificationsEnabled(true)
            }
        } else {
            // Android stops showing the prompt after repeated denials and answers
            // "denied" at once; the app's notification settings are the only way back.
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
        }
    }
    fun enableNotifications(target: String, onEnable: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingNotificationTarget = target
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onEnable()
            // No runtime permission before 13, but the user can still block
            // the app's notifications in system settings.
            if (!notificationsAllowed) {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                )
            }
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val listState = rememberLazyListState()
    val twoColumns = isExpandedWindow()
    val split = rememberPaneSplit()

    val pageScroll = rememberScrollState()
    // A split side by side lays settings out on Today's grid (see below); otherwise an expanded
    // window gets two centred columns. Either way the page is one non-lazy scroll.
    val sideBySide = split?.takeIf { !it.stacked }
    val multiColumn = twoColumns || sideBySide != null
    // Where the fasting section starts within its column on a multi-column page; -1 until placed.
    var fastingTop by remember { mutableIntStateOf(-1) }
    // Back from Goals composes this entry again during the swipe. Keep the restored scroll
    // position instead of replaying the original widget or timer request underneath it.
    var handledScroll by rememberSaveable(scrollTo) { mutableStateOf(false) }

    // Each section is its label and card, so the same sections fill one column on a phone or two
    // on a tablet, where a single column would leave a wide window mostly empty margin.
    val goalPrompt: @Composable () -> Unit = {
        if (goalSetupDeferred == true) {
            // Highlighted until the user finishes the goal step they skipped during setup.
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onEditGoals)
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.TrackChanges, null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(9.dp),
                    )
                    Spacer(Modifier.size(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.goal_setup_title),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource(R.string.goal_setup_reminder),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Spacer(Modifier.size(16.dp))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null)
                }
            }
        }
    }

    val goalsSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_goals))
        SettingsCard(SettingsGroup.Tracking) {
            SettingRow(
                icon = Icons.Rounded.TrackChanges,
                title = stringResource(R.string.daily_goals),
                subtitle = stringResource(R.string.daily_goals_summary),
                onClick = onEditGoals,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

            val ketoMode by vm.ketoMode.collectAsStateWithLifecycle()
            ToggleRow(
                icon = Icons.Rounded.Whatshot,
                title = stringResource(R.string.keto_mode),
                subtitle = stringResource(R.string.keto_mode_summary),
                checked = ketoMode,
                onToggle = { vm.setKetoMode(!ketoMode) }
            )
        }
    }

    val loggingSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_logging))
        SettingsCard(SettingsGroup.Logging) {
            val barcodeLookup by vm.barcodeLookup.collectAsStateWithLifecycle()
            ToggleRow(
                icon = Icons.Rounded.QrCodeScanner,
                title = stringResource(R.string.barcode_lookup),
                subtitle = stringResource(R.string.barcode_lookup_summary),
                checked = barcodeLookup,
                onToggle = { vm.setBarcodeLookup(!barcodeLookup) }
            )
            val autoLogCaffeine by vm.autoLogCaffeine.collectAsStateWithLifecycle()
            ToggleRow(
                icon = Icons.Rounded.LocalCafe,
                title = stringResource(R.string.tabletka_auto),
                subtitle = stringResource(R.string.tabletka_auto_summary),
                checked = autoLogCaffeine,
                onToggle = { vm.setAutoLogCaffeine(!autoLogCaffeine) }
            )
            val alwaysBatch by vm.alwaysBatch.collectAsStateWithLifecycle()
            ToggleRow(
                icon = Icons.Rounded.BurstMode,
                title = stringResource(R.string.always_batch),
                subtitle = stringResource(R.string.always_batch_summary),
                checked = alwaysBatch,
                onToggle = { vm.setAlwaysBatch(!alwaysBatch) }
            )
            val gramIncrementEnabled by vm.gramIncrementEnabled.collectAsStateWithLifecycle()
            val gramIncrement by vm.gramIncrement.collectAsStateWithLifecycle()
            var tempIncrement by remember { mutableStateOf<String?>(null) }

            ToggleRow(
                icon = Icons.Rounded.Scale,
                title = stringResource(R.string.gram_increment),
                subtitle = stringResource(R.string.gram_increment_summary),
                checked = gramIncrementEnabled,
                onToggle = { vm.setGramIncrementEnabled(!gramIncrementEnabled) }
            )

            RevealedRows(visible = gramIncrementEnabled) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = tempIncrement ?: gramIncrement?.toString().orEmpty(),
                        onValueChange = { newValue ->
                            if (newValue.isEmpty() || newValue.all { it.isDigit() }) {
                                tempIncrement = newValue
                                // An empty field clears the custom step, so +/− fall back to one serving.
                                if (newValue.isEmpty()) vm.setGramIncrement(null)
                                else newValue.toIntOrNull()?.takeIf { it > 0 }?.let { vm.setGramIncrement(it) }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text(stringResource(R.string.gram_increment_amount)) },
                        placeholder = { Text(stringResource(R.string.gram_increment_placeholder)) },
                        suffix = { Text(stringResource(R.string.unit_g)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    Spacer(Modifier.size(8.dp))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

            val judgementalMode by vm.judgementalMode.collectAsStateWithLifecycle()
            ToggleRow(
                icon = Icons.Rounded.Psychology,
                title = stringResource(R.string.judgemental_mode),
                subtitle = stringResource(R.string.judgemental_mode_summary),
                checked = judgementalMode,
                onToggle = { vm.setJudgementalMode(!judgementalMode) }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

            val bingeCheckMode by vm.bingeCheckMode.collectAsStateWithLifecycle()
            BingeCheckModeRow(
                selected = bingeCheckMode,
                onSelect = vm::setBingeCheckMode,
            )
        }
    }

    val fastingSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_fasting))
        SettingsCard(SettingsGroup.Tracking) {
            val lastLogTimerEnabled by vm.lastLogTimerEnabled.collectAsStateWithLifecycle()
            ToggleRow(
                icon = Icons.Rounded.History,
                title = stringResource(R.string.show_last_log_timer),
                subtitle = stringResource(R.string.show_last_log_timer_summary),
                checked = lastLogTimerEnabled,
                onToggle = { vm.setLastLogTimerEnabled(!lastLogTimerEnabled) }
            )

            val rule by vm.calorieFastRule.collectAsStateWithLifecycle()
            val fastingGoalHours by vm.fastingGoalHours.collectAsStateWithLifecycle()
            val enabled = rule?.enabled == true
            ToggleRow(
                icon = Icons.Rounded.AccessTime,
                title = stringResource(R.string.calorie_fast),
                subtitle = stringResource(R.string.calorie_fast_summary),
                checked = enabled,
                onToggle = { vm.setCalorieFastEnabled(!enabled) },
            )
            RevealedRows(visible = enabled) {
                var editedThreshold by remember { mutableStateOf<String?>(null) }
                val value = editedThreshold ?: rule?.kcal?.takeIf { it > 0 }?.toString().orEmpty()
                val automatic = value.isEmpty()
                val missingGoal = rule?.duration?.isZero == true
                OutlinedTextField(
                    value = value,
                    onValueChange = { input ->
                        val kcal = if (input.isEmpty()) 0 else input.toIntOrNull()
                        if (kcal != null && input.all { it.isDigit() }) {
                            editedThreshold = input.takeUnless { kcal == 0 }.orEmpty()
                            vm.setCalorieFastKcal(kcal)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                        .padding(start = 16.dp, end = 24.dp, top = 8.dp, bottom = 8.dp)
                        .onFocusChanged { if (!it.isFocused) editedThreshold = null },
                    singleLine = true,
                    label = {
                        Text(if (automatic && fastingLimit != null) {
                            stringResource(R.string.calorie_fast_current, fastingLimit.toString())
                        } else stringResource(R.string.calorie_fast_limit))
                    },
                    suffix = { Text(stringResource(R.string.unit_kcal)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = missingGoal,
                    supportingText = {
                        Text(stringResource(when {
                            missingGoal -> R.string.calorie_fast_goal_required
                            !automatic -> R.string.calorie_fast_manual
                            fastingLimit != null -> R.string.calorie_fast_auto
                            else -> R.string.calorie_fast_setup
                        }))
                    },
                )
            }

            RevealedRows(visible = lastLogTimerEnabled || enabled) {
                var tempGoal by remember { mutableStateOf<String?>(null) }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = tempGoal ?: if (fastingGoalHours % 1f == 0f) fastingGoalHours.toInt().toString() else fastingGoalHours.toString(),
                        onValueChange = { newValue ->
                            val parsed = parseDecimal(newValue)
                            if (newValue.isEmpty() || parsed != null || newValue == "." || newValue == ",") {
                                tempGoal = newValue
                                parsed?.let { vm.setFastingGoalHours(it.toFloat()) }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text(stringResource(R.string.fasting_goal)) },
                        placeholder = { Text("16") },
                        suffix = { Text(stringResource(R.string.unit_hr)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        supportingText = { Text(stringResource(R.string.fasting_goal_summary)) }
                    )
                    Spacer(Modifier.size(8.dp))
                }

                val fastBreakingCalories by vm.fastBreakingCalories.collectAsStateWithLifecycle()
                // Local edits win over the stored value, so a save landing mid-typing can't reset the field.
                var tempCalories by remember { mutableStateOf<String?>(null) }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = tempCalories ?: fastBreakingCalories.toString(),
                        onValueChange = { newValue ->
                            if (newValue.isEmpty() || newValue.all { it.isDigit() }) {
                                tempCalories = newValue
                                newValue.toIntOrNull()?.let { vm.setFastBreakingCalories(it) }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text(stringResource(R.string.fast_breaking_calories)) },
                        placeholder = { Text("0") },
                        suffix = { Text(stringResource(R.string.unit_kcal)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        supportingText = { Text(stringResource(R.string.fast_breaking_calories_summary)) }
                    )
                    Spacer(Modifier.size(8.dp))
                }
            }

            RevealedRows(visible = lastLogTimerEnabled) {
                // Strict fasting: while the clock sits inside the window below, photo logging
                // behaves as if it were disabled and re-logging a past food is blocked too
                // (enforced in MainNav, which owns every logging entry point).
                val strictFastingEnabled by vm.strictFastingEnabled.collectAsStateWithLifecycle()
                val strictFastingStart by vm.strictFastingStart.collectAsStateWithLifecycle()
                val strictFastingStop by vm.strictFastingStop.collectAsStateWithLifecycle()
                ToggleRow(
                    icon = Icons.Rounded.Lock,
                    title = stringResource(R.string.strict_fasting),
                    subtitle = stringResource(R.string.strict_fasting_summary),
                    checked = strictFastingEnabled,
                    onToggle = { vm.setStrictFastingEnabled(!strictFastingEnabled) }
                )

                RevealedRows(visible = strictFastingEnabled) {
                    // Tapping a field opens a clock dial instead of taking typed numbers: the
                    // window is two plain times, so free text only invites typos. Declared here,
                    // above the Row, so the dialogs below the Row can see them too.
                    var pickingStart by remember { mutableStateOf(false) }
                    var pickingStop by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StrictFastingTimeField(
                            value = strictFastingStart,
                            label = stringResource(R.string.strict_fasting_start),
                            onClick = { pickingStart = true },
                            modifier = Modifier.weight(1f),
                        )
                        StrictFastingTimeField(
                            value = strictFastingStop,
                            label = stringResource(R.string.strict_fasting_stop),
                            onClick = { pickingStop = true },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // A typical overnight fast seeds the dials before anything is stored.
                    if (pickingStart) {
                        StrictFastingTimePickerDialog(
                            label = stringResource(R.string.strict_fasting_start),
                            initial = parseTimeOfDay(strictFastingStart),
                            fallbackHour = 20,
                            onDismiss = { pickingStart = false },
                            onConfirm = { time ->
                                pickingStart = false
                                vm.setStrictFastingStart(time.toString())
                            },
                        )
                    }
                    if (pickingStop) {
                        StrictFastingTimePickerDialog(
                            label = stringResource(R.string.strict_fasting_stop),
                            initial = parseTimeOfDay(strictFastingStop),
                            fallbackHour = 6,
                            onDismiss = { pickingStop = false },
                            onConfirm = { time ->
                                pickingStop = false
                                vm.setStrictFastingStop(time.toString())
                            },
                        )
                    }
                }
            }
        }
    }

    val notificationsSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_notifications))
        SettingsCard(SettingsGroup.Tracking) {
            val caloricBalanceNotificationsSetting by vm.caloricBalanceNotificationsEnabled.collectAsStateWithLifecycle()
            val caloricBalanceNotificationsEnabled = caloricBalanceNotificationsSetting && notificationsAllowed
            ToggleRow(
                icon = Icons.Rounded.Balance,
                title = stringResource(R.string.caloric_balance_notifications),
                subtitle = stringResource(R.string.caloric_balance_notifications_summary),
                checked = caloricBalanceNotificationsEnabled,
                onToggle = {
                    if (!caloricBalanceNotificationsEnabled) {
                        enableNotifications("caloric_balance") {
                            vm.setCaloricBalanceNotificationsEnabled(true)
                        }
                    } else {
                        vm.setCaloricBalanceNotificationsEnabled(false)
                    }
                }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

            val fastingNotificationsSetting by vm.fastingNotificationsEnabled.collectAsStateWithLifecycle()
            val fastingNotificationsEnabled = fastingNotificationsSetting && notificationsAllowed
            ToggleRow(
                icon = Icons.Rounded.Notifications,
                title = stringResource(R.string.fasting_notifications),
                subtitle = stringResource(R.string.fasting_notifications_summary),
                checked = fastingNotificationsEnabled,
                onToggle = {
                    if (!fastingNotificationsEnabled) {
                        enableNotifications("fasting") {
                            vm.setFastingNotificationsEnabled(true)
                        }
                    } else {
                        vm.setFastingNotificationsEnabled(false)
                    }
                }
            )
        }
    }

    val aiSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_ai))
        SettingsCard(SettingsGroup.Logging) {
            val apiKeyEnabled by vm.apiKeyEnabled.collectAsStateWithLifecycle()
            val aiProviderId by vm.aiProvider.collectAsStateWithLifecycle()
            val selfHosted = aiProviderId == AiProviders.PROVIDER_SELF_HOSTED
            val storedUrl by vm.selfHostedUrl.collectAsStateWithLifecycle(initialValue = "")
            var editedUrl by remember(aiProviderId) { mutableStateOf<String?>(null) }
            val baseUrl = editedUrl ?: storedUrl
            val invalidUrl = selfHosted && !AiProviders.validBaseUrl(baseUrl)
            // Key, model and verification status all belong to the selected provider; every
            // flow below is re-collected when the provider changes.
            // Remembered per provider: the flows are cold DataStore reads, and a fresh instance
            // each recomposition would restart their collection.
            val apiKey by key(aiProviderId) {
                remember { vm.apiKeyFor(aiProviderId) }.collectAsStateWithLifecycle(initialValue = "")
            }
            val aiModel by key(aiProviderId) {
                remember { vm.modelFor(aiProviderId) }.collectAsStateWithLifecycle(initialValue = "")
            }
            // Local edits win over the stored values, so a save landing mid-typing can't reset the field.
            var editedApiKey by remember(aiProviderId) { mutableStateOf<String?>(null) }
            val tempApiKey = editedApiKey ?: apiKey
            val apiKeyVerificationStatus by key(aiProviderId) {
                remember { vm.apiKeyVerificationStatusFor(aiProviderId) }.collectAsStateWithLifecycle(initialValue = VerificationStatus.IDLE)
            }

            var editedModel by remember(aiProviderId) { mutableStateOf<String?>(null) }
            val tempModel = editedModel ?: aiModel
            val modelVerificationStatus by key(aiProviderId) {
                remember { vm.modelVerificationStatusFor(aiProviderId) }.collectAsStateWithLifecycle(initialValue = VerificationStatus.IDLE)
            }
            // Editing the destination while a check runs invalidates its result.
            val verificationScope = key(aiProviderId, baseUrl, tempApiKey, tempModel) { rememberCoroutineScope() }
            var isApiKeyVerifying by remember(aiProviderId, baseUrl, tempApiKey, tempModel) { mutableStateOf(false) }
            var isModelVerifying by remember(aiProviderId, baseUrl, tempApiKey, tempModel) { mutableStateOf(false) }
            var showModelPicker by remember(aiProviderId) { mutableStateOf(false) }
            var providerMenuExpanded by remember { mutableStateOf(false) }
            val catalog = remember { AiModelCatalog() }
            var serverReload by remember { mutableIntStateOf(0) }
            val serverModels = if (apiKeyEnabled && selfHosted && !invalidUrl) {
                rememberServerModels(catalog, AiProviders.normalizeUrl(baseUrl), tempApiKey.trim(), serverReload)
            } else null
            val isGemini = aiProviderId == AiProviders.PROVIDER_GEMINI

            // Both verify buttons make the same test call with the current key + model;
            // they differ only in which status they update and the failure message.
            fun verifyAi(
                @StringRes failureMessage: Int,
                setStatus: (VerificationStatus) -> Unit,
                setVerifying: (Boolean) -> Unit,
            ) {
                val key = tempApiKey.trim()
                if (invalidUrl) {
                    Toast.makeText(context, R.string.self_hosted_invalid_url, Toast.LENGTH_SHORT).show()
                    setStatus(VerificationStatus.ERROR)
                    return
                }
                if (!selfHosted && key.isBlank()) {
                    Toast.makeText(context, R.string.api_key_missing, Toast.LENGTH_SHORT).show()
                    setStatus(VerificationStatus.ERROR)
                    return
                }
                val analyzer = AiAnalyzers.forProvider(aiProviderId, key, tempModel.trim(), baseUrl)
                if (analyzer == null) {
                    Toast.makeText(context, R.string.invalid_model_name, Toast.LENGTH_SHORT).show()
                    setStatus(VerificationStatus.ERROR)
                    return
                }
                if (selfHosted && needsNetworkPermission()) localNetworkLauncher.launch(localNetworkPerm)
                setVerifying(true)
                verificationScope.launch {
                    val result = analyzer.verifyModel()
                    setVerifying(false)
                    if (result.isSuccess) {
                        setStatus(VerificationStatus.SUCCESS)
                    } else {
                        setStatus(VerificationStatus.ERROR)
                        val error = result.exceptionOrNull()
                        val kind = error?.geminiErrorKind()
                        val baseRes = when {
                            error is GeminiQuotaException -> R.string.gemini_quota_reached
                            error is ProviderQuotaException -> R.string.provider_quota_reached
                            kind == GeminiErrorKind.BUSY -> R.string.gemini_model_busy
                            kind == GeminiErrorKind.MODEL -> R.string.invalid_model_name
                            kind == GeminiErrorKind.AUTH -> R.string.api_key_invalid
                            else -> failureMessage
                        }
                        val base = appContext.getString(baseRes)
                        // The raw API sentence only helps for model/auth errors; quota and busy
                        // already say everything, and Google's high-demand text is misleading.
                        val details = error?.localizedMessage
                        val wantsDetails = baseRes != R.string.gemini_model_busy &&
                            baseRes != R.string.gemini_quota_reached &&
                            baseRes != R.string.provider_quota_reached
                        val msg = if (!wantsDetails || details.isNullOrBlank()) base else "$base ($details)"
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                }
            }

            ToggleRow(
                icon = Icons.Rounded.Key,
                title = stringResource(R.string.enable_food_logging),
                subtitle = stringResource(
                    if (apiKeyEnabled && !selfHosted && apiKey.isBlank()) R.string.food_logging_needs_key
                    else R.string.scan_ai_notice
                ),
                checked = apiKeyEnabled,
                onToggle = { vm.setApiKeyEnabled(!apiKeyEnabled) }
            )

            RevealedRows(visible = apiKeyEnabled) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

                // Provider picker: everything below is scoped to this provider's key and model.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ExposedDropdownMenuBox(
                        expanded = providerMenuExpanded,
                        onExpandedChange = { providerMenuExpanded = it },
                        modifier = Modifier.weight(1f),
                    ) {
                        OutlinedTextField(
                            value = stringResource(providerLabelRes(aiProviderId)),
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text(stringResource(R.string.ai_provider)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = providerMenuExpanded) },
                            modifier = Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth(),
                        )
                        ExposedDropdownMenu(
                            expanded = providerMenuExpanded,
                            onDismissRequest = { providerMenuExpanded = false },
                            shape = MaterialTheme.shapes.large,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            AiProviders.ALL.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(providerLabelRes(option.id))) },
                                    onClick = {
                                        providerMenuExpanded = false
                                        if (option.id != aiProviderId) {
                                            // Drop the previous provider's in-flight edits so the
                                            // new provider's stored values show.
                                            editedApiKey = null
                                            editedModel = null
                                            vm.setAiProvider(option.id)
                                            if (option.id == AiProviders.PROVIDER_SELF_HOSTED && needsNetworkPermission()) {
                                                localNetworkLauncher.launch(localNetworkPerm)
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.size(8.dp))
                }

                if (selfHosted) {
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { url ->
                            if (AiProviders.normalizeUrl(url) != AiProviders.normalizeUrl(baseUrl)) {
                                editedApiKey = ""
                            }
                            editedUrl = url
                            vm.setSelfHostedUrl(url)
                            vm.setModelVerificationStatusFor(aiProviderId, VerificationStatus.IDLE)
                        },
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        label = { Text(stringResource(R.string.self_hosted_url)) },
                        placeholder = { Text(stringResource(R.string.self_hosted_example)) },
                        isError = baseUrl.isNotBlank() && invalidUrl,
                        supportingText = { Text(stringResource(
                            if (baseUrl.isNotBlank() && invalidUrl) R.string.self_hosted_invalid_url
                            else R.string.self_hosted_hint
                        )) },
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    var apiKeyVisible by remember(aiProviderId) { mutableStateOf(false) }
                    OutlinedTextField(
                        value = tempApiKey,
                        onValueChange = {
                            editedApiKey = it
                            vm.setApiKeyFor(aiProviderId, it)
                            if (selfHosted) vm.setModelVerificationStatusFor(aiProviderId, VerificationStatus.IDLE)
                            if (apiKeyVerificationStatus != VerificationStatus.IDLE) {
                                vm.setApiKeyVerificationStatusFor(aiProviderId, VerificationStatus.IDLE)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(stringResource(keyPlaceholderRes(aiProviderId)), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)) },
                        singleLine = true,
                        label = { Text(stringResource(if (selfHosted) R.string.self_hosted_key else R.string.api_key)) },
                        // Photos are the most personal thing the app sends anywhere, so say
                        // plainly where they can end up.
                        supportingText = { Text(stringResource(
                            if (selfHosted) R.string.self_hosted_privacy
                            else if (isGemini) R.string.api_key_privacy_note
                            else R.string.ai_key_privacy_note
                        )) },
                        visualTransformation = if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        colors = verificationFieldColors(if (selfHosted) VerificationStatus.IDLE else apiKeyVerificationStatus),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                                    Icon(
                                        imageVector = if (apiKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (apiKeyVisible) stringResource(R.string.hide_api_key) else stringResource(R.string.show_api_key)
                                    )
                                }
                                if (!selfHosted) VerifyButton(
                                    status = apiKeyVerificationStatus,
                                    isVerifying = isApiKeyVerifying,
                                    contentDescription = stringResource(R.string.verify_api_key),
                                    onClick = {
                                        verifyAi(
                                            R.string.api_key_invalid,
                                            { vm.setApiKeyVerificationStatusFor(aiProviderId, it) },
                                        ) { isApiKeyVerifying = it }
                                    },
                                )
                            }
                        }
                    )
                    Spacer(Modifier.size(8.dp))
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = tempModel,
                        onValueChange = { newValue ->
                            // Gemini's field hides the "gemini-" prefix; other providers take
                            // the model ID exactly as the provider spells it.
                            val cleaned = if (isGemini && newValue.startsWith("gemini-")) newValue.removePrefix("gemini-") else newValue
                            editedModel = cleaned
                            vm.setModelFor(aiProviderId, cleaned)
                            if (modelVerificationStatus != VerificationStatus.IDLE) {
                                vm.setModelVerificationStatusFor(aiProviderId, VerificationStatus.IDLE)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        // Always a lambda: the nested `if (isGemini) { { … } }` form silently
                        // dropped the prefix slot. Empty when another provider is chosen.
                        prefix = { if (isGemini) Text("gemini-") },
                        placeholder = { Text(stringResource(modelPlaceholderRes(aiProviderId)), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)) },
                        singleLine = true,
                        label = { Text(stringResource(if (isGemini) R.string.gemini_model else R.string.ai_model)) },
                        colors = verificationFieldColors(modelVerificationStatus),
                        supportingText = serverModels?.let { state ->
                            {
                                Text(when (state) {
                                    AiModelCatalogState.Loading -> stringResource(R.string.ai_picker_loading)
                                    is AiModelCatalogState.Error -> state.message
                                    is AiModelCatalogState.Loaded -> {
                                        val count = state.models.size
                                        pluralStringResource(R.plurals.ai_picker_count, count, count)
                                    }
                                })
                            }
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!isGemini) {
                                    IconButton(enabled = !invalidUrl, onClick = { showModelPicker = true }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = stringResource(R.string.ai_picker_open),
                                        )
                                    }
                                }
                                VerifyButton(
                                    status = modelVerificationStatus,
                                    isVerifying = isModelVerifying,
                                    contentDescription = stringResource(R.string.verify_model),
                                    onClick = {
                                        verifyAi(
                                            if (selfHosted) R.string.self_hosted_failed else R.string.invalid_model_name,
                                            { vm.setModelVerificationStatusFor(aiProviderId, it) },
                                        ) { isModelVerifying = it }
                                    },
                                )
                            }
                        }
                    )
                    Spacer(Modifier.size(8.dp))
                }



            }

            if (showModelPicker && (!selfHosted || serverModels != null)) {
                AiModelPickerDialog(
                    provider = AiProviders.byId(aiProviderId) ?: AiProviders.GEMINI,
                    initialModel = tempModel,
                    catalog = catalog,
                    serverModels = serverModels,
                    onReloadServer = { serverReload++ },
                    onDismiss = { showModelPicker = false },
                    onSave = { selected ->
                        showModelPicker = false
                        editedModel = null
                        vm.setModelFor(aiProviderId, selected)
                        if (modelVerificationStatus != VerificationStatus.IDLE) {
                            vm.setModelVerificationStatusFor(aiProviderId, VerificationStatus.IDLE)
                        }
                    },
                )
            }
        }
    }

    val appSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_app))
        SettingsCard(SettingsGroup.App) {
            ToggleRow(
                icon = Icons.Rounded.Palette,
                title = stringResource(R.string.dynamic_color),
                subtitle = stringResource(R.string.dynamic_color_summary),
                checked = dynamicColor,
                onToggle = { vm.setDynamicColor(!dynamicColor) }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

            val weightUnit by vm.weightUnit.collectAsStateWithLifecycle()
            WeightUnitRow(
                selected = weightUnit,
                onSelect = vm::setWeightUnit,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

            SettingRow(
                icon = Icons.Rounded.HealthAndSafety,
                title = stringResource(R.string.launch_hc),
                subtitle = stringResource(R.string.launch_hc_summary),
                onClick = {
                    runCatching {
                        val intent = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
                        context.startActivity(intent)
                    }
                }
            )
        }
    }

    val syncSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_sync_server))
        SettingsCard(SettingsGroup.App) {
            val syncEnabled by vm.syncServerEnabled.collectAsStateWithLifecycle()
            val syncUrl by vm.syncServerUrl.collectAsStateWithLifecycle()
            val syncToken by vm.syncServerToken.collectAsStateWithLifecycle()
            val syncVerifyStatus by vm.syncServerVerificationStatus.collectAsStateWithLifecycle()
            val syncGoalsEnabled by vm.syncServerGoalsEnabled.collectAsStateWithLifecycle()
            val syncSettingsEnabled by vm.syncServerSettingsEnabled.collectAsStateWithLifecycle()
            val syncStatus by appContext.serverSync.status.collectAsStateWithLifecycle()

            var tempUrl by remember { mutableStateOf<String?>(null) }
            var tempToken by remember { mutableStateOf<String?>(null) }
            var tokenVisible by remember { mutableStateOf(false) }
            var testingConnection by remember { mutableStateOf(false) }
            var hasSyncWritePermissions by remember { mutableStateOf(true) }

            val syncWritePerms = remember {
                setOf(
                    appContext.healthConnect.syncCaloriesWritePermission,
                    appContext.healthConnect.syncWeightWritePermission,
                )
            }
            val syncWritePermLauncher = rememberLauncherForActivityResult(
                PermissionController.createRequestPermissionResultContract()
            ) { granted ->
                hasSyncWritePermissions = syncWritePerms.all { it in granted }
            }

            LaunchedEffect(syncEnabled) {
                if (syncEnabled) {
                    val granted = runCatching { appContext.healthConnect.grantedPermissions() }.getOrDefault(emptySet())
                    hasSyncWritePermissions = syncWritePerms.all { it in granted }
                    if (needsNetworkPermission()) {
                        localNetworkLauncher.launch(localNetworkPerm)
                    }
                }
            }

            ToggleRow(
                icon = Icons.Rounded.CloudSync,
                title = stringResource(R.string.sync_server_enable),
                subtitle = stringResource(R.string.sync_server_enable_summary),
                checked = syncEnabled,
                onToggle = {
                    val next = !syncEnabled
                    vm.setSyncServerEnabled(next)
                    if (next) {
                        ServerSyncWorker.ensurePeriodicScheduled(context)
                    } else {
                        ServerSyncWorker.cancelPeriodic(context)
                    }
                }
            )

            RevealedRows(visible = syncEnabled) {
                val activeUrl = (tempUrl ?: syncUrl).trim()
                val activeToken = (tempToken ?: syncToken).trim()

                OutlinedTextField(
                    value = tempUrl ?: syncUrl,
                    onValueChange = {
                        tempUrl = it
                        vm.setSyncServerUrl(it)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    singleLine = true,
                    label = { Text(stringResource(R.string.sync_server_url_label)) },
                    placeholder = { Text(stringResource(R.string.sync_server_url_placeholder)) },
                    supportingText = { Text(stringResource(R.string.sync_server_url_hint)) },
                )

                OutlinedTextField(
                    value = tempToken ?: syncToken,
                    onValueChange = {
                        tempToken = it
                        vm.setSyncServerToken(it)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    singleLine = true,
                    label = { Text(stringResource(R.string.sync_server_token_label)) },
                    placeholder = { Text(stringResource(R.string.sync_server_token_placeholder)) },
                    visualTransformation = if (tokenVisible) androidx.compose.ui.text.input.VisualTransformation.None
                        else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { tokenVisible = !tokenVisible }) {
                            Icon(
                                if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = null,
                            )
                        }
                    },
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        enabled = !testingConnection && activeUrl.isNotEmpty() && activeToken.isNotEmpty(),
                        onClick = {
                            if (needsNetworkPermission()) {
                                localNetworkLauncher.launch(localNetworkPerm)
                                return@FilledTonalButton
                            }
                            testingConnection = true
                            scope.launch {
                                appContext.serverSync.testConnection(activeUrl, activeToken).fold(
                                    onSuccess = { ping ->
                                        vm.setSyncServerVerificationStatus(VerificationStatus.SUCCESS)
                                        Toast.makeText(
                                            context,
                                            appContext.getString(R.string.sync_server_connected, ping.recordCount),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                    onFailure = { err ->
                                        vm.setSyncServerVerificationStatus(VerificationStatus.ERROR)
                                        Toast.makeText(
                                            context,
                                            appContext.getString(R.string.sync_server_failed, err.localizedMessage ?: "error"),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    },
                                )
                                testingConnection = false
                            }
                        }
                    ) {
                        if (testingConnection) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.sync_server_testing))
                        } else {
                            if (syncVerifyStatus == VerificationStatus.SUCCESS) {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(stringResource(R.string.sync_server_test))
                        }
                    }

                    FilledTonalButton(
                        enabled = !syncStatus.syncing && activeUrl.isNotEmpty() && activeToken.isNotEmpty(),
                        onClick = {
                            scope.launch {
                                appContext.serverSync.syncNow().fold(
                                    onSuccess = { out ->
                                        Toast.makeText(
                                            context,
                                            appContext.getString(R.string.sync_server_synced_toast, out.pushed, out.pulled),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                    onFailure = { err ->
                                        Toast.makeText(
                                            context,
                                            appContext.getString(R.string.sync_server_sync_error_toast, err.localizedMessage ?: "error"),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    },
                                )
                            }
                        }
                    ) {
                        if (syncStatus.syncing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.sync_server_syncing))
                        } else {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.sync_server_sync_now))
                        }
                    }
                }

                AnimatedVisibility(visible = syncStatus.syncing) {
                    val progress = syncStatus.progress
                    val progressLabel = when (progress?.phase) {
                        SyncPhase.PUSHING -> stringResource(
                            R.string.sync_progress_pushing,
                            progress.current,
                            progress.total ?: progress.current,
                        )
                        SyncPhase.PULLING -> if (progress.total != null && progress.total > 0) {
                            stringResource(R.string.sync_progress_pulling, progress.current, progress.total)
                        } else {
                            stringResource(R.string.sync_progress_pulling_indeterminate, progress.current)
                        }
                        else -> stringResource(R.string.sync_progress_reading)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val total = progress?.total
                            if (total != null && total > 0) {
                                val fraction = (progress.current.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Text(
                                text = progressLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(onClick = { appContext.serverSync.cancelSync() }) {
                            Icon(
                                Icons.Rounded.Stop,
                                contentDescription = stringResource(R.string.sync_server_stop),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val lastText = if (syncStatus.lastSyncEpochMs > 0L) {
                        val fmt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
                            .withZone(ZoneId.systemDefault())
                        stringResource(R.string.sync_server_last_synced, fmt.format(Instant.ofEpochMilli(syncStatus.lastSyncEpochMs)))
                    } else {
                        stringResource(R.string.sync_server_never_synced)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = lastText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        syncStatus.lastError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    TextButton(
                        enabled = !syncStatus.syncing && activeUrl.isNotEmpty() && activeToken.isNotEmpty(),
                        onClick = {
                            appContext.serverSync.resetSyncState()
                            scope.launch {
                                appContext.serverSync.syncNow().fold(
                                    onSuccess = { out ->
                                        Toast.makeText(
                                            context,
                                            appContext.getString(R.string.sync_server_synced_toast, out.pushed, out.pulled),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                    onFailure = { err ->
                                        Toast.makeText(
                                            context,
                                            appContext.getString(R.string.sync_server_sync_error_toast, err.localizedMessage ?: "error"),
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    },
                                )
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.sync_server_full_resync))
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

                ToggleRow(
                    icon = Icons.Rounded.TrackChanges,
                    title = stringResource(R.string.sync_server_sync_goals),
                    subtitle = stringResource(R.string.sync_server_sync_goals_summary),
                    checked = syncGoalsEnabled,
                    onToggle = {
                        val next = !syncGoalsEnabled
                        vm.setSyncServerGoalsEnabled(next)
                        if (next && activeUrl.isNotEmpty() && activeToken.isNotEmpty()) {
                            ServerSyncWorker.enqueueNow(context)
                        }
                    },
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

                ToggleRow(
                    icon = Icons.Rounded.Tune,
                    title = stringResource(R.string.sync_server_sync_settings),
                    subtitle = stringResource(R.string.sync_server_sync_settings_summary),
                    checked = syncSettingsEnabled,
                    onToggle = {
                        val next = !syncSettingsEnabled
                        vm.setSyncServerSettingsEnabled(next)
                        if (next && activeUrl.isNotEmpty() && activeToken.isNotEmpty()) {
                            ServerSyncWorker.enqueueNow(context)
                        }
                    },
                )

                if (!hasSyncWritePermissions) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))
                    SettingRow(
                        icon = Icons.Rounded.HealthAndSafety,
                        title = stringResource(R.string.sync_server_burn_permission),
                        subtitle = stringResource(R.string.sync_server_burn_permission_summary),
                        onClick = { syncWritePermLauncher.launch(syncWritePerms) },
                    )
                }
            }
        }
    }

    val aboutSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_about))
        SettingsCard(SettingsGroup.App) {
            SettingRow(
                painter = painterResource(R.drawable.draumaz),
                title = "draumaz",
                subtitle = stringResource(R.string.about_author),
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, AUTHOR_URL.toUri()))
                    }
                }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

            SettingRow(
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                title = "Sustenance ${BuildConfig.VERSION_NAME}",
                subtitle = stringResource(R.string.about_summary),
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, REPO_URL.toUri()))
                    }
                }
            )
        }
        Text(
            text = buildAnnotatedString {
                append(stringResource(R.string.about_credit_prefix))
                withLink(LinkAnnotation.Url("https://github.com/GuyOnWifi/heartwood")) {
                    append(stringResource(R.string.about_credit_heartwood))
                }
                append(stringResource(R.string.about_credit_suffix))
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            FilledTonalButton(onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, KOFI_URL.toUri()))
                }
            }) {
                Icon(Icons.Rounded.Favorite, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.support_kofi_button))
            }
        }
    }

    val locale = LocalLocale.current.platformLocale
    val collator = remember(locale) { Collator.getInstance(locale) }
    val sortedCategories = listOf(
        SettingsSectionEntry("app", stringResource(R.string.section_app), appSection),
        SettingsSectionEntry("fasting", stringResource(R.string.section_fasting), fastingSection),
        SettingsSectionEntry("ai", stringResource(R.string.section_ai), aiSection),
        SettingsSectionEntry("goals", stringResource(R.string.section_goals), goalsSection),
        SettingsSectionEntry("logging", stringResource(R.string.section_logging), loggingSection),
        SettingsSectionEntry("notifications", stringResource(R.string.section_notifications), notificationsSection),
        SettingsSectionEntry("sync", stringResource(R.string.section_sync_server), syncSection),
    ).sortedWith { a, b -> collator.compare(a.title, b.title) }
    val orderedSections = sortedCategories + SettingsSectionEntry(
        "about",
        stringResource(R.string.section_about),
        aboutSection,
    )
    val fastingIndex = sortedCategories.indexOfFirst { it.id == "fasting" }

    LaunchedEffect(scrollTo, goalSetupDeferred, multiColumn, fastingTop, fastingIndex) {
        if (scrollTo != "fasting" || handledScroll) return@LaunchedEffect
        val deferred = goalSetupDeferred ?: return@LaunchedEffect
        if (multiColumn && fastingTop < 0) return@LaunchedEffect

        // Programmatic scrolling skips nested scroll. Collapse the header as soon as it has
        // measured so its padding doesn't suddenly disappear when the section lands.
        val bar = scrollBehavior.state
        bar.heightOffset = snapshotFlow { bar.heightOffsetLimit }.first { it != -Float.MAX_VALUE }

        handledScroll = true
        if (multiColumn) {
            pageScroll.animateScrollTo(fastingTop)
        } else if (fastingIndex >= 0) {
            listState.animateScrollToItem(fastingIndex + if (deferred) 1 else 0)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            // Where Today's and Insights' headers sit on a split window, so switching tabs doesn't
            // make it jump: over the start pane, inside the same margins (see SplitWithDetail).
            Box(
                when {
                    split == null -> Modifier
                    split.stacked -> Modifier.padding(start = PaneMargin, top = PaneMargin, end = PaneMargin)
                    else -> Modifier.padding(start = PaneMargin, top = PaneMargin).width(split.start - PaneMargin)
                }
            ) {
                CenterAlignedTopAppBar(
                    title = {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = stringResource(R.string.settings_subtitle),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 15.sp),
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Text(
                                text = stringResource(R.string.settings_title),
                                style = MaterialTheme.typography.titleLargeEmphasized.copy(fontSize = 26.sp),
                                fontWeight = FontWeight.Bold,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    )
                )
            }
        },
    ) { inner ->
        val top = inner.calculateTopPadding() + 16.dp
        val bottom = bottomInset + 100.dp
        val fasting: @Composable () -> Unit = {
            SettingsColumn(Modifier.onPlaced { fastingTop = it.positionInParent().y.roundToInt() }) {
                fastingSection()
            }
        }
        val renderSection: @Composable (SettingsSectionEntry) -> Unit = { entry ->
            if (entry.id == "fasting") fasting() else entry.content()
        }
        val pageModifier = Modifier
            .fillMaxSize()
            // Shrink above the keyboard so focused fields can scroll into view (adjustResize).
            .imePadding()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .verticalScroll(pageScroll)
        if (sideBySide != null) {
            // Today's grid: the first column sits exactly where the dashboard does, under the
            // header and inside the same margins, and the rest share the detail pane's width. So
            // switching between the two tabs moves nothing that both of them show.
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val rest = maxWidth - sideBySide.start - sideBySide.gap - PaneMargin - 32.dp
                val threeColumns = rest >= ThreeColumnRestWidth
                Row(pageModifier.padding(top = top, bottom = bottom)) {
                    SettingsColumn(
                        Modifier
                            .width(sideBySide.start)
                            .padding(start = PaneMargin + 16.dp, end = 16.dp)
                    ) {
                        goalPrompt()
                        val firstColEnd = if (threeColumns) 3 else 4
                        orderedSections.subList(0, firstColEnd).forEach { renderSection(it) }
                    }
                    Spacer(Modifier.width(sideBySide.gap))
                    Row(
                        Modifier
                            .weight(1f)
                            .padding(start = 16.dp, end = PaneMargin + 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (threeColumns) {
                            SettingsColumn(Modifier.weight(1f)) {
                                orderedSections.subList(3, 6).forEach { renderSection(it) }
                            }
                            SettingsColumn(Modifier.weight(1f)) {
                                orderedSections.subList(6, orderedSections.size).forEach { renderSection(it) }
                            }
                        } else {
                            SettingsColumn(Modifier.weight(1f)) {
                                orderedSections.subList(4, orderedSections.size).forEach { renderSection(it) }
                            }
                        }
                    }
                }
            }
        } else if (twoColumns) {
            // Both columns ride one scroll, so the page reads and pulls down as a whole; capped so
            // a very wide window doesn't stretch the rows' switches away from their labels.
            ReadableGutter(max = TwoColumnWidth) { gutter ->
                Row(
                    pageModifier.padding(start = 16.dp + gutter, end = 16.dp + gutter, top = top, bottom = bottom),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SettingsColumn(Modifier.weight(1f)) {
                        goalPrompt()
                        orderedSections.subList(0, 4).forEach { renderSection(it) }
                    }
                    SettingsColumn(Modifier.weight(1f)) {
                        orderedSections.subList(4, orderedSections.size).forEach { renderSection(it) }
                    }
                }
            }
        } else {
            ReadableGutter { gutter ->
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(start = 16.dp + gutter, end = 16.dp + gutter, top = top, bottom = bottom),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (goalSetupDeferred == true) item(key = "goal_prompt") { goalPrompt() }
                    orderedSections.forEach { entry ->
                        item(key = entry.id) { SettingsColumn { entry.content() } }
                    }
                }
            }
        }
    }
}

/** Room beside the dashboard-width column for two more columns of comfortable rows. */
private val ThreeColumnRestWidth = 816.dp

/** Two columns stop growing here: each then runs about as wide as the phone list's cap. */
private val TwoColumnWidth = 1280.dp

/** Sections stacked with the list's spacing between each label and card. */
@Composable
private fun SettingsColumn(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 24.dp, top = 8.dp),
    )
}

// Each card supplies its group to every row, including those revealed by a switch.
// The icon still selects the silhouette, so the same shape can appear in different groups.
private enum class SettingsGroup { Tracking, Logging, App }

@Composable
private fun SettingsGroup.SettingBadge(icon: ImageVector) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (this) {
        // Some wallpaper palettes give primary and secondary containers the same tone and hue.
        SettingsGroup.Tracking -> lerp(colors.primaryContainer, colors.primary, 0.2f) to colors.onPrimaryContainer
        SettingsGroup.Logging -> colors.tertiaryContainer to colors.onTertiaryContainer
        SettingsGroup.App -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    ShapeBadge(icon, ExpressiveShapes.forKey(icon.name), size = 40.dp, container = container, content = content)
}

@Composable
private fun SettingsCard(group: SettingsGroup, content: @Composable SettingsGroup.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(vertical = 6.dp)) { group.content() }
    }
}

@Composable
private fun SettingRow(
    painter: Painter,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    content: (@Composable () -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painter,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape),
        )
        Spacer(Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (content != null) {
            Spacer(Modifier.size(16.dp))
            content()
        }
    }
}

/**
 * Rows that a toggle reveals beneath itself. They unfold with M3 Expressive's spatial spring (a
 * touch of overshoot on the height) while fading in on the quicker, bounce-free effects spring, so
 * the text never wobbles; folding away uses the same pair, and the rows below glide to make room.
 */
@Composable
private fun RevealedRows(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(
            spring(dampingRatio = 0.8f, stiffness = 380f, visibilityThreshold = IntSize.VisibilityThreshold),
            expandFrom = Alignment.Top
        ) + fadeIn(spring(dampingRatio = 1f, stiffness = 1600f)),
        exit = shrinkVertically(
            spring(dampingRatio = 1f, stiffness = 800f, visibilityThreshold = IntSize.VisibilityThreshold),
            shrinkTowards = Alignment.Top
        ) + fadeOut(spring(dampingRatio = 1f, stiffness = 1600f)),
    ) {
        Column { content() }
    }
}

/**
 * A [SettingRow] with a switch. Tapping anywhere on the row flips it, with the system's toggle
 * click (firmer on, softer off) so the change is felt as well as seen.
 */
@Composable
private fun SettingsGroup.ToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    SettingRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        checked = checked,
        onClick = {
            haptics.performHapticFeedback(
                if (checked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
            )
            onToggle()
        }
    ) {
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingsGroup.SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    checked: Boolean? = null,
    content: (@Composable () -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (checked == null) Modifier.clickable(onClick = onClick)
                else Modifier.toggleable(checked, role = Role.Switch, onValueChange = { onClick() })
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingBadge(icon)
        Spacer(Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (content != null) {
            Spacer(Modifier.size(16.dp))
            content()
        }
    }
}

@Composable
private fun SettingsGroup.WeightUnitRow(
    selected: WeightUnit,
    onSelect: (WeightUnit) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val title = stringResource(R.string.weight_unit)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingBadge(Icons.Rounded.MonitorWeight)
            Spacer(Modifier.size(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    stringResource(R.string.weight_unit_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val units = WeightUnit.entries
        SingleChoiceSegmentedButtonRow(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
        ) {
            units.forEachIndexed { index, unit ->
                SegmentedButton(
                    selected = unit == selected,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(unit)
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = units.size),
                ) {
                    Text(
                        stringResource(
                            if (unit == WeightUnit.LB) R.string.weight_unit_lb else R.string.weight_unit_kg
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup.BingeCheckModeRow(
    selected: BingeCheckMode,
    onSelect: (BingeCheckMode) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val title = stringResource(R.string.binge_check)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingBadge(Icons.Rounded.Spa)
            Spacer(Modifier.size(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    stringResource(R.string.binge_check_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val modes = BingeCheckMode.entries
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = mode == selected,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(mode)
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                    ) {
                        Text(stringResource(mode.labelRes))
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    stringResource(selected.summaryRes),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = 1.dp),
                )
            }
        }
    }
}

@get:StringRes
private val BingeCheckMode.labelRes: Int
    get() = when (this) {
        BingeCheckMode.OFF -> R.string.binge_check_mode_off
        BingeCheckMode.GENTLE -> R.string.binge_check_mode_gentle
        BingeCheckMode.STRICT -> R.string.binge_check_mode_strict
    }

@get:StringRes
private val BingeCheckMode.summaryRes: Int
    get() = when (this) {
        BingeCheckMode.OFF -> R.string.binge_check_mode_off_summary
        BingeCheckMode.GENTLE -> R.string.binge_check_mode_gentle_summary
        BingeCheckMode.STRICT -> R.string.binge_check_mode_strict_summary
    }

/** Green used to mark a verified API key / model. */
private val VerifiedColor: Color
    @Composable get() = Color(0xFF4CAF50).legibleAgainst(
        MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurface,
    )

/**
 * A read-only text field styled like the settings' other inputs but tap-to-open: the field
 * itself consumes touches for cursor/selection handling, so a `clickable` chained onto it never
 * fires. Instead a transparent catcher sits on top — hit-tested first — and carries the gesture.
 */
@Composable
private fun StrictFastingTimeField(
    value: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(label) },
            placeholder = { Text("--:--") },
            trailingIcon = {
                Icon(
                    Icons.Rounded.AccessTime,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Box(
            Modifier
                .matchParentSize()
                .clip(MaterialTheme.shapes.extraSmall)
                .clickable(onClick = onClick),
        )
    }
}

/**
 * Strict fasting's start/stop picker: a Material 3 clock dial in a dialog. The dial is 24-hour
 * to match the "HH:mm" the app stores and shows; [fallbackHour] seeds it before anything is
 * stored (the start defaults to an evening, the stop to early morning — a typical overnight
 * fast). [initial], when present, wins over the fallback.
 */
@Composable
private fun StrictFastingTimePickerDialog(
    label: String,
    initial: java.time.LocalTime?,
    fallbackHour: Int,
    onDismiss: () -> Unit,
    onConfirm: (java.time.LocalTime) -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initial?.hour ?: fallbackHour,
        initialMinute = initial?.minute ?: 0,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = { onConfirm(java.time.LocalTime.of(state.hour, state.minute)) }) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
private fun verificationFieldColors(status: VerificationStatus) = when (status) {
    VerificationStatus.SUCCESS -> OutlinedTextFieldDefaults.colors(
        focusedBorderColor = VerifiedColor,
        unfocusedBorderColor = VerifiedColor,
    )
    VerificationStatus.ERROR -> OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.error,
        unfocusedBorderColor = MaterialTheme.colorScheme.error,
    )
    VerificationStatus.IDLE -> OutlinedTextFieldDefaults.colors()
}

/** Check-mark button at the end of a text field, tinted by the last verification result. */
@Composable
private fun VerifyButton(
    status: VerificationStatus,
    isVerifying: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    if (isVerifying) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        return
    }
    val (bgColor, contentColor) = when (status) {
        VerificationStatus.SUCCESS -> VerifiedColor.copy(alpha = 0.15f) to VerifiedColor
        VerificationStatus.ERROR -> MaterialTheme.colorScheme.error.copy(alpha = 0.15f) to MaterialTheme.colorScheme.error
        VerificationStatus.IDLE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) to MaterialTheme.colorScheme.primary
    }
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = contentDescription,
            tint = contentColor,
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(bgColor)
                .padding(6.dp)
        )
    }
}

/** Provider names in the picker come from resources, not the [AiProviders.Provider] labels. */
@androidx.annotation.StringRes
private fun providerLabelRes(providerId: String): Int = when (providerId) {
    AiProviders.PROVIDER_SELF_HOSTED -> R.string.provider_self_hosted
    AiProviders.PROVIDER_OPENROUTER -> R.string.provider_openrouter
    AiProviders.PROVIDER_OPENAI -> R.string.provider_openai
    AiProviders.PROVIDER_ANTHROPIC -> R.string.provider_anthropic
    else -> R.string.provider_gemini
}

@androidx.annotation.StringRes
private fun keyPlaceholderRes(providerId: String): Int = when (providerId) {
    AiProviders.PROVIDER_SELF_HOSTED -> R.string.self_hosted_key_hint
    AiProviders.PROVIDER_OPENROUTER -> R.string.key_placeholder_openrouter
    AiProviders.PROVIDER_OPENAI -> R.string.key_placeholder_openai
    AiProviders.PROVIDER_ANTHROPIC -> R.string.key_placeholder_anthropic
    // Gemini's native SDK and Google's OpenAI endpoint share the AI Studio key.
    else -> R.string.key_placeholder_aistudio
}

@androidx.annotation.StringRes
private fun modelPlaceholderRes(providerId: String): Int = when (providerId) {
    AiProviders.PROVIDER_SELF_HOSTED -> R.string.model_placeholder_self_hosted
    AiProviders.PROVIDER_OPENROUTER -> R.string.model_placeholder_openrouter
    AiProviders.PROVIDER_OPENAI -> R.string.model_placeholder_openai
    AiProviders.PROVIDER_ANTHROPIC -> R.string.model_placeholder_anthropic
    else -> R.string.model_placeholder_gemini
}
