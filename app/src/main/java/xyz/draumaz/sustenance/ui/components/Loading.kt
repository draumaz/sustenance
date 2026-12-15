package xyz.draumaz.sustenance.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class MorphingScallopedShape(
    private val phase: Float,
    private val bumpDepthFactor: Float,
    private val bumpsCount: Float = 12f
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = Path()
        val width = size.width
        val height = size.height
        val radius = height / 2f
        
        val bumpDepth = with(density) { 4.dp.toPx() } * bumpDepthFactor
        val numPoints = 180

        fun getPoint(p: Float): Pair<Offset, Offset> {
            val straight = (width - (2 * radius)).coerceAtLeast(0f)
            val arc = PI.toFloat() * radius
            val total = 2 * straight + 2 * arc
            val d = p * total
            
            return when {
                d < straight -> {
                    Offset(radius + d, 0f) to Offset(0f, -1f)
                }
                d < straight + arc -> {
                    val angle = 1.5f * PI.toFloat() + (d - straight) / radius
                    val n = Offset(cos(angle), sin(angle))
                    Offset(width - radius, radius) + n * radius to n
                }
                d < 2 * straight + arc -> {
                    Offset(width - radius - (d - (straight + arc)), height) to Offset(0f, 1f)
                }
                else -> {
                    val angle = 0.5f * PI.toFloat() + (d - (2 * straight + arc)) / radius
                    val n = Offset(cos(angle), sin(angle))
                    Offset(radius, radius) + n * radius to n
                }
            }
        }

        for (i in 0..numPoints) {
            val p = i.toFloat() / numPoints
            val (pos, normal) = getPoint(p)
            val bump = sin(p * bumpsCount * 2 * PI.toFloat() + phase) * bumpDepth
            val finalPos = pos + normal * bump
            if (i == 0) path.moveTo(finalPos.x, finalPos.y) else path.lineTo(finalPos.x, finalPos.y)
        }
        
        path.close()
        return Outline.Generic(path)
    }
}

/** How long each shape morph takes in the loading indicator. */
private const val MorphStepMillis = 650

/**
 * Four passes through the seven-shape sequence — 28 morphs of 90° each, so the step rotation
 * totals 2520° (a multiple of 360°) and the animation loops without a visible jump.
 */
private const val RotationLoopMorphs = 28

/** The continuous part of the spin, matching Material's loading indicator (360° per 4666ms). */
private const val GlobalRotationDurationMillis = 4666
private const val StepRotationDegrees = 90f

/**
 * Material 3's morphing loading indicator (the shape Today's pull-to-refresh uses), scaled up
 * for the AI analysis overlay, with its kinetic spring snapback preserved.
 *
 * Material's [androidx.compose.material3.LoadingIndicator] cuts its per-morph spring off at a
 * visibility threshold and then waits out a fixed interval, so at 200dp every morph visibly
 * jumps from mid-spring into the next shape. This draws the same shape sequence and spring
 * response on a continuous clock: each morph plays the spring to settlement (spin runs ahead,
 * overshoots, snaps back, then transforms), and the next morph starts exactly where it stopped.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MorphingLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val polygons = LoadingIndicatorDefaults.IndeterminateIndicatorPolygons
    val morphs = remember(polygons) {
        val normalized = polygons.map { it.normalized() }
        normalized.indices.map { i ->
            Morph(normalized[i], normalized[(i + 1) % normalized.size])
        }
    }
    val scaleFactor = remember(polygons) {
        val activeScale = LoadingIndicatorDefaults.IndicatorSize.value / min(
            LoadingIndicatorDefaults.ContainerWidth.value,
            LoadingIndicatorDefaults.ContainerHeight.value,
        )
        calculateScaleFactor(polygons) * activeScale
    }
    val transition = rememberInfiniteTransition(label = "morphing_loading")

    // Counts morphs, not cycles: the fractional part is the progress through the active morph.
    val morphPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = RotationLoopMorphs.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(MorphStepMillis * RotationLoopMorphs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "morph_phase",
    )
    val globalRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(GlobalRotationDurationMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "global_rotation",
    )

    val path = remember { Path() }
    val scaleMatrix = remember { Matrix() }
    Canvas(modifier) {
        val completedSteps = morphPhase.toInt()
        val index = completedSteps % morphs.size
        val local = (morphPhase - completedSteps).coerceIn(0f, 1f)
        val spring = springProgress(local)
        // Each completed morph advances 90°, matching Material's step rotation; the spring term
        // carries the overshoot and snapback within the step. Reset is a whole number of turns.
        val rotation = (completedSteps + spring) * StepRotationDegrees + globalRotation
        rotate(rotation) {
            val shapePath = morphs[index].buildPath(spring, path)
            scaleMatrix.reset()
            scaleMatrix.scale(
                x = size.width * scaleFactor,
                y = size.height * scaleFactor,
            )
            shapePath.transform(scaleMatrix)
            shapePath.translate(size.center - shapePath.getBounds().center)
            drawPath(shapePath, color = color)
        }
    }
}

/**
 * Material's loading-indicator morph spring (damping 0.6, stiffness 200) over one 650ms step,
 * pinned to exactly 0 at the start and 1 at the end so consecutive morphs join without a jump.
 * The curve overshoots 1 and settles back, which is the kinetic snapback at the end of each step.
 */
private fun springProgress(progress: Float): Float {
    if (progress <= 0f) return 0f
    if (progress >= 1f) return 1f
    val stepSeconds = MorphStepMillis / 1000.0
    val dampingRatio = 0.6
    val omega = sqrt(200.0)
    val omegaD = omega * sqrt(1.0 - dampingRatio * dampingRatio)
    fun raw(time: Double): Double =
        1.0 - exp(-dampingRatio * omega * time) *
            (cos(omegaD * time) + (dampingRatio * omega / omegaD) * sin(omegaD * time))
    val end = raw(stepSeconds)
    return (raw(progress * stepSeconds) - progress * (end - 1.0)).toFloat()
}

private fun Morph.buildPath(progress: Float, path: Path): Path {
    val cubics = asCubics(progress)
    path.rewind()
    if (cubics.isNotEmpty()) {
        val first = cubics.first()
        path.moveTo(first.anchor0X, first.anchor0Y)
        for (cubic in cubics) {
            path.cubicTo(
                cubic.control0X, cubic.control0Y,
                cubic.control1X, cubic.control1Y,
                cubic.anchor1X, cubic.anchor1Y,
            )
        }
        path.close()
    }
    return path
}

/**
 * The same fit factor Material's loading indicator uses: keeps the rotating shapes inside their
 * bounds without clipping.
 */
private fun calculateScaleFactor(polygons: List<RoundedPolygon>): Float {
    var scaleFactor = 1f
    val bounds = FloatArray(4)
    val maxBounds = FloatArray(4)
    for (polygon in polygons) {
        polygon.calculateBounds(bounds)
        polygon.calculateMaxBounds(maxBounds)
        val scaleX = (bounds[2] - bounds[0]) / (maxBounds[2] - maxBounds[0])
        val scaleY = (bounds[3] - bounds[1]) / (maxBounds[3] - maxBounds[1])
        scaleFactor = min(scaleFactor, max(scaleX, scaleY))
    }
    return scaleFactor
}
