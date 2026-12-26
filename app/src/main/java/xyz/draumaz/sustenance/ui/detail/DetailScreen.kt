package xyz.draumaz.sustenance.ui.detail

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.graphics.compositeOver
import xyz.draumaz.sustenance.ui.theme.legibleAgainst
import xyz.draumaz.sustenance.ui.components.FittedValue
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.key
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import xyz.draumaz.sustenance.ui.components.selectionBorder
import androidx.compose.foundation.clickable
import xyz.draumaz.sustenance.data.MetricKind
import java.time.temporal.ChronoUnit
import java.time.ZoneId
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import java.time.format.DateTimeFormatter
import java.time.LocalDate
import xyz.draumaz.sustenance.ui.components.LedgerColumns
import xyz.draumaz.sustenance.ui.components.LedgerHeads
import xyz.draumaz.sustenance.ui.components.LedgerNumbers
import xyz.draumaz.sustenance.ui.components.LedgerTotals
import xyz.draumaz.sustenance.ui.components.ledgerValues
import xyz.draumaz.sustenance.ui.components.rememberLedgerColumns
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import xyz.draumaz.sustenance.ui.reportHealthWriteFailure
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.res.stringResource
import android.view.HapticFeedbackConstants
import xyz.draumaz.sustenance.R
import java.time.Duration
import xyz.draumaz.sustenance.data.GoalsRepository
import xyz.draumaz.sustenance.data.SettingsRepository
import xyz.draumaz.sustenance.data.HealthConnectManager
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.MetricDetail
import xyz.draumaz.sustenance.ui.theme.harmonizedAccent
import xyz.draumaz.sustenance.ui.theme.harmonizedWithMonet
import xyz.draumaz.sustenance.data.RecordRow
import xyz.draumaz.sustenance.ui.DetailViewModel
import xyz.draumaz.sustenance.util.FoodNutrients
import xyz.draumaz.sustenance.data.formatNumber
import xyz.draumaz.sustenance.ui.components.LineChart
import xyz.draumaz.sustenance.ui.components.ReadableWidth
import xyz.draumaz.sustenance.ui.components.defaultWeightBaseline
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextOverflow
import xyz.draumaz.sustenance.ui.components.NutrientIconList
import xyz.draumaz.sustenance.data.formatValue
import xyz.draumaz.sustenance.data.parseDecimal

@OptIn(ExperimentalMaterial3Api::class)
/** The detail pane splits into summary and lists from this width. */
private val TwoColumnMinWidth = 900.dp

/** Two columns stop growing here, so neither runs much wider than the single column's cap. */
private val TwoColumnMaxWidth = 1440.dp

private fun formatEditableWeight(value: Float): String {
    val rounded = kotlin.math.round(value * 10f) / 10f
    return if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()
}

@Composable
fun DetailScreen(
    manager: HealthConnectManager,
    goalsRepo: GoalsRepository,
    settingsRepo: SettingsRepository,
    metric: Metric,
    dateOffset: Int = 0,
    onReLog: (FoodNutrients) -> Unit = {},
    onManagePermissions: () -> Unit = {},
    /**
     * Shows another day (in days before today), from a day tapped in the recent records. Null
     * where the detail can't change day (Insights' pane is always today), leaving them inert.
     */
    onOpenDay: ((Int) -> Unit)? = null,
    /** Null in the detail pane beside the dashboard, which has nowhere to go back to. */
    onBack: (() -> Unit)?,
) {
    val context = LocalContext.current
    val vm: DetailViewModel = viewModel(
        key = "${metric.key}_$dateOffset",
        factory = DetailViewModel.factory(manager, goalsRepo, settingsRepo, metric, dateOffset),
    )
    val detail by vm.detail.collectAsStateWithLifecycle()
    val netCarbs by vm.netCarbs.collectAsStateWithLifecycle()
    val weightGoalStart by vm.weightGoalStart.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    var showGoalDialog by remember { mutableStateOf(false) }
    var recordToDelete by remember { mutableStateOf<RecordRow?>(null) }
    var selectedChartPoint by remember { mutableStateOf<Int?>(null) }
    val view = LocalView.current
    val pullToRefreshState = rememberPullToRefreshState()

    var hapticTriggered by remember { mutableStateOf(false) }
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

    LifecycleResumeEffect(metric.key) {
        vm.refresh(showIndicator = false)
        onPauseOrDispose { }
    }

    if (showGoalDialog) {
        val currentGoal = detail?.goal
        val initialText = when {
            currentGoal == null -> ""
            metric == Metric.WEIGHT -> formatEditableWeight(currentGoal)
            else -> currentGoal.toString().removeSuffix(".0")
        }
        var text by remember(currentGoal) { mutableStateOf(initialText) }
        val initialStartText = weightGoalStart?.takeIf { it > 0f }?.let(::formatEditableWeight).orEmpty()
        var editedStartText by remember(weightGoalStart) { mutableStateOf<String?>(null) }
        val unitText = stringResource(detail?.unitRes ?: metric.unitRes)
        val titleText = if (metric == Metric.CALORIC_BALANCE) stringResource(R.string.edit_caloric_balance_offset) else stringResource(R.string.edit_metric_goal, metric.title(netCarbs))
        AlertDialog(
            onDismissRequest = { showGoalDialog = false },
            title = { Text(titleText) },
            text = {
                val labelText = if (metric == Metric.CALORIC_BALANCE) stringResource(R.string.offset_label, unitText) else stringResource(R.string.target_label, unitText)
                if (metric == Metric.WEIGHT) {
                    val autoStart = detail?.points?.takeIf { it.isNotEmpty() }?.let { pts ->
                        val target = parseDecimal(text)?.toFloat() ?: currentGoal
                        if (target != null && target > 0f) {
                            defaultWeightBaseline(pts.map { it.value }, pts.last().value, target)
                        } else null
                    }
                    val autoStartText = autoStart?.let(::formatEditableWeight).orEmpty()
                    val displayedStartText = editedStartText ?: initialStartText.ifEmpty { autoStartText }
                    val startPlaceholder = autoStartText.ifEmpty { stringResource(R.string.starting_weight_auto) }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it },
                            label = { Text(labelText) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = displayedStartText,
                            onValueChange = { editedStartText = it },
                            label = { Text(stringResource(R.string.starting_weight_label, unitText)) },
                            placeholder = { Text(startPlaceholder) },
                            supportingText = { Text(stringResource(R.string.starting_weight_hint)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text(labelText) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (metric == Metric.WEIGHT) {
                        if (text.isBlank()) {
                            vm.setWeightGoal(0f, null)
                        } else {
                            parseDecimal(text)?.let { target ->
                                val startToSave = when (val edited = editedStartText) {
                                    null -> weightGoalStart
                                    else -> if (edited.isBlank()) null else parseDecimal(edited)?.toFloat()
                                }
                                vm.setWeightGoal(target.toFloat(), startToSave)
                            }
                        }
                    } else {
                        parseDecimal(text)?.let { vm.setGoal(it.toFloat()) }
                    }
                    showGoalDialog = false
                }) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showGoalDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Rows whose delete is in flight. They animate out at once, so the Health Connect write and
    // re-read play out under the animation instead of as a pause; a failed delete brings them back.
    var pendingDeletes by remember { mutableStateOf(emptySet<String>()) }
    // Ids already on screen; anything else in a refresh is a fresh log and unfolds in. Null until
    // the first load, so opening the screen doesn't animate every row.
    var knownIds by remember { mutableStateOf<Set<String>?>(null) }

    recordToDelete?.let { record ->
        AlertDialog(
            onDismissRequest = { recordToDelete = null },
            title = { Text(stringResource(R.string.delete_log_title)) },
            text = { Text(stringResource(R.string.delete_log_confirm, record.primary)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        record.id?.let { id ->
                            pendingDeletes = pendingDeletes + id
                            vm.deleteRecord(id) { error ->
                                pendingDeletes = pendingDeletes - id
                                reportHealthWriteFailure(
                                    context, error, R.string.failed_to_delete_log, onManagePermissions
                                )
                            }
                        }
                        recordToDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { recordToDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { selectedChartPoint = null }
            }
    ) {
        // A pane this wide (a big tablet or a desktop window beside the dashboard) splits into
        // the summary and the lists instead of centring one narrow column in a sea of margin.
        // Assumed two-column until the data says there are no lists, so a loading pane doesn't
        // lay out centred and then snap wide (title and all) as the data lands.
        val d0 = detail
        val twoColumns = maxWidth >= TwoColumnMinWidth &&
            (d0 == null || d0.todaySections.isNotEmpty() || d0.recent.isNotEmpty())
        val gutter = ((maxWidth - if (twoColumns) TwoColumnMaxWidth else ReadableWidth) / 2).coerceAtLeast(0.dp)
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    // Over the cards rather than at the pane's edge, wherever the gutter puts them.
                    modifier = Modifier.padding(horizontal = gutter),
                    title = {
                        Text(
                            metric.title(netCarbs),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold
                        )
                    },
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent
                    )
                )
            },
        ) { inner ->
            val d = detail
            if (d == null) {
                Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                return@Scaffold
            }
            val currentIds = remember(d) {
                d.todaySections.flatMap { it.second }.mapNotNull { it.id }.toSet()
            }
            LaunchedEffect(currentIds) {
                knownIds = currentIds
                // Once a deleted row is gone from the data, stop tracking it.
                pendingDeletes = pendingDeletes intersect currentIds
            }
            PullToRefreshBox(
                state = pullToRefreshState,
                isRefreshing = refreshing,
                onRefresh = vm::refresh,
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullToRefreshState,
                        isRefreshing = refreshing,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = inner.calculateTopPadding() + 12.dp)
                    )
                },
                modifier = Modifier.fillMaxSize()
            ) {
                // The lists start under the title bar rather than scrolling up beneath it: the bar
                // is see-through, so the title used to sit on top of whatever scrolled past. A
                // short fade at the lists' top edge keeps the scroll from ending in a hard cut.
                val listArea = Modifier.padding(top = inner.calculateTopPadding()).fadeTopEdge(EdgeFade)
                val top = EdgeFade
                val summary: LazyListScope.() -> Unit = {
                    item { HeaderCard(d, onEditGoal = { showGoalDialog = true }, weightGoalStart = weightGoalStart) }
                    item { ChartCard(d, selectedChartPoint) { selectedChartPoint = it } }
                }
                val stats: LazyListScope.() -> Unit = {
                    if (d.stats.isNotEmpty()) item { StatsCard(d) }
                }
                val foodItems: LazyListScope.() -> Unit = {
                    if (d.todaySections.isNotEmpty()) {
                        item(key = "food_items") {
                            FoodItemsCard(
                                sections = d.todaySections,
                                dateOffset = dateOffset,
                                pendingDeletes = pendingDeletes,
                                isNew = { id -> knownIds?.let { id !in it } ?: false },
                                modifier = Modifier.animateItem(),
                                onReLog = onReLog,
                                onDelete = { id ->
                                    val row = d.todaySections.asSequence().flatMap { it.second }.find { it.id == id }
                                    recordToDelete = row
                                }
                            )
                        }
                    }
                }
                val recent: LazyListScope.() -> Unit = {
                    if (d.recent.isNotEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.recent_records),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                            )
                        }
                        items(d.recent) { row ->
                            // A daily total stands for its day: tapping one opens that day, and
                            // the day on show is marked, so the list doubles as a day picker.
                            val rowDay = row.startTime
                                ?.takeIf { d.metric.kind == MetricKind.DAILY_TOTAL }
                                ?.let { ChronoUnit.DAYS.between(it.atZone(ZoneId.systemDefault()).toLocalDate(), LocalDate.now()).toInt() }
                            RecordItem(
                                row,
                                selected = rowDay == dateOffset,
                                onClick = if (onOpenDay != null && rowDay != null && rowDay != dateOffset) {
                                    { onOpenDay(rowDay) }
                                } else null,
                            )
                        }
                        item { Spacer(Modifier.height(100.dp)) } // Leave room for nav pill
                    }
                }
                if (twoColumns) {
                    // Each column scrolls on its own: the day's numbers stay in view while a long
                    // intake list moves beside them.
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 16.dp + gutter),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxHeight().then(listArea),
                            contentPadding = PaddingValues(top = top, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            summary()
                            stats()
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxHeight().then(listArea),
                            contentPadding = PaddingValues(top = top, bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            foodItems()
                            recent()
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().then(listArea),
                        contentPadding = PaddingValues(
                            start = 16.dp + gutter,
                            end = 16.dp + gutter,
                            top = top,
                            bottom = 16.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        summary()
                        foodItems()
                        stats()
                        recent()
                    }
                }
            }
        }
    }
}

/** How far the detail lists fade out under their top edge. */
private val EdgeFade = 16.dp

/** Fades content out over the top [height] of this element, so a scroll ends softly at the edge. */
private fun Modifier.fadeTopEdge(height: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = height.toPx()
        if (size.height > fade) {
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    fade / size.height to Color.Black,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
    }

/** An earlier day in the intake card's title: "Wed, Nov 26". */
private val IntakeDayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")

/** The width of a food row's delete button, which ends its first line. */
private val DeleteSlot = 48.dp

private fun RecordRow.deletable() = isEditable && id != null

/**
 * How far a food row's content ends from its period's edge: a cluster's own padding, then
 * the row's (a tinted row sits in a padded surface). [FoodRecordRow] pads its nutrient line by
 * the difference to the period's deepest inset, so every row's columns end together.
 */
private fun foodRowInset(row: RecordRow, inCluster: Boolean): Dp =
    (if (inCluster) 8.dp else 0.dp) + (if (row.accentColor != null) 8.dp + 12.dp else 16.dp)

/**
 * A meal period's header: its name and total energy, then the ledger's column headings and
 * the period's totals under them (see NutrientLedger.kt). [endInset] is where the rows'
 * columns end, measured from the period's edge.
 */
@Composable
private fun PeriodHeader(section: String, foods: List<FoodNutrients>, ledger: LedgerColumns?, endInset: Dp) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = endInset, top = 4.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                section.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary,
                letterSpacing = 1.sp,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (foods.isNotEmpty()) {
                Text(
                    "${formatNumber(foods.sumOf { it.calories })} ${stringResource(R.string.unit_kcal)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (foods.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            if (ledger != null) {
                LedgerHeads(ledger, Modifier.fillMaxWidth())
                Spacer(Modifier.height(2.dp))
            }
            LedgerTotals(foods.sumLedger(), ledger, Modifier.fillMaxWidth())
        }
    }
}

private fun List<FoodNutrients>.sumLedger(): List<Double> =
    map { it.ledgerValues() }.reduce { acc, v -> acc.zip(v) { a, b -> a + b } }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FoodItemsCard(
    sections: List<Pair<String, List<RecordRow>>>,
    /** The day shown, in days before today: the title names it. */
    dateOffset: Int,
    pendingDeletes: Set<String>,
    isNew: (String) -> Boolean,
    onReLog: (FoodNutrients) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    fun RecordRow.leaving() = id != null && id in pendingDeletes
    fun RecordRow.fresh() = id?.let(isNew) ?: false
    fun RecordRow.rowKey(): Any = id ?: "$primary@$startTime"
    // Only rows still staying count, so a cluster losing a row turns plain.
    fun List<RecordRow>.isCluster() = count { !it.leaving() } > 1
    // Reserve a full touch target beside kcal. The ledger below uses the whole row.
    val reserveDelete = sections.any { (_, rows) -> rows.any { it.deletable() } }
    // One set of column widths for the whole card, so every period's columns line up too.
    val measuredLedger = rememberLedgerColumns(
        rows = sections.flatMap { (_, rows) -> rows.mapNotNull { it.nutrients?.ledgerValues() } },
        totals = sections.mapNotNull { (_, rows) -> rows.mapNotNull { it.nutrients }.takeIf { it.isNotEmpty() }?.sumLedger() },
    )
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // The narrowest row has period gutters, cluster insets on both sides and a time.
            val timeStyle = MaterialTheme.typography.labelSmall
            val measurer = rememberTextMeasurer()
            val timeWidth = remember(sections, timeStyle, measurer) {
                sections.flatMap { it.second }.maxOfOrNull {
                    measurer.measure(it.secondary.substringAfter(" • ", ""), timeStyle).size.width
                } ?: 0
            }
            val ledger = measuredLedger.takeIf {
                it.requiredWidth + 92.dp + with(LocalDensity.current) { timeWidth.toDp() } <= maxWidth
            }
            Column(Modifier.padding(vertical = 12.dp)) {
            Text(
                when (dateOffset) {
                    0 -> stringResource(R.string.todays_intake)
                    1 -> stringResource(R.string.yesterdays_intake)
                    else -> stringResource(
                        R.string.intake_on_day,
                        LocalDate.now().minusDays(dateOffset.toLong()).format(IntakeDayFormat),
                    )
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
            )
            sections.forEach { (section, items) -> key(section) {
              AnimatedEntry(visible = !items.all { it.leaving() }, isNew = items.all { it.fresh() }) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(vertical = 8.dp)
                ) {
                    val groupedItems = mutableListOf<MutableList<RecordRow>>()
                    items.forEach { item ->
                        val lastGroup = groupedItems.lastOrNull()
                        val lastItem = lastGroup?.lastOrNull()
                        if (lastItem != null && item.startTime != null && lastItem.startTime != null &&
                            Duration.between(item.startTime, lastItem.startTime).abs().toMinutes() <= 15
                        ) {
                            lastGroup.add(item)
                        } else {
                            groupedItems.add(mutableListOf(item))
                        }
                    }
                    // Where every row's nutrient columns end, from the period's edge: the deepest
                    // row's own inset plus the delete button's column, so rows nested in a
                    // cluster or drawn without a tint still line up with the rest and the header.
                    val columnsEnd = groupedItems.maxOf { group ->
                        group.maxOf { foodRowInset(it, inCluster = group.isCluster()) }
                    }

                    // Rows on their way out don't count, so the totals drop as a delete animates
                    // instead of after it.
                    PeriodHeader(section, items.filterNot { it.leaving() }.mapNotNull { it.nutrients }, ledger, columnsEnd)

                    groupedItems.forEach { group -> key(group.first().rowKey()) {
                      AnimatedEntry(visible = !group.all { it.leaving() }, isNew = group.all { it.fresh() }) {
                        val isCluster = group.isCluster()
                        Column(
                            modifier = if (isCluster) {
                                Modifier
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .padding(vertical = 4.dp)
                            } else Modifier
                        ) {
                            group.forEachIndexed { i, item -> key(item.rowKey()) {
                                AnimatedEntry(
                                    visible = !item.leaving(),
                                    isNew = item.fresh(),
                                    glow = item.accentColor ?: MaterialTheme.colorScheme.primary,
                                ) { glowAlpha ->
                                    // The divider rides above its row, so it leaves with it.
                                    if (i > 0) {
                                        HorizontalDivider(Modifier.padding(horizontal = 16.dp).alpha(0.3f))
                                    }
                                    FoodRecordRow(
                                        item, onReLog, onDelete, glowAlpha,
                                        reserveDelete = reserveDelete,
                                        ledger = ledger,
                                        columnsEndPadding = columnsEnd - foodRowInset(item, isCluster),
                                    )
                                }
                            } }
                        }
                      }
                    } }
                }
              }
            } }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FoodRecordRow(
    item: RecordRow,
    onReLog: (FoodNutrients) -> Unit,
    onDelete: (String) -> Unit,
    glowAlpha: () -> Float = { 0f },
    ledger: LedgerColumns?,
    reserveDelete: Boolean = false,
    columnsEndPadding: Dp = 0.dp,
) {
    val secondaryParts = item.secondary.split(" • ")
    val kcal = secondaryParts.getOrNull(0) ?: ""
    val time = secondaryParts.getOrNull(1) ?: ""
    val colors = MaterialTheme.colorScheme
    val kcalColor = (item.accentColor ?: colors.primary).legibleAgainst(
        item.accentColor?.copy(alpha = 0.25f)?.compositeOver(colors.surfaceContainerHighest)
            ?: colors.surfaceContainerLow,
        colors.onSurface,
    )

    val view = LocalView.current
    Surface(
        shape = RoundedCornerShape(if (item.accentColor != null) 12.dp else 0.dp),
        color = item.accentColor?.copy(alpha = 0.25f) ?: Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (item.accentColor != null) 8.dp else 0.dp,
                vertical = if (item.accentColor != null) 2.dp else 0.dp
            )
            .combinedClickable(
                onClick = { },
                onLongClick = {
                    item.nutrients?.let {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onReLog(it)
                    }
                }
            )
    ) {
        Column(
            modifier = Modifier
                .drawBehind {
                    val a = glowAlpha()
                    if (a > 0f) drawRect(kcalColor.copy(alpha = a))
                }
                .padding(
                    horizontal = if (item.accentColor != null) 12.dp else 16.dp,
                    vertical = if (item.accentColor != null) 8.dp else 6.dp
                )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    item.primary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    kcal,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Black,
                    color = kcalColor
                )
                if (item.isEditable && item.id != null) {
                    IconButton(
                        onClick = { onDelete(item.id) },
                        modifier = Modifier.size(DeleteSlot)
                    ) {
                        Icon(
                            Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else if (reserveDelete) {
                    Spacer(Modifier.width(DeleteSlot))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    time,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                // Only the time's own width: the ledger's seven columns need the rest on a phone.
                Spacer(Modifier.width(12.dp))
                // Keep the rightmost values aligned across rows (see foodRowInset).
                item.nutrients?.let {
                    LedgerNumbers(it, ledger, Modifier.weight(1f).padding(end = columnsEndPadding))
                }
            }
        }
    }
}

@Composable
private fun HeaderCard(d: MetricDetail, onEditGoal: () -> Unit, weightGoalStart: Float? = null) {
    val todayValue = d.points.lastOrNull()?.value ?: 0f
    val goal = d.goal ?: 0f
    val progress = if (goal > 0) (todayValue / goal).coerceIn(0f, 1f) else 0f
    val isOver = goal > 0 && todayValue > goal
    
    val baseAccent = d.metric.harmonizedAccent()
    val overRed = Color(0xFFAB6161).harmonizedWithMonet()
    val warnRed = Color(0xFFEF5350).harmonizedWithMonet()
    val accent = when {
        d.metric == Metric.WEIGHT -> baseAccent
        d.metric.moreIsBetter -> {
            if (isOver) baseAccent
            else lerp(warnRed, baseAccent, progress)
        }
        else -> {
            if (isOver) overRed
            else lerp(baseAccent, warnRed, progress)
        }
    }
    val colors = MaterialTheme.colorScheme
    val ink = accent.legibleAgainst(colors.surfaceContainerHigh, colors.onSurface)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerHigh),
    ) {
        // Min height (not fixed) so taller Cyrillic glyphs can grow the card instead of clipping
        // the goal row (ru locale); on the Row rather than the Card so content stays centered.
        Row(
            Modifier.fillMaxWidth().heightIn(min = 100.dp).padding(horizontal = 24.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(64.dp).clip(CircleShape)
                    .background(accent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(d.metric.icon, null, tint = ink, modifier = Modifier.size(32.dp))
            }
                Spacer(Modifier.size(20.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    val ratio = d.headline.contains("/")
                    FittedValue(
                        d.headline,
                        MaterialTheme.typography.headlineLarge.copy(
                            fontSize = if (ratio) 24.sp else 32.sp,
                            letterSpacing = if (ratio) 0.sp else (-1).sp,
                            fontFeatureSettings = "tnum",
                        ),
                        minimumSp = 20,
                    )
                    d.caption?.let {
                        Text(
                            it.uppercase(), 
                            style = MaterialTheme.typography.labelMedium, 
                            fontWeight = FontWeight.ExtraBold,
                            color = ink,
                            letterSpacing = 1.sp,
                        )
                    }
                    d.goal?.let {
                        if (d.isGoalEditable) {
                            val label = if (d.metric == Metric.CALORIC_BALANCE) stringResource(R.string.offset_short) else stringResource(R.string.goal_short)
                            val unit = stringResource(d.unitRes)
                            val line = if (d.metric == Metric.WEIGHT && weightGoalStart != null && weightGoalStart > 0f) {
                                "$label: ${d.metric.formatValue(it)} $unit · ${stringResource(R.string.start_short)}: ${d.metric.formatValue(weightGoalStart)} $unit"
                            } else {
                                "$label: ${d.metric.formatValue(it)} $unit"
                            }
                            Text(
                                line,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (d.isGoalEditable) {
                    val editDesc = if (d.metric == Metric.CALORIC_BALANCE) stringResource(R.string.edit_offset_desc) else stringResource(R.string.edit_goal_desc)
                    IconButton(onClick = onEditGoal) {
                        Icon(Icons.Rounded.Edit, contentDescription = editDesc, tint = ink)
                    }
                }
        }
    }
}

@Composable
private fun ChartCard(d: MetricDetail, selectedIndex: Int?, onSelectedIndexChange: (Int?) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Box(Modifier.fillMaxWidth().height(200.dp).padding(24.dp)) {
            LineChart(
                points = d.points, 
                color = d.metric.harmonizedAccent().legibleAgainst(
                    MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface,
                ),
                modifier = Modifier.fillMaxSize(), 
                unit = stringResource(d.unitRes),
                goal = d.goal,
                selectedIndex = selectedIndex,
                onSelectedIndexChange = onSelectedIndexChange,
                formatValue = { d.metric.formatValue(it) },
            )
        }
    }
}

@Composable
private fun StatsCard(d: MetricDetail) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(vertical = 12.dp)) {
            d.stats.forEachIndexed { i, (label, value) ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Black)
                }
                if (i < d.stats.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 24.dp))
            }
        }
    }
}

@Composable
private fun RecordItem(row: RecordRow, selected: Boolean = false, onClick: (() -> Unit)? = null) {
    val view = LocalView.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(MaterialTheme.shapes.large)
                        .clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            onClick()
                        }
                } else Modifier
            ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = row.accentColor?.copy(alpha = 0.25f) ?: MaterialTheme.colorScheme.surfaceContainerLow),
        border = selectionBorder(selected),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = row.primary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                if (row.nutrients == null) {
                    Text(
                        text = row.secondary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (row.nutrients != null) {
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = row.secondary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    NutrientIconList(row.nutrients)
                }
            }
        }
    }
}

/** M3 Expressive spatial spring: a little overshoot, for things changing size or place. */
private fun <T> spatialSpring(visibilityThreshold: T? = null) =
    spring(dampingRatio = 0.8f, stiffness = 380f, visibilityThreshold = visibilityThreshold)

/** M3 Expressive fast effects spring: no bounce, for fades. */
private fun <T> effectsSpring() = spring<T>(dampingRatio = 1f, stiffness = 1600f)

/**
 * A food log entry (or a section or cluster of them) coming and going. A fresh log unfolds from
 * the top on the spatial spring, scaling up from 92% as it fades in, then a soft [glow] wash in
 * its accent (handed to [content] to draw within its own shape) fades off so the eye finds it. Leaving folds away without bounce, shrinking and
 * fading together, and the rows below glide up into the space.
 */
@Composable
private fun AnimatedEntry(
    visible: Boolean,
    isNew: Boolean,
    glow: Color? = null,
    content: @Composable (glowAlpha: () -> Float) -> Unit,
) {
    val state = remember { MutableTransitionState(!isNew) }
    state.targetState = visible
    val glowAlpha = remember { Animatable(if (isNew && glow != null) 0.28f else 0f) }
    LaunchedEffect(Unit) {
        if (glowAlpha.value > 0f) {
            delay(250)
            glowAlpha.animateTo(0f, tween(1100, easing = LinearOutSlowInEasing))
        }
    }
    AnimatedVisibility(
        visibleState = state,
        enter = expandVertically(spatialSpring(IntSize.VisibilityThreshold), expandFrom = Alignment.Top) +
            scaleIn(spatialSpring(), initialScale = 0.92f) +
            fadeIn(effectsSpring()),
        exit = shrinkVertically(
            spring(dampingRatio = 1f, stiffness = 800f, visibilityThreshold = IntSize.VisibilityThreshold),
            shrinkTowards = Alignment.Top
        ) + scaleOut(effectsSpring(), targetScale = 0.92f) + fadeOut(effectsSpring()),
    ) {
        // The wash itself is drawn by the row, inside its own clipped shape, so it can't spill
        // over the divider or past the row's rounded edge.
        Column { content { glowAlpha.value } }
    }
}
