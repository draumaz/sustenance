package xyz.draumaz.sustenance.ui.components

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35])
class ViewfinderSizeTest {
    @Test
    fun `item chip sits midway between the viewfinder and detail fields on tall screens`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = ComposeView(activity)
        var frame = Rect.Zero
        var chip = Rect.Zero
        view.setContent {
            ViewfinderLayout(preview = { Box(it.onGloballyPositioned { c -> frame = c.boundsInRoot() }) }) {
                Box(Modifier.height(72.dp).fillMaxWidth().onGloballyPositioned { chip = it.boundsInRoot() })
            }
        }
        activity.setContentView(view)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 1080, 2000)
        assertEquals(1296f, frame.height, 1f)
        assertEquals(chip.top - frame.bottom, 2000f - chip.bottom, 1f)
    }

    @Test
    fun `scan card fits below the complete viewfinder with keyboard open`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = ComposeView(activity)
        var frame = IntSize.Zero
        var card = IntSize.Zero
        view.setContent {
            ViewfinderLayout(preview = { Box(it.onSizeChanged { size -> frame = size }) }) {
                Box(Modifier.height(72.dp).onSizeChanged { card = it })
            }
        }
        activity.setContentView(view)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 1080, 800)
        assertEquals(800, frame.height + card.height)
        assertEquals(frame.height * 0.75, frame.width.toDouble(), 0.5)
    }

    @Test
    fun `frame fits above the keyboard and recovers its width when dismissed`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = ComposeView(activity)
        var frame = IntSize.Zero
        view.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.viewfinderSize().onSizeChanged { frame = it })
            }
        }
        activity.setContentView(view)
        fun measure(height: Int): IntSize {
            view.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, 1080, height)
            return frame
        }
        assertEquals(IntSize(972, 1296), measure(1600))
        assertEquals(IntSize(600, 800), measure(800))
        assertEquals(IntSize(972, 1296), measure(1600))
    }
}
