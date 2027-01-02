package xyz.draumaz.sustenance.scan

import xyz.draumaz.sustenance.util.FoodDetails
import xyz.draumaz.sustenance.util.FoodNutrients
import xyz.draumaz.sustenance.util.FoodSource
import kotlin.math.abs

internal data class Word(val text: String, val left: Int, val centerY: Int, val height: Int)

/** English US panels only. Do not guess which column the user meant on a dual-column panel. */
internal object NutritionLabelParser {
    private const val NUMBER = """\d+(?:[.,]\d+)?"""
    private val servingAmount = Regex("""($NUMBER)\s*(g|ml)\b""")
    private val servingsPerContainer = Regex("""\bservings? per container""")
    private val caffeineRow = Regex(
        """(?:total )?caffeine(?: content)?\s*:?\s*($NUMBER)\s*mg""" +
            """(?:\s*(?:per|/)\s*(serving|can|bottle|container|100\s*ml|100\s*g))?\.?""",
    )
    private val reverseCaffeine = Regex("""($NUMBER)\s*mg\s+(?:of )?caffeine(?: per serving)?\.?""")

    // A package total cannot be applied to each serving of a multi-serving bottle.
    private fun caffeine(rows: List<String>, serving: String, quantity: Double, unit: String): Double? {
        val row = rows.singleOrNull { "caffeine" in it && it.any(Char::isDigit) } ?: return null
        val match = caffeineRow.matchEntire(row) ?: reverseCaffeine.matchEntire(row) ?: return null
        val mg = match.groupValues[1].number() ?: return null
        val basis = match.groupValues.getOrNull(2).orEmpty().replace(" ", "")
        val factor = when (basis) {
            "", "serving" -> 1.0
            "100$unit" -> quantity / 100
            "can", "bottle", "container" -> {
                val one = Regex("""^1 serving per container$""")
                if (rows.none(one::matches) && !Regex("""\b1 $basis\b""").containsMatchIn(serving)) return null
                1.0
            }
            else -> return null
        }
        return (mg * factor).takeIf { it in 0.0..10_000.0 }
    }
    private val amount = Regex("""($NUMBER)\s*(mg|g)\b""")
    private val percent = Regex("""<?\s*$NUMBER\s*%""")
    private val calories = Regex("""^calories\s*:?\s*($NUMBER)(?:\s*kcal)?$""")
    private fun String.number() = replace(',', '.').toDoubleOrNull()

    // ML Kit can put the nutrient, amount and %DV into separate text blocks.
    fun rows(words: List<Word>): List<String> {
        val lines = mutableListOf<MutableList<Word>>()
        for (word in words.sortedBy { it.centerY }) {
            val last = lines.lastOrNull()
            if (last == null || abs(last.first().centerY - word.centerY) > minOf(last.first().height, word.height) * 0.6) {
                lines.add(mutableListOf(word))
            } else last.add(word)
        }
        return lines.map { row -> row.sortedBy { it.left }.joinToString(" ") { it.text } }
    }

    fun parse(lines: List<String>, name: String): ScannedFood? {
        // Only correct an isolated O immediately before a mass unit. Never infer a
        // missing number from an empty field or from the daily value percentage.
        val rows = lines.map {
            it.lowercase().trim().replace(Regex("""\s+"""), " ")
                .replace(Regex("""\bo(?=\s*(?:mg|g)\b)"""), "0")
                .replace(Regex("""^total car[a-z]{0,2}bohydrate"""), "total carbohydrate")
                .replace(Regex("""(?<=\d),(?=\d{3}\b)"""), "")
        }
        val title = Regex("""nutrition\s*facts""")
        if (title.findAll(rows.joinToString(" ")).count() != 1) return null
        for (row in rows) {
            if ("caffeine" in row) continue
            if ("per 100" in row || "per container" in row && !servingsPerContainer.containsMatchIn(row)) return null
        }
        val serving = rows.indexOfFirst { "serving size" in it }
        if (serving < 0) return null
        val basis = rows[serving].substringAfter("serving size") + " " +
            rows.getOrNull(serving + 1).orEmpty().takeUnless { it.startsWith("total") || "caffeine" in it }.orEmpty()
        val portion = servingAmount.findAll(basis).singleOrNull() ?: return null
        val quantity = portion.groupValues[1].number() ?: return null
        val unit = portion.groupValues[2]
        val body = rows.drop(serving + 1).map { it.replace(percent, "").trim() }
        val calorieRow = body.singleOrNull { it.startsWith("calories") && !it.startsWith("calories from") }
            ?: return null
        val energy = if (calorieRow.trimEnd(':') == "calories") {
            "calories " + (body.getOrNull(body.indexOf(calorieRow) + 1) ?: return null)
        } else calorieRow
        val kcal = calories.matchEntire(energy)?.groupValues?.get(1)?.number() ?: return null

        fun nutrient(vararg labels: String, sodium: Boolean = false): Double? {
            val row = body.singleOrNull { line -> labels.any { line.startsWith(it) } } ?: return null
            if ('<' in row || '>' in row || '-' in row) return null
            val match = amount.findAll(row).singleOrNull() ?: return null
            val value = match.groupValues[1].number() ?: return null
            return when {
                sodium && match.groupValues[2] == "g" -> value * 1000
                !sodium && match.groupValues[2] == "mg" -> null
                else -> value
            }
        }
        // A standard panel rarely identifies the product. Only use explicit identity
        // fields and the household measure printed alongside the serving weight.
        fun field(prefix: String) = lines.firstOrNull { it.startsWith(prefix, ignoreCase = true) }
            ?.substringAfter(':')?.trim().orEmpty()
        val measure = Regex("""(?i)serving\s+size\s*:?\s*(.+?)\s*\(""")
            .find(lines[serving])?.groupValues?.get(1)?.trim().orEmpty()
        val fields = FoodDetails(name = field("Product:").ifBlank { field("Name:") },
            brand = field("Brand:"), notes = measure)
        val nutrients = FoodNutrients(
            foodItem = fields.name.ifBlank { name }, servingSize = "$quantity$unit", calories = kcal,
            protein = nutrient("protein") ?: return null,
            carbs = nutrient("total carbohydrate", "total carb") ?: return null,
            fat = nutrient("total fat") ?: return null,
            fiber = nutrient("dietary fiber"), sugar = nutrient("total sugars", "sugars"),
            saturatedFat = nutrient("saturated fat", "sat. fat"),
            caffeineMg = caffeine(rows, rows[serving], quantity, unit),
            sodium = nutrient("sodium", sodium = true), source = FoodSource.LABEL,
        )
        return ScannedFood(quantity, nutrients, fields).takeIf { it.valid() }
    }
}
