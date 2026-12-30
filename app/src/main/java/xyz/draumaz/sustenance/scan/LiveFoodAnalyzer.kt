package xyz.draumaz.sustenance.scan

import android.graphics.RectF
import android.os.SystemClock
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import java.io.Closeable

/** Normalized coordinates in the rotated 4:3 preview. */
internal data class BarcodeHit(val code: String, val bounds: RectF)

internal class LiveFoodAnalyzer(
    private val labelName: String,
    scanBarcodes: Boolean,
    private val reportLabel: (ScannedFood, RectF) -> Unit,
    private val reportBarcode: (BarcodeHit?, String?) -> Unit,
) :
    ImageAnalysis.Analyzer, Closeable {
    private val scanner = if (!scanBarcodes) null else BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(
            Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E, Barcode.FORMAT_EAN_8, Barcode.FORMAT_EAN_13,
        ).build(),
    )
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val panelLine = Regex(
        """^(nutrition|serving|calories|total|protein|sodium|dietary|saturated)""", RegexOption.IGNORE_CASE
    )
    private val stableLabel = StableLabel()
    private val stable = StableBarcode()
    // Keep a responsive outline at up to 15 Hz, sampling the heavier text pass at 3 Hz.
    // The 400 ms barcode confirmation window remains independent of the frame rate.
    private var lastLabelFrame = 0L
    private var lastWasLabel = false
    private var lastFrame = 0L
    private var closed = false

    // CameraX delivers on Main. ML Kit runs recognition asynchronously and returns on Main.
    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    override fun analyze(frame: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        val image = frame.image
        if (closed || image == null || now - lastFrame < 65) {
            frame.close()
            return
        }
        // Alternate on slower devices so OCR never starves barcode detection. CameraX
        // keeps only the latest frame while either ML Kit task owns the current image.
        val readLabel = now - lastLabelFrame >= 330 && (scanner == null || !lastWasLabel)
        if (!readLabel && scanner == null) {
            frame.close()
            return
        }
        lastWasLabel = readLabel
        lastFrame = now
        try {
            val rotation = frame.imageInfo.rotationDegrees
            val width = (if (rotation % 180 == 0) frame.width else frame.height).toFloat()
            val height = (if (rotation % 180 == 0) frame.height else frame.width).toFloat()
            val input = InputImage.fromMediaImage(image, rotation)
            if (readLabel) {
                lastLabelFrame = now
                recognizer.process(input).continueWith(Dispatchers.Default.asExecutor()) { task ->
                    if (!task.isSuccessful) return@continueWith null
                    val label = NutritionLabelAnalyzer.parse(task.result, height.toInt(), labelName)
                        ?: return@continueWith null
                    val panel = RectF()
                    for (block in task.result.textBlocks) {
                        for (line in block.lines) {
                            if (!panelLine.containsMatchIn(line.text)) continue
                            val box = line.boundingBox ?: continue
                            panel.union(box.left / width, box.top / height, box.right / width, box.bottom / height)
                        }
                    }
                    label to panel
                }.addOnCompleteListener { task ->
                    try {
                        if (!closed) {
                            val label = if (task.isSuccessful) task.result else null
                            val confirmed = stableLabel.accept(label?.first)
                            if (confirmed != null && label != null) reportLabel(confirmed, label.second)
                        }
                    } finally {
                        frame.close()
                    }
                }
                return
            }
            checkNotNull(scanner).process(input).addOnCompleteListener { task ->
                try {
                    if (closed) return@addOnCompleteListener
                    val hit = if (task.isSuccessful) task.result.mapNotNull { barcode ->
                        val raw = barcode.rawValue ?: return@mapNotNull null
                        val code = if (barcode.format == Barcode.FORMAT_UPC_E) expandUpce(raw) ?: return@mapNotNull null else raw
                        if (!validGtin(code)) return@mapNotNull null
                        val box = barcode.boundingBox ?: return@mapNotNull null
                        BarcodeHit(code, RectF(box.left / width, box.top / height, box.right / width, box.bottom / height))
                    }.maxByOrNull { it.bounds.width() * it.bounds.height() } else null
                    // Prefer the printed panel when both it and a barcode fit in the shot.
                    reportBarcode(hit, if (stableLabel.visible) null else stable.accept(hit?.code, now))
                } finally {
                    frame.close()
                }
            }
        } catch (cancelled: CancellationException) {
            frame.close()
            throw cancelled
        } catch (_: RuntimeException) {
            // A failed preview frame should never block the shutter.
            frame.close()
        }
    }

    override fun close() {
        closed = true
        scanner?.close()
        recognizer.close()
    }
}
