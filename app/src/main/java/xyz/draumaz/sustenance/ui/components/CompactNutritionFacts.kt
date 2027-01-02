package xyz.draumaz.sustenance.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.util.FoodNutrients
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
internal fun CompactNutritionFacts(
    food: FoodNutrients,
    onDismiss: () -> Unit,
    onBounds: (Rect) -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val haptic = LocalHapticFeedback.current
    val grams = stringResource(R.string.unit_g)
    val unit = if (food.servingUnit == "ml") stringResource(R.string.unit_ml) else grams
    val portion = food.servingSize.removeSuffix(food.servingUnit).removeSuffix(".0")
    Surface(
        modifier = Modifier.onGloballyPositioned {
            onBounds(Rect(it.positionOnScreen(), it.size.toSize()))
        }.fillMaxWidth().padding(12.dp),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(2.dp, ink),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = ink,
    ) {
        Column {
            Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.nutrition_facts), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
                Text("$portion $unit", style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                    onDismiss()
                }) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.close), Modifier.size(18.dp))
                }
            }
            HorizontalDivider(thickness = 5.dp, color = ink)
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.nutrition_calories), Modifier.weight(1f),
                    fontWeight = FontWeight.Black)
                Text(food.calories.roundToInt().toString(), fontWeight = FontWeight.Black)
            }
            HorizontalDivider(color = ink)
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                @Composable
                fun RowScope.macro(title: String, value: Double) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(title, style = MaterialTheme.typography.labelSmall)
                        Text("${formatNutrient(value)} $grams", style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold)
                    }
                }
                macro(stringResource(R.string.nutrition_fat), food.fat)
                macro(stringResource(R.string.metric_carbs), food.carbs)
                macro(stringResource(R.string.nutrition_protein), food.protein)
            }
        }
    }
}

// Reveal more of the full-sized label as the card grows, without stretching its text.
private class ReviewClip(val fraction: Float) : Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val inset = size.height * (1f - fraction) / 2
        return Outline.Rounded(androidx.compose.ui.geometry.RoundRect(
            Rect(0f, inset, size.width, size.height - inset),
            androidx.compose.ui.geometry.CornerRadius(with(density) { 28.dp.toPx() }),
        ))
    }
}

/** The preview and review are in different windows. Match their centres in screen coordinates. */
@Composable
internal fun Modifier.reviewExpansion(origin: Rect?, onDismiss: () -> Unit): Modifier {
    if (origin == null || origin.isEmpty) return this
    val progress = remember { Animatable(0f) }
    val opacity = remember { Animatable(0f) }
    var window by remember { mutableStateOf(Rect.Zero) }
    var card by remember { mutableStateOf(Rect.Zero) }
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(window.isEmpty, card.isEmpty) {
        if (!window.isEmpty && !card.isEmpty) {
            // Match the dashboard fly-in. Let the card open before revealing its text.
            launch { opacity.animateTo(1f, flyFadeIn()) }
            progress.animateTo(1f, flyOpen())
        }
    }
    // The dialog needs room to move outside its final bounds. Preserve outside-tap dismissal.
    return fillMaxSize()
        .onGloballyPositioned { window = Rect(it.positionOnScreen(), it.size.toSize()) }
        .pointerInput(Unit) {
            detectTapGestures { if (it + window.topLeft !in card) dismiss() }
        }
        .wrapContentSize()
        .onGloballyPositioned { card = Rect(it.positionOnScreen(), it.size.toSize()) }
        .graphicsLayer {
            if (card.isEmpty) {
                alpha = 0f
            } else {
                alpha = opacity.value
                val remaining = 1f - progress.value
                val delta = (origin.center - card.center) * remaining
                translationX = delta.x
                translationY = delta.y
                scaleX = 1f + (origin.width / card.width - 1f) * remaining
                scaleY = scaleX
                val height = card.height + (origin.height - card.height) * remaining
                clip = remaining > 0f
                if (clip) shape = ReviewClip((height / (card.height * scaleX)).coerceIn(0f, 1f))
            }
        }
}
