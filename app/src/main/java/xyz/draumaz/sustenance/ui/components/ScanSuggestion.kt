package xyz.draumaz.sustenance.ui.components

import androidx.camera.core.ImageAnalysis
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.scan.*
import xyz.draumaz.sustenance.util.FoodSource
import kotlin.math.roundToInt

@Composable
internal fun BoxScope.BarcodeBounds(hit: BarcodeHit?) {
    val accent = MaterialTheme.colorScheme.primaryContainer
    Canvas(Modifier.matchParentSize()) {
        val box = hit?.bounds ?: return@Canvas
        drawRoundRect(accent, Offset(box.left * size.width, box.top * size.height),
            Size(box.width() * size.width, box.height() * size.height), CornerRadius(8.dp.toPx()),
            style = Stroke(2.dp.toPx()))
    }
}

@Composable
internal fun ScanSuggestion(
    scanBarcodes: Boolean,
    onHit: (BarcodeHit?) -> Unit,
    analysis: ImageAnalysis,
    client: OpenFoodFactsClient,
    onSuggestion: (ScannedFood?) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val labelName = stringResource(R.string.scan_label_name)
    var code by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ProductLookup?>(null) }
    val suggest by rememberUpdatedState(onSuggestion)

    fun clear() {
        code = null
        result = null
        suggest(null)
    }

    DisposableEffect(analysis, scanBarcodes, labelName) {
        val scanner = LiveFoodAnalyzer(labelName, scanBarcodes, reportLabel = { label ->
            // Invalidates a pending lookup so it cannot replace the printed values.
            code = null
            onHit(null)
            if (result !is ProductLookup.Match) haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            result = ProductLookup.Match(label)
            suggest(label)
        }) { detection, stable ->
            onHit(detection)
            if (stable != null && stable != code) {
                clear()
                code = stable
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            }
        }
        analysis.setAnalyzer(ContextCompat.getMainExecutor(context), scanner)
        onDispose {
            analysis.clearAnalyzer()
            scanner.close()
            onHit(null)
            clear()
        }
    }
    LaunchedEffect(code) {
        val request = code ?: return@LaunchedEffect
        val response = client.lookup(request)
        if (request == code) {
            result = response
            suggest((response as? ProductLookup.Match)?.product)
        }
    }

    val visible = code != null || result != null
    val closePress = remember { MutableInteractionSource() }
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(ExpressiveSprings.defaultSpatial(), expandFrom = Alignment.Bottom) +
            scaleIn(ExpressiveSprings.fastSpatial(), initialScale = 0.86f) +
            fadeIn(ExpressiveSprings.defaultEffects()),
        exit = shrinkVertically(ExpressiveSprings.defaultSpatial(), shrinkTowards = Alignment.Bottom) +
            scaleOut(ExpressiveSprings.fastSpatial(), targetScale = 0.9f) +
            fadeOut(ExpressiveSprings.defaultEffects()),
        label = "scan suggestion",
    ) {
        // Retain the product while the card closes so it never flashes "looking up".
        var shown by remember { mutableStateOf(result) }
        SideEffect { if (visible) shown = result }
        Surface(
            modifier = Modifier.width(LoggingWidth).padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    targetState = shown,
                    modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                    transitionSpec = {
                        (fadeIn(ExpressiveSprings.defaultEffects()) +
                            scaleIn(ExpressiveSprings.fastSpatial(), initialScale = 0.95f) togetherWith
                            fadeOut(ExpressiveSprings.fastEffects()))
                            .using(SizeTransform { _, _ -> ExpressiveSprings.defaultSpatial() })
                    },
                    label = "scan result",
                ) { current ->
                    when (current) {
                        is ProductLookup.Match -> Column {
                            val food = current.product.food
                            Text(food.foodItem, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall)
                            val detail = if (food.source == FoodSource.LABEL) R.string.scan_label_detail
                                else R.string.scan_product_detail
                            Text(stringResource(detail, food.calories.roundToInt().toString(),
                                food.servingSize.replace(".0g", "g")),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        else -> Text(stringResource(when (current) {
                            ProductLookup.Missing -> R.string.scan_miss
                            ProductLookup.Unavailable -> R.string.scan_offline
                            else -> R.string.scan_lookup
                        }), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                IconButton(
                    modifier = Modifier.pressScale(closePress),
                    interactionSource = closePress,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                        clear()
                    },
                ) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.close))
                }
            }
        }
    }
}
