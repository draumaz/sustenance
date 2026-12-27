package xyz.draumaz.sustenance.util

/** Keep the labels consistent with the English prompts regardless of the phone's locale. */
data class FoodDetails(
    val name: String = "",
    val brand: String = "",
    val portion: String = "",
    val notes: String = "",
) {
    fun promptContext(): String? = listOf(
        "Food" to name,
        "Brand or store" to brand,
        "Amount consumed" to portion,
        "Notes" to notes,
    ).filter { it.second.isNotBlank() }
        .joinToString("\n") { (label, value) -> "$label: ${value.trim()}" }
        .ifEmpty { null }
}
