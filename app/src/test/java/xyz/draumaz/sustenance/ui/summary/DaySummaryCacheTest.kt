package xyz.draumaz.sustenance.ui.summary

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import xyz.draumaz.sustenance.util.DaySummaryText
import xyz.draumaz.sustenance.util.runCatchingCancellable
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DaySummaryCacheTest {
    private var date = LocalDate.of(2026, 12, 31)
    private val text = DaySummaryText("A headline", listOf("First", "Second"), listOf("A suggestion"))

    private fun cache() = DaySummaryCache(ApplicationProvider.getApplicationContext()) { date }

    @Test
    fun reopenedInsightsKeepsYesterdaysWriteupEvenAfterTodaysFirstLog() = runBlocking {
        val initial = cache().generate(date, yesterday = true) { text }
        assertEquals(DaySummaryState.Ready(text, yesterday = true), initial)
        val reopened = cache()
        assertEquals(initial, reopened.lookup())
        assertEquals(initial, reopened.generate(date, yesterday = false) { error("Duplicate request") })
        date = date.plusDays(1)
        assertNull(reopened.lookup())
        assertEquals(DaySummaryState.Ready(text, false), reopened.generate(date, false) { text })
    }

    @Test
    fun concurrentRequestsUseOneResponse() = runBlocking {
        val start = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val first = async {
            cache().generate(date, false) {
                start.complete(Unit)
                finish.await()
                text
            }
        }
        start.await()
        val second = async { cache().generate(date, false) { error("Duplicate request") } }
        finish.complete(Unit)
        assertEquals(first.await(), second.await())
    }

    @Test
    fun failedRequestCanBeRetriedAndLateResponseDoesNotCountForNextDay() = runBlocking {
        val cache = cache()
        val failure = runCatchingCancellable { cache.generate(date, false) { error("Offline") } }
        assertEquals("Offline", failure.exceptionOrNull()?.message)
        assertNull(cache.lookup())
        assertNull(cache.generate(date, false) {
            date = date.plusDays(1)
            text
        })
        assertNull(cache.lookup())
        assertEquals(DaySummaryState.Ready(text, true), cache.generate(date, true) { text })
    }
}
