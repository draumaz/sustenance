package xyz.draumaz.sustenance.ui.components

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.draumaz.sustenance.data.Metric
import xyz.draumaz.sustenance.ui.theme.harmonizedAccent
import xyz.draumaz.sustenance.data.formatValue
import xyz.draumaz.sustenance.util.FoodNutrients

/*
 * The intake card's nutrient ledger. Each meal period names its columns once, with icons
 * over the period's totals, and its food rows below give bare numbers in those columns. Icons
 * that repeated on every row turned the list into noise, and an icon beside each number
 * couldn't line up the digits. Here every number is right-aligned in figures of one width
 * ('tnum'), in columns sized to the widest value in the whole card, so the ones, tens and
 * hundreds line up down the card and across periods.
 */

/** The ledger's columns, in the dashboard's order: the macros, then the micros. */
private val LedgerMetrics = listOf(
    Metric.PROTEIN, Metric.CARBS, Metric.FAT, Metric.FIBER,
    Metric.SUGAR, Metric.SATURATED_FAT, Metric.SODIUM,
)

/** A food's (or a period's summed) values in [LedgerMetrics] order. */
fun FoodNutrients.ledgerValues(): List<Double> =
    listOf(protein, carbs, fat, fiber ?: 0.0, sugar ?: 0.0, saturatedFat ?: 0.0, sodium ?: 0.0)

/** Space between columns: room for the totals' units, which hang into it (see [LedgerTotals]). */
private val ColumnGap = 12.dp

/**
 * The width of each column, shared by every period in a card so they all line up, and [trailing]
 * room after the last: the last total's unit hangs past its column, and this keeps it inside
 * the line instead of past the edge the rows' kcal end at.
 */
@Immutable
class LedgerColumns internal constructor(internal val widths: List<Dp>, internal val trailing: Dp) {
    val requiredWidth = widths.fold(trailing) { total, width -> total + width } + ColumnGap * widths.lastIndex
}

/** What a number shows: a faint dash where the value rounds to nothing. */
private fun ledgerText(metric: Metric, value: Double): String? =
    metric.formatValue(value.toFloat()).takeIf { value >= 0.5 }

private fun TextStyle.tabular() =
    copy(fontFeatureSettings = (fontFeatureSettings?.let { "$it, " } ?: "") + "'tnum' 1")

@Composable
private fun rowStyle() =
    MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold).tabular()

@Composable
// A step heavier than the rows, so the totals still lead.
private fun totalStyle() = rowStyle().copy(fontWeight = FontWeight.Black)

private fun TextStyle.unitStyle() = copy(fontSize = 9.sp, fontWeight = FontWeight.Normal)

/** The gap between a total and its unit. */
private val UnitGap = 1.dp

private val IconSize = 14.dp

/**
 * Sizes the columns to the widest number each holds across [rows] and [totals] (or its icon,
 * if wider). The totals' units hang outside their column, so they don't count.
 */
@Composable
fun rememberLedgerColumns(rows: List<List<Double>>, totals: List<List<Double>>): LedgerColumns {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val rowStyle = rowStyle()
    val totalStyle = totalStyle()
    val lastUnit = stringResource(LedgerMetrics.last().unitRes)
    return remember(rows, totals, rowStyle, totalStyle, density, lastUnit) {
        val widths = LedgerMetrics.indices.map { i ->
            val metric = LedgerMetrics[i]
            fun widest(sets: List<List<Double>>, style: TextStyle) = sets.maxOfOrNull { set ->
                ledgerText(metric, set[i])?.let { measurer.measure(it, style).size.width } ?: 0
            } ?: 0
            val px = maxOf(widest(rows, rowStyle), widest(totals, totalStyle))
            maxOf(with(density) { px.toDp() }, IconSize)
        }
        val unitPx = measurer.measure(lastUnit, totalStyle.unitStyle()).size.width
        LedgerColumns(widths, trailing = with(density) { unitPx.toDp() } + UnitGap)
    }
}

/** One line of the ledger: a cell per column, each right-aligned in its column. */
@Composable
private fun LedgerLine(
    columns: LedgerColumns,
    modifier: Modifier,
    cell: @Composable (index: Int, metric: Metric) -> Unit,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        LedgerMetrics.forEachIndexed { i, metric ->
            if (i > 0) Spacer(Modifier.width(ColumnGap))
            Box(Modifier.width(columns.widths[i]), contentAlignment = Alignment.CenterEnd) { cell(i, metric) }
        }
        Spacer(Modifier.width(columns.trailing))
    }
}

@Composable
private fun Dash(style: TextStyle) {
    Text(
        "–",
        style = style,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
        maxLines = 1,
        softWrap = false,
    )
}

/** The column headings: each nutrient's icon, in its accent, over the right edge of its numbers. */
@Composable
fun LedgerHeads(columns: LedgerColumns, modifier: Modifier = Modifier) {
    LedgerLine(columns, modifier) { _, metric ->
        Icon(
            imageVector = metric.icon,
            contentDescription = metric.title(),
            tint = metric.harmonizedAccent(),
            modifier = Modifier.size(IconSize),
        )
    }
}

/**
 * A period's totals, bold, with their units. A unit hangs past its number into the gap after
 * the column, so the totals' digits stay in line with the rows' bare ones below.
 */
@Composable
fun LedgerTotals(values: List<Double>, columns: LedgerColumns?, modifier: Modifier = Modifier) {
    if (columns == null) {
        WrappedLedger(values, totalStyle(), modifier)
        return
    }
    val style = totalStyle()
    LedgerLine(columns, modifier) { i, metric ->
        val text = ledgerText(metric, values[i])
        if (text == null) {
            Dash(style)
            return@LedgerLine
        }
        Layout(
            content = {
                Text(text, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                Text(
                    stringResource(metric.unitRes),
                    style = style.unitStyle(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    maxLines = 1,
                    softWrap = false,
                )
            },
        ) { measurables, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0, maxWidth = Int.MAX_VALUE)
            val number = measurables[0].measure(loose)
            val unit = measurables[1].measure(loose)
            // Only the number takes up the column; the unit sits on its baseline after it.
            layout(number.width, number.height) {
                number.placeRelative(0, 0)
                unit.placeRelative(number.width + UnitGap.roundToPx(), number[FirstBaseline] - unit[FirstBaseline])
            }
        }
    }
}

/** A food's numbers, bare (the heading's icon names the column, its total gives the unit). */
@Composable
fun LedgerNumbers(nutrients: FoodNutrients, columns: LedgerColumns?, modifier: Modifier = Modifier) {
    if (columns == null) {
        WrappedLedger(nutrients.ledgerValues(), rowStyle(), modifier)
        return
    }
    val style = rowStyle()
    val values = nutrients.ledgerValues()
    LedgerLine(columns, modifier) { i, metric ->
        val text = ledgerText(metric, values[i])
        if (text == null) Dash(style)
        else Text(text, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
    }
}

// When the aligned table cannot fit, keep each icon, amount and unit together.
@Composable
private fun WrappedLedger(values: List<Double>, style: TextStyle, modifier: Modifier) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LedgerMetrics.forEachIndexed { index, metric ->
            val amount = ledgerText(metric, values[index]) ?: return@forEachIndexed
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(metric.icon, metric.title(), Modifier.size(IconSize), tint = metric.harmonizedAccent())
                Spacer(Modifier.width(UnitGap))
                Text(amount + stringResource(metric.unitRes), style = style)
            }
        }
    }
}
