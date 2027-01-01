@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package xyz.draumaz.sustenance.ui.dashboard

import xyz.draumaz.sustenance.ui.components.ProgressTile
import androidx.compose.foundation.layout.BoxWithConstraints
import android.view.HapticFeedbackConstants
import android.os.Build
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.Job
import androidx.compose.foundation.background
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.minutes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import xyz.draumaz.sustenance.data.CalorieFast
import xyz.draumaz.sustenance.ui.formatFastEnd
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.res.stringResource
import xyz.draumaz.sustenance.BuildConfig
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.data.HealthConnectManager
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.GoalsRepository
import xyz.draumaz.sustenance.data.MetricSummary
import xyz.draumaz.sustenance.ui.DashboardViewModel
import xyz.draumaz.sustenance.ui.components.MetricCard
import xyz.draumaz.sustenance.ui.components.GlassDefaults
import xyz.draumaz.sustenance.ui.components.GlassSupported
import xyz.draumaz.sustenance.ui.components.glassIfSupported
import xyz.draumaz.sustenance.ui.components.glassOr
import xyz.draumaz.sustenance.ui.components.ReadableGutter
import xyz.draumaz.sustenance.ui.components.ExpressiveSprings
import xyz.draumaz.sustenance.ui.components.PreviousDayPullIndicator
import java.time.LocalDate
import java.time.LocalTime
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.ui.platform.LocalConfiguration
import android.text.format.DateFormat
import xyz.draumaz.sustenance.data.FastingStretch
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DashboardScreen(
    manager: HealthConnectManager,
    goalsRepo: GoalsRepository,
    settingsRepo: xyz.draumaz.sustenance.data.SettingsRepository,
    granted: Set<String>,
    bottomInset: androidx.compose.ui.unit.Dp,
    todayClickCount: Int = 0,
    /**
     * A day to show, in days before today, asked for from outside (a day tapped in a detail's
     * records); [onRequestedDayHandled] clears it once shown, so it applies once.
     */
    requestedDay: Int? = null,
    onRequestedDayHandled: () -> Unit = {},
    onOpenMetric: (Metric, Int) -> Unit,
    onManagePermissions: () -> Unit,
    onTimerClick: () -> Unit = {},
    activeFast: CalorieFast.Active? = null,
    onDateChanged: (Int) -> Unit = {},
    /** The metric open in the detail pane beside the dashboard, on two-pane layouts. */
    selectedMetric: Metric? = null,
    /**
     * Tablet spacing: fixed gaps between sections and more room above the bar. The phone's
     * SpaceBetween only spreads leftover height, so sections touch once the list overflows.
     */
    roomy: Boolean = false,
) {
    val context = LocalContext.current
    val app = context.applicationContext as xyz.draumaz.sustenance.SustenanceApp
    val vm: DashboardViewModel = viewModel(factory = DashboardViewModel.factory(app, manager, goalsRepo, settingsRepo))
    val summariesMap by vm.summariesMap.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val dateOffset by vm.dateOffset.collectAsStateWithLifecycle()
    val lastLogTime by vm.lastLogTime.collectAsStateWithLifecycle()
    val lastLogTimerEnabled by vm.lastLogTimerEnabled.collectAsStateWithLifecycle()
    val longestFastingMap by vm.longestFastingMap.collectAsStateWithLifecycle()
    val fastingGoalHours by vm.fastingGoalHours.collectAsStateWithLifecycle()
    val fastingRule by settingsRepo.calorieFastRule.collectAsStateWithLifecycle(initialValue = null)
    var currentTime by remember { mutableStateOf(Instant.now()) }
    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(topAppBarState)
    val view = LocalView.current
    val pullToRefreshState = rememberPullToRefreshState()



    // Pull-up-to-view-previous-day: distance (px) the content has been pulled up. Commits on
    // release once past the threshold, like pull-to-refresh.
    val density = LocalDensity.current
    val pullThreshold = with(density) { PullThreshold.toPx() }
    // pullDistance offsets the content of pullDay only, so on commit the outgoing day keeps its
    // position and slides out from there instead of snapping back. indicatorPull drives the pill.
    var pullDistance by remember { mutableFloatStateOf(0f) }
    var pullDay by remember { mutableIntStateOf(0) }
    var indicatorPull by remember { mutableFloatStateOf(0f) }
    val pullArmed by remember { derivedStateOf { indicatorPull >= pullThreshold } }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var hapticTriggered by remember { mutableStateOf(value = false) }
    LaunchedEffect(pullToRefreshState.distanceFraction) {
        if (pullToRefreshState.distanceFraction >= 1f) {
            if (!hapticTriggered) {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                hapticTriggered = true
            }
        } else {
            hapticTriggered = false
        }
    }

    LaunchedEffect(dateOffset) {
        topAppBarState.heightOffset = 0f
        topAppBarState.contentOffset = 0f
        listState.scrollToItem(0)
        onDateChanged(dateOffset)
    }

    LaunchedEffect(todayClickCount) {
        if (todayClickCount > 0) {
            vm.resetOffset()
        }
    }

    LaunchedEffect(requestedDay) {
        requestedDay?.let {
            vm.setOffset(it)
            onRequestedDayHandled()
        }
    }

    val greeting = when (dateOffset) {
        0 -> if (BuildConfig.DEBUG) {
            BuildConfig.VERSION_NAME
        } else {
            when (LocalTime.now().hour) {
                in 0..11 -> stringResource(R.string.greeting_morning)
                in 12..16 -> stringResource(R.string.greeting_afternoon)
                else -> stringResource(R.string.greeting_evening)
            }
        }
        else -> dayLabel(dateOffset)
    }
    val previousDayLabel = dayLabel(dateOffset + 1)

    // Refresh when permissions change (e.g. Food just granted) or when returning to the app.
    androidx.compose.runtime.LaunchedEffect(granted, dateOffset) {
        vm.refresh(showIndicator = false)
    }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        while(true) {
            delay(1.minutes)
            currentTime = Instant.now()
        }
    }

    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        currentTime = Instant.now()
        vm.refresh(showIndicator = false)
        onPauseOrDispose { }
    }

    fun settlePull() {
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(indicatorPull, 0f, animationSpec = PullSettleSpec) { value, _ ->
                indicatorPull = value
                pullDistance = value
            }
        }
    }

    fun commitPull() {
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        vm.moveBack()
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(indicatorPull, 0f, animationSpec = PullSettleSpec) { value, _ -> indicatorPull = value }
        }
    }

    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (pullDay != dateOffset) {
                    // First drag on a newly shown day: start a fresh pull for it.
                    settleJob?.cancel()
                    pullDay = dateOffset
                    pullDistance = 0f
                    indicatorPull = 0f
                }
                val current = pullDistance
                val next = when {
                    // Dragging up with nothing left to scroll: pull the content up.
                    available.y < 0f && !listState.canScrollForward ->
                        (current - available.y * PullResistance).coerceAtMost(pullThreshold * 1.25f)
                    // Dragging back down: release the pull before the list scrolls.
                    available.y > 0f && current > 0f ->
                        (current - available.y * PullResistance).coerceAtLeast(0f)
                    else -> return Offset.Zero
                }
                settleJob?.cancel()
                pullDistance = next
                indicatorPull = next

                if (current < pullThreshold && next >= pullThreshold) {
                    view.performHapticFeedback(ThresholdActivateHaptic)
                } else if (current >= pullThreshold && next < pullThreshold) {
                    view.performHapticFeedback(ThresholdDeactivateHaptic)
                }
                if (next > pullThreshold * 0.25f) vm.preload(dateOffset + 1)

                val consumedY = if (available.y < 0f) available.y else (current - next) / PullResistance
                return Offset(0f, consumedY)
            }

            // The drag has ended (always dispatched, after its last scroll delta): commit if
            // armed, settle, and swallow the fling so it doesn't scroll the list.
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pullDay != dateOffset || pullDistance <= 0f) return Velocity.Zero
                if (pullDistance >= pullThreshold) commitPull() else settlePull()
                return available
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(nestedScrollConnection),
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = greeting,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 15.sp),
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Text(
                                text = stringResource(R.string.app_name),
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
                    ),
                    modifier = Modifier.zIndex(0f)
                )
            },
        ) { inner ->
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    currentTime = Instant.now()
                    vm.refresh()
                },
                state = pullToRefreshState,
                indicator = {
                    // Kestrel's pull-to-refresh indicator: the morphing expressive loading
                    // shape on its tonal container, positioned by the shared pull state.
                    PullToRefreshDefaults.LoadingIndicator(
                        state = pullToRefreshState,
                        isRefreshing = refreshing,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = inner.calculateTopPadding() + 12.dp)
                            .zIndex(2f),
                    )
                },
                modifier = Modifier.fillMaxSize()
            ) {
                Box(Modifier.fillMaxSize()) {
                    AnimatedContent(
                        targetState = dateOffset,
                        modifier = Modifier
                            .zIndex(1f),
                        transitionSpec = {
                            // Older days enter from below (the direction of the pull); returning
                            // toward today reverses it. Shared-axis Y with expressive springs.
                            val dir = if (targetState > initialState) 1 else -1
                            val slide = ExpressiveSprings.defaultSpatial(IntOffset.VisibilityThreshold)
                            val fade = ExpressiveSprings.defaultEffects<Float>()
                            (slideInVertically(slide) { dir * it / 5 } + fadeIn(fade)) togetherWith
                                (slideOutVertically(slide) { -dir * it / 5 } + fadeOut(fade))
                        },
                        label = "dashboard_day_transition"
                    ) { targetOffset ->
                            // Once a pulled day has finished sliding out, drop its leftover offset.
                            DisposableEffect(Unit) {
                                onDispose { if (pullDay == targetOffset) pullDistance = 0f }
                            }
                            val data = summariesMap[targetOffset]

                            val currentData = data ?: summariesMap[dateOffset] ?: summariesMap[0] ?: manager.initialSummaries()

                            // Burned and eaten share the half-width row; the balance, optional
                            // fasting timer, and weight sit as full-width bars beneath.
                            val energyMetrics = listOf(Metric.TOTAL_CALORIES, Metric.FOOD)
                            val balanceMetric = listOf(Metric.CALORIC_BALANCE)
                            val weightMetric = listOf(Metric.WEIGHT)
                            val microMetrics = listOf(Metric.SUGAR, Metric.SATURATED_FAT, Metric.SODIUM)

                            // Keep the balance card and historical targets independent of a manual fasting cap.
                            val energyGroup = currentData.filter { it.metric in energyMetrics }.map { summary ->
                                val goal = fastingRule?.foodCardGoal(targetOffset, summary.goal)
                                if (summary.metric == Metric.FOOD && goal != null && goal != summary.goal) {
                                    summary.copy(goal = goal)
                                } else summary
                            }
                            val balanceGroup = currentData.filter { it.metric in balanceMetric }
                            val weightGroup = currentData.filter { it.metric in weightMetric }
                            val microsGroup = microMetrics.mapNotNull { m -> currentData.find { it.metric == m } }
                            val macrosGroup = currentData.filter { it.metric !in (energyMetrics + balanceMetric + weightMetric + microMetrics) }

                            ReadableGutter { gutter ->
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                                    .graphicsLayer {
                                        translationY = if (targetOffset == pullDay) -pullDistance else 0f
                                    },
                                contentPadding = PaddingValues(
                                    start = 16.dp + gutter, end = 16.dp + gutter,
                                    top = inner.calculateTopPadding() + 6.dp,
                                    bottom = bottomInset + if (roomy) 20.dp else 14.dp,
                                ),
                                verticalArrangement = if (roomy) {
                                    Arrangement.spacedBy(10.dp)
                                } else {
                                    spaceBetweenWithMinGap(10.dp)
                                },
                            ) {
                                if (energyGroup.isNotEmpty() || balanceGroup.isNotEmpty() || lastLogTimerEnabled || (activeFast != null && targetOffset == 0) || weightGroup.isNotEmpty()) {
                                    item {
                                        MetricSection(
                                            title = stringResource(R.string.section_energy),
                                            items = energyGroup,
                                            columns = 2,
                                            onOpenMetric = { onOpenMetric(it, targetOffset) },
                                            onManagePermissions = onManagePermissions,
                                            selectedMetric = selectedMetric,
                                            bottomContent = {
                                                balanceGroup.forEach { summary ->
                                                    MetricCard(
                                                        summary = summary,
                                                        containerColor = tileContainer(),
                                                        selected = summary.metric == selectedMetric,
                                                        onClick = {
                                                            if (summary.granted) {
                                                                onOpenMetric(summary.metric, targetOffset)
                                                            } else {
                                                                onManagePermissions()
                                                            }
                                                        }
                                                    )
                                                }
                                                val fast = activeFast.takeIf { targetOffset == 0 }
                                                if (lastLogTimerEnabled || fast != null) {
                                                    TimerChip(
                                                        lastLogTime = if (targetOffset == 0) fast?.start ?: lastLogTime else null,
                                                        fastUntil = fast?.until,
                                                        stretch = if (targetOffset > 0) longestFastingMap[targetOffset] else null,
                                                        isToday = targetOffset == 0,
                                                        goalHours = fastingGoalHours,
                                                        currentTime = currentTime,
                                                        onClick = onTimerClick
                                                    )
                                                }
                                                weightGroup.forEach { summary ->
                                                    MetricCard(
                                                        summary = summary,
                                                        containerColor = tileContainer(),
                                                        selected = summary.metric == selectedMetric,
                                                        onClick = {
                                                            if (summary.granted) {
                                                                onOpenMetric(summary.metric, targetOffset)
                                                            } else {
                                                                onManagePermissions()
                                                            }
                                                        }
                                                    )
                                                }
                                            }
                                        )
                                    }
                                }
                                if (macrosGroup.isNotEmpty()) {
                                    item {
                                        MetricSection(
                                            title = stringResource(R.string.section_macros),
                                            items = macrosGroup,
                                            columns = 2,
                                            onOpenMetric = { onOpenMetric(it, targetOffset) },
                                            onManagePermissions = onManagePermissions,
                                            selectedMetric = selectedMetric
                                        )
                                    }
                                }
                                if (microsGroup.isNotEmpty()) {
                                    item {
                                        MetricSection(
                                            title = stringResource(R.string.section_micros),
                                            items = microsGroup,
                                            columns = 1,
                                            onOpenMetric = { onOpenMetric(it, targetOffset) },
                                            onManagePermissions = onManagePermissions,
                                            selectedMetric = selectedMetric
                                        )
                                    }
                                }
                            }
                            }
                        }
                    PreviousDayPullIndicator(
                        label = previousDayLabel,
                        progressProvider = { indicatorPull / pullThreshold },
                        armed = pullArmed,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = bottomInset + 24.dp)
                            .zIndex(2f),
                    )
                    }
                }
            }
        }
}

/**
 * Spreads items from top to bottom like [Arrangement.SpaceBetween] when they fit in the viewport,
 * while guaranteeing at least [minGap] between items when the list overflows and scrolls.
 */
private fun spaceBetweenWithMinGap(minGap: androidx.compose.ui.unit.Dp): Arrangement.Vertical =
    object : Arrangement.Vertical {
        override val spacing = minGap
        override fun androidx.compose.ui.unit.Density.arrange(
            totalSize: Int,
            sizes: IntArray,
            outPositions: IntArray,
        ) {
            if (sizes.isEmpty()) return
            if (sizes.size == 1) {
                outPositions[0] = 0
                return
            }
            val minGapPx = minGap.roundToPx()
            val occupied = sizes.sum()
            val gap = if (occupied + minGapPx * (sizes.size - 1) <= totalSize) {
                (totalSize - occupied).toFloat() / (sizes.size - 1)
            } else {
                minGapPx.toFloat()
            }
            var pos = 0f
            for (i in sizes.indices) {
                outPositions[i] = pos.toInt()
                pos += sizes[i] + gap
            }
        }
    }

private val PullThreshold = 72.dp
private const val PullResistance = 0.5f

// Critically damped so a cancelled pull glides back without overshooting past rest.
private val PullSettleSpec = spring<Float>(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)

private val ThresholdActivateHaptic =
    if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
    else HapticFeedbackConstants.CONTEXT_CLICK
private val ThresholdDeactivateHaptic =
    if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE
    else HapticFeedbackConstants.CLOCK_TICK

@Composable
private fun dayLabel(offset: Int): String {
    if (offset == 1) return stringResource(R.string.yesterday)
    val locale = LocalConfiguration.current.locales[0]
    // Locale-appropriate order, e.g. "Monday, Oct 27" in English, "понедельник, 27 окт." in Russian.
    val formatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEMMMd"), locale)
    return LocalDate.now().minusDays(offset.toLong()).format(formatter)
}

/**
 * The section cards' glass: a brighter role at a stronger wash than [GlassDefaults.CardTint].
 * Half of surfaceContainerHigh over the page left a dynamic (Monet) dark section only a few
 * levels above its background, since Monet's dark surfaces sit closer to black than the brand
 * palette's; the blur still shows through the remaining fifth.
 */
@Composable
private fun sectionGlassTint(): Color =
    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.8f)

/**
 * The tiles inside a section: one step up from surfaceContainerLow, which under Monet was
 * nearly the page's own black and read as holes in the card rather than tiles on it.
 */
@Composable
private fun tileContainer(): Color = MaterialTheme.colorScheme.surfaceContainer

@Composable
private fun MetricSection(
    title: String,
    items: List<MetricSummary>,
    columns: Int,
    onOpenMetric: (Metric) -> Unit,
    onManagePermissions: () -> Unit,
    modifier: Modifier = Modifier,
    selectedMetric: Metric? = null,
    bottomContent: (@Composable ColumnScope.() -> Unit)? = null
) {
    // Frosted glass on Android 17 QPR2, the navigation pill's material: a wash of the section's
    // usual container colour over a blur of whatever is behind it. The shadow goes, as the
    // pill's does, since it would smudge through a see-through card.
    val shape = MaterialTheme.shapes.large
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .glassIfSupported(shape, sectionGlassTint()),
        shape = shape,
        color = glassOr(container),
        shadowElevation = if (GlassSupported) 0.dp else 6.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 14.dp)
        ) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                letterSpacing = 1.sp,
                modifier = Modifier.padding(bottom = 10.dp, start = 8.dp)
            )
            if (items.isNotEmpty()) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val count = if (maxWidth < 288.dp * LocalDensity.current.fontScale) 1 else columns
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        items.chunked(count).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { summary ->
                                    MetricCard(
                                        summary = summary,
                                        modifier = Modifier.weight(1f),
                                        containerColor = tileContainer(),
                                        selected = summary.metric == selectedMetric,
                                        onClick = {
                                            if (summary.granted) onOpenMetric(summary.metric) else onManagePermissions()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (bottomContent != null) {
                if (items.isNotEmpty()) {
                    Spacer(Modifier.height(7.dp))
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    bottomContent()
                }
            }
        }
    }
}

@Composable
private fun TimerChip(
    lastLogTime: Instant?,
    stretch: FastingStretch? = null,
    fastUntil: Instant? = null,
    isToday: Boolean = true,
    goalHours: Float,
    currentTime: Instant,
    onClick: () -> Unit = {}
) {
    val view = LocalView.current
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val timeFormatter = remember(is24Hour) {
        if (is24Hour) DateTimeFormatter.ofPattern("H:mm")
        else DateTimeFormatter.ofPattern("h:mm a")
    }

    val (duration, formatted) = if (isToday) {
        val d = lastLogTime?.let { Duration.between(it, currentTime) } ?: Duration.ZERO
        val hours = d.toHours()
        val minutes = d.toMinutes() % 60
        val fmt = stringResource(R.string.hour_minute_format, hours, minutes)
        d to fmt
    } else {
        if (stretch != null) {
            val d = stretch.duration
            val hours = d.toHours()
            val minutes = d.toMinutes() % 60
            val durationStr = stringResource(R.string.hour_minute_format, hours, minutes)
            val startStr = timeFormatter.format(stretch.startTime.atZone(zone))
            val endStr = timeFormatter.format(stretch.endTime.atZone(zone))
            val fmt = "$durationStr ($startStr - $endStr)"
            d to fmt
        } else {
            Duration.ZERO to "-"
        }
    }

    val rawProgress = if (goalHours > 0f) (duration.toMinutes().toFloat() / (goalHours * 60f)).coerceIn(0f, 1f) else 0f
    
    val animatedProgress by animateFloatAsState(
        targetValue = if (rawProgress > 0.01f) rawProgress else 0f,
        animationSpec = ExpressiveSprings.defaultSpatial(),
        label = "timer_progress_morph",
    )
    val accent = MaterialTheme.colorScheme.primary
    ProgressTile(
        title = if (fastUntil == null) stringResource(R.string.time_since_last_ate)
            else stringResource(R.string.calorie_fast_until, formatFastEnd(context, fastUntil)),
        value = formatted,
        icon = if (fastUntil == null) Icons.Rounded.History else Icons.Rounded.Lock,
        shapeKey = "fasting",
        accent = accent,
        fill = accent,
        progress = { animatedProgress },
        container = tileContainer(),
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        },
    )
}
