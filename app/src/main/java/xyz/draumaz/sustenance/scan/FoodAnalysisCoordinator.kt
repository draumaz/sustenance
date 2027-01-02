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
    private val createAnalyzer: () -> FoodAnalyzer?,
    private val labelName: String,
    private val read: suspend (Bitmap, String) -> ScannedFood? = NutritionLabelAnalyzer::read,
) {
    suspend fun analyze(
        photos: List<Bitmap>,
        details: FoodDetails,
        product: ScannedFood? = null,
    ): Result<FoodNutrients> {
        val scan = product ?: photos.singleOrNull()?.let {
            runCatchingCancellable { read(it, labelName) }.getOrNull()
        }
        currentCoroutineContext().ensureActive()
        // A matched barcode or readable panel is enough for review. Missing fields
        // stay editable, and neither the scan nor the notes go to an AI provider.
        if (scan != null) return Result.success(scan.withDetails(details).food)

        val context = details.promptContext()
        if (photos.isEmpty() && context == null) return Result.failure(NoUsableLabel())
        val analyzer = createAnalyzer() ?: return Result.failure(NoUsableLabel())
        return analyzer.analyzeFoodImages(photos, context)
    }
}
