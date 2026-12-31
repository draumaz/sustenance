package xyz.draumaz.sustenance.util

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import androidx.core.graphics.scale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * What Sustenance needs from an AI provider: verify the configured model, analyse food photos
 * (or a typed description) into [FoodNutrients], and write the Insights day summary. Gemini has
 * the native-SDK implementation in [GeminiManager]; the other providers go through the
 * chat-completions clients below. Like GeminiManager, these are constructed per analysis, never
 * held as singletons.
 */
interface FoodAnalyzer {
    suspend fun verifyModel(): Result<Unit>
    suspend fun analyzeFoodImages(bitmaps: List<Bitmap>, additionalInfo: String? = null): Result<FoodNutrients>
    suspend fun summarizeDay(dayReport: String, language: String, finishedDay: Boolean): Result<DaySummaryText>
}

/**
 * The provider refused a request for quota or rate limits (HTTP 429). Kept apart from other
 * failures so the UI can explain it instead of echoing the raw error, mirroring
 * [GeminiQuotaException] for the Gemini provider.
 */
class ProviderQuotaException : Exception("AI provider quota or rate limit reached")

/**
 * A non-2xx response from an AI endpoint. [message] is the user-facing text (usually the
 * upstream provider's own error, unwrapped from OpenRouter's "Provider returned error"
 * envelope); [rawDetail] keeps the untouched upstream detail so callers like the schema
 * fallback can inspect it without showing it to the user.
 */
internal class ProviderHttpException(
    val status: Int,
    message: String,
    val rawDetail: String = "",
) : Exception(message)

/**
 * Turns a provider error body into a [ProviderHttpException]. OpenRouter wraps upstream
 * failures as `{"error":{"message":"Provider returned error","metadata":{"raw":"…"}}}`; the
 * useful text is inside `metadata.raw` (sometimes itself a JSON string with an `error.message`),
 * so unwrap it and prefix the provider name when known. Anthropic and OpenAI put the message
 * directly in `error.message`, which the fallback covers.
 */
internal fun parseProviderError(code: Int, responseText: String): ProviderHttpException {
    val root = try { JSONObject(responseText) } catch (_: Exception) { null }
    val error = root?.optJSONObject("error")
    val outerMessage = error?.optString("message")?.trim().orEmpty()
    val metadata = error?.optJSONObject("metadata")
    val providerName = metadata?.optString("provider_name")?.trim().takeIf { !it.isNullOrEmpty() }
    val rawText = when (val raw = metadata?.opt("raw")) {
        is String -> raw.trim()
        is JSONObject -> raw.toString()
        else -> ""
    }
    val innerMessage = extractInnerMessage(rawText)
    val outerIsPlaceholder = outerMessage.equals("Provider returned error", ignoreCase = true)
    val message = when {
        innerMessage != null -> if (providerName != null) "$providerName: $innerMessage" else innerMessage
        outerMessage.isNotEmpty() && !outerIsPlaceholder -> outerMessage
        outerMessage.isNotEmpty() -> "$outerMessage (HTTP $code)"
        else -> "HTTP $code"
    }
    return ProviderHttpException(code, message.take(500), rawText)
}

private fun extractInnerMessage(rawText: String): String? {
    if (rawText.isBlank()) return null
    val obj = try { JSONObject(rawText) } catch (_: Exception) { null } ?: return rawText.takeIf { !it.startsWith("{") }
    val nested = obj.optJSONObject("error")?.optString("message")?.trim().orEmpty()
    if (nested.isNotEmpty()) return nested
    val direct = obj.optString("message").trim()
    if (direct.isNotEmpty()) return direct
    return null
}

// Wording providers use when they reject `response_format`/`json_schema` rather than the
// request itself. Matched case-insensitively against the full wrapped error.
private val SCHEMA_REJECTION_MARKERS = listOf(
    "response_format",
    "responseformat",
    "json_schema",
    "json schema",
    "response schema",
    "response mime type",
    "structured output",
    "structured-output",
    "additionalproperties",
    "invalid schema",
)

/**
 * True when [error] is a request the model/provider refused because of the structured-output
 * schema, so retrying without `response_format` can succeed. Only 4xx schema/validation
 * responses qualify: auth, payment, missing-model and quota errors would fail the plain retry
 * too. Exceptions without an HTTP status (older direct-provider messages) are matched on text.
 */
internal fun looksLikeSchemaRejection(error: Throwable): Boolean {
    val status = (error as? ProviderHttpException)?.status
    if (status != null && status != 400 && status != 422) return false
    val text = buildString {
        append(error.localizedMessage.orEmpty())
        if (error is ProviderHttpException) {
            append(' ')
            append(error.rawDetail)
        }
    }.lowercase()
    return SCHEMA_REJECTION_MARKERS.any { it in text }
}

object AiAnalyzers {
    fun isConfigured(providerId: String?, apiKey: String, model: String, baseUrl: String): Boolean {
        if (model.isBlank()) return false
        return when (providerId) {
            AiProviders.PROVIDER_SELF_HOSTED -> AiProviders.validBaseUrl(baseUrl)
            else -> apiKey.isNotBlank() && AiProviders.ALL.any { it.id == providerId }
        }
    }

    /**
     * The analyzer for [providerId] with [apiKey] and the model as entered in Settings. Null when
     * the provider is unknown or the inputs can't form a request, so callers can treat it as
     * "not configured".
     */
    fun forProvider(providerId: String?, apiKey: String, model: String, baseUrl: String = ""): FoodAnalyzer? {
        val key = apiKey.trim()
        val name = model.trim()
        if (!isConfigured(providerId, key, name, baseUrl)) return null
        return when (providerId) {
            AiProviders.PROVIDER_SELF_HOSTED ->
                OpenAiCompatFoodAnalyzer(AiProviders.normalizeUrl(baseUrl), key, name, selfHosted = true)
            AiProviders.PROVIDER_GEMINI -> GeminiFoodAnalyzer(key, name)
            AiProviders.PROVIDER_OPENROUTER ->
                OpenAiCompatFoodAnalyzer(checkNotNull(AiProviders.OPENROUTER.baseUrl), key, name)
            AiProviders.PROVIDER_OPENAI ->
                OpenAiCompatFoodAnalyzer(checkNotNull(AiProviders.OPENAI.baseUrl), key, name)
            AiProviders.PROVIDER_ANTHROPIC ->
                AnthropicFoodAnalyzer(key, AiProviders.toProviderModelId(AiProviders.ANTHROPIC, name))
            else -> null
        }
    }
}

/** Thin [FoodAnalyzer] over the existing native-SDK [GeminiManager]. */
private class GeminiFoodAnalyzer(apiKey: String, model: String) : FoodAnalyzer {
    private val manager = GeminiManager(apiKey, model)

    override suspend fun verifyModel(): Result<Unit> = manager.verifyModel()

    override suspend fun analyzeFoodImages(bitmaps: List<Bitmap>, additionalInfo: String?): Result<FoodNutrients> =
        manager.analyzeFoodImages(bitmaps, additionalInfo)

    override suspend fun summarizeDay(dayReport: String, language: String, finishedDay: Boolean): Result<DaySummaryText> =
        manager.summarizeDay(dayReport, language, finishedDay)
}

/**
 * One OpenAI-compatible chat/completions call: OpenRouter, OpenAI and Google AI Studio's
 * OpenAI endpoint all speak this dialect, so a single client covers them (the provider only
 * changes the base URL and the model ID translation). Photos ride as base64 data URLs and the
 * nutrient/summary shape as a `json_schema` response format; models that reject structured
 * output get one retry without it, and the tolerant parser digs the JSON out of the prose.
 */
private class OpenAiCompatFoodAnalyzer(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val selfHosted: Boolean = false,
) : FoodAnalyzer {

    override suspend fun verifyModel(): Result<Unit> = withContext(Dispatchers.IO) {
        chat(
            messages = JSONArray().put(JSONObject()
                .put("role", "user")
                .put("content", if (selfHosted) "Reply only with pong." else "ping")),
            responseFormat = null,
        ).fold(
            onSuccess = { (text, _) -> if (text.isNotBlank()) Result.success(Unit) else Result.failure(Exception("Empty response")) },
            onFailure = { Result.failure(it) },
        )
    }

    override suspend fun analyzeFoodImages(bitmaps: List<Bitmap>, additionalInfo: String?): Result<FoodNutrients> =
        withContext(Dispatchers.IO) {
            // Batch mode can be submitted with typed text and no photos. With nothing to see,
            // the image prompt leaves the model guessing, so look the food up instead. There is
            // no search tool on these endpoints, so the no-search wording is the only one.
            if (bitmaps.isEmpty() && !additionalInfo.isNullOrBlank()) {
                return@withContext analyzeFoodText(additionalInfo.trim())
            }
            try {
                val parts = JSONArray()
                val scaledBitmaps = bitmaps.map { bitmap ->
                    // Large enough to keep nutrition label text legible.
                    val maxDim = 1024
                    if ((bitmap.width > maxDim) || (bitmap.height > maxDim)) {
                        val ratio = bitmap.width.toFloat() / bitmap.height.toFloat()
                        val (w, h) = if (ratio > 1) maxDim to (maxDim / ratio).toInt() else (maxDim * ratio).toInt() to maxDim
                        bitmap.scale(w, h, filter = true)
                    } else bitmap
                }
                scaledBitmaps.forEach { scaled ->
                    parts.put(JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", encodeDataUrl(scaled))))
                }
                // The scaled copies are ours; the originals belong to the camera pipeline.
                scaledBitmaps.forEachIndexed { index, scaled ->
                    if (scaled != bitmaps[index]) scaled.recycle()
                }
                parts.put(JSONObject().put("type", "text").put("text", FoodPrompts.imagePrompt(additionalInfo)))

                val (text, served) = chatWithSchemaFallback(
                    messagesWithSystem(FoodPrompts.FOOD_SYSTEM_PROMPT, parts),
                    FoodPrompts.NUTRIENT_RESPONSE_FORMAT,
                ).getOrThrow()
                FoodPrompts.parseFoodNutrients(text).map { it.copy(servedModel = served.toDisplayModel()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("AiAnalyzers", "Analysis failed", e)
                analysisFailure(e)
            }
        }

    private suspend fun analyzeFoodText(description: String): Result<FoodNutrients> = withContext(Dispatchers.IO) {
        try {
            val (text, served) = chatWithSchemaFallback(
                messagesWithSystem(
                    FoodPrompts.FOOD_SYSTEM_PROMPT,
                    FoodPrompts.foodTextPrompt(description, canSearch = false),
                ),
                FoodPrompts.NUTRIENT_RESPONSE_FORMAT,
            ).getOrThrow()
            FoodPrompts.parseFoodNutrients(text).map { it.copy(servedModel = served.toDisplayModel()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("AiAnalyzers", "Text analysis failed", e)
            analysisFailure(e)
        }
    }

    override suspend fun summarizeDay(dayReport: String, language: String, finishedDay: Boolean): Result<DaySummaryText> =
        withContext(Dispatchers.IO) {
            try {
                val (text, _) = chatWithSchemaFallback(
                    messagesWithSystem(
                        FoodPrompts.SUMMARY_SYSTEM_PROMPT,
                        FoodPrompts.summaryPrompt(dayReport, language, finishedDay),
                    ),
                    FoodPrompts.SUMMARY_RESPONSE_FORMAT,
                ).getOrThrow()
                val summary = FoodPrompts.parseDaySummary(text)
                    ?: return@withContext Result.failure(Exception("No response from the model"))
                Result.success(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("AiAnalyzers", "Day summary failed", e)
                Result.failure(e)
            }
        }

    private fun messagesWithSystem(system: String, userContent: Any): JSONArray =
        JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", userContent))

    private fun analysisFailure(e: Exception): Result<FoodNutrients> {
        if (e is ProviderQuotaException) return Result.failure(e)
        val msg = e.localizedMessage
        return Result.failure(Exception(if (msg.isNullOrBlank()) "No response from the model" else msg))
    }

    /** Sends with [responseFormat]; models that don't accept structured output get one plain retry. */
    private suspend fun chatWithSchemaFallback(messages: JSONArray, responseFormat: String): Result<Pair<String, String?>> {
        val withSchema = chat(messages, responseFormat)
        if (withSchema.isSuccess) return withSchema
        val error = withSchema.exceptionOrNull()
        // Only retry when the refusal is about the schema itself; a bad key or model would fail
        // the plain retry too, and doubling every failure would just slow the user down. The
        // schema wording often lives only in OpenRouter's nested error metadata, which
        // looksLikeSchemaRejection inspects.
        return if (error != null && error !is ProviderQuotaException && looksLikeSchemaRejection(error)) {
            chat(messagesWithoutSchema(messages), null)
        } else {
            withSchema
        }
    }

    /**
     * Copy of [messages] with the schema-only format instruction added to the system prompt, so
     * a schema-less retry still comes back as one JSON object the tolerant parser can read.
     */
    private fun messagesWithoutSchema(messages: JSONArray): JSONArray {
        val copy = JSONArray()
        for (i in 0 until messages.length()) {
            val message = messages.optJSONObject(i) ?: continue
            if (i == 0 && message.optString("role") == "system") {
                val content = message.optString("content")
                copy.put(JSONObject(message, arrayOf("role", "content"))
                    .put("content", content + FoodPrompts.JSON_ONLY_INSTRUCTION))
            } else {
                copy.put(message)
            }
        }
        return copy
    }

    // Local models may take several minutes to finish. Reading SSE chunks keeps the
    // timeout relative to the last token. Only content belongs in the nutrition JSON.
    private suspend fun readCompletionStream(input: java.io.InputStream): Pair<String, String?> {
        val content = StringBuilder()
        var served: String? = null
        var finished = false
        input.bufferedReader().use { reader ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val line = reader.readLine() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.substring(5).trim()
                if (data == "[DONE]") {
                    finished = true
                    break
                }
                if (data.isEmpty()) continue
                val event = JSONObject(data)
                if (event.has("error")) throw parseProviderError(500, data)
                if (served == null) served = event.optString("model").takeIf { it.isNotBlank() }
                val choice = event.optJSONArray("choices")?.optJSONObject(0) ?: continue
                val delta = choice.optJSONObject("delta")
                (delta?.opt("content") as? String)?.let(content::append)
                if (!choice.isNull("finish_reason")) finished = true
            }
        }
        if (!finished || content.isBlank()) throw java.io.IOException("No response from the model")
        return content.toString() to served
    }

    /** One chat/completions POST; returns the reply text and the model that served it. */
    private suspend fun chat(messages: JSONArray, responseFormat: String?): Result<Pair<String, String?>> =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("model", model)
                .put("messages", messages)
            if (selfHosted) body.put("stream", true)
            if (responseFormat != null) {
                body.put("response_format", JSONObject(responseFormat))
            }
            val connection = URL("$baseUrl/chat/completions")
                .openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 15_000
                // A local runner may have to load the model before it can process the photos.
                connection.readTimeout = if (selfHosted) 300_000 else 120_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                if (selfHosted) connection.instanceFollowRedirects = false
                if (apiKey.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer $apiKey")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = connection.responseCode
                // Some compatible servers ignore stream=true and send an ordinary JSON reply.
                if (selfHosted && code in 200..299 &&
                    connection.contentType?.startsWith("text/event-stream", ignoreCase = true) == true
                ) {
                    return@withContext Result.success(readCompletionStream(connection.inputStream))
                }
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    if (code == 429) throw ProviderQuotaException()
                    throw parseProviderError(code, responseText)
                }
                val root = JSONObject(responseText)
                val served = root.optString("model").takeIf { it.isNotBlank() }
                val content = root.optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.opt("content")
                when (content) {
                    is String -> Result.success(content to served)
                    // Some endpoints return content as a list of parts even for plain text.
                    is JSONArray -> Result.success(
                        (0 until content.length()).mapNotNull { i ->
                            (content.opt(i) as? JSONObject)?.optString("text")?.takeIf { it.isNotBlank() }
                        }.joinToString("") to served
                    )
                    else -> Result.failure(Exception("No response from the model"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                connection.disconnect()
            }
        }

    private fun encodeDataUrl(bitmap: Bitmap): String {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)
        val encoded = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        return "data:image/jpeg;base64,$encoded"
    }
}

/**
 * Anthropic's messages API, the one dialect here that isn't OpenAI-compatible. It has no
 * JSON-schema mode, so the reply shape is demanded in the prompt ([FoodPrompts.ANTHROPIC_JSON_
 * INSTRUCTION]) and parsed as tolerantly as Gemini's prose-wrapped answers.
 */
private class AnthropicFoodAnalyzer(
    private val apiKey: String,
    private val model: String,
) : FoodAnalyzer {

    override suspend fun verifyModel(): Result<Unit> = withContext(Dispatchers.IO) {
        messages(
            system = null,
            blocks = JSONArray().put(JSONObject()
                .put("type", "text")
                .put("text", "ping")),
            maxTokens = 64,
        ).fold(
            onSuccess = { (text, _) -> if (text.isNotBlank()) Result.success(Unit) else Result.failure(Exception("Empty response")) },
            onFailure = { Result.failure(it) },
        )
    }

    override suspend fun analyzeFoodImages(bitmaps: List<Bitmap>, additionalInfo: String?): Result<FoodNutrients> =
        withContext(Dispatchers.IO) {
            if (bitmaps.isEmpty() && !additionalInfo.isNullOrBlank()) {
                return@withContext analyzeFoodText(additionalInfo.trim())
            }
            try {
                val blocks = JSONArray()
                val scaledBitmaps = bitmaps.map { bitmap ->
                    val maxDim = 1024
                    if ((bitmap.width > maxDim) || (bitmap.height > maxDim)) {
                        val ratio = bitmap.width.toFloat() / bitmap.height.toFloat()
                        val (w, h) = if (ratio > 1) maxDim to (maxDim / ratio).toInt() else (maxDim * ratio).toInt() to maxDim
                        bitmap.scale(w, h, filter = true)
                    } else bitmap
                }
                scaledBitmaps.forEach { scaled ->
                    val stream = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 90, stream)
                    blocks.put(JSONObject()
                        .put("type", "image")
                        .put("source", JSONObject()
                            .put("type", "base64")
                            .put("media_type", "image/jpeg")
                            .put("data", Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP))))
                }
                scaledBitmaps.forEachIndexed { index, scaled ->
                    if (scaled != bitmaps[index]) scaled.recycle()
                }
                blocks.put(JSONObject()
                    .put("type", "text")
                    .put("text", FoodPrompts.imagePrompt(additionalInfo)))

                val (text, served) = messages(
                    system = FoodPrompts.FOOD_SYSTEM_PROMPT + FoodPrompts.ANTHROPIC_JSON_INSTRUCTION,
                    blocks = blocks,
                    maxTokens = 4096,
                ).getOrThrow()
                FoodPrompts.parseFoodNutrients(text).map { it.copy(servedModel = served.toDisplayModel()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("AiAnalyzers", "Anthropic analysis failed", e)
                if (e is ProviderQuotaException) Result.failure(e)
                else Result.failure(Exception(e.localizedMessage?.takeIf { it.isNotBlank() } ?: "No response from the model"))
            }
        }

    private suspend fun analyzeFoodText(description: String): Result<FoodNutrients> = withContext(Dispatchers.IO) {
        try {
            val (text, served) = messages(
                system = FoodPrompts.FOOD_SYSTEM_PROMPT + FoodPrompts.ANTHROPIC_JSON_INSTRUCTION,
                blocks = JSONArray().put(JSONObject()
                    .put("type", "text")
                    .put("text", FoodPrompts.foodTextPrompt(description, canSearch = false))),
                maxTokens = 4096,
            ).getOrThrow()
            FoodPrompts.parseFoodNutrients(text).map { it.copy(servedModel = served.toDisplayModel()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("AiAnalyzers", "Anthropic text analysis failed", e)
            if (e is ProviderQuotaException) Result.failure(e)
            else Result.failure(Exception(e.localizedMessage?.takeIf { it.isNotBlank() } ?: "No response from the model"))
        }
    }

    override suspend fun summarizeDay(dayReport: String, language: String, finishedDay: Boolean): Result<DaySummaryText> =
        withContext(Dispatchers.IO) {
            try {
                val (text, _) = messages(
                    system = FoodPrompts.SUMMARY_SYSTEM_PROMPT + FoodPrompts.ANTHROPIC_SUMMARY_JSON_INSTRUCTION,
                    blocks = JSONArray().put(JSONObject()
                        .put("type", "text")
                        .put("text", FoodPrompts.summaryPrompt(dayReport, language, finishedDay))),
                    maxTokens = 2048,
                ).getOrThrow()
                val summary = FoodPrompts.parseDaySummary(text)
                    ?: return@withContext Result.failure(Exception("No response from the model"))
                Result.success(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("AiAnalyzers", "Anthropic day summary failed", e)
                if (e is ProviderQuotaException) Result.failure(e)
                else Result.failure(e)
            }
        }

    /** One messages POST; returns the reply text and the model that served it. */
    private suspend fun messages(system: String?, blocks: JSONArray, maxTokens: Int): Result<Pair<String, String?>> =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("model", model)
                .put("max_tokens", maxTokens)
                .put("messages", JSONArray().put(JSONObject()
                    .put("role", "user")
                    .put("content", blocks)))
            if (system != null) body.put("system", system)

            val connection = URL("${AnthropicBaseUrl}/messages").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 15_000
                connection.readTimeout = 120_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("x-api-key", apiKey)
                connection.setRequestProperty("anthropic-version", "2023-06-01")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    if (code == 429) throw ProviderQuotaException()
                    throw parseProviderError(code, responseText)
                }
                val root = JSONObject(responseText)
                val served = root.optString("model").takeIf { it.isNotBlank() }
                val content = root.optJSONArray("content")
                val text = content?.let { arr ->
                    (0 until arr.length()).mapNotNull { i ->
                        val block = arr.optJSONObject(i)
                        if (block?.optString("type") == "text") block.optString("text") else null
                    }.joinToString("")
                }.orEmpty()
                if (text.isBlank()) Result.failure(Exception("No response from the model"))
                else Result.success(text to served)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                connection.disconnect()
            }
        }

    private companion object {
        const val AnthropicBaseUrl = "https://api.anthropic.com/v1"
    }
}