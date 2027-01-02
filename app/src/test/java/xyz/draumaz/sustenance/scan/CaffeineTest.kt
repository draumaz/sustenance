package xyz.draumaz.sustenance.scan

import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.sustenance.data.CaffeineLog
import xyz.draumaz.sustenance.util.FoodDetails
import xyz.draumaz.sustenance.util.FoodSource

class CaffeineTest {
    private val panel = listOf(
        "Nutrition Facts", "1 serving per container", "Serving size 1 can (500 mL)",
        "Amount per serving", "Calories 5", "Total Fat 0g",
        "Total Carbohydrate 1 g", "Protein 0g",
    )
    private fun scan(vararg rows: String) = NutritionLabelParser.parse(panel + rows, "Energy drink")!!
    private val id = UUID.randomUUID()
    private val time = Instant.parse("2026-12-12T19:20:00Z")

    @Test fun perCanAndConcentrationGiveTheSameReviewedDose() {
        for (text in listOf("Caffeine 160 mg", "160mg caffeine", "Caffeine content: 160mg per can",
            "Caffeine 32 mg / 100 ml", "Caffeine 32mg per 100mL", "Caffeine 160 mg per container")) {
            val drink = scan(text)
            assertEquals(text, 160.0, drink.food.caffeineMg)
            val half = drink.withDetails(FoodDetails(portion = "250 ml")).food
            assertEquals("250.0ml", half.servingSize)
            assertEquals(CaffeineLog(id, "Energy drink", 80.0, time, false),
                CaffeineLog.from(id, half, 1.0, time))
            assertEquals(40.0, CaffeineLog.from(id, half, 0.5, time)?.mg)
            assertTrue(drink.withDetails(FoodDetails(portion = "250 g")).food.checkPortion)
        }
    }

    @Test fun ambiguousLabelsDoNotMakeDoses() {
        for (row in listOf("Caffeine", "Caffeine <5 mg", "Caffeine -10 mg", "Caffeine 30mg 80mg",
            "Ingredients: caffeine, sugar 12g", "Caffeine 34 mg per 100g", "Caffeine 200", "Caffeine 0mg")) {
            assertNull(row, CaffeineLog.from(id, scan(row).food, 1.0, time))
        }
        assertNull(scan("Caffeine 80 mg", "Caffeine 160 mg").food.caffeineMg)
        val multi = listOf("Nutrition Facts", "2 servings per container",
            "Serving size 1 cup (250 ml)") + panel.drop(3) + "Caffeine 160 mg per bottle"
        assertNull(NutritionLabelParser.parse(multi, "Drink")!!.food.caffeineMg)
    }

    @Test fun scansKeepUnknownCaffeineBlankAndModelDosesAreMarkedEstimated() {
        val food = scan().food
        assertNull(CaffeineLog.from(id, food, 1.0, time))
        for (source in listOf(FoodSource.AI, FoodSource.OPEN_FOOD_FACTS, FoodSource.LABEL)) {
            val drink = food.copy(source = source, caffeineMg = 160.0)
            assertEquals(CaffeineLog(id, "Energy drink", 160.0, time, source == FoodSource.AI),
                CaffeineLog.from(id, drink, 1.0, time))
        }
    }

    @Test fun invalidTotalsNeverTriggerSharing() {
        val food = scan("Caffeine 80 mg").food
        for (value in listOf(null, -2.0, 0.0, Double.NaN, Double.POSITIVE_INFINITY, 1e10)) {
            assertNull(CaffeineLog.from(id, food.copy(caffeineMg = value), 1.0, time))
        }
        assertNull(CaffeineLog.from(id, food, 0.0, time))
        assertNull(CaffeineLog.from(id, food, Double.NaN, time))
    }
}
