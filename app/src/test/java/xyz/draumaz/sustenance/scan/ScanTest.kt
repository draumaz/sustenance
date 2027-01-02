package xyz.draumaz.sustenance.scan

import android.app.Application
import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import xyz.draumaz.sustenance.util.*

private val panel = listOf(
    "Nutrition Facts", "8 servings per container", "Serving size 2 pieces (40 g)",
    "Amount per serving", "Calories 180", "% Daily Value*",
    "Total Fat 8g 10%", "Saturated Fat 1g 5%", "Sodium 120mg 5%",
    "Total Carbohydrate 23 g 8%", "Dietary Fiber 0g 0%", "Total Sugars 4g",
    "Includes 3g Added Sugars 6%", "Protein 4g",
)

class ScanTest {
    @Test fun liveLabelRequiresAgreementAndRearmsAfterLeaving() {
        val scanner = StableLabel()
        val scan = NutritionLabelParser.parse(panel, "Label")!!
        val other = scan.scaledTo(80.0)
        assertNull(scanner.accept(other))
        assertNull(scanner.accept(scan))
        assertEquals(scan, scanner.accept(scan))
        assertTrue(scanner.visible)
        assertNull(scanner.accept(scan))
        assertNull(scanner.accept(null))
        assertNull(scanner.accept(scan))
        assertNull(scanner.accept(null))
        assertNull(scanner.accept(null))
        assertFalse(scanner.visible)
        assertNull(scanner.accept(scan))
        assertEquals(scan, scanner.accept(scan))
    }

    @Test fun editsAndExplicitClearsSurviveNewScansAndDismissal() {
        val scan = NutritionLabelParser.parse(listOf("Product: Bites", "Brand: Sam") + panel, "Label")!!
        val defaults = ScanEdits().display(scan)
        assertEquals(FoodDetails("Bites", "Sam", "40g", "2 pieces"), defaults)
        val edits = ScanEdits().edit(defaults, defaults.copy(name = "Lunch", brand = ""))
        assertEquals(FoodDetails(name = "Lunch"), edits.display(null))
        val other = scan.scaledTo(80.0)
        val updated = edits.display(other)
        assertEquals(FoodDetails("Lunch", "", "80g", "2 pieces"), updated)
        assertEquals(360.0, other.withDetails(updated).food.calories, 0.01)
    }

    @Test fun readRowsAndRescaleOnlyOnce() {
        assertEquals(listOf("Total Fat 8g", "Protein"), NutritionLabelParser.rows(listOf(
            Word("8g", 120, 9, 14), Word("Total Fat", 10, 11, 16), Word("Protein", 0, 30, 13),
        )))
        val scan = NutritionLabelParser.parse(panel, "Label")!!
        assertEquals(1.0, scan.food.saturatedFat)
        val meal = scan.withDetails(FoodDetails("Bites", "Sam", "half")).food
        assertEquals("Sam Bites", meal.foodItem)
        assertEquals(90.0, meal.calories, 0.001)
        assertEquals(60.0, meal.sodium)
        assertEquals(2.0, meal.sugar)
        assertEquals(0.0, meal.fiber)
        assertTrue(scan.withDetails(FoodDetails(portion = "a handful")).food.checkPortion)
    }

    @Test fun recognizeCommonMlKitMisreadsWithoutInventingZeros() {
        val rows = panel.map { it.replace("Carbohydrate", "Cartbohydrate").replace("Fiber 0g", "Fiber Og") }
        val scan = NutritionLabelParser.parse(rows, "Label")!!
        assertEquals(23.0, scan.food.carbs, 0.001)
        assertEquals(0.0, scan.food.fiber)
        assertNull(NutritionLabelParser.parse(rows.filterNot { "Fiber" in it }, "Label")!!.food.fiber)
    }

    @Test fun rejectAmbiguousOrIncompletePanels() {
        for (row in listOf("Nutrition Facts", "Serving size 2 pieces (40 g)", "Calories 180",
            "Total Fat 8g 10%", "Total Carbohydrate 23 g 8%", "Protein 4g")) {
            assertNull(row, NutritionLabelParser.parse(panel - row, "Label"))
        }
        for (extra in listOf("Per container", "Calories 360", "Total Fat 16g")) {
            assertNull(NutritionLabelParser.parse(panel + extra, "Label"))
        }
        assertNull(NutritionLabelParser.parse(panel.dropLast(1) + "Protein 80g", "Label"))
    }

    @Test fun stableCodesOnlyAndRearmAfterLeavingFrame() {
        assertEquals("042100005264", expandUpce("04252614"))
        val code = "042100005264"
        assertTrue(validGtin(code))
        assertFalse(validGtin("042100005265"))
        assertTrue(validGtin("96385074"))
        assertTrue(validGtin("4006381333931"))
        val scanner = StableBarcode()
        assertNull(scanner.accept(code, 0))
        assertNull(scanner.accept(code, 200))
        assertEquals(code, scanner.accept(code, 400))
        assertNull(scanner.accept(code, 900))
        assertNull(scanner.accept(code, 1900))
        assertEquals(code, scanner.accept(code, 2400))
    }

    @Test fun cacheMissAndBackoffOnFailure() = runBlocking {
        var now = 0L
        var calls = 0
        val client = OpenFoodFactsClient({ now }) {
            calls++
            if (calls == 1) ProductLookup.Missing else error("offline")
        }
        repeat(2) { assertEquals(ProductLookup.Missing, client.lookup("96385074")) }
        assertEquals(1, calls)
        now += 300001
        repeat(2) { assertEquals(ProductLookup.Unavailable, client.lookup("96385074")) }
        assertEquals(2, calls)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class FoodAnalysisTest {
    private val photo = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
    private val scan = NutritionLabelParser.parse(panel, "Label")!!
    private val partial = scan.copy(food = scan.food.copy(sodium = null))
    private var calls = 0
    private val model = object : FoodAnalyzer {
        override suspend fun verifyModel() = error("unused")
        override suspend fun summarizeDay(dayReport: String, language: String, finishedDay: Boolean) = error("unused")
        override suspend fun analyzeFoodImages(bitmaps: List<Bitmap>, additionalInfo: String?): Result<FoodNutrients> {
            calls++
            return Result.success(scan.food.copy(foodItem = "AI", calories = 10.0, fiber = 3.0, sodium = 150.0))
        }
    }

    @Test fun completeLabelOrProductBypassesModel() = runBlocking {
        var reads = 0
        val coordinator = FoodAnalysisCoordinator({ model }, "Label") { _, _ -> reads++; scan }
        assertEquals(scan.food, coordinator.analyze(listOf(photo), FoodDetails()).getOrThrow())
        assertEquals(scan.food, coordinator.analyze(emptyList(), FoodDetails(), scan).getOrThrow())
        assertEquals(1, reads)
        assertEquals(0, calls)
    }

    @Test fun incompleteLabelSkipsAiForBothPhotoAndLiveReview() = runBlocking {
        var reads = 0
        val coordinator = FoodAnalysisCoordinator({ error("AI initialized for a label") }, "Label") { _, _ ->
            reads++
            partial
        }
        val details = FoodDetails(portion = "20g", notes = "private notes")
        for (result in listOf(
            coordinator.analyze(listOf(photo), details).getOrThrow(),
            coordinator.analyze(emptyList(), details, partial).getOrThrow(),
        )) {
            assertNull(result.sodium)
            assertNull(result.caffeineMg)
            assertEquals(0.0, result.fiber)
            assertEquals(90.0, result.calories, 0.001)
            assertEquals(FoodSource.LABEL, result.source)
        }
        assertEquals(1, reads)
    }

    @Test fun matchedBarcodeSkipsOcrAndAiEvenWithOnlyRequiredNutrientsAndCaffeine() = runBlocking {
        val product = parseProduct(JSONObject("""{"product_name":"Citrus Drink","brands":"Example",
            "serving_quantity":500,"serving_quantity_unit":"ml","nutriments":{"energy-kcal_serving":5,
            "proteins_serving":0,"fat_serving":0,"carbohydrates_serving":1,"caffeine_serving":0.16}}"""))!!
        var reads = 0
        val coordinator = FoodAnalysisCoordinator({ error("AI initialized for a barcode") }, "Label") { _, _ ->
            reads++
            null
        }
        val details = ScanEdits(portion = "250ml", notes = "private notes").display(product)
        val result = coordinator.analyze(emptyList(), details, product).getOrThrow()
        assertEquals(0, reads)
        assertEquals(FoodSource.OPEN_FOOD_FACTS, result.source)
        assertEquals("Example Citrus Drink", result.foodItem)
        assertEquals(80.0, result.caffeineMg)
        assertTrue(listOf(result.sodium, result.saturatedFat, result.fiber, result.sugar).all { it == null })
    }

    @Test fun onlySinglePhotosUseOcrAndFailuresFallBack() = runBlocking {
        var reads = 0
        val coordinator = FoodAnalysisCoordinator({ model }, "Label") { _, _ -> reads++; error("OCR") }
        for (photos in listOf(listOf(photo), emptyList(), listOf(photo, photo))) {
            assertEquals("AI", coordinator.analyze(photos, FoodDetails(name = "Food")).getOrThrow().foodItem)
        }
        assertEquals(1, reads)
        assertEquals(3, calls)
        val offline = FoodAnalysisCoordinator({ null }, "Label") { _, _ -> null }
        assertTrue(offline.analyze(listOf(photo), FoodDetails()).exceptionOrNull() is NoUsableLabel)
    }

    @Test(expected = CancellationException::class)
    fun cancellationDoesNotFallBack() {
        runBlocking {
            FoodAnalysisCoordinator({ model }, "Label") { _, _ -> throw CancellationException() }
                .analyze(listOf(photo), FoodDetails())
        }
    }

    @Test fun liquidProductUsesExplicitServingWithoutTreatingGramsAsMl() {
        val product = JSONObject("""{"product_name":"Energy drink","serving_quantity":250,
            "serving_quantity_unit":"ml","nutriments":{"energy-kcal_serving":5,"proteins_serving":0,
            "fat_serving":0,"carbohydrates_serving":1,"caffeine_serving":0.08,"caffeine_100g":0.1}}""")
        val matched = parseProduct(product)!!
        assertEquals("250ml", ScanEdits().display(matched).portion)
        assertEquals(80.0, matched.food.caffeineMg)
        assertEquals(40.0, matched.scaledTo(125.0).food.caffeineMg)
    }

    @Test fun productUsesConsistentBasisAndMilligrams() {
        val product = JSONObject("""{"product_name":"Bites","brands":"Sam","serving_quantity":40,
            "nutriments":{"energy-kcal_100g":450,"proteins_100g":10,"fat_100g":20,
            "carbohydrates_100g":57.5,"sodium_100g":0.3,"energy-kcal_serving":10}}""")
        val matched = parseProduct(product)!!
        assertEquals(FoodDetails("Bites", "Sam", "40g"), ScanEdits().display(matched))
        val food = matched.food
        assertEquals("Sam Bites", food.foodItem)
        assertEquals(180.0, food.calories, 0.001)
        assertEquals(120.0, food.sodium)
        assertNull(food.sugar)
        assertNull(parseProduct(product.put("serving_quantity_unit", "ml")))
    }
}
