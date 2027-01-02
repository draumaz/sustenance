package xyz.draumaz.sustenance.ui.components

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import android.view.HapticFeedbackConstants
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.data.GoalCatalog
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.util.FoodNutrients
import xyz.draumaz.sustenance.util.FoodSource
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Amounts like "12g", "~350 g", "10-15mg" or "200 kcal", including the unit when there is one. */
private val amountRegex =
    "~?\\d+(?:[.,]\\d+)?(?:\\s*[-–]\\s*\\d+(?:[.,]\\d+)?)?(?:\\s*(?:kcal|calories|mg|g|cm|ml|oz|%))?(?![\\p{L}\\d])".toRegex()

/** Bolds and colors every amount in [text] so the numbers stand out. */
private fun emphasizeAmounts(text: String, color: Color) = buildAnnotatedString {
    var last = 0
    amountRegex.findAll(text).forEach { match ->
        append(text, last, match.range.first)
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = color)) { append(match.value) }
        last = match.range.last + 1
    }
    append(text, last, text.length)
}

private fun formatTargetPercentage(value: Double?, goal: Float?): String? {
    if (value == null || goal == null || goal <= 0f) return null
    val pct = (value / goal * 100.0)
    return when {
        pct <= 0.0 -> "0"
        pct < 1.0 -> "<1"
        else -> pct.roundToInt().toString()
    }
}

internal fun formatNutrient(d: Double?): String {
    if (d == null) return ""
    return if ((d % 1.0) == 0.0) d.toInt().toString() else String.format(Locale.US, "%.1f", d)
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun FoodReviewDialog(
    nutrients: FoodNutrients,
    onDismiss: () -> Unit,
    onLog: (FoodNutrients, Double, Instant) -> Unit,
    judgementalMode: Boolean = false,
    gramIncrementEnabled: Boolean = false,
    gramIncrement: Int? = null,
    currentTotals: Map<Metric, Float> = emptyMap(),
    goals: Map<Metric, Float> = emptyMap(),
    netCarbs: Boolean = false,
    /** Who produced [nutrients.explanation] — provider brand or model ID, for the guess header. */
    estimateAuthor: String,
    expansionOrigin: androidx.compose.ui.geometry.Rect? = null,
) {
    val view = LocalView.current
    var foodItem by remember { mutableStateOf(nutrients.foodItem) }
    // Extract only the numeric part for the editable state. Favor numbers followed by "g".
    val servingSize by remember(nutrients) {
        val s = nutrients.servingSize
        val gMatch = "(\\d+(?:[.,]\\d+)?)\\s*g".toRegex(RegexOption.IGNORE_CASE).find(s)
        val result = gMatch?.groupValues?.get(1) ?: "(\\d+(?:[.,]\\d+)?)".toRegex().find(s)?.groupValues?.get(1) ?: s
        mutableStateOf(result)
    }

    val now = remember { LocalDateTime.now() }
    var selectedTime by remember { mutableStateOf(now.toLocalTime()) }
    var showTimePicker by remember { mutableStateOf(value = false) }

    val baseQuantity = remember(servingSize) {
        servingSize.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 } ?: 100.0
    }

    fun safeParse(s: String): Double? = s.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
    var currentQuantity by remember(nutrients) { mutableDoubleStateOf(baseQuantity) }
    // Use whole servings for liquids. A custom gram increment only applies to weighed food.
    val inMl = nutrients.servingUnit == "ml"
    val stepQuantity = gramIncrement?.takeIf { gramIncrementEnabled && !inMl }?.toDouble() ?: baseQuantity
    var quantityText by remember(nutrients) { mutableStateOf(formatNutrient(currentQuantity)) }

    val calBase = remember(nutrients) { mutableStateOf<Double?>(nutrients.calories) }
    val protBase = remember(nutrients) { mutableStateOf<Double?>(nutrients.protein) }
    val carbBase = remember(nutrients) { mutableStateOf<Double?>(nutrients.carbs) }
    val fatBase = remember(nutrients) { mutableStateOf<Double?>(nutrients.fat) }
    val satFatBase = remember(nutrients) { mutableStateOf<Double?>(nutrients.saturatedFat) }
    val fiberBase = remember(nutrients) { mutableStateOf<Double?>(nutrients.fiber) }
    val sugarBase = remember(nutrients) { mutableStateOf<Double?>(nutrients.sugar) }
    val caffeineBase = remember(nutrients) { mutableStateOf(nutrients.caffeineMg) }
    val sodiumBase = remember(nutrients) { mutableStateOf<Double?>(nutrients.sodium) }

    var cal by remember(nutrients) { mutableStateOf(formatNutrient(nutrients.calories)) }
    var prot by remember(nutrients) { mutableStateOf(formatNutrient(nutrients.protein)) }
    var carb by remember(nutrients) { mutableStateOf(formatNutrient(nutrients.carbs)) }
    var fat by remember(nutrients) { mutableStateOf(formatNutrient(nutrients.fat)) }
    var satFat by remember(nutrients) { mutableStateOf(formatNutrient(nutrients.saturatedFat)) }
    var fiber by remember(nutrients) { mutableStateOf(formatNutrient(nutrients.fiber)) }
    var sugar by remember(nutrients) { mutableStateOf(formatNutrient(nutrients.sugar)) }
    var caffeine by remember(nutrients) { mutableStateOf(formatNutrient(nutrients.caffeineMg)) }
    var sodium by remember(nutrients) { mutableStateOf(formatNutrient(nutrients.sodium)) }

    var showConfirmationDialog by remember { mutableStateOf(false) }
    var showExplanation by remember { mutableStateOf(false) }

    val currentNutrients = nutrients.copy(
        foodItem = foodItem,
        servingSize = "${currentQuantity.roundToInt()}${nutrients.servingUnit}",
        calories = safeParse(cal) ?: 0.0,
        protein = safeParse(prot) ?: 0.0,
        carbs = safeParse(carb) ?: 0.0,
        fat = safeParse(fat) ?: 0.0,
        saturatedFat = safeParse(satFat),
        fiber = safeParse(fiber),
        sugar = safeParse(sugar),
        caffeineMg = safeParse(caffeine),
        sodium = safeParse(sodium)
    )

    val judgement = remember(currentNutrients, currentTotals, goals, netCarbs) {
        Metric.judgeFoodItem(currentNutrients, currentTotals, goals, netCarbs)
    }

    fun scaleNutrients(newQuantity: Double) {
        if (baseQuantity <= 0) return
        val ratio = newQuantity / baseQuantity
        val s = { base: Double? -> formatNutrient(base?.times(ratio)) }
        cal = s(calBase.value)
        prot = s(protBase.value)
        carb = s(carbBase.value)
        fat = s(fatBase.value)
        satFat = s(satFatBase.value)
        fiber = s(fiberBase.value)
        sugar = s(sugarBase.value)
        caffeine = s(caffeineBase.value)
        sodium = s(sodiumBase.value)
    }

    // Keep quantityText in sync when currentQuantity is changed via buttons, but don't stomp on decimal typing.
    LaunchedEffect(currentQuantity) {
        val currentTextNum = quantityText.replace(',', '.').toDoubleOrNull()
        if (currentTextNum != currentQuantity) {
            quantityText = formatNutrient(currentQuantity)
        }
    }

    val timeFormatter = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) }
    val logInstant = { now.with(selectedTime).atZone(ZoneId.systemDefault()).toInstant() }
    val onLogClick = {
        if (judgementalMode && judgement is Metric.Judgement.Negative) {
            showConfirmationDialog = true
        } else {
            onLog(currentNutrients, 1.0, logInstant())
        }
    }

    // The pieces both layouts share: a phone stacks them in one AlertDialog; an expanded window
    // spreads them into columns so the label keeps a readable width instead of stretching.
    val titleField: @Composable (TextStyle, TextAlign, Modifier) -> Unit = { style, align, modifier ->
        BasicTextField(
            value = foodItem.replace("\\s*\\(\\d+(?:g|ml)\\)".toRegex(), "").trim(),
            onValueChange = { foodItem = it },
            textStyle = style.copy(
                fontWeight = FontWeight.Bold,
                textAlign = align,
                color = MaterialTheme.colorScheme.onSurface
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = modifier
        )
    }

    val timeChip: @Composable () -> Unit = {
        AssistChip(
            onClick = { showTimePicker = true },
            label = { Text(selectedTime.format(timeFormatter)) },
            leadingIcon = {
                Icon(
                    Icons.Rounded.AccessTime,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            },
            shape = CircleShape,
            colors = AssistChipDefaults.assistChipColors(
                labelColor = MaterialTheme.colorScheme.primary,
                leadingIconContentColor = MaterialTheme.colorScheme.primary
            ),
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
            )
        )
    }

    // Gram Selector & Judgement Badge
    val portionRow: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    modifier = Modifier.padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val minusInteractionSource = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = {},
                        interactionSource = minusInteractionSource,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .repeatingClickable(
                                interactionSource = minusInteractionSource,
                                onAdjust = { multiplier ->
                                    if (currentQuantity > 0.0) {
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        val step = stepQuantity * multiplier
                                        val next = (currentQuantity - step).coerceAtLeast(0.0)
                                        scaleNutrients(next)
                                        currentQuantity = next
                                    }
                                }
                            )
                    ) {
                        Icon(Icons.Rounded.Remove, stringResource(R.string.less))
                    }

                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        BasicTextField(
                            value = quantityText,
                            onValueChange = { newValue ->
                                val sanitized = newValue.replace(',', '.')
                                val num = sanitized.toDoubleOrNull()
                                if (num != null && num >= 0) {
                                    scaleNutrients(num)
                                    currentQuantity = num
                                }
                                quantityText = newValue
                            },
                            textStyle = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = stringResource(if (inMl) R.string.unit_ml else R.string.grams_label),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    val plusInteractionSource = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = {},
                        interactionSource = plusInteractionSource,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .repeatingClickable(
                                interactionSource = plusInteractionSource,
                                onAdjust = { multiplier ->
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    val step = stepQuantity * multiplier
                                    val next = currentQuantity + step
                                    scaleNutrients(next)
                                    currentQuantity = next
                                }
                            )
                    ) {
                        Icon(Icons.Rounded.Add, stringResource(R.string.more))
                    }
                }
            }

            if (judgementalMode) {
                Spacer(Modifier.width(8.dp))
                val isNegative = judgement is Metric.Judgement.Negative
                val color = if (isNegative) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(MorphingScallopedShape(0f, 1f, bumpsCount = 2f))
                        .background(color.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isNegative) Icons.Rounded.Cancel else Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }

    // Nutrition Facts Label
    val label: @Composable () -> Unit = {
        val ratio = if (baseQuantity > 0) currentQuantity / baseQuantity else 1.0
        val updateBase = { base: MutableState<Double?>, newValue: String ->
            base.value = safeParse(newValue)?.let { if (ratio > 0) it / ratio else it }
        }

        val getGoal = { m: Metric -> goals[m] ?: GoalCatalog.defaults[m] ?: 0f }

        val source = when (nutrients.source) {
            FoodSource.LABEL -> stringResource(R.string.scan_label_source)
            FoodSource.OPEN_FOOD_FACTS -> stringResource(R.string.scan_off_source)
            FoodSource.HISTORY -> stringResource(R.string.scan_history_source)
            FoodSource.AI -> estimateAuthor
        }
        Text(source, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        if (nutrients.checkPortion) Text(stringResource(R.string.scan_portion), style = MaterialTheme.typography.bodySmall)
        val scanned = nutrients.source == FoodSource.LABEL || nutrients.source == FoodSource.OPEN_FOOD_FACTS
        val showCaffeine = scanned || (nutrients.caffeineMg ?: 0.0) > 0
        if (listOf(fiber, sugar, sodium, satFat).any { it.isBlank() } || (showCaffeine && caffeine.isBlank())) {
            Text(stringResource(R.string.scan_missing), style = MaterialTheme.typography.bodySmall)
        }
        NutritionFactsLabel(
            inMl = inMl,
            currentQuantity = currentQuantity,
            cal = cal,
            onCalChange = { s -> cal = s; updateBase(calBase, s) },
            fat = fat,
            onFatChange = { s -> fat = s; updateBase(fatBase, s) },
            fatPercentage = formatTargetPercentage(safeParse(fat) ?: 0.0, getGoal(Metric.FAT)),
            satFat = satFat,
            onSatFatChange = { s -> satFat = s; updateBase(satFatBase, s) },
            satFatPercentage = formatTargetPercentage(safeParse(satFat), getGoal(Metric.SATURATED_FAT)),
            carb = carb,
            onCarbChange = { s -> carb = s; updateBase(carbBase, s) },
            carbPercentage = formatTargetPercentage(safeParse(carb) ?: 0.0, getGoal(Metric.CARBS)),
            fiber = fiber,
            onFiberChange = { s -> fiber = s; updateBase(fiberBase, s) },
            fiberPercentage = formatTargetPercentage(safeParse(fiber), getGoal(Metric.FIBER)),
            sugar = sugar,
            onSugarChange = { s -> sugar = s; updateBase(sugarBase, s) },
            sugarPercentage = formatTargetPercentage(safeParse(sugar), getGoal(Metric.SUGAR)),
            prot = prot,
            onProtChange = { s -> prot = s; updateBase(protBase, s) },
            protPercentage = formatTargetPercentage(safeParse(prot) ?: 0.0, getGoal(Metric.PROTEIN)),
            caffeine = caffeine.takeIf { showCaffeine },
            onCaffeineChange = { s -> caffeine = s; updateBase(caffeineBase, s) },
            sodium = sodium,
            onSodiumChange = { s -> sodium = s; updateBase(sodiumBase, s) },
            sodiumPercentage = formatTargetPercentage(safeParse(sodium), getGoal(Metric.SODIUM)),
            modifier = Modifier.fillMaxWidth()
        )
    }

    val logButton: @Composable (Modifier) -> Unit = { modifier ->
        Button(
            enabled = foodItem.isNotBlank() && currentQuantity > 0 &&
                listOf(cal, prot, carb, fat).all { safeParse(it) != null } &&
                (caffeine.isBlank() || safeParse(caffeine)?.let { it <= 10_000 } == true) &&
                listOf(fiber, sugar, satFat, sodium).all { it.isBlank() || safeParse(it) != null },
            onClick = onLogClick,
            modifier = modifier,
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Rounded.Done, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.log_food))
        }
    }

    val expansion = Modifier.reviewExpansion(expansionOrigin, onDismiss)
    if (isExpandedWindow()) {
        // Read outside the Dialog, whose own window would report the card's size instead.
        val windowWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                // Wide enough for two comfortable columns; past 960dp the label's values drift
                // away from their names again. Sized outright: fillMaxWidth would pin the width
                // before a widthIn after it could cap it.
                modifier = expansion.width(minOf(windowWidth * 0.9f, 960.dp)),
                shape = AlertDialogDefaults.shape,
                color = AlertDialogDefaults.containerColor,
                tonalElevation = AlertDialogDefaults.TonalElevation
            ) {
                Row(
                    modifier = Modifier
                        .height(IntrinsicSize.Min)
                        .padding(32.dp),
                    horizontalArrangement = Arrangement.spacedBy(32.dp)
                ) {
                    // What was eaten, how much, and when; with the actions pinned to the bottom.
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Restaurant,
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        titleField(
                            MaterialTheme.typography.headlineSmall,
                            TextAlign.Start,
                            Modifier.fillMaxWidth()
                        )
                        timeChip()
                        portionRow()
                        // The room a phone lacks shows Gemini's reasoning outright, rather than
                        // behind a button: it's what the user checks the numbers against.
                        if (nutrients.explanation.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                                modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .verticalScroll(rememberScrollState())
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.HelpOutline,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            stringResource(R.string.estimate_explanation, estimateAuthor),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    ExplanationPoints(nutrients.explanation)
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = onDismiss) {
                                Text(stringResource(R.string.cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            logButton(Modifier.weight(1f))
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.Center
                    ) {
                        label()
                    }
                }
            }
        }
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            // A phone gets nearly its full width; a medium window (an unfolded foldable, a small
            // tablet) stops at a column's width rather than stretching the label across it.
            modifier = expansion.widthIn(max = 560.dp).fillMaxWidth(0.95f),
            properties = DialogProperties(usePlatformDefaultWidth = false),
            icon = {
                Icon(
                    Icons.Rounded.Restaurant,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    titleField(
                        MaterialTheme.typography.titleLarge,
                        TextAlign.Center,
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    timeChip()
                    Spacer(Modifier.height(8.dp))
                    portionRow()
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    label()
                }
            },
            confirmButton = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    logButton(Modifier.weight(1f))
                    // Only fresh analysis carries an explanation (not re-logs from history).
                    if (nutrients.explanation.isNotEmpty()) {
                        FilledTonalIconButton(
                            onClick = { showExplanation = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(ButtonDefaults.MinHeight)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.HelpOutline, stringResource(R.string.estimate_explanation, estimateAuthor))
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = selectedTime.hour,
            initialMinute = selectedTime.minute,
        )
        Dialog(onDismissRequest = { showTimePicker = false }) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.log_food),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp)
                    )
                    TimePicker(state = timePickerState)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showTimePicker = false }) {
                            Text(stringResource(R.string.cancel))
                        }
                        TextButton(
                            onClick = {
                                selectedTime = LocalTime.of(timePickerState.hour, timePickerState.minute)
                                showTimePicker = false
                            }
                        ) {
                            Text(stringResource(R.string.save))
                        }
                    }
                }
            }
        }
    }

    if (showExplanation) {
        AlertDialog(
            onDismissRequest = { showExplanation = false },
            icon = { Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = null) },
            title = { Text(stringResource(R.string.estimate_explanation, estimateAuthor)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExplanationPoints(nutrients.explanation)
                }
            },
            confirmButton = {
                TextButton(onClick = { showExplanation = false }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    if (showConfirmationDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmationDialog = false },
            title = { Text(stringResource(R.string.are_you_sure)) },
            text = { Text(stringResource(R.string.judgement_negative_warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onLog(currentNutrients, 1.0, logInstant())
                        showConfirmationDialog = false
                    }
                ) {
                    Text(stringResource(R.string.log_anyway), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmationDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

/** Gemini's reasoning as bullets, with the amounts picked out so they can be checked at a glance. */
@Composable
private fun ExplanationPoints(points: List<String>) {
    points.forEach { point ->
        Row {
            Text("•", modifier = Modifier.padding(end = 8.dp))
            Text(emphasizeAmounts(point, MaterialTheme.colorScheme.primary))
        }
    }
}

@Composable
private fun NutritionFactsLabel(
    inMl: Boolean,
    currentQuantity: Double,
    cal: String,
    onCalChange: (String) -> Unit,
    fat: String,
    onFatChange: (String) -> Unit,
    fatPercentage: String?,
    satFat: String,
    onSatFatChange: (String) -> Unit,
    satFatPercentage: String?,
    carb: String,
    onCarbChange: (String) -> Unit,
    carbPercentage: String?,
    fiber: String,
    onFiberChange: (String) -> Unit,
    fiberPercentage: String?,
    sugar: String,
    onSugarChange: (String) -> Unit,
    sugarPercentage: String?,
    prot: String,
    onProtChange: (String) -> Unit,
    protPercentage: String?,
    caffeine: String?,
    onCaffeineChange: (String) -> Unit,
    sodium: String,
    onSodiumChange: (String) -> Unit,
    sodiumPercentage: String?,
    modifier: Modifier = Modifier
) {
    val contentColor = MaterialTheme.colorScheme.onSurface
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = Color.Transparent,
        border = BorderStroke(2.dp, contentColor)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = stringResource(R.string.nutrition_facts),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.5).sp
                    ),
                    color = contentColor
                )
                Text(
                    text = stringResource(if (inMl) R.string.per_serving_ml else R.string.per_serving, currentQuantity.roundToInt()),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = contentColor
                )
            }

            HorizontalDivider(thickness = 7.dp, color = contentColor)

            // Keep the daily value heading readable when the calorie count is wide.
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.nutrition_calories),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black
                        ),
                        color = contentColor
                    )
                    Spacer(Modifier.width(6.dp))
                    EditableNutrientValue(
                        value = cal,
                        onValueChange = onCalChange,
                        textStyle = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black
                        ),
                        color = contentColor
                    )
                }

                Text(
                    text = stringResource(R.string.daily_value_header),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = contentColor,
                    textAlign = TextAlign.End
                )
            }

            HorizontalDivider(thickness = 3.dp, color = contentColor)

            // Fat Section
            NutritionFactsRow(
                label = stringResource(R.string.nutrition_fat),
                value = fat,
                onValueChange = onFatChange,
                unit = stringResource(R.string.unit_g),
                percentage = fatPercentage,
                isBold = true,
                color = contentColor
            )
            NutritionFactsRow(
                label = stringResource(R.string.nutrition_saturated),
                value = satFat,
                onValueChange = onSatFatChange,
                unit = stringResource(R.string.unit_g),
                percentage = satFatPercentage,
                isBold = false,
                isIndented = true,
                color = contentColor
            )

            HorizontalDivider(thickness = 1.dp, color = contentColor)

            // Sodium Section
            NutritionFactsRow(
                label = stringResource(R.string.nutrition_sodium),
                value = sodium,
                onValueChange = onSodiumChange,
                unit = stringResource(R.string.unit_mg),
                percentage = sodiumPercentage,
                isBold = true,
                color = contentColor
            )

            HorizontalDivider(thickness = 1.dp, color = contentColor)

            if (caffeine != null) {
                NutritionFactsRow(
                    label = stringResource(R.string.nutrition_caffeine),
                    value = caffeine,
                    onValueChange = onCaffeineChange,
                    unit = stringResource(R.string.unit_mg),
                    percentage = null,
                    isBold = true,
                    color = contentColor
                )
                HorizontalDivider(thickness = 1.dp, color = contentColor)
            }

            // Carbohydrate Section
            NutritionFactsRow(
                label = stringResource(R.string.nutrition_carbohydrate),
                value = carb,
                onValueChange = onCarbChange,
                unit = stringResource(R.string.unit_g),
                percentage = carbPercentage,
                isBold = true,
                color = contentColor
            )
            NutritionFactsRow(
                label = stringResource(
                    if (Metric.usesFibreSpelling(LocalConfiguration.current.locales)) R.string.nutrition_fibre
                    else R.string.nutrition_fiber
                ),
                value = fiber,
                onValueChange = onFiberChange,
                unit = stringResource(R.string.unit_g),
                percentage = fiberPercentage,
                isBold = false,
                isIndented = true,
                color = contentColor
            )
            NutritionFactsRow(
                label = stringResource(R.string.nutrition_sugars),
                value = sugar,
                onValueChange = onSugarChange,
                unit = stringResource(R.string.unit_g),
                percentage = sugarPercentage,
                isBold = false,
                isIndented = true,
                color = contentColor
            )

            HorizontalDivider(thickness = 1.dp, color = contentColor)

            // Protein Section
            NutritionFactsRow(
                label = stringResource(R.string.nutrition_protein),
                value = prot,
                onValueChange = onProtChange,
                unit = stringResource(R.string.unit_g),
                percentage = protPercentage,
                isBold = true,
                color = contentColor
            )

            HorizontalDivider(thickness = 3.dp, color = contentColor)

            // Footnote
            val footnoteText = buildAnnotatedString {
                append(stringResource(R.string.dv_footnote_part1))
                withStyle(style = SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(stringResource(R.string.dv_footnote_a_little))
                }
                append(stringResource(R.string.dv_footnote_part2))
                withStyle(style = SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(stringResource(R.string.dv_footnote_a_lot))
                }
            }

            Text(
                text = footnoteText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 10.5.sp,
                    lineHeight = 13.sp
                ),
                color = contentColor,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun NutritionFactsRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    unit: String,
    percentage: String?,
    isBold: Boolean = false,
    isIndented: Boolean = false,
    color: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (isIndented) 22.dp else 10.dp,
                end = 10.dp,
                top = 4.dp,
                bottom = 4.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = label,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal
                ),
                color = color
            )
            Spacer(Modifier.width(4.dp))
            EditableNutrientValue(
                value = value,
                onValueChange = onValueChange,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal
                ),
                color = color
            )
            Spacer(Modifier.width(2.dp))
            Text(
                text = unit,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal
                ),
                color = color
            )
        }

        if (percentage != null) {
            Text(
                text = "$percentage %",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = color,
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
private fun EditableNutrientValue(
    value: String,
    onValueChange: (String) -> Unit,
    textStyle: TextStyle,
    color: Color
) {
    BasicTextField(
        value = value,
        onValueChange = { newValue ->
            val sanitized = newValue.replace(',', '.')
            if (newValue.isEmpty() || sanitized.toDoubleOrNull() != null || newValue == "." || newValue == ",") {
                onValueChange(newValue)
            }
        },
        textStyle = textStyle.copy(
            color = color,
            textAlign = TextAlign.Start
        ),
        modifier = Modifier
            .width(IntrinsicSize.Min)
            .widthIn(min = 20.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        cursorBrush = SolidColor(color.copy(alpha = 0.6f)),
        singleLine = true
    )
}

private fun Modifier.repeatingClickable(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    onAdjust: (stepMultiplier: Int) -> Unit
): Modifier = this.pointerInput(enabled, interactionSource) {
    if (!enabled) return@pointerInput
    coroutineScope {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            val pressInteraction = PressInteraction.Press(down.position)

            var repeatJob: Job? = null
            try {
                launch {
                    interactionSource.emit(pressInteraction)
                }
                repeatJob = launch {
                    onAdjust(1)
                    delay(350L)

                    var tickCount = 0
                    while (isActive) {
                        tickCount++
                        val (delayMs, stepMultiplier) = when {
                            tickCount < 5 -> 120L to 1
                            else -> 90L to 2
                        }
                        onAdjust(stepMultiplier)
                        delay(delayMs)
                    }
                }

                val up = waitForUpOrCancellation()
                repeatJob.cancel()
                launch {
                    if (up != null) {
                        interactionSource.emit(PressInteraction.Release(pressInteraction))
                    } else {
                        interactionSource.emit(PressInteraction.Cancel(pressInteraction))
                    }
                }
            } catch (_: CancellationException) {
                repeatJob?.cancel()
                launch {
                    interactionSource.emit(PressInteraction.Cancel(pressInteraction))
                }
            }
        }
    }
}

@Preview
@Composable
private fun FoodReviewDialogPreview() {
    MaterialTheme {
        FoodReviewDialog(
            estimateAuthor = "Gemini",
            nutrients = FoodNutrients(
                foodItem = "Apple",
                servingSize = "100g",
                calories = 52.0,
                protein = 0.3,
                carbs = 14.0,
                fat = 0.2,
                saturatedFat = 0.0,
                fiber = 2.4,
                sugar = 10.0,
                sodium = 1.0,
                explanation = listOf(
                    "Portion: medium apple, ~100g by size",
                    "All values: standard raw apple data",
                )
            ),
            onDismiss = {},
            onLog = { _, _, _ -> },
            judgementalMode = true
        )
    }
}

