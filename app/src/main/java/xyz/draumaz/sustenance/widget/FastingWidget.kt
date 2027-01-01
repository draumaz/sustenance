package xyz.draumaz.sustenance.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.annotation.ColorRes
import androidx.compose.ui.graphics.Color
import android.text.format.DateFormat
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider as GlanceColor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import xyz.draumaz.sustenance.MainActivity
import xyz.draumaz.sustenance.R
import xyz.draumaz.sustenance.SustenanceApp
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** What the fasting widget needs to draw; [lastLog] null means unknown or nothing logged. */
internal data class FastState(
    val lastLog: Instant?,
    val goalHours: Float,
    val now: Instant,
    val remainingKcal: Int? = null,
) {
    val elapsed: Duration get() = lastLog?.let { Duration.between(it, now).coerceAtLeast(Duration.ZERO) } ?: Duration.ZERO
    val progress: Float
        get() = if (lastLog == null || goalHours <= 0f) 0f
        else (elapsed.toMillis() / (goalHours * 3_600_000f)).coerceIn(0f, 1f)
    val goalReached: Boolean get() = lastLog != null && progress >= 1f
}

/** Which fill the fasting widget should draw for the current fast. */
internal enum class FastingFill { None, Partial, Full }

internal fun FastState.fillMode(): FastingFill = when {
    lastLog == null || progress <= 0f -> FastingFill.None
    goalReached -> FastingFill.Full
    else -> FastingFill.Partial
}

/**
 * Home-screen fasting timer: the whole widget fills left to right as the current fast approaches
 * the fasting goal. The elapsed time is a launcher-ticked TextClock (see [ElapsedClock]), so it
 * stays right to the minute between renders; the fill only moves when the widget re-renders (the shared 30-minute refresh, plus every food log
 * and dashboard refresh), which suits a bar that's meant to creep in over many hours anyway.
 */
class FastingWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as SustenanceApp
        val settings = app.settings
        val initialLastLog = readLastLog(app, settings.fastBreakingCalories.first())
        val initialGoal = settings.fastingGoalHours.first()
        val initialFast = app.calorieFasting.snapshot.first()

        provideContent {
            // Glance runs provideGlance once per session and keeps the session composing for a
            // while after each update, so values read up there stay stale for any update() that
            // lands inside it: opening the app refreshes the widget, so an edit made in the app
            // right after always hit a live session and never showed. Everything that moves the
            // widget is followed here instead, so the open session recomposes as soon as it
            // changes; a fresh session reads the same values in provideGlance as before.
            val goalHours by settings.fastingGoalHours.collectAsState(initialGoal)
            val lastLog by remember { lastLogUpdates(app) }.collectAsState(initialLastLog)
            // The fill is relative to now, so take the time anew whenever an input changes.
            val fast by app.calorieFasting.snapshot.collectAsState(initialFast)
            val state = remember(lastLog, goalHours, fast.remainingKcal) {
                FastState(lastLog, goalHours, Instant.now(), fast.remainingKcal)
            }
            LaunchedEffect(state.lastLog) { scheduleDayRollover(context, state.lastLog, state.now) }
            FastingContent(state)
        }
    }
}

/**
 * The last meal at the fast-breaking threshold. Without the background-read permission the live
 * read fails (returns null), so fall back to the last time the dashboard saw, which uses the
 * same threshold.
 */
internal suspend fun readLastLog(app: SustenanceApp, threshold: Int): Instant? {
    val live = if (app.healthConnect.isAvailable) app.healthConnect.readLastFoodLogTime(threshold.toDouble()) else null
    return live ?: app.settings.getCachedLastLogTime()
}

/**
 * Re-reads the last meal when the fast-breaking threshold changes (a smaller snack may no longer
 * count) or Health Connect reports new data (our own food logs at once, other apps' within its
 * 30-second poll). The first combination is skipped: provideGlance has just read exactly that.
 */
@OptIn(ExperimentalCoroutinesApi::class)
private fun lastLogUpdates(app: SustenanceApp): Flow<Instant?> =
    combine(
        app.settings.fastBreakingCalories.distinctUntilChanged(),
        app.healthConnect.changes.onStart { emit(Unit) },
    ) { threshold, _ -> threshold }
        .drop(1)
        .mapLatest { readLastLog(app, it) }

/**
 * Aspect ratio and resting-edge offset of widget_fasting_bubbles (viewport 24x120, resting
 * meniscus at x=8). Scaling the strip's width with widget height keeps the bubbles circular
 * across compact, medium, and large placements.
 */
private const val BUBBLE_EDGE_ASPECT = 24f / 120f
private const val BUBBLE_EDGE_FILL_FRACTION = 8f / 24f

/** Internal so tests can render it at a given size without Health Connect. */
@Composable
internal fun FastingContent(state: FastState) {
    val context = LocalContext.current
    val size = LocalSize.current
    val textColor = context.dayNight(R.color.widget_fasting_text)
    val remaining = state.remainingKcal?.let { context.getString(R.string.widget_fasting_remaining, it.toString()) }
    val compact = size.height < 72.dp
    // The lock-screen hub (and 4x2+ home-screen placements) hand us roughly 400x250dp: there the
    // medium layout is a small block lost in the middle, so spread it out and scale the clock.
    val large = size.height >= 140.dp && size.width >= 220.dp

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(context.dayNight(R.color.widget_fasting_track))
            .cornerRadius(if (large) 24.dp else 20.dp)
            .clickable(
                actionStartActivity(
                    Intent(context, MainActivity::class.java)
                        .setAction(MainActivity.ACTION_OPEN_FASTING_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                ),
            ),
    ) {
        when (state.fillMode()) {
            FastingFill.Partial -> {
                val fillWidth = size.width * state.progress
                // A fast in progress: solid fill, then the constant bubbling liquid edge (see
                // widget_fasting_bubbles). The resting meniscus sits a third of the way into the
                // strip, so the solid box stops that far short of the progress point.
                val edgeWidth = (size.height * BUBBLE_EDGE_ASPECT).coerceIn(10.dp, 48.dp)
                Row(GlanceModifier.fillMaxHeight()) {
                    val boxWidth = fillWidth - edgeWidth * BUBBLE_EDGE_FILL_FRACTION
                    if (boxWidth > 0.dp) {
                        Box(
                            GlanceModifier
                                .width(boxWidth)
                                .fillMaxHeight()
                                .background(context.dayNight(R.color.widget_fasting_fill)),
                        ) {}
                    }
                    AndroidRemoteViews(
                        RemoteViews(context.packageName, R.layout.widget_fasting_bubble_edge),
                        GlanceModifier.width(edgeWidth).fillMaxHeight(),
                    )
                }
            }
            FastingFill.Full -> {
                // Goal reached: use the actual laid-out width, not LocalSize.width * progress.
                // On some hosts (e.g. the Surface Duo launcher), SizeMode.Exact falls back to
                // estimated orientation sizes, so LocalSize can be much narrower than the widget
                // the launcher actually draws; sizing from it stops the fill short of the edge.
                Box(
                    GlanceModifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .background(context.dayNight(R.color.widget_fasting_fill)),
                ) {}
                // Bubbles drift bottom-to-top across the full fill behind the text.
                AndroidRemoteViews(
                    RemoteViews(context.packageName, R.layout.widget_fasting_full_bubbles),
                    GlanceModifier.fillMaxSize(),
                )
            }
            FastingFill.None -> Unit
        }

        if (compact && remaining != null && size.width < 180.dp) {
            // A narrow single-cell widget has room for two short lines, but not both side by side.
            val scale = fitScale(
                context = context,
                lines = listOf(
                    TextFitLine(listOf(elapsedFitRun(context, state, 16f))),
                    TextFitLine(listOf(TextFitRun(remaining, 11f, TextFitWeight.Medium))),
                ),
                availableWidthDp = (size.width - 16.dp).value,
                availableHeightDp = (size.height - 4.dp).value,
            )
            Column(
                modifier = GlanceModifier.fillMaxSize().padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Elapsed(state, 16f, scale)
                Text(
                    text = remaining,
                    maxLines = 1,
                    style = TextStyle(color = textColor, fontSize = fittedSp(11f, scale), fontWeight = FontWeight.Medium),
                )
            }
        } else if (compact) {
            val clockPreferredSp = if (size.height < 52.dp) 16f else 19f
            val goal = remaining ?: if (size.width >= 180.dp) {
                compactGoalText(context, state, full = size.width >= 240.dp)
            } else {
                null
            }
            val elapsedRun = elapsedFitRun(context, state, clockPreferredSp)
            val compactLine = if (goal != null) {
                listOf(elapsedRun.copy(gapAfterDp = 4f), TextFitRun(goal, 11f, TextFitWeight.Medium))
            } else {
                listOf(elapsedRun)
            }
            val scale = fitScale(
                context = context,
                lines = listOf(TextFitLine(compactLine)),
                availableWidthDp = (size.width - 12.dp * 2).value,
                availableHeightDp = size.height.value,
            )
            Row(
                modifier = GlanceModifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Elapsed(state, clockPreferredSp, scale)
                if (goal != null) {
                    Spacer(GlanceModifier.defaultWeight())
                    Text(
                        text = goal,
                        maxLines = 1,
                        style = TextStyle(color = textColor, fontSize = fittedSp(11f, scale), fontWeight = FontWeight.Medium),
                    )
                }
            }
        } else if (large) {
            val label = remaining ?: context.getString(R.string.time_since_last_ate)
            val percent = if (state.lastLog != null) percentText(context, state) else null
            // Sized so the widest reading ("1d 23h 59m") still fits on one line.
            val clockPreferredSp = minOf(size.height.value * 0.22f, size.width.value * 0.13f).coerceIn(28f, 56f)
            val footer = footerText(context, state, withGoalTime = false, withSince = true)
            val headerRuns = if (percent != null) {
                listOf(
                    TextFitRun(label, 15f, TextFitWeight.Medium, gapAfterDp = 8f),
                    TextFitRun(percent, 15f, TextFitWeight.Bold),
                )
            } else {
                listOf(TextFitRun(label, 15f, TextFitWeight.Medium))
            }
            val scale = fitScale(
                context = context,
                lines = listOf(
                    TextFitLine(headerRuns),
                    TextFitLine(listOf(elapsedFitRun(context, state, clockPreferredSp))),
                    TextFitLine(listOf(TextFitRun(footer, 14f, TextFitWeight.Normal))),
                ),
                availableWidthDp = (size.width - 22.dp * 2).value,
                availableHeightDp = (size.height - 20.dp * 2).value,
            )
            Column(modifier = GlanceModifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 20.dp)) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = label,
                        maxLines = 1,
                        style = TextStyle(color = textColor, fontSize = fittedSp(15f, scale), fontWeight = FontWeight.Medium),
                    )
                    Spacer(GlanceModifier.defaultWeight())
                    if (percent != null) {
                        Text(
                            text = percent,
                            maxLines = 1,
                            style = TextStyle(color = textColor, fontSize = fittedSp(15f, scale), fontWeight = FontWeight.Bold),
                        )
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                Elapsed(state, clockPreferredSp, scale)
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    text = footer,
                    maxLines = 1,
                    modifier = GlanceModifier.fillMaxWidth(),
                    style = TextStyle(color = textColor, fontSize = fittedSp(14f, scale)),
                )
            }
        } else {
            val label = remaining ?: context.getString(R.string.time_since_last_ate)
            val footer = footerText(context, state, withGoalTime = true, withSince = size.width >= 260.dp)
            val clockPreferredSp = if (size.height >= 110.dp && size.width >= 160.dp) 32f else 24f
            val scale = fitScale(
                context = context,
                lines = listOf(
                    TextFitLine(listOf(TextFitRun(label, 12f, TextFitWeight.Medium)), gapAfterDp = 2f),
                    TextFitLine(listOf(elapsedFitRun(context, state, clockPreferredSp)), gapAfterDp = 2f),
                    TextFitLine(listOf(TextFitRun(footer, 11f, TextFitWeight.Normal))),
                ),
                availableWidthDp = (size.width - 14.dp * 2).value,
                availableHeightDp = (size.height - 10.dp * 2).value,
            )
            Column(
                modifier = GlanceModifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    maxLines = 1,
                    style = TextStyle(color = textColor, fontSize = fittedSp(12f, scale), fontWeight = FontWeight.Medium),
                )
                Spacer(GlanceModifier.height(2.dp))
                Elapsed(state, clockPreferredSp, scale)
                Spacer(GlanceModifier.height(2.dp))
                // At 11sp the goal time and the start time only fit on one line together from
                // about this width; below it the goal time wins, being the one not shown elsewhere.
                Text(
                    text = footer,
                    maxLines = 1,
                    modifier = GlanceModifier.fillMaxWidth(),
                    style = TextStyle(color = textColor, fontSize = fittedSp(11f, scale)),
                )
            }
        }
    }
}

/** The run to measure for [Elapsed]: its no-data label, or a worst-case clock reading. */
private fun elapsedFitRun(context: Context, state: FastState, preferredSp: Float): TextFitRun {
    val lastLog = state.lastLog
    return if (lastLog == null) {
        TextFitRun(
            text = context.getString(R.string.widget_fasting_no_data),
            preferredSp = 13f,
            weight = TextFitWeight.Bold,
        )
    } else {
        val clock = ElapsedClock.of(lastLog, state.now)
        TextFitRun(
            text = clockSampleText(context, clock.days),
            preferredSp = preferredSp,
            weight = TextFitWeight.Bold,
        )
    }
}

/**
 * The widest text the TextClock can show for the current day count, so fitting doesn't depend on
 * the current minute's digits. Quoted pattern characters are literals ("h"/"m" in "H'h' m'm'");
 * unquoted time tokens get two digits.
 */
private fun clockSampleText(context: Context, days: Long): String {
    val pattern = if (days > 0) {
        context.getString(R.string.widget_fasting_clock_days, days)
    } else {
        context.getString(R.string.widget_fasting_clock)
    }
    val out = StringBuilder(pattern.length)
    var quoted = false
    for (ch in pattern) {
        if (ch == '\'') {
            quoted = !quoted
            continue
        }
        if (quoted) {
            out.append(ch)
        } else {
            when (ch) {
                'H', 'h', 'K', 'k', 'm', 's' -> out.append("88")
                else -> out.append(ch)
            }
        }
    }
    return out.toString()
}

@Composable
private fun Elapsed(state: FastState, preferredFontSp: Float, scale: Float) {
    val context = LocalContext.current
    if (state.lastLog == null) {
        Text(
            text = context.getString(R.string.widget_fasting_no_data),
            maxLines = 1,
            style = TextStyle(
                color = context.dayNight(R.color.widget_fasting_text),
                fontSize = fittedSp(13f, scale),
                fontWeight = FontWeight.Bold,
            ),
        )
        return
    }
    val fontSize = fittedSp(preferredFontSp, scale)
    val clock = ElapsedClock.of(state.lastLog, state.now)
    val pattern = if (clock.days > 0) context.getString(R.string.widget_fasting_clock_days, clock.days)
    else context.getString(R.string.widget_fasting_clock)
    val views = RemoteViews(context.packageName, R.layout.widget_fasting_clock).apply {
        // Both formats, since TextClock picks one by the device's 12/24-hour setting.
        setCharSequence(R.id.fasting_clock, "setFormat12Hour", pattern)
        setCharSequence(R.id.fasting_clock, "setFormat24Hour", pattern)
        setString(R.id.fasting_clock, "setTimeZone", clock.timeZoneId)
        setTextViewTextSize(R.id.fasting_clock, TypedValue.COMPLEX_UNIT_SP, fontSize.value)
    }
    // Glance's host box for embedded RemoteViews ignores the layout's wrap_content and takes all
    // the remaining height, pushing the footer out of the widget, so size it to one line here.
    val fontScale = context.resources.configuration.fontScale
    AndroidRemoteViews(views, GlanceModifier.height((fontSize.value * fontScale * 1.3f).dp))
}

private fun FastState.goalHoursLabel(): String =
    if (goalHours % 1f == 0f) goalHours.toInt().toString() else goalHours.toString()

private fun FastState.goalLabel(context: Context): String =
    if (goalReached) context.getString(R.string.widget_fasting_goal_reached)
    else context.getString(R.string.widget_fasting_goal, goalHoursLabel())

/** When the current fast meets the goal, or null with no fast or once it's been met. */
private fun goalMetTime(context: Context, state: FastState): String? {
    val lastLog = state.lastLog ?: return null
    if (state.goalReached) return null
    val goalMet = lastLog.plusMillis((state.goalHours * 3_600_000f).toLong())
    // Follows the device's 12/24-hour setting, like the dashboard's fasting timer.
    return DateFormat.getTimeFormat(context).format(Date.from(goalMet))
}

/** The compact layout's goal: with when it's met if [full], or just that time if not. */
private fun compactGoalText(context: Context, state: FastState, full: Boolean): String {
    val at = goalMetTime(context, state) ?: return state.goalLabel(context)
    return if (full) context.getString(R.string.widget_fasting_goal_by, state.goalHoursLabel(), at)
    else context.getString(R.string.widget_fasting_by, at)
}

/** The progress, plus when the goal will be met while the fast is still short of it. */
private fun percentText(context: Context, state: FastState): String {
    val percent = (state.progress * 100).toInt()
    val at = goalMetTime(context, state) ?: return context.getString(R.string.widget_fasting_percent, percent)
    return context.getString(R.string.widget_fasting_percent_eta, percent, at)
}

/**
 * The goal (with when it'll be met, if [withGoalTime] and it's still ahead) and when the fast
 * began, if [withSince]. The large layout has the goal time up by the percentage already.
 */
private fun footerText(context: Context, state: FastState, withGoalTime: Boolean, withSince: Boolean): String {
    val at = if (withGoalTime) goalMetTime(context, state) else null
    val goal = if (at != null) context.getString(R.string.widget_fasting_goal_by, state.goalHoursLabel(), at)
    else state.goalLabel(context)
    val lastLog = state.lastLog
    if (lastLog == null || !withSince) return goal
    val since = DateFormat.getTimeFormat(context).format(Date.from(lastLog))
    return "$goal · ${context.getString(R.string.widget_fasting_since, since)}"
}

/**
 * Glance 1.1 keeps resource-backed ColorProviders library-internal, so resolve the color
 * resource (dynamic system colors on API 31+) under both night modes and hand Glance the pair.
 * The palette is baked in at render time, so a wallpaper change shows on the next refresh.
 */
private fun Context.dayNight(@ColorRes id: Int): GlanceColor {
    fun resolve(night: Boolean): Color {
        val config = Configuration(resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        return Color(createConfigurationContext(config).getColor(id))
    }
    return ColorProvider(day = resolve(false), night = resolve(true))
}

/**
 * A TextClock can only show the current time, so it's given a time zone offset by minus the last
 * meal's time of day: its "time" is then the time since that meal, ticking once a minute with no
 * renders. That wraps every 24 hours, so whole days are baked into the pattern at render time
 * ([days]) and [scheduleDayRollover] re-renders at the next day boundary. Works in whole minutes:
 * the minute flips with the wall clock, so it can read up to a minute short.
 */
internal class ElapsedClock(val days: Long, val timeZoneId: String) {
    companion object {
        fun of(lastLog: Instant?, now: Instant): ElapsedClock {
            val nowMinute = Math.floorDiv(now.epochSecond, 60L)
            // A meal stamped in the future (clock skew) counts as just eaten rather than wrapping.
            val startMinute = minOf(lastLog?.let { Math.floorDiv(it.epochSecond, 60L) } ?: nowMinute, nowMinute)
            val days = (nowMinute - startMinute) / MINUTES_PER_DAY
            // Shown time of day = now + offset = now - start (mod one day). Any offset is
            // equivalent mod a day, so pick the one within ±12h that GMT zone IDs accept.
            var offset = Math.floorMod(-startMinute, MINUTES_PER_DAY)
            if (offset > MINUTES_PER_DAY / 2) offset -= MINUTES_PER_DAY
            val zone = String.format(
                Locale.ROOT, "GMT%s%02d:%02d", if (offset < 0) "-" else "+", abs(offset) / 60, abs(offset) % 60,
            )
            return ElapsedClock(days, zone)
        }

        fun nextRollover(lastLog: Instant, now: Instant): Instant {
            val startMinute = Math.floorDiv(lastLog.epochSecond, 60L)
            val days = of(lastLog, now).days
            return Instant.ofEpochSecond((startMinute + (days + 1) * MINUTES_PER_DAY) * 60L)
        }

        private const val MINUTES_PER_DAY = 24L * 60L
    }
}

/**
 * Re-renders the fasting widgets when the fast crosses its next 24-hour mark, where the
 * [ElapsedClock] wraps and its baked-in day count goes stale. An AlarmManager broadcast rather
 * than WorkManager: rescheduling unique work from inside the render it triggers would cancel
 * itself. Inexact and non-waking on purpose: nobody sees the widget while the screen is off.
 */
private fun scheduleDayRollover(context: Context, lastLog: Instant?, now: Instant) {
    val alarms = context.getSystemService(AlarmManager::class.java) ?: return
    val component = ComponentName(context, FastingWidgetReceiver::class.java)
    val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(component)
    val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
        .setComponent(component)
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
    val pending = PendingIntent.getBroadcast(
        context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    if (lastLog == null || ids.isEmpty()) {
        alarms.cancel(pending)
        return
    }
    alarms.set(AlarmManager.RTC, ElapsedClock.nextRollover(lastLog, now).toEpochMilli(), pending)
}
