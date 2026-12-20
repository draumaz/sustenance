package xyz.draumaz.sustenance.util

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import androidx.core.graphics.scale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class FoodNutrients(
    val foodItem: String,
    val servingSize: String,
    val calories: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double,
    val fiber: Double,
    val sugar: Double,
    val saturatedFat: Double,
    val sodium: Double,
    /** Gemini's notes on the values it had to guess; empty when the item didn't come from Gemini. */
    val explanation: List<String> = emptyList(),
    /**
     * The model that actually served the request, as the provider reported it (Gemini's
     * modelVersion, the chat dialects' model field). Null when the transport didn't say; the
     * review dialog falls back to the configured provider/model then.
     */
    val servedModel: String? = null,
)

/**
 * The Gemini provider, spoken entirely over the v1beta REST API. The legacy generativeai SDK was
 * dropped because it can't parse today's error bodies (it throws on a missing 'details' field
 * instead of showing Google's real message), which made a refused key look like a crash; over
 * REST we control the request and surface error.message verbatim. Google Search grounding for
 * typed-food lookups only exists on REST anyway, so one transport covers everything.
 */
class GeminiManager(
    private val apiKey: String,
    model: String = DEFAULT_MODEL,
) {
    // Normalize here, not just at the call sites: the model arrives as entered in Settings
    // ("3.5-flash-lite") or already prefixed, and the URL needs the full name either way.
    private val modelName: String = modelName(model)
    companion object {
        /** Default model setting, without the "gemini-" prefix (that's how it's entered in Settings). */
        const val DEFAULT_MODEL = "3.5-flash-lite"

        private const val API_BASE = "https://generativelanguage.googleapis.com/v1beta"

        /** Full model name for a model setting, e.g. "3.5-flash-lite" → "gemini-3.5-flash-lite". */
        fun modelName(setting: String): String {
            val trimmed = setting.trim().ifEmpty { DEFAULT_MODEL }
            return if (trimmed.startsWith("gemini-")) trimmed else "gemini-$trimmed"
        }

        // Waits before the second and third attempts; keeps a busy model's retry under ~5s.
        private val RETRY_DELAYS_MS = longArrayOf(800, 1600)

        // Food logging talks about bodies and portions, which the default filters sometimes trip on.
        private val safetySettings = JSONArray().apply {
            listOf("HARASSMENT", "HATE_SPEECH", "SEXUALLY_EXPLICIT", "DANGEROUS_CONTENT").forEach {
                put(JSONObject().put("category", "HARM_CATEGORY_$it").put("threshold", "BLOCK_NONE"))
            }
        }
    }

    suspend fun verifyModel(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val (response, _) = generateText("ping", withSearch = false)
            if (response.isNotBlank()) {
                Result.success(Unit)
            } else {
                Result.failure(Exception("Empty response"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("GeminiManager", "Verification failed", e)
            // Keep GeminiHttpException intact so Settings can tell a busy model from a bad one.
            Result.failure(e)
        }
    }

    suspend fun analyzeFoodImages(bitmaps: List<Bitmap>, additionalInfo: String? = null): Result<FoodNutrients> {
        // Batch mode can be submitted with typed text and no photos. With nothing to see, the
        // image prompt leaves the model guessing, so look the food up instead.
        if (bitmaps.isEmpty() && !additionalInfo.isNullOrBlank()) return analyzeFoodText(additionalInfo.trim())
        return analyzeImages(bitmaps, additionalInfo)
    }

    private suspend fun analyzeImages(bitmaps: List<Bitmap>, additionalInfo: String?): Result<FoodNutrients> = withContext(Dispatchers.IO) {
        try {
            val scaledBitmaps = bitmaps.map { bitmap ->
                // Large enough to keep nutrition label text legible.
                val maxDim = 1024
                if ((bitmap.width > maxDim) || (bitmap.height > maxDim)) {
                    val ratio = bitmap.width.toFloat() / bitmap.height.toFloat()
                    val (w, h) = if (ratio > 1) maxDim to (maxDim / ratio).toInt() else (maxDim * ratio).toInt() to maxDim
                    bitmap.scale(w, h, filter = true)
                } else bitmap
            }

            val parts = JSONArray()
            scaledBitmaps.forEach { scaled ->
                val stream = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 90, stream)
                parts.put(JSONObject()
                    .put("inlineData", JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP))))
            }
            // The scaled copies are ours; the originals belong to the camera pipeline.
            scaledBitmaps.forEachIndexed { index, scaled ->
                if (scaled != bitmaps[index]) scaled.recycle()
            }
            parts.put(JSONObject().put("text", FoodPrompts.imagePrompt(additionalInfo)))

            val (text, served) = generate(
                JSONObject()
                    .put("systemInstruction", systemInstruction(FoodPrompts.FOOD_SYSTEM_PROMPT))
                    .put("contents", JSONArray().put(JSONObject()
                        .put("role", "user")
                        .put("parts", parts)))
                    .put("generationConfig", JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("responseSchema", JSONObject(FoodPrompts.NUTRIENT_SCHEMA)))
                    .put("safetySettings", safetySettings),
            )

            parseNutrients(text).map { it.copy(servedModel = served.toDisplayModel()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("GeminiManager", "Analysis failed", e)
            if (e.isQuota) return@withContext Result.failure(GeminiQuotaException())
            if (e is GeminiHttpException) return@withContext Result.failure(e)
            val msg = e.localizedMessage ?: e.message
            val displayError = if (!msg.isNullOrBlank() && !msg.contains("Unexpected Response", ignoreCase = true)) msg else "No response from Gemini"
            Result.failure(Exception(displayError))
        }
    }

    /** Parses the nutrient JSON, tolerating prose or code fences around it. */
    private fun parseNutrients(text: String): Result<FoodNutrients> = FoodPrompts.parseFoodNutrients(text)

    /**
     * Nutrients for a food described only in text, e.g. "c4 cereal killer". Most such entries
     * name a packaged product or chain menu item whose real nutrition facts are published, so
     * the model gets Google Search grounding to find them instead of estimating.
     *
     * Grounding has its own quota, separate from (and on the free tier far smaller than) plain
     * requests, and some models don't offer it at all. So if the grounded request is refused,
     * retry without search: the model still knows many products' facts, and that beats telling
     * the user their quota is gone while photo logging still works. Only the retry's error is
     * reported.
     */
    private suspend fun analyzeFoodText(description: String): Result<FoodNutrients> = withContext(Dispatchers.IO) {
        try {
            val (text, served) = try {
                generateText(
                    prompt = FoodPrompts.foodTextPrompt(description, canSearch = true),
                    withSearch = true,
                    systemInstruction = FoodPrompts.FOOD_SYSTEM_PROMPT,
                )
            } catch (e: GeminiHttpException) {
                // A busy model or bad key fails the same way without search; don't triple the
                // wait for another guaranteed refusal. Only tool/grounding refusals are worth
                // retrying ungrounded.
                if (e.kind == GeminiErrorKind.BUSY || e.kind == GeminiErrorKind.AUTH) throw e
                Log.w("GeminiManager", "Grounded lookup refused (HTTP ${e.status}), retrying without search: ${e.message}")
                generateText(
                    prompt = FoodPrompts.foodTextPrompt(description, canSearch = false),
                    withSearch = false,
                    systemInstruction = FoodPrompts.FOOD_SYSTEM_PROMPT,
                )
            }
            parseNutrients(text).map { it.copy(servedModel = served.toDisplayModel()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("GeminiManager", "Text analysis failed", e)
            if (e.isQuota) return@withContext Result.failure(GeminiQuotaException())
            if (e is GeminiHttpException) return@withContext Result.failure(e)
            val msg = e.localizedMessage ?: e.message
            Result.failure(Exception(if (msg.isNullOrBlank()) "No response from Gemini" else msg))
        }
    }

    /**
     * One generateContent call over REST, returning the reply text. [withSearch] adds the Google
     * Search tool for grounded lookups. Throws [GeminiHttpException] when the API refuses the
     * request, carrying Google's status string and message.
     */
    private suspend fun generateText(
        prompt: String,
        withSearch: Boolean,
        systemInstruction: String? = null,
    ): Pair<String, String?> {
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("safetySettings", safetySettings)
        if (systemInstruction != null) body.put("systemInstruction", systemInstruction(systemInstruction))
        if (withSearch) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
        return generate(body)
    }

    private fun systemInstruction(text: String): JSONObject =
        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))

    /**
     * POSTs [body] to generateContent, retrying transient 5xx overloads with bounded backoff
     * (Google returns 503 "high demand" on busy models and recommends retrying). Non-transient
     * refusals (auth, model, quota) propagate on the first attempt.
     */
    private suspend fun generate(body: JSONObject): Pair<String, String?> {
        var attempt = 1
        while (true) {
            try {
                return generateOnce(body)
            } catch (e: GeminiHttpException) {
                if (!e.isTransient || attempt >= RETRY_DELAYS_MS.size + 1) throw e
                val waitMs = RETRY_DELAYS_MS[attempt - 1]
                Log.w("GeminiManager", "Transient Gemini error (HTTP ${e.status}), retrying in ${waitMs}ms: ${e.message}")
                delay(waitMs)
                attempt++
            }
        }
    }

    /** One generateContent POST; returns the reply text and the model that served it. */
    private fun generateOnce(body: JSONObject): Pair<String, String?> {
        val connection = URL("$API_BASE/models/$modelName:generateContent").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            // Searching and reading pages takes noticeably longer than a plain answer.
            connection.readTimeout = 90_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("x-goog-api-key", apiKey)
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                val error = try { JSONObject(responseText).optJSONObject("error") } catch (_: Exception) { null }
                val msg = error?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $code"
                throw GeminiHttpException(code, error?.optString("status").orEmpty(), msg)
            }

            // Answers can come back split across several text parts.
            val root = JSONObject(responseText)
            val candidate = root.optJSONArray("candidates")?.optJSONObject(0)
            val parts = candidate?.optJSONObject("content")?.optJSONArray("parts")
            val text = parts?.let { arr ->
                (0 until arr.length()).joinToString("") { arr.optJSONObject(it)?.optString("text").orEmpty() }
            }.orEmpty()
            if (text.isBlank()) {
                val reason = candidate?.optString("finishReason").orEmpty()
                throw Exception(if (reason.isNotBlank() && reason != "STOP") "Gemini error ($reason)" else "No response from Gemini")
            }
            return text to root.optString("modelVersion").takeIf { it.isNotBlank() }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Writes the short, kind day summary shown at the top of Insights. [dayReport] is the plain
     * text facts (goals, totals, food logs) built by the Insights screen; [language] is the
     * English name of the language to answer in. [finishedDay] when the facts are yesterday's,
     * so the tips are for today rather than tomorrow.
     */
    suspend fun summarizeDay(dayReport: String, language: String, finishedDay: Boolean): Result<DaySummaryText> = withContext(Dispatchers.IO) {
        try {
            // Prompt and reply parsing live in FoodPrompts, shared with the other providers.
            val (text, _) = generate(
                JSONObject()
                    .put("systemInstruction", systemInstruction(FoodPrompts.SUMMARY_SYSTEM_PROMPT))
                    .put("contents", JSONArray().put(JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject()
                            .put("text", FoodPrompts.summaryPrompt(dayReport, language, finishedDay))))))
                    .put("generationConfig", JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("responseSchema", JSONObject(FoodPrompts.SUMMARY_SCHEMA)))
                    .put("safetySettings", safetySettings),
            )
            val summary = FoodPrompts.parseDaySummary(text)
                ?: return@withContext Result.failure(Exception("No response from Gemini"))
            Result.success(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("GeminiManager", "Day summary failed", e)
            Result.failure(if (e.isQuota) GeminiQuotaException() else e)
        }
    }

    suspend fun analyzeFoodImage(bitmap: Bitmap, additionalInfo: String? = null): Result<FoodNutrients> = analyzeFoodImages(listOf(bitmap), additionalInfo)
}

/** The served model for display, or null when the transport didn't name one. */
internal fun String?.toDisplayModel(): String? =
    this?.let(AiProviders::displayModelName)?.takeIf { it.isNotBlank() }

/** Gemini's day summary for Insights, in the parts the card lays out. */
data class DaySummaryText(
    val headline: String,
    /** One per goal that's over or short, with what caused it. */
    val points: List<String>,
    /** Suggestions for tomorrow. */
    val tomorrow: List<String>,
)

/**
 * The key has run out of Gemini quota (HTTP 429 / RESOURCE_EXHAUSTED), almost always the free
 * tier's daily cap. Kept apart from other failures so the UI can explain it instead of echoing
 * the raw error.
 */
class GeminiQuotaException : Exception("Gemini quota exceeded")

/** How a Gemini refusal should be explained to the user. */
enum class GeminiErrorKind {
    /** 429 / RESOURCE_EXHAUSTED: the key's daily or rate quota is spent. */
    QUOTA,
    /** 503 / UNAVAILABLE ("high demand"): Google's capacity, not the user's configuration. */
    BUSY,
    /** 404 / model wording: a wrong, retired or unavailable model name. */
    MODEL,
    /** 401/403 / API_KEY_INVALID: the API key was rejected. */
    AUTH,
    OTHER,
}

/** The REST API refused a request; [apiStatus] is Google's status string, e.g. RESOURCE_EXHAUSTED. */
internal class GeminiHttpException(val status: Int, val apiStatus: String, message: String) : Exception(message) {
    val kind: GeminiErrorKind
        get() {
            val text = message.orEmpty()
            return when {
                isQuota -> GeminiErrorKind.QUOTA
                status == 401 || status == 403 ||
                    apiStatus == "API_KEY_INVALID" || apiStatus == "PERMISSION_DENIED" ||
                    apiStatus == "UNAUTHENTICATED" -> GeminiErrorKind.AUTH
                status == 502 || status == 503 || status == 504 ||
                    apiStatus == "UNAVAILABLE" || apiStatus == "DEADLINE_EXCEEDED" ||
                    text.contains("high demand", ignoreCase = true) -> GeminiErrorKind.BUSY
                status == 404 || apiStatus == "NOT_FOUND" ||
                    text.contains("not found", ignoreCase = true) ||
                    text.contains("no longer available", ignoreCase = true) ||
                    text.contains("invalid model name", ignoreCase = true) ||
                    text.contains("is not supported for generateContent", ignoreCase = true) -> GeminiErrorKind.MODEL
                else -> GeminiErrorKind.OTHER
            }
        }

    val isQuota get() = status == 429 || apiStatus == "RESOURCE_EXHAUSTED"

    /** Overload/timeout responses safe to re-send: the request itself was valid. */
    val isTransient get() = status == 502 || status == 503 || status == 504 ||
        apiStatus == "UNAVAILABLE" || apiStatus == "DEADLINE_EXCEEDED"
}

/** The user-facing error kind for a Gemini failure, or null for non-Gemini exceptions. */
internal fun Throwable.geminiErrorKind(): GeminiErrorKind? = (this as? GeminiHttpException)?.kind

/** Quota checks live on the message text too, since some paths only carry the status string. */
private val Throwable.isQuota: Boolean
    get() {
        if (this is GeminiHttpException) return isQuota
        val msg = message.orEmpty()
        return msg.contains("RESOURCE_EXHAUSTED") || msg.contains("429")
    }