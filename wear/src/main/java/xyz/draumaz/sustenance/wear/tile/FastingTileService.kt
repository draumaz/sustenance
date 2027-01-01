package xyz.draumaz.sustenance.wear.tile

import android.text.format.DateFormat
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders as Layout
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.TypeBuilders
import androidx.wear.protolayout.expression.DynamicBuilders.DynamicInstant
import androidx.wear.protolayout.expression.DynamicBuilders.DynamicString
import androidx.wear.tiles.EventBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import xyz.draumaz.sustenance.wear.R
import xyz.draumaz.sustenance.wear.data.DashboardStore
import xyz.draumaz.sustenance.wear.data.WearFast
import java.util.Date
import java.time.Duration
import java.time.Instant

class FastingTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onTileAddEvent(requestParams: EventBuilders.TileAddEvent) {
        scope.launch { DashboardStore.requestRefresh(this@FastingTileService) }
    }

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest) = scope.future {
        val fast = DashboardStore.fasting(this@FastingTileService)
        val now = Instant.now()
        val device = requestParams.deviceConfiguration
        val width = device.screenWidthDp.toFloat()
        val height = device.screenHeightDp.toFloat()
        val progress = fast?.progress(now)?.toFloat() ?: 0f
        val schema = device.rendererSchemaVersion
        val live = schema.major > 1 || (schema.major == 1 && schema.minor >= 200)
        val canTranslate = schema.major > 1 || (schema.major == 1 && schema.minor >= 400)
        val heading = fast?.remainingToday(now)?.let {
            getString(R.string.widget_fasting_remaining, it.toString())
        } ?: getString(R.string.time_since_last_ate)
        val text = Layout.Column.Builder()
            .setHorizontalAlignment(Layout.HORIZONTAL_ALIGN_START)
            .addContent(label(heading, 13f))
            .addContent(Layout.Spacer.Builder().setHeight(dp(2f)).build())
        if (fast == null) {
            text.addContent(label(getString(R.string.fasting_waiting), 12f, lines = 4))
        } else {
            val footer = if (now >= fast.goal) getString(R.string.fasting_reached) else {
                val at = DateFormat.getTimeFormat(this@FastingTileService).format(Date.from(fast.goal))
                getString(R.string.widget_fasting_goal_by, fast.goalLabel, at)
            }
            text.addContent(timer(fast, now, live, width))
                .addContent(Layout.Spacer.Builder().setHeight(dp(2f)).build())
                .addContent(label(footer, 12f))
        }
        val root = Layout.Box.Builder().setWidth(expand()).setHeight(expand())
            .setModifiers(ModifiersBuilders.Modifiers.Builder()
                .setBackground(ModifiersBuilders.Background.Builder()
                    .setColor(argb(getColor(R.color.widget_fasting_track))).build())
                .setClickable(openAppClickable(this@FastingTileService, "fasting")).build())
            .addContent(fastingFill(width, height, progress, canTranslate))
            .addContent(Layout.Box.Builder().setWidth(dp(width * 0.76f))
                .setHorizontalAlignment(Layout.HORIZONTAL_ALIGN_START)
                .addContent(text.build()).build())
            .build()
        // The renderer ticks the clock. Refresh the liquid separately and at the goal.
        val interval = if (live) 15 * 60_000L else 60_000L
        val untilGoal = fast?.let { Duration.between(now, it.goal).toMillis() }
        TileBuilders.Tile.Builder()
            .setResourcesVersion("fasting-bubbles-2")
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root))
            .setFreshnessIntervalMillis(untilGoal?.takeIf { it > 0 }?.coerceIn(60_000L, interval) ?: interval)
            .build()
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest) = scope.future {
        fastingResources(requestParams.version)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun timer(fast: WearFast, now: Instant, live: Boolean, width: Float): Layout.Text {
        val elapsed = fast.elapsed(now)
        val days = elapsed.toDays()
        val hour = getString(R.string.fasting_hour)
        val minute = getString(R.string.fasting_minute)
        val prefix = if (days > 0) "$days${getString(R.string.fasting_day)} " else ""
        val value = "$prefix${elapsed.toHours() % 24}$hour ${elapsed.toMinutes() % 60}$minute"
        val clock = if (live && !fast.start.isAfter(now)) {
            val duration = DynamicInstant.withSecondsPrecision(fast.start)
                .durationUntil(DynamicInstant.platformTimeWithSecondsPrecision())
            val hours = if (days > 0) {
                duration.toIntDays().format().concat(DynamicString.constant("${getString(R.string.fasting_day)} "))
                    .concat(duration.hoursPart.format())
            } else duration.toIntHours().format()
            hours
                .concat(DynamicString.constant("$hour "))
                .concat(duration.minutesPart.format()).concat(DynamicString.constant(minute))
        } else null
        val size = minOf(width * (if (days > 0) 0.095f else 0.135f), 32f)
        return label(value, size, clock, sample = "${prefix}88$hour 88$minute", bold = true)
    }

    private fun label(
        value: String,
        size: Float,
        live: DynamicString? = null,
        lines: Int = 1,
        sample: String = value,
        bold: Boolean = false,
    ): Layout.Text {
        val builder = Layout.Text.Builder().setMaxLines(lines)
            .setMultilineAlignment(Layout.TEXT_ALIGN_START)
            .setFontStyle(Layout.FontStyle.Builder().setSize(sp(size))
                .setColor(argb(getColor(R.color.widget_fasting_text)))
                .setWeight(if (bold) Layout.FONT_WEIGHT_BOLD else Layout.FONT_WEIGHT_NORMAL).build())
        if (live == null) return builder.setText(value).build()
        return builder.setText(TypeBuilders.StringProp.Builder(value).setDynamicValue(live).build())
            .setLayoutConstraintsForDynamicText(TypeBuilders.StringLayoutConstraint.Builder(sample)
                .setAlignment(Layout.TEXT_ALIGN_START).build())
            .build()
    }
}
