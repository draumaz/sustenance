package xyz.draumaz.sustenance.scan

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import xyz.draumaz.sustenance.util.FoodAnalyzer
import xyz.draumaz.sustenance.util.FoodDetails
import xyz.draumaz.sustenance.util.FoodNutrients
import xyz.draumaz.sustenance.util.runCatchingCancellable

internal object NutritionLabelAnalyzer {
    suspend fun read(bitmap: Bitmap, name: String): ScannedFood? = withContext(Dispatchers.Default) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            // ML Kit owns a reference to the bitmap until its Task completes, even after Back.
            val text = withContext(NonCancellable) {
                recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
            }
            parse(text, bitmap.height, name)
        } finally {
            recognizer.close()
        }
    }

    fun parse(text: Text, height: Int, name: String): ScannedFood? {
        val words = text.textBlocks.flatMap { block ->
            block.lines.flatMap { line ->
                line.elements.mapNotNull { word ->
                    val box = word.boundingBox ?: return@mapNotNull null
                    Word(word.text, box.left, box.centerY(), box.height())
                }
            }
        }
        // Ignore a small panel on a package in the background of a meal photo.
        val top = words.firstOrNull { it.text.startsWith("Nutrition", ignoreCase = true) }
        val bottom = words.firstOrNull { it.text.startsWith("Protein", ignoreCase = true) }
        if (top == null || bottom == null || bottom.centerY - top.centerY < height * 0.25) {
            return null
        }
        return NutritionLabelParser.parse(NutritionLabelParser.rows(words), name)
    }
}

internal class NoUsableLabel : Exception()

internal class FoodAnalysisCoordinator(
    private val analyzer: FoodAnalyzer?,
    private val labelName: String,
    private val read: suspend (Bitmap, String) -> ScannedFood? = NutritionLabelAnalyzer::read,
) {
    suspend fun analyze(
        photos: List<Bitmap>,
        details: FoodDetails,
        product: ScannedFood? = null,
    ): Result<FoodNutrients> {
        val context = details.promptContext()
        val scan = product ?: photos.singleOrNull()?.let {
            runCatchingCancellable { read(it, labelName) }.getOrNull()
        }
        currentCoroutineContext().ensureActive()
        if (scan == null) {
            if (analyzer == null || photos.isEmpty() && context == null) return Result.failure(NoUsableLabel())
            return analyzer.analyzeFoodImages(photos, context)
        }

        val base = scan.withDetails(details)
        if (analyzer == null || base.missing.isEmpty()) return Result.success(base.food)
        val prompt = with(base.food) {
            """Food: $foodItem
              |Amount consumed: $servingSize
              |Known totals for this amount: $calories kcal, protein ${protein}g, total carbs ${carbs}g, fat ${fat}g.
              |Estimate the missing ${base.missing.joinToString()} for exactly this amount. Use the usual JSON format.
              |Notes: ${details.notes}
            """.trimMargin()
        }
        // A refused or failed supplement must never discard a usable label.
        val estimate = runCatchingCancellable {
            analyzer.analyzeFoodImages(photos, prompt).getOrThrow()
        }.getOrNull()
        return Result.success(estimate?.let { base.supplement(it) } ?: base.food)
    }
}
