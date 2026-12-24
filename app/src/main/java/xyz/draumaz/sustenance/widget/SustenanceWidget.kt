package xyz.draumaz.sustenance.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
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
import xyz.draumaz.sustenance.SustenanceApp
import xyz.draumaz.sustenance.MainActivity
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.data.MetricSummary
import xyz.draumaz.sustenance.util.runCatchingCancellable
import kotlinx.coroutines.flow.first

/** Preferred metrics to surface on the home screen, in priority order. */
private val WIDGET_METRICS = listOf(
    Metric.TOTAL_CALORIES, Metric.FOOD, Metric.PROTEIN, Metric.CARBS, Metric.FAT, Metric.FIBER,
)

class SustenanceWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as SustenanceApp
        val manager = app.healthConnect
        val goals = app.goals.goals.first()
        val isKeto = app.settings.ketoMode.first()

        val summaries = if (manager.isAvailable) {
            runCatchingCancellable {
                // Same food goal the dashboard shows when a caloric-balance goal is set.
                val foodGoal = manager.foodGoalForBalance(goals[Metric.CALORIC_BALANCE] ?: 0f, 0)
                val finalGoals = if (foodGoal != null) goals + (Metric.FOOD to foodGoal) else goals
                manager.readDashboard(goals = finalGoals, isKeto = isKeto)
            }.getOrDefault(emptyList())
        } else emptyList()

        val tiles = WIDGET_METRICS
            .map { m ->
                val summary = summaries.firstOrNull { it.metric == m }
                if (summary != null && summary.hasData) {
                    summary
                } else {
                    MetricSummary(
                        metric = m,
                        value = "0",
                        caption = null,
                        hasData = true,
                        granted = true,
                        spark = listOf(0f),
                        goal = goals[m]
                    )
                }
            }
            .take(6)

        provideContent {
            GlanceTheme {
                WidgetContent(tiles)
            }
        }
    }
}

private fun metricEmoji(metric: Metric): String = when (metric) {
    Metric.TOTAL_CALORIES -> "⚡"
    Metric.FOOD -> "🍴"
    Metric.PROTEIN -> "💪"
    Metric.CARBS -> "🍞"
    Metric.FAT -> "🥑"
    Metric.FIBER -> "🥦"
    else -> ""
}

private fun metricTitle(context: Context, tile: MetricSummary): String =
    tile.titleOverride
        ?: context.getString(tile.metric.titleResFor(context.resources.configuration.locales))

/** Gutter inside a compact tile, tightened when the tile itself is tiny. */
private fun compactTileHorizontalPadding(tileWidth: Dp, tileHeight: Dp): Dp = when {
    tileHeight < 35.dp && tileWidth < 36.dp -> 2.dp
    tileHeight < 35.dp -> 4.dp
    tileWidth < 48.dp -> 4.dp
    else -> 8.dp
}

private fun compactTileVerticalPadding(tileHeight: Dp): Dp = when {
    tileHeight < 14.dp -> 0.dp
    tileHeight < 22.dp -> 1.dp
    tileHeight < 35.dp -> 2.dp
    else -> 6.dp
}

/** Internal so tests can render it at a given size without Health Connect. */
@Composable
internal fun WidgetContent(tiles: List<MetricSummary>) {
    val context = LocalContext.current
    val size = LocalSize.current
    // Large hosts (the lock-screen hub, 4x2+ home-screen placements) give each tile ~70dp of
    // height; there the tiles get a title line, bigger numbers and more breathing room instead
    // of a small row floating in a big block of color.
    val large = (size.height - 8.dp * 2 - 6.dp * 2) / 3 >= 60.dp &&
        (size.width - 8.dp * 2 - 6.dp) / 2 >= 130.dp
    // At the smallest supported placements the fixed outer padding/spacers leave no room for a
    // line of text; tighten them before fitting the type.
    val tight = !large && (size.height < 70.dp || size.width < 100.dp)
    val padding = when {
        large -> 10.dp
        tight -> 2.dp
        else -> 8.dp
    }
    val spacing = when {
        large -> 8.dp
        tight -> 2.dp
        else -> 6.dp
    }
    val tileWidth = (size.width - padding * 2 - spacing) / 2

    // Always show all 6 available metrics, using a horizontal row layout per tile to fit any height.
    val displayTiles = tiles.take(6)
    val effectiveTileWidth = if (tileWidth > 0.dp) tileWidth else 80.dp
    val effectiveTileHeight = (size.height - padding * 2 - spacing * 2) / 3

    val maxDisplayLen = displayTiles.maxOfOrNull { tile ->
        val unit = context.getString(tile.metric.unitRes)
        tile.value.substringBefore(unit).trim().length
    } ?: 0

    val preferredValueSp = when {
        large -> if (maxDisplayLen >= 6) 18f else 22f
        effectiveTileWidth < 75.dp || effectiveTileHeight < 30.dp || maxDisplayLen >= 5 -> 11f
        effectiveTileWidth < 90.dp || effectiveTileHeight < 40.dp || maxDisplayLen >= 4 -> 12f
        else -> 15f
    }
    val preferredEmojiSp = if (large) 13f else if (effectiveTileHeight < 35.dp) 10f else 12f

    // Measure every tile at the preferred sizes and take the worst-case scale, so all tiles keep
    // the same typography while long values shrink to fit instead of ellipsizing.
    var uniformScale = 1f
    displayTiles.forEach { tile ->
        val unit = context.getString(tile.metric.unitRes)
        val displayValue = tile.value.substringBefore(unit).trim()
        val emoji = metricEmoji(tile.metric)
        val tileScale = if (large) {
            val contentWidth = (effectiveTileWidth - 14.dp * 2).value
            val contentHeight = (effectiveTileHeight - 10.dp * 2).value
            fitScale(
                context = context,
                lines = listOf(
                    TextFitLine(
                        runs = listOf(
                            TextFitRun(emoji, preferredEmojiSp, TextFitWeight.Normal, gapAfterDp = 6f, emoji = true),
                            TextFitRun(metricTitle(context, tile), 12f, TextFitWeight.Medium),
                        ),
                        gapAfterDp = 2f,
                    ),
                    TextFitLine(runs = listOf(TextFitRun(displayValue, preferredValueSp, TextFitWeight.Bold))),
                ),
                availableWidthDp = contentWidth,
                availableHeightDp = contentHeight,
            )
        } else {
            val horizontalPadding = compactTileHorizontalPadding(effectiveTileWidth, effectiveTileHeight)
            val verticalPadding = compactTileVerticalPadding(effectiveTileHeight)
            fitScale(
                context = context,
                lines = listOf(
                    TextFitLine(
                        runs = listOf(
                            TextFitRun(emoji, preferredEmojiSp, TextFitWeight.Normal, gapAfterDp = 4f, emoji = true),
                            TextFitRun(displayValue, preferredValueSp, TextFitWeight.Bold),
                        ),
                    ),
                ),
                availableWidthDp = (effectiveTileWidth - horizontalPadding * 2).value,
                availableHeightDp = (effectiveTileHeight - verticalPadding * 2).value,
            )
        }
        uniformScale = minOf(uniformScale, tileScale)
    }

    val valueFontSize = fittedSp(preferredValueSp, uniformScale)
    val titleFontSize = fittedSp(12f, uniformScale)
    val emojiFontSize = fittedSp(preferredEmojiSp, uniformScale)

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(if (large) 24.dp else 20.dp)
            .padding(padding),
    ) {
        val rows = displayTiles.chunked(2)
        rows.forEachIndexed { i, rowTiles ->
            Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                rowTiles.forEachIndexed { j, tile ->
                    Tile(
                        tile = tile,
                        modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                        tileWidth = tileWidth,
                        tileHeight = effectiveTileHeight,
                        valueFontSize = valueFontSize,
                        titleFontSize = titleFontSize,
                        emojiFontSize = emojiFontSize,
                        large = large,
                    )
                    if (j == 0 && rowTiles.size > 1) Spacer(GlanceModifier.width(spacing))
                }
                if (rowTiles.size == 1) Spacer(GlanceModifier.defaultWeight())
            }
            if (i < rows.size - 1) Spacer(GlanceModifier.height(spacing))
        }
    }
}

@Composable
private fun Tile(
    tile: MetricSummary,
    modifier: GlanceModifier,
    tileWidth: Dp,
    tileHeight: Dp,
    valueFontSize: TextUnit,
    titleFontSize: TextUnit,
    emojiFontSize: TextUnit,
    large: Boolean,
) {
    val context = LocalContext.current
    val unit = context.getString(tile.metric.unitRes)
    val displayValue = tile.value.substringBefore(unit).trim()
    val emoji = metricEmoji(tile.metric)

    val today = tile.spark.lastOrNull() ?: 0f
    val summaryGoal = tile.goal ?: 0f
    val showProgress = summaryGoal > 0f
    val progress = if (showProgress) (today / summaryGoal).coerceIn(0f, 1f) else 0f
    val isOver = showProgress && today > summaryGoal

    val effectiveTileWidth = if (tileWidth > 0.dp) tileWidth else 80.dp
    val progressWidth = if (showProgress) effectiveTileWidth * (if (isOver) 1f else progress) else 0.dp

    val fillColor = if (isOver) {
        androidx.compose.ui.graphics.Color(0xFFAB6161)
    } else {
        tile.metric.accent
    }

    val horizontalPadding = if (large) 14.dp else compactTileHorizontalPadding(effectiveTileWidth, tileHeight)
    val verticalPadding = if (large) 10.dp else compactTileVerticalPadding(tileHeight)

    Box(
        modifier = modifier
            .background(GlanceTheme.colors.secondaryContainer)
            .cornerRadius(if (large) 16.dp else 12.dp)
            .clickable(
                actionStartActivity(
                    Intent(context, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_METRIC, tile.metric.key)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                ),
            )
    ) {
        if (showProgress && progressWidth > 0.dp) {
            Box(
                modifier = GlanceModifier
                    .width(progressWidth)
                    .fillMaxHeight()
                    .background(fillColor.copy(alpha = 0.5f))
            ) {}
        }
        if (large) {
            Column(
                modifier = GlanceModifier.fillMaxSize().padding(horizontal = horizontalPadding, vertical = verticalPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = emoji, style = TextStyle(fontSize = emojiFontSize))
                    Spacer(GlanceModifier.width(6.dp))
                    Text(
                        text = metricTitle(context, tile),
                        maxLines = 1,
                        style = TextStyle(
                            color = GlanceTheme.colors.onSecondaryContainer,
                            fontSize = titleFontSize,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                }
                Spacer(GlanceModifier.height(2.dp))
                Text(
                    text = displayValue,
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSecondaryContainer,
                        fontWeight = FontWeight.Bold,
                        fontSize = valueFontSize,
                    ),
                )
            }
        } else {
            Row(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = emoji,
                    style = TextStyle(fontSize = emojiFontSize),
                )
                Spacer(GlanceModifier.width(4.dp))
                Text(
                    text = displayValue,
                    maxLines = 1,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSecondaryContainer,
                        fontWeight = FontWeight.Bold,
                        fontSize = valueFontSize,
                    ),
                )
            }
        }
    }
}
