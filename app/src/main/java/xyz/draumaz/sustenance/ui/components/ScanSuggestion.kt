package xyz.draumaz.sustenance.ui.components

import android.graphics.RectF
import androidx.camera.core.ImageAnalysis
import androidx.compose.animation.core.animateValueAsState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.delay
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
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
import kotlin.math.roundToInt

// A new event only for a confirmed match. Tracking boxes may move on every camera frame.
internal class MatchLight(val bounds: RectF) {
    val progress = Animatable(0f)
}

// The viewfinder and the details are in separate Scaffold slots. Draw their shared
// wash above both, using measured bounds so it follows the IME and split layouts.
internal class ScanGlow {
    var light by mutableStateOf<MatchLight?>(null)
    var frame by mutableStateOf(Rect.Zero)
    var details by mutableStateOf(Rect.Zero)
}

@Composable
internal fun BoxScope.ScanGlowOverlay(glow: ScanGlow) {
    val light = glow.light ?: return
    val tint = MaterialTheme.colorScheme.primary
    var origin by remember { mutableStateOf(Offset.Zero) }
    Canvas(Modifier.matchParentSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val t = light.progress.value
        if (t <= 0.1f || t >= 1f || glow.frame.isEmpty || glow.details.isEmpty) return@Canvas
        val frame = glow.frame
        val target = glow.details
        val start = Offset(frame.left + frame.width * light.bounds.centerX(),
            frame.top + frame.height * light.bounds.bottom.coerceIn(0f, 1f))
        val travel = FastOutSlowInEasing.transform(((t - 0.1f) / 0.65f).coerceIn(0f, 1f))
        val center = start + (target.center - start) * travel - origin
        val strength = ((t - 0.1f) * 4f).coerceIn(0f, 1f) * ((1f - t) * 2.2f).coerceIn(0f, 1f)
        val radius = target.width * (0.32f + travel * 0.43f)
        scale(1f, 0.64f, center) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(lerp(tint, Color.White, 0.35f), tint.copy(alpha = 0.52f), tint.copy(alpha = 0f)),
                    center, radius,
                ),
                radius = radius, center = center, alpha = strength * 0.29f,
            )
        }
    }
}

@Composable
internal fun BoxScope.ScanHighlights(hit: BarcodeHit?, light: MatchLight?) {
    val accent = MaterialTheme.colorScheme.primaryContainer
    val glow = lerp(MaterialTheme.colorScheme.primary, Color.White, 0.55f)
    LaunchedEffect(light) {
        light?.progress?.animateTo(1f, tween(1100, easing = LinearEasing))
    }
    // Bridge isolated missed frames. A different product starts at its own position.
    var tracked by remember { mutableStateOf(hit) }
    LaunchedEffect(hit) {
        if (hit == null) delay(140)
        tracked = hit
    }
    val outlineBounds = tracked?.let { detection ->
        key(detection.code) {
            val b = detection.bounds
            animateValueAsState(Rect(b.left, b.top, b.right, b.bottom), Rect.VectorConverter,
                spring(dampingRatio = 1f, stiffness = 1400f, visibilityThreshold = Rect(.001f, .001f, .001f, .001f)),
                label = "barcode bounds")
        }
    }
    Canvas(Modifier.matchParentSize()) {
        fun outline(box: Rect, spread: Float, width: Float, color: Color) {
            drawRoundRect(color, Offset(box.left * size.width - spread, box.top * size.height - spread),
                Size(box.width * size.width + 2 * spread, box.height * size.height + 2 * spread),
                CornerRadius(8.dp.toPx() + spread), style = Stroke(width))
        }
        outlineBounds?.value?.let { outline(it, 0f, 2.dp.toPx(), accent) }
        val bounds = light?.bounds ?: return@Canvas
        val box = Rect(bounds.left, bounds.top, bounds.right, bounds.bottom)
        val t = light.progress.value * (1100f / 720f)
        if (t >= 1f || box.isEmpty) return@Canvas
        val intensity = (t * 9f).coerceAtMost(1f) * (1f - t) * (1f - t)
        val travel = 24.dp.toPx() * (2f * t - t * t)
        // Feather both edges of the moving ring without blurring the preview underneath.
        for (i in 12 downTo 1) {
            outline(box, travel, i * (1.5f + 3f * t).dp.toPx(), glow.copy(alpha = intensity * 0.085f))
        }
        outline(box, travel, 1.5.dp.toPx(), glow.copy(alpha = intensity * 0.6f))
    }
}

@Composable
internal fun ScanSuggestion(
    scanBarcodes: Boolean,
    onHit: (BarcodeHit?) -> Unit,
    onMatch: (MatchLight?) -> Unit,
    analysis: ImageAnalysis,
    client: OpenFoodFactsClient,
    onSuggestion: (ScannedFood?) -> Unit,
    onItemBounds: (Rect) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val labelName = stringResource(R.string.scan_label_name)
    var barcodeBox by remember { mutableStateOf<RectF?>(null) }
    var code by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ProductLookup?>(null) }
    val suggest by rememberUpdatedState(onSuggestion)

    fun clear() {
        code = null
        result = null
        onMatch(null)
        suggest(null)
    }

    DisposableEffect(analysis, scanBarcodes, labelName) {
        val scanner = LiveFoodAnalyzer(labelName, scanBarcodes, reportLabel = { label, bounds ->
            // Invalidates a pending lookup so it cannot replace the printed values.
            code = null
            onHit(null)
            if (result !is ProductLookup.Match) haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            // The mini Nutrition Facts panel takes over the toolbar for a live label.
            result = null
            onMatch(MatchLight(bounds))
            suggest(label)
        }) { detection, stable ->
            onHit(detection)
            if (stable != null && stable != code) {
                clear()
                barcodeBox = detection?.bounds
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
            if (response is ProductLookup.Match) barcodeBox?.let { onMatch(MatchLight(it)) }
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
            modifier = Modifier.width(LoggingWidth).padding(vertical = 8.dp)
                .onGloballyPositioned {
                    if (result is ProductLookup.Match) {
                        onItemBounds(Rect(it.positionOnScreen(), it.size.toSize()))
                    }
                },
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    targetState = shown,
                    contentAlignment = Alignment.CenterStart,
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
                            Text(stringResource(R.string.scan_product_detail, food.calories.roundToInt().toString(),
                                food.servingSize.replace(".0g", "g").replace(".0ml", "ml")),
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
