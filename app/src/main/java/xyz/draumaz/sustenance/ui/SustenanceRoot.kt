package xyz.draumaz.sustenance.ui

import android.content.Intent
import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import xyz.draumaz.sustenance.ui.components.ExpressiveSprings
import xyz.draumaz.sustenance.ui.components.PaneMargin
import xyz.draumaz.sustenance.ui.components.LocalFlyInDestination
import xyz.draumaz.sustenance.ui.components.LocalFlyInOrigin
import xyz.draumaz.sustenance.ui.components.LocalFlyInScope
import xyz.draumaz.sustenance.ui.components.flyDetailEnter
import xyz.draumaz.sustenance.ui.components.flyListExit
import xyz.draumaz.sustenance.ui.components.isOpeningMetric
import xyz.draumaz.sustenance.ui.components.metricFlyIn
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.shape.RoundedCornerShape
import xyz.draumaz.sustenance.ui.components.Panes
import xyz.draumaz.sustenance.ui.components.rememberPaneSplit
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Today
import androidx.compose.animation.AnimatedContent
import xyz.draumaz.sustenance.ui.components.backEnter
import xyz.draumaz.sustenance.ui.components.backExit
import xyz.draumaz.sustenance.ui.components.overlayBack
import xyz.draumaz.sustenance.ui.components.ScreenCard
import xyz.draumaz.sustenance.ui.components.isOpeningCard
import xyz.draumaz.sustenance.ui.components.pushEnterCard
import xyz.draumaz.sustenance.ui.components.pushExitUnder
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.animation.core.animate
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import java.util.UUID
import java.time.Instant
import androidx.health.connect.client.PermissionController
import androidx.activity.compose.PredictiveBackHandler
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.data.BingeCheckMode
import xyz.draumaz.sustenance.data.CaffeineLog
import xyz.draumaz.sustenance.data.GoalsRepository
import xyz.draumaz.sustenance.data.HealthConnectManager
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.SettingsRepository
import xyz.draumaz.sustenance.data.WeightUnit
import xyz.draumaz.sustenance.data.CalorieFast
import xyz.draumaz.sustenance.data.MealEnergy
import xyz.draumaz.sustenance.data.isStrictFastingWindowActive
import xyz.draumaz.sustenance.data.parseTimeOfDay
import xyz.draumaz.sustenance.ui.components.BINGE_CHECK_WINDOW
import xyz.draumaz.sustenance.ui.components.BingeCheckDialog
import xyz.draumaz.sustenance.ui.components.ExpressiveNavigationBar
import xyz.draumaz.sustenance.ui.components.CameraPreview
import xyz.draumaz.sustenance.ui.components.ScanGlow
import xyz.draumaz.sustenance.ui.components.ScanGlowOverlay
import xyz.draumaz.sustenance.ui.components.PredictiveBackState
import xyz.draumaz.sustenance.ui.components.MorphingLoadingIndicator
import xyz.draumaz.sustenance.ui.dashboard.DashboardScreen
import xyz.draumaz.sustenance.ui.detail.DetailScreen
import xyz.draumaz.sustenance.ui.onboarding.GoalSetupScreen
import xyz.draumaz.sustenance.ui.onboarding.LoadingScreen
import xyz.draumaz.sustenance.ui.onboarding.OnboardingScreen
import xyz.draumaz.sustenance.ui.onboarding.UnavailableScreen
import xyz.draumaz.sustenance.ui.settings.SettingsScreen
import xyz.draumaz.sustenance.ui.summary.InsightsScreen
import xyz.draumaz.sustenance.ui.components.FoodReviewDialog
import xyz.draumaz.sustenance.ui.history.HistoryScreen
import xyz.draumaz.sustenance.scan.FoodAnalysisCoordinator
import xyz.draumaz.sustenance.scan.NoUsableLabel
import xyz.draumaz.sustenance.scan.OpenFoodFactsClient
import xyz.draumaz.sustenance.scan.ScannedFood
import xyz.draumaz.sustenance.scan.ScanEdits
import xyz.draumaz.sustenance.util.FoodNutrients
import xyz.draumaz.sustenance.util.FoodSource
import androidx.compose.ui.geometry.Rect
import xyz.draumaz.sustenance.util.AiProviders
import xyz.draumaz.sustenance.util.GeminiErrorKind
import xyz.draumaz.sustenance.util.GeminiQuotaException
import xyz.draumaz.sustenance.util.ProviderQuotaException
import xyz.draumaz.sustenance.util.geminiErrorKind
import xyz.draumaz.sustenance.widget.WidgetUpdateWorker

internal fun formatFastEnd(context: android.content.Context, end: Instant): String =
    android.text.format.DateUtils.formatDateTime(
        context, end.toEpochMilli(),
        android.text.format.DateUtils.FORMAT_SHOW_TIME or android.text.format.DateUtils.FORMAT_SHOW_DATE or
            android.text.format.DateUtils.FORMAT_ABBREV_MONTH,
    )

private const val HEALTH_CONNECT_PACKAGE = "com.google.android.apps.healthdata"

/** How often MainNav re-checks the strict-fasting window while the mode is on. */
private const val STRICT_FASTING_TICK_MS = 30_000L

private fun decodeDownsampledBitmap(context: android.content.Context, uri: Uri, maxDim: Int = 1024): Bitmap? {
    return try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeStream(input, null, options)
            
            var inSampleSize = 1
            if (options.outHeight > maxDim || options.outWidth > maxDim) {
                val halfHeight = options.outHeight / 2
                val halfWidth = options.outWidth / 2
                while ((halfHeight / inSampleSize >= maxDim) && (halfWidth / inSampleSize >= maxDim)) {
                    inSampleSize *= 2
                }
            }
            
            context.contentResolver.openInputStream(uri)?.use { finalInput ->
                val finalOptions = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
                BitmapFactory.decodeStream(finalInput, null, finalOptions)
            }
        }
    } catch (e: Exception) {
        Log.e("SustenanceRoot", "Failed to decode downsampled bitmap", e)
        null
    }
}

enum class Dest(val route: String, @param:StringRes val labelRes: Int, val icon: ImageVector) {
    TODAY("today", R.string.today_label, Icons.Rounded.Today),
    INSIGHTS("insights", R.string.summary_title, Icons.Rounded.Insights),
    SETTINGS("settings", R.string.settings_title, Icons.Rounded.Settings),
}

@Composable
fun SustenanceRoot(
    manager: HealthConnectManager,
    goalsRepo: GoalsRepository,
    settingsRepo: SettingsRepository,
    deepLinkMetric: String? = null,
    openFastingSettings: Boolean = false,
    sharedImageUris: List<Uri>? = null,
    launchLog: Boolean = false,
    onDeepLinkConsumed: () -> Unit = {},
    onSharedImagesConsumed: () -> Unit = {},
    onLogConsumed: () -> Unit = {},
) {
    val currentContext = LocalContext.current

    if (!manager.isAvailable) {
        UnavailableScreen {
            runCatching {
                currentContext.startActivity(
                    Intent(Intent.ACTION_VIEW, "market://details?id=$HEALTH_CONNECT_PACKAGE".toUri())
                        .setPackage("com.android.vending")
                )
            }
        }
        return
    }

    var granted by remember { mutableStateOf<Set<String>?>(null) }
    // True while the initial setup is chaining its permission requests (data → background).
    var inSetup by remember { mutableStateOf(value = false) }
    var requestedExtras by remember { mutableStateOf(value = false) }
    // Bumped once per permission result during setup. Declining leaves `granted` unchanged, so
    // the setup step can't key on it alone or it would never advance past the spinner.
    var setupResults by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    val permissionLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { _ ->
        scope.launch {
            granted = manager.grantedPermissions()
            if (inSetup) setupResults++
            WidgetUpdateWorker.enqueue(currentContext)
        }
    }

    // Re-read grants every time we return to the app (e.g. after toggling in HC settings),
    // and run a cooldown-throttled incremental server sync so meals logged on another device appear.
    LifecycleResumeEffect(Unit) {
        scope.launch {
            val next = manager.grantedPermissions()
            if (next != granted) {
                granted = next
                WidgetUpdateWorker.enqueue(currentContext)
            }
            (currentContext.applicationContext as? xyz.draumaz.sustenance.SustenanceApp)
                ?.serverSync?.syncIfStale()
        }
        onPauseOrDispose { }
    }

    val hasData = (granted ?: emptySet()).any { it in manager.metricPermissions }
    val hasBackground = granted?.contains(HealthConnectManager.PERMISSION_READ_IN_BACKGROUND) == true

    // Null until DataStore answers, so a pending goal step never flashes the dashboard first.
    val goalSetupPending by settingsRepo.goalSetupPending.collectAsStateWithLifecycle(initialValue = null)
    val currentGoals by goalsRepo.goals.collectAsStateWithLifecycle(initialValue = null)
    val goalsToEdit = currentGoals

    // Setup is one continuous flow: after data is granted, immediately chain the background +
    // history prompt (HC won't allow it in the same request), so widgets work straight away.
    LaunchedEffect(setupResults) {
        if (!inSetup || setupResults == 0) return@LaunchedEffect
        when {
            !hasData -> inSetup = false              // user declined data; back to onboarding
            !hasBackground && !requestedExtras -> {  // data in, now ask for background once
                requestedExtras = true
                permissionLauncher.launch(manager.extraPermissions)
            }
            else -> {                                // background resolved → enter the app
                settingsRepo.setGoalSetupPending(true)
                // Wait for the flag to reach the UI so the dashboard doesn't flash before goals.
                snapshotFlow { goalSetupPending }.first { it == true }
                inSetup = false
            }
        }
    }

    fun startSetup() {
        requestedExtras = false
        inSetup = true
        permissionLauncher.launch(manager.metricPermissions + manager.writePermissions)
    }

    fun manageAccess() {
        val g = granted ?: emptySet()
        val allNeeded = manager.metricPermissions + manager.writePermissions
        val missing = allNeeded.filter { it !in g }
        
        when {
            // If any core data or write permissions are missing, request the full set.
            // Health Connect will only show toggles for things not yet granted.
            missing.isNotEmpty() -> permissionLauncher.launch(allNeeded)
            
            // Data granted but background (for widgets) missing → add it now.
            HealthConnectManager.PERMISSION_READ_IN_BACKGROUND !in g ->
                permissionLauncher.launch(manager.extraPermissions)

            // Everything granted → open Health Connect's per-app screen (then its home) to review.
            else -> {
                val candidates = listOfNotNull(
                    HealthConnectManager.managePermissionsIntent(currentContext.packageName),
                    HealthConnectManager.settingsIntent(),
                )
                for (intent in candidates) {
                    if (runCatching { currentContext.startActivity(intent) }.isSuccess) return
                }
                permissionLauncher.launch(manager.permissions)
            }
        }
    }

    when {
        granted == null || inSetup || goalSetupPending == null -> LoadingScreen()
        !hasData -> OnboardingScreen(onConnect = ::startSetup)
        // Last step of setup: set goals before the dashboard ever loads.
        goalSetupPending == true -> if (goalsToEdit == null) LoadingScreen() else GoalSetupScreen(
            initial = goalsToEdit,
            netCarbMode = settingsRepo.ketoMode.collectAsStateWithLifecycle(initialValue = false).value,
            weightUnit = settingsRepo.weightUnit.collectAsStateWithLifecycle(initialValue = WeightUnit.defaultForRegion()).value,
            initialWeightStartKg = goalsRepo.weightGoalStartKg.collectAsStateWithLifecycle(initialValue = null).value,
            onSave = { values, startKg ->
                scope.launch {
                    goalsRepo.setGoals(values, weightStartKg = startKg, updateWeightStart = true)
                    settingsRepo.finishGoalSetup(deferred = false)
                }
            },
            onSkip = { scope.launch { settingsRepo.finishGoalSetup(deferred = true) } },
        )
        else -> {
            MainNav(
                manager, goalsRepo, settingsRepo,
                granted = granted ?: emptySet(),
                onManagePermissions = ::manageAccess,
                deepLinkMetric = deepLinkMetric,
                openFastingSettings = openFastingSettings,
                sharedImageUris = sharedImageUris,
                launchLog = launchLog,
                onDeepLinkConsumed = onDeepLinkConsumed,
                onSharedImagesConsumed = onSharedImagesConsumed,
                onLogConsumed = onLogConsumed
            )
        }
    }
}

/** A log held back while the binge check-in is showing. */
private data class BingeCheck(
    val nutrients: FoodNutrients,
    val servingCount: Double,
    val timestamp: Instant,
    val priorLogs: Int,
)

@Composable
private fun MainNav(
    manager: HealthConnectManager,
    goalsRepo: GoalsRepository,
    settingsRepo: SettingsRepository,
    granted: Set<String>,
    onManagePermissions: () -> Unit,
    deepLinkMetric: String? = null,
    openFastingSettings: Boolean = false,
    sharedImageUris: List<Uri>? = null,
    launchLog: Boolean = false,
    onDeepLinkConsumed: () -> Unit = {},
    onSharedImagesConsumed: () -> Unit = {},
    onLogConsumed: () -> Unit = {},
) {
    val currentContext = LocalContext.current
    val appContext = currentContext.applicationContext
    val scope = rememberCoroutineScope()
    val caffeine: CaffeineViewModel = viewModel(factory = CaffeineViewModel.factory(appContext, settingsRepo))
    var savingFood by remember { mutableStateOf(false) }
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val topLevel = remember { Dest.entries.toList() }
    val showBar =
        currentRoute == Dest.TODAY.route || 
        currentRoute == Dest.INSIGHTS.route || 
        currentRoute?.startsWith(Dest.SETTINGS.route) == true || 
        currentRoute?.startsWith("detail/") == true

    // Wide windows and unfolded foldables put a metric's detail in a pane beside Today and
    // Insights, instead of on a screen of its own: tapping a tile picks what the pane shows.
    val split = rememberPaneSplit()
    // Side by side, the bar and camera keep to the list's pane. Stacked across a hinge they
    // stay full width, over the bottom (detail) pane, clear of the crease either way.
    val sideBySide = split?.takeIf { !it.stacked }
    val onSplitRoute = currentRoute == Dest.TODAY.route || currentRoute == Dest.INSIGHTS.route
    var selectedMetricKey by rememberSaveable { mutableStateOf(Metric.FOOD.key) }
    val selectedMetric = Metric.fromKey(selectedMetricKey) ?: Metric.FOOD
    // Which pane the last touch landed in. Scrolling the detail pane shouldn't tuck away the
    // bar, which sits under the other pane and isn't in the way.
    var detailPaneTouched by remember { mutableStateOf(false) }

    var todayClickCount by remember { mutableIntStateOf(0) }
    var dashboardDateOffset by remember { mutableIntStateOf(0) }
    // A day picked in a detail's records, for the dashboard to move to (see DashboardScreen).
    var requestedDay by remember { mutableStateOf<Int?>(null) }
    var isCameraActive by remember { mutableStateOf(false) }
    var isTorchOn by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var isBatchMode by remember { mutableStateOf(false) }
    var isAnalyzing by remember { mutableStateOf(false) }
    var isHistoryActive by remember { mutableStateOf(false) }
    val overlayOpen = isCameraActive || isHistoryActive
    val pbState = remember(overlayOpen) { PredictiveBackState() }
    var capturedBitmaps by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    val barcodeClient = remember { OpenFoodFactsClient() }
    val barcodeLookup by settingsRepo.barcodeLookup.collectAsStateWithLifecycle(initialValue = false)
    val scanGlow = remember { ScanGlow() }
    var labelBounds by remember { mutableStateOf<Rect?>(null) }
    var itemBounds by remember { mutableStateOf<Rect?>(null) }
    var reviewOrigin by remember { mutableStateOf<Rect?>(null) }
    val cameraFocus = androidx.compose.ui.platform.LocalFocusManager.current
    var suggestion by remember { mutableStateOf<ScannedFood?>(null) }
    var edits by remember { mutableStateOf(ScanEdits()) }
    var historyQuery by remember { mutableStateOf("") }
    var pendingNutrients by remember { mutableStateOf<FoodNutrients?>(null) }

    val goals by goalsRepo.goals.collectAsStateWithLifecycle(initialValue = emptyMap())
    val judgementalMode by settingsRepo.judgementalMode.collectAsStateWithLifecycle(initialValue = false)
    val bingeCheckMode by settingsRepo.bingeCheckMode.collectAsStateWithLifecycle(initialValue = BingeCheckMode.GENTLE)
    val alwaysBatch by settingsRepo.alwaysBatch.collectAsStateWithLifecycle(initialValue = true)
    var bingeCheck by remember { mutableStateOf<BingeCheck?>(null) }
    val gramIncrementEnabled by settingsRepo.gramIncrementEnabled.collectAsStateWithLifecycle(initialValue = false)
    val gramIncrement by settingsRepo.gramIncrement.collectAsStateWithLifecycle(initialValue = null)
    val ketoMode by settingsRepo.ketoMode.collectAsStateWithLifecycle(initialValue = false)
    val weightUnit by settingsRepo.weightUnit.collectAsStateWithLifecycle(initialValue = WeightUnit.defaultForRegion())

    // Strict fasting: while the clock sits inside the configured window, every logging path
    // below is blocked (see blockedByFasting) and the Log button hides as if photo
    // logging were off. Re-checked on a tick so the button appears and disappears on its own
    // as the window opens and closes, even while the app sits on Today.
    val strictFastingEnabled by settingsRepo.strictFastingEnabled.collectAsStateWithLifecycle(initialValue = false)
    val strictFastingStart by settingsRepo.strictFastingStart.collectAsStateWithLifecycle(initialValue = "")
    val strictFastingStop by settingsRepo.strictFastingStop.collectAsStateWithLifecycle(initialValue = "")
    var strictNow by remember { mutableStateOf(java.time.LocalTime.now()) }
    LaunchedEffect(strictFastingEnabled) {
        if (!strictFastingEnabled) return@LaunchedEffect
        while (true) {
            strictNow = java.time.LocalTime.now()
            delay(STRICT_FASTING_TICK_MS)
        }
    }
    val strictFastingActive = strictFastingEnabled && isStrictFastingWindowActive(
        parseTimeOfDay(strictFastingStart), parseTimeOfDay(strictFastingStop), strictNow
    )

    val calorieFasting = (appContext as xyz.draumaz.sustenance.SustenanceApp).calorieFasting
    val fastSnapshot by calorieFasting.snapshot.collectAsStateWithLifecycle(initialValue = null)
    val calorieFast = fastSnapshot?.status
    val activeFast = calorieFast as? CalorieFast.Active
    val canStartLog = !strictFastingActive && calorieFast != null && activeFast == null
    val resources = LocalResources.current

    fun blockedByFasting(status: CalorieFast? = calorieFast): Boolean {
        val message = when {
            strictFastingActive -> resources.getString(R.string.strict_fasting_active, parseTimeOfDay(strictFastingStop))
            status is CalorieFast.Active -> resources.getString(
                R.string.calorie_fast_active, formatFastEnd(currentContext, status.until),
            )
            status is CalorieFast.OverLimit -> resources.getString(
                R.string.calorie_fast_over_limit,
                java.text.NumberFormat.getNumberInstance(resources.configuration.locales[0]).apply {
                    roundingMode = java.math.RoundingMode.DOWN
                }.format(status.remainingKcal),
            )
            status == CalorieFast.Unavailable -> resources.getString(R.string.calorie_fast_unavailable)
            else -> return status == null
        }
        Toast.makeText(currentContext, message, Toast.LENGTH_LONG).show()
        return true
    }

    fun showBingeStrictToast() {
        Toast.makeText(
            currentContext,
            resources.getString(R.string.binge_check_strict_blocked),
            Toast.LENGTH_SHORT
        ).show()
    }

    /**
     * Opens the nutrition review for [nutrients] unless strict fasting or strict binge check-ins
     * block it. In strict mode a food already logged within [BINGE_CHECK_WINDOW] never reaches
     * the review screen; it just shows the same short toast strict fasting uses.
     */
    fun tryOpenLogReview(nutrients: FoodNutrients) {
        if (blockedByFasting()) return
        if (bingeCheckMode != BingeCheckMode.STRICT) {
            pendingNutrients = nutrients
            return
        }
        scope.launch {
            if (manager.countLogsOf(nutrients.foodItem, Instant.now(), BINGE_CHECK_WINDOW) > 0) {
                showBingeStrictToast()
            } else {
                pendingNutrients = nutrients
            }
        }
    }

    val currentTotals by produceState(initialValue = emptyMap<Metric, Float>(), goals, ketoMode, manager) {
        suspend fun update() {
            val dashboard = manager.readDashboard(goals, ketoMode, 0)
            value = dashboard.associateBy({ it.metric }, { it.spark.lastOrNull() ?: 0f })
        }
        update()
        manager.changes.collect { update() }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        scope.launch {
            capturedBitmaps += withContext(Dispatchers.IO) {
                uris.mapNotNull { decodeDownsampledBitmap(currentContext, it) }
            }
            if (uris.isNotEmpty()) {
                isBatchMode = true
            }
        }
    }

    var analysisJob by remember { mutableStateOf<Job?>(null) }

    /** Closes the camera and discards any in-progress capture or analysis. */
    fun resetCamera() {
        val job = analysisJob
        val batch = capturedBitmaps
        job?.cancel()
        // An in-flight ML Kit Task can outlive cancellation of the awaiting coroutine.
        if (job != null) job.invokeOnCompletion { batch.forEach { it.recycle() } }
        else batch.forEach { it.recycle() }
        suggestion = null
        analysisJob = null
        isAnalyzing = false
        isCameraActive = false
        isTorchOn = false
        isCapturing = false
        isBatchMode = false
        edits = ScanEdits()
        capturedBitmaps = emptyList()
    }

    /** Closes the camera and history overlays and returns to Today, discarding any capture. */
    fun clearCapture() {
        isHistoryActive = false
        historyQuery = ""
        resetCamera()
        pendingNutrients = null
        navController.popBackStack(Dest.TODAY.route, inclusive = false)
    }

    suspend fun logFood(nutrients: FoodNutrients, servingCount: Double, timestamp: Instant) {
        // The window can open while the review dialog is up; the write is the last gate.
        if (blockedByFasting()) {
            pendingNutrients = null
            return
        }
        if (savingFood) return
        savingFood = true
        val logId = UUID.randomUUID()
        try {
            // Never rely on a stale dashboard total or a review opened before a sync.
            val meal = MealEnergy(timestamp, (nutrients.calories * servingCount).coerceAtLeast(0.0))
            val result = calorieFasting.logIfAllowed(meal) {
                manager.writeNutrition(nutrients, servingCount, timestamp, logId)
            }
            if (result != CalorieFast.Open) {
                blockedByFasting(result)
                return
            }
            pendingNutrients = null
            // A re-log from History is done once it's written: show it landing on Today rather
            // than leaving the user in the list. Only on success, so a failed write can be retried.
            if (isHistoryActive) clearCapture()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("MainNav", "Failed to log food", e)
            reportHealthWriteFailure(
                currentContext, e, R.string.failed_to_log_food, onManagePermissions
            )
            return
        } finally {
            savingFood = false
        }
        // Keep the two writes independent. Tabletka failures must never invite a second food log.
        CaffeineLog.from(logId, nutrients, servingCount, timestamp)?.let(caffeine::foodSaved)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted && !blockedByFasting()) {
            isCameraActive = true
            // Only the mode it opens in: the single-shot button still takes a lone photo.
            if (alwaysBatch) isBatchMode = true
        }
    }

    val aiConfig by settingsRepo.aiConfig.collectAsStateWithLifecycle(initialValue = null)
    val aiProviderId = aiConfig?.provider
    val aiModel = aiConfig?.model.orEmpty()
    // A barcode describes one product. Never silently replace a photo batch or typed meal.
    val liveScan = canStartLog && isCameraActive && !isHistoryActive &&
        !isAnalyzing && !isCapturing && capturedBitmaps.isEmpty() && pendingNutrients == null
    val product = suggestion.takeIf { liveScan }
    val foodDetails = edits.display(product)
    val labelPreview = remember(product, foodDetails) {
        product?.takeIf { it.food.source == FoodSource.LABEL }?.withDetails(foodDetails)?.food
    }
    LaunchedEffect(labelPreview != null) {
        if (labelPreview != null) cameraFocus.clearFocus() else labelBounds = null
    }
    LaunchedEffect(pendingNutrients) {
        if (pendingNutrients == null) reviewOrigin = null
    }

    suspend fun analyzePhotos(photos: List<Bitmap>, selected: ScannedFood? = null) {
        val config = aiConfig
        // Capture the source before analysis removes the camera and its toolbar.
        val origin = when (selected?.food?.source) {
            FoodSource.LABEL -> labelBounds
            FoodSource.OPEN_FOOD_FACTS -> itemBounds
            else -> null
        }
        val coordinator = FoodAnalysisCoordinator({ config?.analyzer() }, appContext.getString(R.string.scan_label_name))
        val localPhotos = photos.filter { it !in capturedBitmaps }
        isAnalyzing = true
        try {
            if (blockedByFasting()) {
                isAnalyzing = false
                isCapturing = false
                analysisJob = null
                return
            }
            val result = coordinator.analyze(photos, edits.display(selected), selected)
            isAnalyzing = false
            isCapturing = false
            analysisJob = null
            result
                .onSuccess { nutrients ->
                    if (blockedByFasting()) return@onSuccess
                    // Check before resetCamera cancels this job, which would stop countLogsOf.
                    val blocked = bingeCheckMode == BingeCheckMode.STRICT &&
                        manager.countLogsOf(nutrients.foodItem, Instant.now(), BINGE_CHECK_WINDOW) > 0
                    resetCamera()
                    if (blocked) showBingeStrictToast() else {
                        reviewOrigin = origin
                        pendingNutrients = nutrients
                    }
                }
                .onFailure { error ->
                    val message = error.localizedMessage.orEmpty()
                    val toastMsg = when {
                        error is NoUsableLabel -> appContext.getString(R.string.scan_no_ai)
                        error is GeminiQuotaException -> appContext.getString(R.string.gemini_quota_reached)
                        error is ProviderQuotaException -> appContext.getString(R.string.provider_quota_reached)
                        error.geminiErrorKind() == GeminiErrorKind.BUSY -> appContext.getString(R.string.gemini_model_busy)
                        message.isBlank() || message.contains("No response", ignoreCase = true) ->
                            appContext.getString(
                                if (aiProviderId == AiProviders.PROVIDER_GEMINI) R.string.no_response_from_gemini
                                else R.string.ai_no_response,
                            )
                        else -> appContext.getString(R.string.analysis_failed, message)
                    }
                    Toast.makeText(currentContext, toastMsg, Toast.LENGTH_LONG).show()
                }
        } finally {
            // Runs on success, failure and cancellation alike; CancellationException still
            // propagates (finally does not swallow it). Batch photos are filtered out above.
            localPhotos.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    /**
     * Opens [metric]'s detail: in the pane beside the list when there is one, else on its own
     * screen. [offset] pins the day (Insights always shows today); null follows the dashboard's.
     */
    fun openMetric(metric: Metric, offset: Int? = null) {
        if (split != null) {
            selectedMetricKey = metric.key
        } else {
            navController.navigate("detail/${metric.key}" + (offset?.let { "?offset=$it" } ?: ""))
        }
    }

    // Unfolding (or widening the window) with a detail open: fold it back into the pane beside
    // the list it was opened from, so the screen doesn't stay a lone detail with room to spare.
    LaunchedEffect(split != null, currentRoute) {
        if (split == null || currentRoute?.startsWith("detail/") != true) return@LaunchedEffect
        backStack?.arguments?.getString("metricKey")?.let { selectedMetricKey = it }
        navController.popBackStack()
    }

    val bottomBarHeight = 120.dp
    val bottomBarHeightPx = with(LocalDensity.current) { bottomBarHeight.roundToPx().toFloat() }
    val bottomBarOffsetHeightPx = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(currentRoute, isHistoryActive) {
        bottomBarOffsetHeightPx.floatValue = 0f
    }

    val nestedScrollConnection = remember(isCameraActive, isHistoryActive, detailPaneTouched) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (isCameraActive && !isHistoryActive) return Offset.Zero
                if (detailPaneTouched) return Offset.Zero
                val delta = available.y
                val newOffset = bottomBarOffsetHeightPx.floatValue + delta
                bottomBarOffsetHeightPx.floatValue = newOffset.coerceIn(-bottomBarHeightPx, 0f)
                return super.onPreScroll(available, source)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (isCameraActive && !isHistoryActive) return super.onPostFling(consumed, available)
                bottomBarOffsetHeightPx.floatValue = 0f
                return super.onPostFling(consumed, available)
            }
        }
    }

    // A cold-start shortcut or share must wait for the first Health Connect check.
    LaunchedEffect(sharedImageUris, calorieFast != null) {
        if (calorieFast == null) return@LaunchedEffect
        sharedImageUris?.let { uris ->
            if (blockedByFasting()) {
                onSharedImagesConsumed()
                return@let
            }
            isCameraActive = true
            isBatchMode = true
            capturedBitmaps += withContext(Dispatchers.IO) {
                uris.mapNotNull { decodeDownsampledBitmap(currentContext, it) }
            }
            onSharedImagesConsumed()
        }
    }

    fun showFastingSettings() {
        navController.navigate("settings?scrollTo=fasting") {
            // A fresh entry repeats the scroll even if the user scrolled away after a prior tap.
            val current = navController.currentDestination
            if (current != null && current.route?.startsWith(Dest.SETTINGS.route) == true) {
                popUpTo(current.id) { inclusive = true }
            }
        }
    }

    LaunchedEffect(deepLinkMetric, openFastingSettings) {
        if (openFastingSettings) {
            showFastingSettings()
            onDeepLinkConsumed()
            return@LaunchedEffect
        }
        val metric = deepLinkMetric?.let { Metric.fromKey(it) }
        if (metric != null) {
            val isGranted = manager.permissionFor(metric) in granted
            if (isGranted) {
                if (split != null) navController.popBackStack(Dest.TODAY.route, inclusive = false)
                openMetric(metric)
            } else {
                onManagePermissions()
            }
            onDeepLinkConsumed()
        }
    }

    LaunchedEffect(launchLog, calorieFast != null) {
        if (calorieFast == null) return@LaunchedEffect
        if (launchLog) {
            if (!blockedByFasting()) cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            onLogConsumed()
        }
    }

    val rootBlur by animateDpAsState(
        targetValue = if (isCameraActive || isAnalyzing || pendingNutrients != null) 16.dp else 0.dp,
        animationSpec = if (!isCameraActive && !isAnalyzing && pendingNutrients == null) tween(0) else spring(),
        label = "root_blur"
    )

    val cameraBlur by animateDpAsState(
        targetValue = if (isAnalyzing || pendingNutrients != null) 16.dp else 0.dp,
        animationSpec = if (!isAnalyzing && pendingNutrients == null) tween(0) else spring(),
        label = "camera_blur"
    )

    // The share of the window the bar (and the camera and History it opens into) spans: all of
    // it, or the list's pane on a split screen. Animated, so switching to Settings, which has
    // no split, glides the bar back to the middle rather than jumping it there.
    val barFraction by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (sideBySide != null && onSplitRoute) {
            sideBySide.start / (sideBySide.start + sideBySide.gap + sideBySide.end)
        } else 1f,
        animationSpec = ExpressiveSprings.defaultSpatial(),
        label = "bar_fraction",
    )

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(caffeine.messages) },
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(nestedScrollConnection),
        bottomBar = {
            if (showBar) {
                val animatedOffset by animateIntAsState(
                    targetValue = bottomBarOffsetHeightPx.floatValue.roundToInt(),
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "bottom_bar_offset"
                )

                Box(
                    modifier = Modifier
                        .offset { IntOffset(x = 0, y = -animatedOffset) }
                        .fillMaxWidth(barFraction)
                ) {
                    ExpressiveNavigationBar(
                        navController = navController,
                        destinations = topLevel,
                        predictiveBackState = pbState,
                        dateOffset = dashboardDateOffset,
                        netCarbs = ketoMode,
                        canLog = canStartLog && !isAnalyzing,
                        hasSuggestion = product != null,
                        labelPreview = labelPreview,
                        onDismissLabel = { suggestion = null },
                        onLabelBounds = { labelBounds = it },
                        onDetailsBounds = { scanGlow.details = it },
                        isCameraMode = isCameraActive && !isAnalyzing,
                        isBatchMode = isBatchMode,
                        capturedBitmaps = capturedBitmaps,
                        foodDetails = foodDetails,
                        onFoodDetailsChange = { edits = edits.edit(foodDetails, it) },
                        onSelectGallery = { if (!blockedByFasting()) galleryLauncher.launch("image/*") },
                        onToggleTorch = { isTorchOn = !isTorchOn },
                        onCapture = {
                            isTorchOn = false
                            if (isCapturing || isAnalyzing) return@ExpressiveNavigationBar
                            if (product != null) {
                                analysisJob = scope.launch { analyzePhotos(emptyList(), product) }
                            } else {
                                isBatchMode = false
                                isCapturing = true
                            }
                        },
                        onCaptureBatch = {
                            if (!isBatchMode) {
                                isBatchMode = true
                            } else {
                                isCapturing = true
                            }
                        },
                        onFinishBatch = {
                            if (isCapturing || isAnalyzing) return@ExpressiveNavigationBar
                            isTorchOn = false
                            // The analysis spinner lives in the camera overlay, which History hides.
                            isHistoryActive = false
                            analysisJob = scope.launch { analyzePhotos(capturedBitmaps, product) }
                        },
                        onLogClick = {
                            if (!blockedByFasting()) cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        isHistorySelected = isHistoryActive,
                        historyQuery = historyQuery,
                        onHistoryQueryChange = { historyQuery = it },
                        onHistoryClick = {
                            isHistoryActive = !isHistoryActive
                        },
                        onNavigate = { dest ->
                            if (isCameraActive) clearCapture()
                            isHistoryActive = false
                            if (dest == Dest.TODAY) {
                                if (currentRoute == Dest.TODAY.route) {
                                    todayClickCount++
                                    bottomBarOffsetHeightPx.floatValue = 0f
                                } else {
                                    // Use popBackStack for consistent return to the root 'Today' screen.
                                    // This handles detail screens and settings regardless of parameters.
                                    navController.popBackStack(Dest.TODAY.route, inclusive = false)
                                }
                            } else if (
                                currentRoute?.startsWith("detail/") == true &&
                                navController.previousBackStackEntry?.destination?.route == dest.route
                            ) {
                                // A detail opened from this tab: go back to it rather than
                                // restoring a saved stack that still has the detail on top.
                                navController.popBackStack()
                            } else {
                                navController.navigate(dest.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        }
                    )
                }
            }
        },
    ) { inner ->
        Box(modifier = Modifier.fillMaxSize()) {
          // Tiles fly open into their details on phones (see MetricFlyIn.kt). The blur sits on
          // this layout rather than the NavHost so a tile mid-flight, drawn in its overlay, blurs too.
          SharedTransitionLayout(Modifier.fillMaxSize().blur(rootBlur * (1f - pbState.progress))) {
           CompositionLocalProvider(LocalFlyInScope provides this.takeIf { split == null }) {
            NavHost(
                navController = navController,
                startDestination = Dest.TODAY.route,
                // Keep all specs on the host. A destination's enter/exit overrides also
                // become its default pop specs, which can bring back the push mid-gesture.
                enterTransition = {
                    when {
                        isOpeningMetric() && split == null -> flyDetailEnter()
                        isOpeningCard() -> pushEnterCard()
                        else -> fadeIn(tween(200))
                    }
                },
                exitTransition = {
                    val from = initialState.destination.route?.substringBefore('?')
                    val fromList = from == Dest.TODAY.route || from == Dest.INSIGHTS.route
                    when {
                        fromList && isOpeningMetric() && split == null -> flyListExit()
                        (fromList || from == Dest.SETTINGS.route) && isOpeningCard() -> pushExitUnder()
                        else -> fadeOut(tween(200))
                    }
                },
                popEnterTransition = { backEnter() },
                popExitTransition = { backExit() },
                predictivePopEnterTransition = { backEnter() },
                predictivePopExitTransition = { edge -> backExit(edge) },
                modifier = Modifier.fillMaxSize(),
            ) {
                composable(
                    Dest.TODAY.route,
                ) {
                  CompositionLocalProvider(
                    LocalFlyInDestination provides this,
                    LocalFlyInOrigin provides Dest.TODAY.route,
                  ) {
                    SplitWithDetail(
                      split = split,
                      onTouch = { detailPaneTouched = it },
                      detail = {
                          MetricDetailPane(
                              manager, goalsRepo, settingsRepo, selectedMetric, dashboardDateOffset,
                              onReLog = { tryOpenLogReview(it) },
                              onManagePermissions = onManagePermissions,
                              // The pane follows the dashboard's day, so moving that moves both.
                              onOpenDay = { requestedDay = it },
                          )
                      },
                    ) {
                      DashboardScreen(
                          manager = manager,
                          goalsRepo = goalsRepo,
                          settingsRepo = settingsRepo,
                          granted = granted,
                          // Stacked, the bar floats over the bottom (detail) pane, not this one.
                          bottomInset = if (split?.stacked == true) 0.dp else inner.calculateBottomPadding(),
                          todayClickCount = todayClickCount,
                          requestedDay = requestedDay,
                          onRequestedDayHandled = { requestedDay = null },
                          selectedMetric = selectedMetric.takeIf { split != null },
                          roomy = split != null,
                          onOpenMetric = { metric, _ -> openMetric(metric) },
                          onTimerClick = ::showFastingSettings,
                          activeFast = activeFast,
                          onManagePermissions = onManagePermissions,
                          onDateChanged = {
                              dashboardDateOffset = it
                              bottomBarOffsetHeightPx.floatValue = 0f
                          }
                      )
                    }
                  }
                }

                composable(
                    Dest.INSIGHTS.route,
                ) {
                  CompositionLocalProvider(
                    LocalFlyInDestination provides this,
                    LocalFlyInOrigin provides Dest.INSIGHTS.route,
                  ) {
                    SplitWithDetail(
                      split = split,
                      onTouch = { detailPaneTouched = it },
                      detail = {
                          MetricDetailPane(
                              manager, goalsRepo, settingsRepo, selectedMetric, dateOffset = 0,
                              onReLog = { tryOpenLogReview(it) },
                              onManagePermissions = onManagePermissions,
                          )
                      },
                    ) {
                      InsightsScreen(
                          manager = manager,
                          goalsRepo = goalsRepo,
                          settingsRepo = settingsRepo,
                          bottomInset = if (split?.stacked == true) 0.dp else inner.calculateBottomPadding(),
                          // Insights always reflects today, so pin the detail view to today
                          // rather than whichever day the Dashboard was last showing.
                          onOpenMetric = { metric -> openMetric(metric, offset = 0) },
                          onBack = { navController.popBackStack() },
                          selectedMetric = selectedMetric.takeIf { split != null },
                      )
                    }
                  }
                }

                composable(
                    Dest.SETTINGS.route + "?scrollTo={scrollTo}",
                    arguments = listOf(navArgument("scrollTo") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }),
                ) { entry ->
                    SettingsScreen(
                        fastingLimit = fastSnapshot?.automaticLimit,
                        settingsRepo = settingsRepo,
                        bottomInset = inner.calculateBottomPadding(),
                        onManagePermissions = onManagePermissions,
                        onEditGoals = { navController.navigate("goals") },
                        onBack = { navController.popBackStack() },
                        scrollTo = entry.arguments?.getString("scrollTo")
                    )
                }

                composable(
                    "goals",
                ) {
                    ScreenCard {
                        val goals by goalsRepo.goals.collectAsStateWithLifecycle(initialValue = null)
                        val weightGoalStartKg by goalsRepo.weightGoalStartKg.collectAsStateWithLifecycle(initialValue = null)
                        goals?.let { initial ->
                            GoalSetupScreen(
                                initial = initial,
                                editing = true,
                                netCarbMode = ketoMode,
                                weightUnit = weightUnit,
                                initialWeightStartKg = weightGoalStartKg,
                                onSave = { values, startKg ->
                                    scope.launch {
                                        goalsRepo.setGoals(values, weightStartKg = startKg, updateWeightStart = true)
                                        // Also clears the "using default targets" prompt if setup was skipped.
                                        settingsRepo.finishGoalSetup(deferred = false)
                                    }
                                    navController.popBackStack()
                                },
                                onSkip = { navController.popBackStack() },
                            )
                        }
                    }
                }

                composable(
                    "detail/{metricKey}?offset={offset}",
                    arguments = listOf(
                        navArgument("metricKey") { type = NavType.StringType },
                        // Optional day override; absent means follow the Dashboard's selected day.
                        navArgument("offset") { type = NavType.IntType; defaultValue = -1 },
                    ),
                ) { entry ->
                    val key = entry.arguments?.getString("metricKey") ?: ""
                    val metric = Metric.fromKey(key) ?: Metric.TOTAL_CALORIES
                    // Match the opening tile only on the list the user came from.
                    val origin = remember(entry) {
                        navController.previousBackStackEntry?.destination?.route ?: Dest.TODAY.route
                    }
                  CompositionLocalProvider(
                    LocalFlyInDestination provides this,
                    LocalFlyInOrigin provides origin,
                  ) {
                   // Opaque, so the list behind doesn't show through while it flies open.
                   Box(Modifier.fillMaxSize().metricFlyIn(metric, RoundedCornerShape(16.dp), isDetail = true)) {
                    ScreenCard {
                        val offsetArg = entry.arguments?.getInt("offset") ?: -1
                        DetailScreen(
                            manager = manager,
                            goalsRepo = goalsRepo,
                            settingsRepo = settingsRepo,
                            metric = metric,
                            dateOffset = if (offsetArg >= 0) offsetArg else dashboardDateOffset,
                            onReLog = { tryOpenLogReview(it) },
                            onManagePermissions = onManagePermissions,
                            // Swap this detail for the picked day's, and move the dashboard to
                            // that day too, so going back lands on the day being looked at.
                            onOpenDay = { day ->
                                requestedDay = day
                                navController.navigate("detail/${metric.key}?offset=$day") {
                                    popUpTo(entry.destination.id) { inclusive = true }
                                }
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }
                   }
                  }
                }
            }
           }
          }

            // Register after the NavHost so an overlay always gets the gesture first,
            // including when it was opened above a nested destination.
            var restoreOverlay by remember { mutableStateOf<Job?>(null) }
            PredictiveBackHandler(enabled = overlayOpen) { progress ->
                restoreOverlay?.cancel()
                pbState.isSwipeActive = true
                try {
                    progress.collect { event ->
                        pbState.edge = event.swipeEdge
                        pbState.progress = event.progress
                    }
                    clearCapture()
                } catch (cancelled: CancellationException) {
                    // Gesture cancellation may cancel the handler coroutine itself.
                    restoreOverlay = scope.launch {
                        animate(pbState.progress, 0f, animationSpec = tween(120)) { value, _ ->
                            pbState.progress = value
                        }
                        pbState.isSwipeActive = false
                    }
                    throw cancelled
                }
            }

            // Interaction Shield for blurred background
            if (rootBlur > 0.dp) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures { /* Block interactions */ }
                        }
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = isCameraActive && !isHistoryActive && pendingNutrients == null,
                enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                        slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { (it * 0.4f).toInt() } +
                        scaleIn(spring(stiffness = Spring.StiffnessMediumLow), initialScale = 0f, transformOrigin = TransformOrigin(0.5f, 0.9f)),
                exit = if (!overlayOpen) backExit() else fadeOut(spring(stiffness = Spring.StiffnessMediumLow)) +
                        slideOutVertically(spring(stiffness = Spring.StiffnessMediumLow)) { (it * 0.4f).toInt() } +
                        scaleOut(spring(stiffness = Spring.StiffnessMediumLow), targetScale = 0f, transformOrigin = TransformOrigin(0.5f, 0.9f))
            ) {
                // resetCamera() drops batch mode the moment the camera closes, while this overlay
                // is still animating out. Hold the last open value so the gallery scallop leaves
                // with the flashlight instead of vanishing before the exit plays.
                val exiting = transition.targetState == EnterExitState.PostExit
                var heldBatchMode by remember { mutableStateOf(isBatchMode) }
                SideEffect { if (!exiting) heldBatchMode = isBatchMode }
                val showGallery = if (exiting) heldBatchMode else isBatchMode
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(barFraction)
                        .padding(
                            top = inner.calculateTopPadding(),
                            // Track the bar's real height so the viewfinder moves up with it
                            // when the keyboard lifts the bar in batch mode.
                            bottom = maxOf(bottomBarHeight, inner.calculateBottomPadding())
                        )
                        // Retain the release position while the remaining opacity fades out.
                        .overlayBack(remember { pbState }),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = isAnalyzing,
                        transitionSpec = {
                            if (targetState) {
                                (fadeIn(animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)) +
                                 scaleIn(initialScale = 0.5f, animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)))
                                    .togetherWith(
                                        fadeOut(animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)) +
                                        scaleOut(targetScale = 0.4f, animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow))
                                    )
                                    .using(SizeTransform(clip = false) { _, _ ->
                                        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
                                    })
                            } else {
                                (fadeIn(animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)) +
                                 scaleIn(initialScale = 0.8f, animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)))
                                    .togetherWith(
                                        fadeOut(animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)) +
                                        scaleOut(targetScale = 0.8f, animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow))
                                    )
                                    .using(SizeTransform(clip = false) { _, _ ->
                                        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                                    })
                            }
                        },
                        label = "camera_to_analyzing"
                    ) { analyzing ->
                        if (analyzing) {
                            MorphingLoadingIndicator(
                                modifier = Modifier.size(200.dp),
                            )
                        } else {
                            Box {
                                CameraPreview(
                                    barcodeClient = barcodeClient,
                                    scanGlow = scanGlow,
                                    liveScan = liveScan,
                                    scanBarcodes = barcodeLookup,
                                    onSuggestion = {
                                        if (it == null) itemBounds = null
                                        suggestion = it
                                    },
                                    onItemBounds = { itemBounds = it },
                                    modifier = Modifier.blur(cameraBlur),
                                    isCapturing = isCapturing,
                                    isBatchMode = isBatchMode,
                                    isTorchOn = isTorchOn,
                                    onToggleTorch = { isTorchOn = !isTorchOn },
                                    // Batch mode's toolbar slot went to History; the gallery
                                    // moved into the viewfinder, beside the flashlight.
                                    showGallery = showGallery,
                                    onSelectGallery = { if (!blockedByFasting()) galleryLauncher.launch("image/*") },
                                    onCaptureFailed = { isCapturing = false },
                                    onImageCaptured = { imageProxy ->
                                        if (!isCameraActive || !isCapturing) {
                                            imageProxy.close()
                                            return@CameraPreview
                                        }
                                        // Snapshot the mode: closing the camera while this shot
                                        // processes must drop it, not analyze it as a single.
                                        val batchShot = isBatchMode
                                        if (!batchShot) {
                                            isAnalyzing = true
                                        }
                                        analysisJob = scope.launch(Dispatchers.Default) {
                                            val rotation = imageProxy.imageInfo.rotationDegrees
                                            val bitmap = imageProxy.use { it.toBitmap() }

                                            val rotatedBitmap = if (rotation != 0) {
                                                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                                                val rotated = Bitmap.createBitmap(
                                                    bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true
                                                )
                                                if (rotated != bitmap) bitmap.recycle()
                                                rotated
                                            } else {
                                                bitmap
                                            }

                                            withContext(Dispatchers.Main) {
                                                if (batchShot) {
                                                    if (isBatchMode) capturedBitmaps += rotatedBitmap
                                                    else rotatedBitmap.recycle()
                                                    isCapturing = false
                                                } else {
                                                    analyzePhotos(listOf(rotatedBitmap))
                                                }
                                            }
                                        }
                                    }
                                )
                                if (cameraBlur > 0.dp) {
                                    Box(
                                        Modifier
                                            .matchParentSize()
                                            .pointerInput(Unit) {
                                                detectTapGestures { /* Block interactions */ }
                                            }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = isHistoryActive,
                enter = fadeIn() + scaleIn(initialScale = 0.95f),
                exit = if (!overlayOpen) backExit() else fadeOut() + scaleOut(targetScale = 0.95f),
                modifier = Modifier.fillMaxHeight().fillMaxWidth(barFraction),
            ) {
                HistoryScreen(
                    modifier = Modifier.overlayBack(remember { pbState }),
                    manager = manager,
                    settingsRepo = settingsRepo,
                    bottomInset = inner.calculateBottomPadding(),
                    query = historyQuery,
                    onItemSelected = { item ->
                        tryOpenLogReview(item.nutrients)
                    },
                    onBack = { clearCapture() }
                )
            }

            pendingNutrients?.let { nutrients ->
                FoodReviewDialog(
                    nutrients = nutrients,
                    expansionOrigin = reviewOrigin,
                    // The guess header names whoever did the guessing: the model the provider
                    // actually served (which may differ from the alias/variant chosen in
                    // Settings), falling back to the configured provider/model.
                    estimateAuthor = nutrients.servedModel?.takeIf { it.isNotBlank() }
                        ?: if (aiProviderId == AiProviders.PROVIDER_GEMINI) "Gemini" else aiModel.trim(),
                    onDismiss = { pendingNutrients = null },
                    judgementalMode = judgementalMode,
                    gramIncrementEnabled = gramIncrementEnabled,
                    gramIncrement = gramIncrement,
                    currentTotals = currentTotals,
                    goals = goals,
                    netCarbs = ketoMode,
                    onLog = { nuts, count, timestamp ->
                        scope.launch {
                            val mode = bingeCheckMode
                            val priorLogs = if (mode != BingeCheckMode.OFF) {
                                manager.countLogsOf(nuts.foodItem, timestamp, BINGE_CHECK_WINDOW)
                            } else 0
                            // The review might have been dismissed or saved while HC counted.
                            if (pendingNutrients !== nutrients || bingeCheck != null || savingFood) return@launch
                            if (priorLogs > 0) {
                                if (mode == BingeCheckMode.STRICT) {
                                    showBingeStrictToast()
                                } else {
                                    bingeCheck = BingeCheck(nuts, count, timestamp, priorLogs)
                                }
                            } else {
                                logFood(nuts, count, timestamp)
                            }
                        }
                    }
                )
            }

            caffeine.pending?.let { CaffeinePrompt(it, caffeine::respond) }

            bingeCheck?.let { check ->
                BingeCheckDialog(
                    foodName = check.nutrients.foodItem,
                    priorLogs = check.priorLogs,
                    onLog = {
                        bingeCheck = null
                        scope.launch { logFood(check.nutrients, check.servingCount, check.timestamp) }
                    },
                    onHoldOff = {
                        bingeCheck = null
                        pendingNutrients = null
                    },
                    onDismiss = { bingeCheck = null }
                )
            }
        }
    }
    if (product != null && (isBatchMode || labelPreview != null)) ScanGlowOverlay(scanGlow)
}
}

/**
 * [list] alone on a phone, or beside a [detail] pane on a split screen. Reports which pane each
 * touch (or mouse wheel) starts in through [onTouch]: true for the detail.
 */
@Composable
private fun SplitWithDetail(
    split: xyz.draumaz.sustenance.ui.components.PaneSplit?,
    onTouch: (inDetail: Boolean) -> Unit,
    detail: @Composable () -> Unit,
    list: @Composable () -> Unit,
) {
    if (split == null) {
        list()
        return
    }
    Panes(
        split = split,
        // Margins on the window's outer edges (and the top, unless the pane starts below a
        // hinge): the gap between the panes already has each screen's own 16dp on both sides.
        start = {
            Box(
                Modifier.fillMaxSize()
                    .padding(start = PaneMargin, top = PaneMargin, end = if (split.stacked) PaneMargin else 0.dp)
                    .onPointerStart { onTouch(false) }
            ) { list() }
        },
        end = {
            Box(
                Modifier.fillMaxSize()
                    .padding(
                        start = if (split.stacked) PaneMargin else 0.dp,
                        top = if (split.stacked) 0.dp else PaneMargin,
                        end = PaneMargin,
                    )
                    .onPointerStart { onTouch(true) }
            ) { detail() }
        },
    )
}

/** Calls [onStart] as a press or wheel scroll begins anywhere within, without consuming it. */
private fun Modifier.onPointerStart(onStart: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press || event.type == PointerEventType.Scroll) onStart()
        }
    }
}

/**
 * The detail pane: [metric]'s detail for the day [dateOffset] days back, crossfading as another
 * tile is picked. No back arrow: the list it belongs to is right beside it.
 */
@Composable
private fun MetricDetailPane(
    manager: HealthConnectManager,
    goalsRepo: GoalsRepository,
    settingsRepo: SettingsRepository,
    metric: Metric,
    dateOffset: Int,
    onReLog: (FoodNutrients) -> Unit,
    onManagePermissions: () -> Unit,
    onOpenDay: ((Int) -> Unit)? = null,
) {
    // Keep the current detail on screen until the tapped one has its data, so the pane goes
    // straight from one filled detail to the next instead of through a spinner and a pop-in.
    // The view model made here is the one DetailScreen gets: same owner, same key.
    val requested = metric to dateOffset
    var shown by remember { mutableStateOf(requested) }
    val incoming: DetailViewModel = viewModel(
        key = "${metric.key}_$dateOffset",
        factory = DetailViewModel.factory(manager, goalsRepo, settingsRepo, metric, dateOffset),
    )
    LaunchedEffect(requested) {
        if (requested == shown) return@LaunchedEffect
        // A slow Health Connect read still switches soon, to the spinner, so a tap never
        // feels ignored.
        withTimeoutOrNull(DetailHoldMillis) { incoming.detail.first { it != null } }
        shown = requested
    }
    val slide = with(LocalDensity.current) { DetailSlide.roundToPx() }
    AnimatedContent(
        targetState = shown,
        transitionSpec = {
            // From below for a metric further down the dashboard (or a later day, which comes
            // up as the pull to the previous one comes down), from above for the reverse.
            val (fromMetric, fromDay) = initialState
            val (toMetric, toDay) = targetState
            val down = if (toMetric != fromMetric) toMetric.ordinal > fromMetric.ordinal else toDay < fromDay
            val dir = if (down) 1 else -1
            // Material's fade through: the old detail is gone before the new one starts to
            // appear, so two details' charts and numbers never show misaligned on top of each
            // other, and the new one fades in over its slide so it's opaque as it lands.
            (fadeIn(tween(DetailFadeInMillis, delayMillis = DetailFadeOutMillis, easing = LinearOutSlowInEasing)) +
                slideInVertically(spring(DetailSwapDamping, DetailSwapStiffness)) { dir * slide })
                .togetherWith(fadeOut(tween(DetailFadeOutMillis, easing = FastOutLinearInEasing)))
        },
        label = "detail_pane",
    ) { (shownMetric, shownDay) ->
        DetailScreen(
            manager = manager,
            goalsRepo = goalsRepo,
            settingsRepo = settingsRepo,
            metric = shownMetric,
            dateOffset = shownDay,
            onReLog = onReLog,
            onManagePermissions = onManagePermissions,
            onOpenDay = onOpenDay,
            onBack = null,
        )
    }
}

/** The longest the pane keeps the previous detail while the next one loads. */
private const val DetailHoldMillis = 600L

/** How far a detail travels as it swaps in: enough to read as direction, not as a page turn. */
private val DetailSlide = 32.dp

/** The incoming detail's slide: no overshoot, settled in about a quarter second. */
private const val DetailSwapDamping = 1f
private const val DetailSwapStiffness = 700f

/** Fade-through timings (Material's 90 out, then 210 in). */
private const val DetailFadeOutMillis = 90
private const val DetailFadeInMillis = 210
