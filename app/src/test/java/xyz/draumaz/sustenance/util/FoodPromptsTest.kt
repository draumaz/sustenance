package xyz.draumaz.sustenance.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Schema invariants, prompt separation and JSON parsing for [FoodPrompts]. Runs under Robolectric
 * because org.json is stubbed in plain JVM unit tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35], qualifiers = "en-rUS")
class FoodPromptsTest {

    @Test
    fun `nutrient schema puts reasoning first and omits additionalProperties for Gemini`() {
        val schema = JSONObject(FoodPrompts.NUTRIENT_SCHEMA)
        assertFalse(schema.has("additionalProperties"))

        val propertyKeys = schema.getJSONObject("properties").keys().asSequence().toList()
        assertEquals("reasoning", propertyKeys.first())
        assertTrue(propertyKeys.indexOf("reasoning") < propertyKeys.indexOf("calories"))

        val required = schema.getJSONArray("required")
        val requiredList = List(required.length()) { required.getString(it) }
        assertEquals("reasoning", requiredList.first())
        assertEquals(propertyKeys.toSet(), requiredList.toSet())
    }

    @Test
    fun `openAi response formats wrap schemas in strict mode with additionalProperties false`() {
        listOf(FoodPrompts.NUTRIENT_RESPONSE_FORMAT, FoodPrompts.SUMMARY_RESPONSE_FORMAT).forEach { raw ->
            val root = JSONObject(raw)
            assertEquals("json_schema", root.getString("type"))
            val jsonSchema = root.getJSONObject("json_schema")
            assertTrue(jsonSchema.getBoolean("strict"))
            val inner = jsonSchema.getJSONObject("schema")
            assertFalse(inner.getBoolean("additionalProperties"))
        }
    }

    @Test
    fun `caffeine is in every response shape and requires a numeric amount`() {
        assertTrue(FoodPrompts.NUTRIENT_SCHEMA.contains("caffeine_mg"))
        assertTrue(FoodPrompts.NUTRIENT_RESPONSE_FORMAT.contains("caffeine_mg"))
        assertTrue(FoodPrompts.ANTHROPIC_JSON_INSTRUCTION.contains("caffeine_mg"))
        fun parse(fields: String) = FoodPrompts.parseFoodNutrients("{$fields}").getOrThrow().caffeineMg
        assertEquals(85.5, parse(""""caffeine_mg":85.5"""))
        assertEquals(0.0, parse(""""caffeine_mg":0"""))
        for (bad in listOf("null", "-1", "10001", "\"80 mg\"", "\"NaN\"")) {
            assertEquals(null, parse(""""caffeine_mg":$bad"""))
        }
        assertEquals(null, parse(""""food_item":"energy drink""""))
    }

    @Test
    fun `image prompt includes user context only when provided`() {
        val plain = FoodPrompts.imagePrompt(null)
        assertEquals(plain, FoodPrompts.imagePrompt(FoodDetails(name = "  ").promptContext()))

        val withContext = FoodPrompts.imagePrompt("ate half, no mayo")
        assertTrue(withContext.contains("ate half, no mayo"))
    }

    @Test
    fun `food details distinguish the portion eaten from the product and notes`() {
        val details = FoodDetails("  Pizza ", "Corner Cafe", "2 slices", "no olives")
        val context = requireNotNull(details.promptContext())
        assertEquals("Food: Pizza\nBrand or store: Corner Cafe\nAmount consumed: 2 slices\nNotes: no olives", context)
        assertTrue(FoodPrompts.imagePrompt(context).contains(context))
        assertTrue(FoodPrompts.foodTextPrompt(context, canSearch = true).contains(context))
    }

    @Test
    fun `partial food details omit missing fields and preserve units`() {
        assertEquals(null, FoodDetails().promptContext())
        assertEquals("Amount consumed: 150 g", FoodDetails(brand = " ", portion = "150 g").promptContext())
        assertEquals("Notes: half", FoodDetails(notes = "half").promptContext())
    }

    @Test
    fun `food text prompt switches lookup wording based on search capability`() {
        val withSearch = FoodPrompts.foodTextPrompt("big mac", canSearch = true)
        assertTrue(withSearch.contains("search for its official nutrition facts"))
        assertFalse(withSearch.contains("from memory"))

        val withoutSearch = FoodPrompts.foodTextPrompt("big mac", canSearch = false)
        assertTrue(withoutSearch.contains("estimates from memory"))
        assertFalse(withoutSearch.contains("search for its official nutrition facts"))
    }

    @Test
    fun `summary prompt reflects finished day versus in-progress day`() {
        val finished = FoodPrompts.summaryPrompt("Calories: 1800 / 2000", "English", finishedDay = true)
        assertTrue(finished.contains("yesterday, a finished day"))
        assertTrue(finished.contains("Write in English"))

        val ongoing = FoodPrompts.summaryPrompt("Calories: 900 / 2000", "Russian", finishedDay = false)
        assertTrue(ongoing.contains("day so far"))
        assertTrue(ongoing.contains("Write in Russian"))
    }

    @Test
    fun `parseFoodNutrients ignores hidden reasoning and parses fenced JSON`() {
        val reply = """
            ```json
            {
              "reasoning": "Dinner plate ~27cm. Chicken breast ~150g cooked (248 kcal, 46g P, 5.4g F), steamed rice ~180g cooked (234 kcal, 4.9g P, 50.8g C, 0.5g F), 1 tbsp olive oil (119 kcal, 13.5g F). Atwater check: 4*51 + 4*51 + 9*19.4 = 583 kcal.",
              "food_item": "Grilled Chicken and Rice",
              "serving_size": "345g",
              "calories": 601,
              "protein": 51,
              "carbs": 51,
              "fat": 19.4,
              "fiber": 1.0,
              "sugar": 0.5,
              "saturated_fat": 3.2,
              "sodium": 520,
              "explanation": [
                "Chicken breast looks ~150 g cooked, about 46 g protein and 248 kcal.",
                "Cooked white rice is roughly 180 g, contributing ~51 g carbs and 234 kcal.",
                "Surface sheen suggests ~1 tbsp cooking oil, adding ~120 kcal and 14 g fat."
              ]
            }
            ```
        """.trimIndent()

        val parsed = FoodPrompts.parseFoodNutrients(reply).getOrThrow()
        assertEquals("Grilled Chicken and Rice", parsed.foodItem)
        assertEquals("345g", parsed.servingSize)
        assertEquals(601.0, parsed.calories, 0.01)
        assertEquals(51.0, parsed.protein, 0.01)
        assertEquals(51.0, parsed.carbs, 0.01)
        assertEquals(19.4, parsed.fat, 0.01)
        assertEquals(1.0, requireNotNull(parsed.fiber), 0.01)
        assertEquals(0.5, requireNotNull(parsed.sugar), 0.01)
        assertEquals(3.2, requireNotNull(parsed.saturatedFat), 0.01)
        assertEquals(520.0, requireNotNull(parsed.sodium), 0.01)
        assertEquals(3, parsed.explanation.size)
        assertFalse(parsed.explanation.any { it.contains("Atwater") })
    }

    @Test
    fun `parseDaySummary parses valid JSON`() {
        val summary = FoodPrompts.parseDaySummary(
            """{"headline":"Solid day overall.","points":["Sodium ran a bit high."],"tomorrow":["Swap in a lower-sodium lunch."]}"""
        )
        assertNotNull(summary)
        assertEquals("Solid day overall.", summary!!.headline)
        assertEquals(listOf("Sodium ran a bit high."), summary.points)
        assertEquals(listOf("Swap in a lower-sodium lunch."), summary.tomorrow)
    }
}
