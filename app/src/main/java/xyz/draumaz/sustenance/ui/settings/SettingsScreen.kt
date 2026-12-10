package xyz.draumaz.sustenance.ui.settings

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Scale
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import android.widget.Toast
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.graphics.Color
import xyz.draumaz.sustenance.util.GeminiManager
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import kotlin.math.roundToInt
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.ui.components.ReadableGutter
import xyz.draumaz.sustenance.ui.components.isExpandedWindow
import xyz.draumaz.sustenance.ui.components.PaneMargin
import xyz.draumaz.sustenance.ui.components.rememberPaneSplit
import xyz.draumaz.sustenance.data.VerificationStatus
import xyz.draumaz.sustenance.BuildConfig
import xyz.draumaz.sustenance.data.SettingsRepository
import xyz.draumaz.sustenance.data.parseDecimal
import xyz.draumaz.sustenance.data.parseTimeOfDay
import xyz.draumaz.sustenance.ui.SettingsViewModel
import kotlinx.coroutines.launch
import androidx.core.net.toUri
import androidx.health.connect.client.HealthConnectClient

private const val AUTHOR_URL = "https://github.com/draumaz"
private const val REPO_URL = "https://github.com/draumaz/sustenance"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsRepo: SettingsRepository,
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
    val dynamicColor by vm.dynamicColor.collectAsState()
    val goalSetupDeferred by settingsRepo.goalSetupDeferred.collectAsState(initial = false)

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

    LaunchedEffect(scrollTo, goalSetupDeferred, multiColumn, fastingTop) {
        if (scrollTo != "fasting") return@LaunchedEffect
        if (multiColumn) {
            if (fastingTop >= 0) pageScroll.animateScrollTo(fastingTop)
        } else {
            // Fasting follows goals and logging, one item lower again while the goal setup
            // prompt is shown.
            listState.animateScrollToItem(if (goalSetupDeferred) 3 else 2)
        }
        // A scroll from code skips nested scrolling, so the header wouldn't collapse and the rows
        // above would show through its transparent bar: collapse it as a finger's scroll would.
        // (The limit stays at -Float.MAX_VALUE until the bar has measured itself.)
        val bar = scrollBehavior.state
        if (bar.heightOffsetLimit != -Float.MAX_VALUE) bar.heightOffset = bar.heightOffsetLimit
    }

    // Each section is its label and card, so the same sections fill one column on a phone or two
    // on a tablet, where a single column would leave a wide window mostly empty margin.
    val goalPrompt: @Composable () -> Unit = {
        if (goalSetupDeferred) {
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
        SettingsCard {
            SettingRow(
                icon = Icons.Rounded.TrackChanges,
                title = stringResource(R.string.daily_goals),
                subtitle = stringResource(R.string.daily_goals_summary),
                onClick = onEditGoals,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

            val ketoMode by vm.ketoMode.collectAsState()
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
        SettingsCard {
            val gramIncrementEnabled by vm.gramIncrementEnabled.collectAsState()
            val gramIncrement by vm.gramIncrement.collectAsState()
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

            val judgementalMode by vm.judgementalMode.collectAsState()
            ToggleRow(
                icon = Icons.Rounded.Psychology,
                title = stringResource(R.string.judgemental_mode),
                subtitle = stringResource(R.string.judgemental_mode_summary),
                checked = judgementalMode,
                onToggle = { vm.setJudgementalMode(!judgementalMode) }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

            val bingeCheckEnabled by vm.bingeCheckEnabled.collectAsState()
            ToggleRow(
                icon = Icons.Rounded.Spa,
                title = stringResource(R.string.binge_check),
                subtitle = stringResource(R.string.binge_check_summary),
                checked = bingeCheckEnabled,
                onToggle = { vm.setBingeCheckEnabled(!bingeCheckEnabled) }
            )
        }
    }

    val fastingSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_fasting))
        SettingsCard {
            val lastLogTimerEnabled by vm.lastLogTimerEnabled.collectAsState()
            ToggleRow(
                icon = Icons.Rounded.History,
                title = stringResource(R.string.show_last_log_timer),
                subtitle = stringResource(R.string.show_last_log_timer_summary),
                checked = lastLogTimerEnabled,
                onToggle = { vm.setLastLogTimerEnabled(!lastLogTimerEnabled) }
            )

            RevealedRows(visible = lastLogTimerEnabled) {
                val fastingGoalHours by vm.fastingGoalHours.collectAsState()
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

                val fastBreakingCalories by vm.fastBreakingCalories.collectAsState()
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

                // Strict fasting: while the clock sits inside the window below, photo logging
                // behaves as if it were disabled and re-logging a past food is blocked too
                // (enforced in MainNav, which owns every logging entry point).
                val strictFastingEnabled by vm.strictFastingEnabled.collectAsState()
                val strictFastingStart by vm.strictFastingStart.collectAsState()
                val strictFastingStop by vm.strictFastingStop.collectAsState()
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

                val fastingNotificationsSetting by vm.fastingNotificationsEnabled.collectAsState()
                // The setting alone can be on while Android blocks the app's notifications: settings
                // come back from a backup but runtime grants don't, and the user can turn them off
                // in system settings. The worker's notify() is then dropped silently, so the toggle
                // shows on only when a notification could actually be posted, re-checked on every
                // resume to catch changes made in system settings.
                var notificationsAllowed by remember {
                    mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
                }
                LifecycleResumeEffect(Unit) {
                    notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
                    onPauseOrDispose { }
                }
                val fastingNotificationsEnabled = fastingNotificationsSetting && notificationsAllowed
                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { isGranted ->
                    notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
                    if (isGranted) {
                        vm.setFastingNotificationsEnabled(true)
                    } else {
                        // Android stops showing the prompt after repeated denials and answers
                        // "denied" at once; the app's notification settings are the only way back.
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))

                ToggleRow(
                    icon = Icons.Rounded.Notifications,
                    title = stringResource(R.string.fasting_notifications),
                    subtitle = stringResource(R.string.fasting_notifications_summary),
                    checked = fastingNotificationsEnabled,
                    onToggle = {
                        if (!fastingNotificationsEnabled) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                vm.setFastingNotificationsEnabled(true)
                                // No runtime permission before 13, but the user can still block
                                // the app's notifications in system settings.
                                if (!notificationsAllowed) {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    )
                                }
                            }
                        } else {
                            vm.setFastingNotificationsEnabled(false)
                        }
                    }
                )
            }
        }
    }

    val geminiSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_gemini))
        SettingsCard {
            val apiKeyEnabled by vm.apiKeyEnabled.collectAsState()
            val apiKey by vm.apiKey.collectAsState()
            // Local edits win over the stored values, so a save landing mid-typing can't reset the field.
            var editedApiKey by remember { mutableStateOf<String?>(null) }
            val tempApiKey = editedApiKey ?: apiKey
            val apiKeyVerificationStatus by vm.apiKeyVerificationStatus.collectAsState()
            var isApiKeyVerifying by remember { mutableStateOf(false) }

            val geminiModel by vm.geminiModel.collectAsState()
            var editedGeminiModel by remember { mutableStateOf<String?>(null) }
            val tempGeminiModel = editedGeminiModel ?: geminiModel.removePrefix("gemini-")
            val geminiModelVerificationStatus by vm.geminiModelVerificationStatus.collectAsState()
            var isModelVerifying by remember { mutableStateOf(false) }

            // Both verify buttons make the same test call with the current key + model;
            // they differ only in which status they update and the failure message.
            fun verifyGemini(
                @StringRes failureMessage: Int,
                setStatus: (VerificationStatus) -> Unit,
                setVerifying: (Boolean) -> Unit,
            ) {
                val key = tempApiKey.trim()
                if (key.isBlank()) {
                    Toast.makeText(context, R.string.api_key_missing, Toast.LENGTH_SHORT).show()
                    setStatus(VerificationStatus.ERROR)
                    return
                }
                setVerifying(true)
                scope.launch {
                    val result = GeminiManager(key, GeminiManager.modelName(tempGeminiModel)).verifyModel()
                    setVerifying(false)
                    if (result.isSuccess) {
                        setStatus(VerificationStatus.SUCCESS)
                    } else {
                        setStatus(VerificationStatus.ERROR)
                        val base = appContext.getString(failureMessage)
                        val details = result.exceptionOrNull()?.localizedMessage
                        val msg = if (details.isNullOrBlank()) base else "$base ($details)"
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                }
            }

            ToggleRow(
                icon = Icons.Rounded.Key,
                title = stringResource(R.string.enable_food_logging),
                // On without a key, the Log button never appears and nothing says why: name
                // the missing piece here, where the key goes.
                subtitle = stringResource(
                    if (apiKeyEnabled && apiKey.isBlank()) R.string.food_logging_needs_key
                    else R.string.food_logging_summary
                ),
                checked = apiKeyEnabled,
                onToggle = { vm.setApiKeyEnabled(!apiKeyEnabled) }
            )

            RevealedRows(visible = apiKeyEnabled) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    var apiKeyVisible by remember { mutableStateOf(false) }
                    OutlinedTextField(
                        value = tempApiKey,
                        onValueChange = {
                            editedApiKey = it
                            vm.setApiKey(it)
                            if (apiKeyVerificationStatus != VerificationStatus.IDLE) {
                                vm.setApiKeyVerificationStatus(VerificationStatus.IDLE)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("AQ.", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)) },
                        singleLine = true,
                        label = { Text(stringResource(R.string.api_key)) },
                        // Photos are the most personal thing the app sends anywhere, so say
                        // plainly where they can end up.
                        supportingText = { Text(stringResource(R.string.api_key_privacy_note)) },
                        visualTransformation = if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        colors = verificationFieldColors(apiKeyVerificationStatus),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                                    Icon(
                                        imageVector = if (apiKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (apiKeyVisible) stringResource(R.string.hide_api_key) else stringResource(R.string.show_api_key)
                                    )
                                }
                                VerifyButton(
                                    status = apiKeyVerificationStatus,
                                    isVerifying = isApiKeyVerifying,
                                    contentDescription = stringResource(R.string.verify_api_key),
                                    onClick = {
                                        verifyGemini(
                                            R.string.api_key_invalid,
                                            vm::setApiKeyVerificationStatus,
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
                        value = tempGeminiModel,
                        onValueChange = { newValue ->
                            val cleaned = if (newValue.startsWith("gemini-")) newValue.removePrefix("gemini-") else newValue
                            editedGeminiModel = cleaned
                            vm.setGeminiModel(cleaned)
                            if (geminiModelVerificationStatus != VerificationStatus.IDLE) {
                                vm.setGeminiModelVerificationStatus(VerificationStatus.IDLE)
                            }
                        },
                        modifier = Modifier.weight(1f),
                        prefix = { Text("gemini-") },
                        placeholder = { Text(GeminiManager.DEFAULT_MODEL, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)) },
                        singleLine = true,
                        label = { Text(stringResource(R.string.gemini_model)) },
                        colors = verificationFieldColors(geminiModelVerificationStatus),
                        trailingIcon = {
                            VerifyButton(
                                status = geminiModelVerificationStatus,
                                isVerifying = isModelVerifying,
                                contentDescription = stringResource(R.string.verify_model),
                                onClick = {
                                    verifyGemini(
                                        R.string.invalid_model_name,
                                        vm::setGeminiModelVerificationStatus,
                                    ) { isModelVerifying = it }
                                },
                            )
                        }
                    )
                    Spacer(Modifier.size(8.dp))
                }

                val alwaysBatch by vm.alwaysBatch.collectAsState()
                ToggleRow(
                    icon = Icons.Rounded.BurstMode,
                    title = stringResource(R.string.always_batch),
                    subtitle = stringResource(R.string.always_batch_summary),
                    checked = alwaysBatch,
                    onToggle = { vm.setAlwaysBatch(!alwaysBatch) }
                )

            }
        }
    }

    val appSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_app))
        SettingsCard {
            ToggleRow(
                icon = Icons.Rounded.Palette,
                title = stringResource(R.string.dynamic_color),
                subtitle = stringResource(R.string.dynamic_color_summary),
                checked = dynamicColor,
                onToggle = { vm.setDynamicColor(!dynamicColor) }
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

    val aboutSection: @Composable () -> Unit = {
        SectionLabel(stringResource(R.string.section_about))
        SettingsCard {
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
                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 25.sp),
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
                        goalsSection()
                        // Three columns pair the targets (goals, fasting) and the ways food gets
                        // in (logging, Gemini); two keep what the app tracks on the left.
                        if (threeColumns) fasting() else { loggingSection(); fasting() }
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
                                loggingSection()
                                geminiSection()
                            }
                            SettingsColumn(Modifier.weight(1f)) {
                                appSection()
                                aboutSection()
                            }
                        } else {
                            SettingsColumn(Modifier.weight(1f)) {
                                geminiSection()
                                appSection()
                                aboutSection()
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
                    // What the app tracks and how logging behaves on the left; what it's connected
                    // to and how it looks on the right.
                    SettingsColumn(Modifier.weight(1f)) {
                        goalPrompt()
                        goalsSection()
                        loggingSection()
                        fasting()
                    }
                    SettingsColumn(Modifier.weight(1f)) {
                        geminiSection()
                        appSection()
                        aboutSection()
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
                    if (goalSetupDeferred) item { goalPrompt() }
                    item { SettingsColumn { goalsSection() } }
                    item { SettingsColumn { loggingSection() } }
                    item { SettingsColumn { fastingSection() } }
                    item { SettingsColumn { geminiSection() } }
                    item { SettingsColumn { appSection() } }
                    item { SettingsColumn { aboutSection() } }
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
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 24.dp, top = 8.dp),
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(vertical = 6.dp)) { content() }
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
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun ToggleRow(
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
private fun SettingRow(
    icon: ImageVector,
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
        Icon(
            icon, null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                .padding(9.dp),
        )
        Spacer(Modifier.size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (content != null) {
            Spacer(Modifier.size(16.dp))
            content()
        }
    }
}

/** Green used to mark a verified API key / model. */
private val VerifiedColor = Color(0xFF4CAF50)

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
