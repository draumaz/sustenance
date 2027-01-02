package xyz.draumaz.sustenance.util

enum class FoodSource { AI, LABEL, OPEN_FOOD_FACTS, HISTORY }

/** Unreported secondary nutrients stay null through review, scaling and Health Connect. */
data class FoodNutrients(
    val foodItem: String,
    val servingSize: String,
    val calories: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double,
    val fiber: Double?,
    val sugar: Double?,
    val saturatedFat: Double?,
    val sodium: Double?,
    /** Provider notes on estimated values. */
    val explanation: List<String> = emptyList(),
    /**
     * The model that actually served the request, as the provider reported it (Gemini's
     * modelVersion, the chat dialects' model field). Null when the transport didn't say; the
     * review dialog falls back to the configured provider/model then.
     */
    val servedModel: String? = null,
    val source: FoodSource = FoodSource.AI,
    val checkPortion: Boolean = false,
    /** Total in this portion. Unknown and an explicit caffeine-free label are distinct. */
    val caffeineMg: Double? = null,
) {
    fun totalCaffeineMg(servings: Double): Double? =
        caffeineMg?.times(servings)?.takeIf { it in 0.01..10_000.0 }

    val servingUnit: String get() = if (servingSize.endsWith("ml", ignoreCase = true)) "ml" else "g"
}
