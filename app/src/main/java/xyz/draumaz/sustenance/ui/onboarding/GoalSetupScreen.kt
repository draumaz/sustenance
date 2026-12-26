package xyz.draumaz.sustenance.ui.onboarding

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.ui.components.ReadableWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.WeightUnit
import xyz.draumaz.sustenance.ui.theme.harmonizedAccent
import xyz.draumaz.sustenance.data.parseDecimal
import xyz.draumaz.sustenance.ui.theme.GoogleSansFlexRoundedFontFamily
import xyz.draumaz.sustenance.ui.components.withBoldAmounts
import kotlin.math.roundToInt

private val energyMetrics = listOf(Metric.FOOD)
private val macroMetrics = listOf(Metric.PROTEIN, Metric.CARBS, Metric.FAT)
private val microMetrics = listOf(Metric.SATURATED_FAT, Metric.SUGAR, Metric.FIBER, Metric.SODIUM)
private val bodyMetrics = listOf(Metric.WEIGHT)

/** What each nutrient does for (or against) your health, shown under its row. */
private val blurbs = mapOf(
    Metric.FOOD to R.string.goal_blurb_food,
    Metric.PROTEIN to R.string.goal_blurb_protein,
    Metric.CARBS to R.string.goal_blurb_carbs,
    Metric.FAT to R.string.goal_blurb_fat,
    Metric.SATURATED_FAT to R.string.goal_blurb_saturated_fat,
    Metric.SUGAR to R.string.goal_blurb_sugar,
    Metric.FIBER to R.string.goal_blurb_fiber,
    Metric.SODIUM to R.string.goal_blurb_sodium,
    Metric.WEIGHT to R.string.goal_blurb_weight,
)

/**
 * The last step of first-time setup, shown after Health Connect is linked and before the
 * dashboard loads, so the user sets daily targets up front. "Not now" keeps [initial].
 * Settings reopens it with [editing] set, which swaps "Not now" for "Cancel". [netCarbMode] adds a
 * note that the carb goal then counts net carbs (carbs minus fiber), as the dashboard does.
 */
@Composable
fun GoalSetupScreen(
    initial: Map<Metric, Float>,
    onSave: (Map<Metric, Float>, Float?) -> Unit,
    onSkip: () -> Unit,
    editing: Boolean = false,
    netCarbMode: Boolean = false,
    weightUnit: WeightUnit = WeightUnit.defaultForRegion(),
    initialWeightStartKg: Float? = null,
) {
    val requiredMetrics = energyMetrics + macroMetrics + microMetrics
    val text = remember(weightUnit) {
        mutableStateMapOf<Metric, String>().apply {
            requiredMetrics.forEach { m -> initial[m]?.let { put(m, it.toInputText()) } }
            initial[Metric.WEIGHT]?.takeIf { it > 0f }?.let { kg ->
                val display = (weightUnit.fromKg(kg) * 10f).roundToInt() / 10f
                put(Metric.WEIGHT, display.toInputText())
            }
        }
    }
    var weightStartText by remember(weightUnit, initialWeightStartKg) {
        mutableStateOf(
            initialWeightStartKg?.takeIf { it > 0f }?.let { kg ->
                val display = (weightUnit.fromKg(kg) * 10f).roundToInt() / 10f
                display.toInputText()
            }.orEmpty()
        )
    }
    val parsedRequired = requiredMetrics.associateWith { text[it]?.let(::parseDecimal)?.toFloat() }
    val weightText = text[Metric.WEIGHT].orEmpty()
    val parsedWeight = if (weightText.isBlank()) null else parseDecimal(weightText)?.toFloat()?.takeIf { it > 0f }
    val weightValid = weightText.isBlank() || parsedWeight != null
    val parsedWeightStart = if (weightStartText.isBlank()) null else parseDecimal(weightStartText)?.toFloat()?.takeIf { it > 0f }
    val weightStartValid = weightStartText.isBlank() || parsedWeightStart != null
    val allValid = parsedRequired.values.all { it != null } && weightValid && weightStartValid

    // Insets are padded inside the scroll so the list runs under the transparent system bars.
    // The status bar gets an opaque strip on top, though: this screen has no app bar to back it,
    // so scrolled text would otherwise show straight through the clock and icons.
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = 24.dp)
                // A centred column on wide screens, rather than fields stretched edge to edge.
                .wrapContentWidth()
                .widthIn(max = ReadableWidth)
                .fillMaxWidth()
                .padding(top = 32.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.TrackChanges, null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(36.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.goal_setup_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.goal_setup_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            GoalSection(R.string.goal_setup_energy, energyMetrics, text, netCarbMode, weightUnit)
            GoalSection(R.string.goal_setup_macros, macroMetrics, text, netCarbMode, weightUnit)
            GoalSection(R.string.goal_setup_micros, microMetrics, text, netCarbMode, weightUnit)
            GoalSection(R.string.goal_setup_body, bodyMetrics, text, netCarbMode, weightUnit, isLast = true, weightStartText = weightStartText, onWeightStartChange = { weightStartText = it })

            Spacer(Modifier.height(28.dp))
            Button(
                onClick = {
                    val toSave = parsedRequired.mapValues { it.value!! }.toMutableMap()
                    toSave[Metric.WEIGHT] = parsedWeight?.let { weightUnit.toKg(it) } ?: 0f
                    val startKg = if (parsedWeight != null) parsedWeightStart?.let { weightUnit.toKg(it) } else null
                    onSave(toSave, startKg)
                },
                enabled = allValid,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = CircleShape,
            ) {
                Text(stringResource(R.string.goal_setup_save), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (editing) R.string.cancel else R.string.goal_setup_skip))
            }
        }
        Spacer(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(MaterialTheme.colorScheme.background)
        )
    }
}

/** A labelled run of rows grouped M3 Expressive-style: one rounded block, tight inner corners. */
@Composable
private fun GoalSection(
    titleRes: Int,
    metrics: List<Metric>,
    text: MutableMap<Metric, String>,
    netCarbMode: Boolean,
    weightUnit: WeightUnit,
    isLast: Boolean = false,
    weightStartText: String? = null,
    onWeightStartChange: ((String) -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    val showWeightStartRow = weightStartText != null && onWeightStartChange != null && Metric.WEIGHT in metrics
    val totalRows = metrics.size + if (showWeightStartRow) 1 else 0
    Spacer(Modifier.height(24.dp))
    Text(
        stringResource(titleRes),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
    )
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val outer = 24.dp
        val inner = 6.dp
        metrics.forEachIndexed { i, metric ->
            val shape = RoundedCornerShape(
                topStart = if (i == 0) outer else inner,
                topEnd = if (i == 0) outer else inner,
                bottomStart = if (i == totalRows - 1) outer else inner,
                bottomEnd = if (i == totalRows - 1) outer else inner,
            )
            val lastField = isLast && i == totalRows - 1
            Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Column {
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        val stacked = maxWidth < 300.dp * LocalDensity.current.fontScale
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                            maxItemsInEachRow = if (stacked) 1 else 2,
                        ) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                val accent = metric.harmonizedAccent()
                                Box(
                                    Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(metric.icon, null, tint = accent, modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        metric.title(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        stringResource(
                                            when {
                                                metric == Metric.WEIGHT -> R.string.goal_setup_target_weight
                                                metric == Metric.CARBS -> R.string.goal_setup_total_carbs
                                                metric.moreIsBetter -> R.string.goal_setup_daily_goal
                                                else -> R.string.goal_setup_daily_limit
                                            }
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            val value = text[metric].orEmpty()
                            val isError = if (metric == Metric.WEIGHT) {
                                value.isNotBlank() && (parseDecimal(value)?.let { it > 0.0 } != true)
                            } else {
                                parseDecimal(value) == null
                            }
                            val unitRes = if (metric == Metric.WEIGHT) weightUnit.unitRes else metric.unitRes
                            OutlinedTextField(
                                value = value,
                                onValueChange = { text[metric] = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                                singleLine = true,
                                isError = isError,
                                shape = MaterialTheme.shapes.large,
                                textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.End),
                                suffix = { Text(stringResource(unitRes)) },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = if (lastField) ImeAction.Done else ImeAction.Next,
                                ),
                                keyboardActions = KeyboardActions(
                                    onNext = { focusManager.moveFocus(FocusDirection.Down) },
                                    onDone = { focusManager.clearFocus() },
                                ),
                                modifier = if (stacked) Modifier.fillMaxWidth() else Modifier.width(132.dp),
                            )
                        }
                    }
                    blurbs[metric]?.let { blurb ->
                        var body = stringResource(blurb)
                        if (netCarbMode && metric == Metric.CARBS) body += " " + stringResource(R.string.goal_setup_net_carb_note)
                        Text(
                            body.withBoldAmounts(),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = GoogleSansFlexRoundedFontFamily,
                                fontWeight = FontWeight.Normal,
                                fontFeatureSettings = null,
                                lineHeight = 22.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 18.dp),
                        )
                    }
                }
            }
        }
        if (showWeightStartRow) {
            val shape = RoundedCornerShape(
                topStart = inner,
                topEnd = inner,
                bottomStart = outer,
                bottomEnd = outer,
            )
            val startIsError = weightStartText.isNotBlank() &&
                (parseDecimal(weightStartText)?.let { it > 0.0 } != true)
            Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Column {
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        val stacked = maxWidth < 300.dp * LocalDensity.current.fontScale
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                            maxItemsInEachRow = if (stacked) 1 else 2,
                        ) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                val accent = Metric.WEIGHT.harmonizedAccent()
                                Box(
                                    Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Flag, null, tint = accent, modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.width(16.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        Metric.WEIGHT.title(),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        stringResource(R.string.goal_setup_starting_weight),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = weightStartText,
                                onValueChange = { input ->
                                    onWeightStartChange(input.filter { c -> c.isDigit() || c == '.' || c == ',' })
                                },
                                singleLine = true,
                                isError = startIsError,
                                placeholder = { Text(stringResource(R.string.starting_weight_auto), maxLines = 1) },
                                shape = MaterialTheme.shapes.large,
                                textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.End),
                                suffix = { Text(stringResource(weightUnit.unitRes)) },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = if (isLast) ImeAction.Done else ImeAction.Next,
                                ),
                                keyboardActions = KeyboardActions(
                                    onNext = { focusManager.moveFocus(FocusDirection.Down) },
                                    onDone = { focusManager.clearFocus() },
                                ),
                                modifier = if (stacked) Modifier.fillMaxWidth() else Modifier.width(132.dp),
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.goal_blurb_weight_start).withBoldAmounts(),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = GoogleSansFlexRoundedFontFamily,
                            fontWeight = FontWeight.Normal,
                            fontFeatureSettings = null,
                            lineHeight = 22.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 18.dp),
                    )
                }
            }
        }
    }
}

private fun Float.toInputText() = if (this % 1f == 0f) toInt().toString() else toString()
