package xyz.draumaz.sustenance.scan

import xyz.draumaz.sustenance.util.FoodDetails
import xyz.draumaz.sustenance.util.FoodNutrients

/** All amounts refer to the same serving. Sodium and caffeine are in mg, other masses in grams. */
internal data class ScannedFood(
    /** The numeric serving in food.servingUnit, never a conversion between g and ml. */
    val quantity: Double,
    val food: FoodNutrients,
    val fields: FoodDetails = FoodDetails(),
) {
    fun valid(): Boolean {
        if (quantity !in 1.0..10000.0) return false
        with(food) {
            if (calories !in 0.0..(quantity * 9.5 + 10)) return false
            if (listOf(protein, carbs, fat).any { it !in 0.0..(quantity + 1) }) return false
            if (protein + fat + carbs > quantity + 3) return false
            if (saturatedFat != null && saturatedFat !in 0.0..(fat + 1)) return false
            if (listOfNotNull(sugar, fiber).any { it !in 0.0..(carbs + 1) }) return false
            if ((sugar ?: 0.0) + (fiber ?: 0.0) > carbs + 1) return false
            if (sodium != null && sodium !in 0.0..(quantity * 1000)) return false
            // Allow label rounding, fiber and sugar alcohols, but reject obvious digit shifts.
            val minimum = protein * 4 + fat * 9 + (sugar ?: 0.0) * 4
            if (calories + 20 < minimum * 0.8 || calories > (protein * 4 + carbs * 4 + fat * 9) * 1.35 + 20) return false
        }
        return true
    }

    fun portion(amount: String): Double? {
        val text = amount.trim().lowercase().replace(',', '.')
        if (text.isEmpty()) return quantity
        if (text in listOf("half", "1/2", "½")) return quantity / 2
        val match = Regex("""(\d+(?:\.\d+)?)\s*(g|grams?|ml|oz|servings?)""").matchEntire(text) ?: return null
        val n = match.groupValues[1].toDoubleOrNull() ?: return null
        return when {
            match.groupValues[2].startsWith("serving") -> quantity * n
            food.servingUnit == "ml" -> if (match.groupValues[2] == "ml") n else return null
            match.groupValues[2] == "ml" -> return null
            match.groupValues[2] == "oz" -> n * 28.349523125
            else -> n
        }.takeIf { it in 1.0..10000.0 }
    }

    fun scaledTo(amount: Double): ScannedFood {
        val ratio = amount / quantity
        return copy(quantity = amount, food = food.copy(
            servingSize = "$amount${food.servingUnit}", calories = food.calories * ratio,
            protein = food.protein * ratio, carbs = food.carbs * ratio, fat = food.fat * ratio,
            caffeineMg = food.caffeineMg?.times(ratio),
            sugar = food.sugar?.times(ratio), fiber = food.fiber?.times(ratio),
            saturatedFat = food.saturatedFat?.times(ratio), sodium = food.sodium?.times(ratio),
        ))
    }

    fun withDetails(details: FoodDetails): ScannedFood {
        val amount = portion(details.portion)
        val name = listOf(details.brand.trim(), details.name.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        val base = scaledTo(amount ?: quantity)
        return base.copy(food = base.food.copy(
            foodItem = name.ifEmpty { food.foodItem },
            checkPortion = amount == null,
        ))
    }
}

/** Require two matching reads. A dismissed panel stays dismissed until it leaves the frame. */
internal class StableLabel {
    private var candidate: ScannedFood? = null
    private var reported: ScannedFood? = null
    private var misses = 0
    val visible get() = reported != null

    fun accept(scan: ScannedFood?): ScannedFood? {
        // Cold starts and slow devices can take seconds per read. Count frames where
        // the panel was actually absent, rather than timing out while ML Kit works.
        if (scan == null) {
            if (++misses >= 2) {
                candidate = null
                reported = null
            }
            return null
        }
        misses = 0
        if (candidate != scan) {
            candidate = scan
            return null
        }
        if (reported == scan) return null
        reported = scan
        return scan
    }
}

/** Null means untouched. An explicit empty string means the user cleared an autofilled value. */
internal data class ScanEdits(
    val name: String? = null,
    val brand: String? = null,
    val portion: String? = null,
    val notes: String? = null,
) {
    fun display(scan: ScannedFood?): FoodDetails = FoodDetails(
        name = name ?: scan?.fields?.name.orEmpty(),
        brand = brand ?: scan?.fields?.brand.orEmpty(),
        portion = portion ?: scan?.food?.servingSize?.replace(".0g", "g")?.replace(".0ml", "ml").orEmpty(),
        notes = notes ?: scan?.fields?.notes.orEmpty(),
    )

    fun edit(before: FoodDetails, after: FoodDetails) = ScanEdits(
        if (before.name != after.name) after.name else name,
        if (before.brand != after.brand) after.brand else brand,
        if (before.portion != after.portion) after.portion else portion,
        if (before.notes != after.notes) after.notes else notes,
    )
}
