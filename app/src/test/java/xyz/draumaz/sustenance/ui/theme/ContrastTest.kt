package xyz.draumaz.sustenance.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.draumaz.sustenance.data.Metric

class ContrastTest {
    @Test
    fun progressAndTrackShareReadableText() {
        val accents = Metric.entries.map { it.accent } + listOf(Color(0xFFAB6161), Color(0xFF4BE8C8))
        val palettes = listOf(
            Color(0xFF192421) to Color(0xFFE0EAE5),
            Color(0xFFE5F0EB) to Color(0xFF141D1A),
            Color(0xFF152359) to Color(0xFFF4F4FF),
        )
        for ((track, ink) in palettes) {
            assertTrue(contrast(track, ink) >= 4.5f)
            for (accent in accents) {
                val fill = accent.legibleAgainst(ink, track)
                assertTrue(contrast(fill, ink) >= 4.5f)
                if (contrast(accent, ink) >= 4.5f) assertEquals(accent, fill)
            }
        }
    }

    @Test
    fun smallAccentsAdaptToBothLightAndDarkContainers() {
        for ((surface, ink) in listOf(Color.White to Color.Black, Color.Black to Color.White)) {
            val icon = surface.legibleAgainst(surface, ink, 3f)
            assertTrue(contrast(icon, surface) >= 3f)
            assertTrue(contrast(icon, surface) < 3.1f)
        }
    }
}
