package xyz.draumaz.sustenance.wear.tile

import android.content.Context
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders as Layout
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.DimensionBuilders.DpProp
import androidx.wear.protolayout.expression.AnimationParameterBuilders as Animation
import androidx.wear.protolayout.expression.DynamicBuilders.DynamicFloat
import xyz.draumaz.sustenance.wear.R

private const val EDGE = "fasting-edge"
private const val FULL = "fasting-full"

internal fun fastingResources(version: String): ResourceBuilders.Resources {
    fun bubbles(drawable: Int) = ResourceBuilders.ImageResource.Builder()
        .setAndroidResourceByResId(ResourceBuilders.AndroidImageResourceByResId.Builder()
            .setResourceId(drawable).build())
        .build()
    return ResourceBuilders.Resources.Builder().setVersion(version)
        .addIdToImageMapping(EDGE, bubbles(R.drawable.fasting_edge))
        .addIdToImageMapping(FULL, bubbles(R.drawable.fasting_full))
        .build()
}

// Watch 2 resolves standard vectors but rejects animated drawable resources. Move a
// repeating strip in the renderer instead, with one extra period outside the viewport.
@Suppress("DEPRECATION")
private fun animation(id: String, width: Float, height: Float, animated: Boolean): Layout.Image {
    val image = Layout.Image.Builder().setResourceId(id)
        .setWidth(dp(width)).setHeight(dp(height * 1.5f))
        .setContentScaleMode(Layout.CONTENT_SCALE_MODE_FILL_BOUNDS)
    if (animated) {
        val spec = Animation.AnimationSpec.Builder()
            .setAnimationParameters(Animation.AnimationParameters.Builder()
                .setDurationMillis(if (id == EDGE) 5200L else 8000L)
                .setEasing(Animation.Easing.cubicBezier(0f, 0f, 1f, 1f)).build())
            .setRepeatable(Animation.Repeatable.INFINITE_REPEATABLE_WITH_RESTART)
            .build()
        val shift = DynamicFloat.animate(height / 4f, -height / 4f, spec)
        image.setModifiers(ModifiersBuilders.Modifiers.Builder()
            .setTransformation(ModifiersBuilders.Transformation.Builder()
                .setTranslationY(DpProp.Builder(0f).setDynamicValue(shift).build()).build())
            .build())
    }
    return image.build()
}

/** Match the Glance widget’s 24 × 120 visible strip. Its resting edge is at x = 8. */
internal fun Context.fastingFill(width: Float, height: Float, progress: Float, animated: Boolean): Layout.Box {
    val layer = Layout.Box.Builder().setWidth(expand()).setHeight(expand())
        .setHorizontalAlignment(Layout.HORIZONTAL_ALIGN_LEFT)
    if (progress <= 0f) return layer.build()

    val complete = progress >= 1f
    val edge = if (!complete) (height / 5f).coerceIn(10f, 48f) else 0f
    val solid = (width * progress - edge / 3f).coerceAtLeast(0f)
    val row = Layout.Row.Builder().setHeight(expand())
    if (solid > 0f) {
        row.addContent(Layout.Box.Builder().setWidth(dp(solid)).setHeight(expand())
            .setModifiers(ModifiersBuilders.Modifiers.Builder()
                .setBackground(ModifiersBuilders.Background.Builder()
                    .setColor(argb(getColor(R.color.widget_fasting_fill))).build())
                .build()).build())
    }
    if (edge > 0f) row.addContent(animation(EDGE, edge, height, animated))
    layer.addContent(row.build())
    if (complete) layer.addContent(animation(FULL, width, height, animated))
    return layer.build()
}
