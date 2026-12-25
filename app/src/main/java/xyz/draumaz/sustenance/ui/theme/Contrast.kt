package xyz.draumaz.sustenance.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

internal fun contrast(a: Color, b: Color): Float {
    val x = a.luminance()
    val y = b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

// Keep as much of a metric's original colour as possible. For a progress fill the
// foreground straddles two backgrounds, so adjust the fill toward the empty track.
internal fun Color.legibleAgainst(background: Color, fallback: Color, minimum: Float = 4.5f): Color {
    if (contrast(this, background) >= minimum) return this
    var low = 0f
    var high = 1f
    repeat(9) {
        val mid = (low + high) / 2f
        if (contrast(lerp(this, fallback, mid), background) >= minimum) high = mid else low = mid
    }
    return lerp(this, fallback, high)
}
