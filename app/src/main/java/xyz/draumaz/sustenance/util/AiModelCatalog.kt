package xyz.draumaz.sustenance.util

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToLong

/**
 * The OpenRouter model catalog, ported from Harmonic-HN's AiModelCatalogRepository and
 * OpenRouterModelInfo. One model row carries everything the picker shows: OpenRouter's catalog ID
 * ("author/model"), the ID actually sent to the chosen provider, prices per token, context length
 * and input modalities — Sustenance filters the list to models that accept images, because food
 * logging is photo-based.
 */
data class AiModel(
    val openRouterId: String,
    val requestId: String,
    val name: String,
    val created: Long,
    /** Price per token; NaN when OpenRouter didn't report one. */
    val inputPrice: Double,
    val outputPrice: Double,
    val contextLength: Long,
    val inputModalities: List<String> = emptyList(),
) {
    fun hasPrices(): Boolean = !inputPrice.isNaN() && !outputPrice.isNaN()

    val isFree: Boolean
        get() = hasPrices() && inputPrice == 0.0 && outputPrice == 0.0

    /** True when the model can see photos, which Sustenance's food logging needs. */
    val acceptsImages: Boolean
        get() = inputModalities.any { it.equals("image", ignoreCase = true) }

    fun providerSlug(): String = openRouterId.substringBefore('/', "")

    fun totalTokenPrice(): Double = inputPrice + outputPrice

    fun displayName(): String = if (isFree) name.replace(freeTitleSuffix, "") else name

    fun formattedInputPrice(): String = formatPerMillion(inputPrice)

    fun formattedOutputPrice(): String = formatPerMillion(outputPrice)

    /** Just the compact token count; the picker's chip adds the word "context". */
    fun formatContext(): String? = contextLength
        .takeIf { it > 0 }
        ?.let { compactTokens(it) }

    private fun formatPerMillion(perTokenPrice: Double): String {
        if (perTokenPrice.isNaN()) return "—"
        val perMillion = perTokenPrice * 1_000_000.0
        if (perMillion == 0.0) return "$0"
        val rounded = (perMillion * 10_000.0).roundToLong() / 10_000.0
        val parts = rounded.toString().split('.', limit = 2)
        val whole = parts[0]
        var decimal = parts.getOrElse(1) { "" }.padEnd(2, '0')
        while (decimal.length > 2 && decimal.endsWith('0')) decimal = decimal.dropLast(1)
        return "$$whole.$decimal"
    }

    private companion object {
        val freeTitleSuffix = Regex("\\s*\\(free\\)\\s*$", RegexOption.IGNORE_CASE)
    }
}

enum class AiModelSort(val apiValue: String) {
    POPULAR("most-popular"),
    PRICE_LOW_TO_HIGH("pricing-low-to-high"),
}

class AiModelCatalogException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Fetches and caches the OpenRouter model list. The catalog endpoint is public (no key needed),
 * so browsing works before a key is entered; [resolveModel] looks up a manually typed ID the same
 * way. Results are cached per provider+sort because the picker refetches on every filter change.
 */
class AiModelCatalog(private val requestDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO) {
    private val cache = mutableMapOf<Pair<String?, AiModelSort>, List<AiModel>>()
    private val cacheMutex = Mutex()

    // Keep this list out of the shared provider cache. Each server and credential can
    // expose different models, and a local runner can add or remove them at any time.
    suspend fun fetchServerModels(baseUrl: String, apiKey: String): List<AiModel> =
        withContext(requestDispatcher) {
            require(AiProviders.validBaseUrl(baseUrl))
            val body = httpGet("${AiProviders.normalizeUrl(baseUrl)}/models", apiKey.trim()) { code ->
                "HTTP $code"
            }
            val data = JSONObject(body).getJSONArray("data")
            // OpenAI's model list need only provide an ID. Preserve tags, namespaces
            // and the server's ordering even when capability metadata is absent.
            val models = linkedMapOf<String, AiModel>()
            for (index in 0 until data.length()) {
                val item = data.optJSONObject(index) ?: continue
                val id = (item.opt("id") as? String)?.trim()?.takeIf { it.isNotBlank() } ?: continue
                val name = (item.opt("name") as? String)?.takeIf { it.isNotBlank() } ?: id
                models[id] = AiModel(id, id, name, item.optLong("created"), Double.NaN, Double.NaN,
                    item.optLong("context_length"))
            }
            models.values.toList()
        }

    suspend fun fetchModels(provider: AiProviders.Provider?, sort: AiModelSort): List<AiModel> =
        withContext(requestDispatcher) {
            val cacheKey = provider?.id to sort
            cacheMutex.withLock { cache[cacheKey] }?.let { return@withContext it }

            val url = StringBuilder(MODELS_URL)
                .append("?output_modalities=text&sort=").append(sort.apiValue)
                .apply { provider?.catalogProvider?.let { append("&providers=").append(it) } }
                .toString()
            val body = httpGet(url) { code -> "Could not load models (HTTP $code)" }
            val models = try {
                val data = JSONObject(body).optJSONArray("data")
                    ?: throw IllegalArgumentException("Missing model data")
                parseModels(data, provider)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw AiModelCatalogException("OpenRouter returned invalid model data", e)
            }
            if (models.isEmpty()) {
                throw AiModelCatalogException("No compatible text models found")
            }
            cacheMutex.withLock { cache[cacheKey] = models }
            models
        }

    /** Resolves a manually entered model ID to its prices, for the price panel under the input. */
    suspend fun resolveModel(provider: AiProviders.Provider?, enteredModelId: String?): AiModel =
        withContext(requestDispatcher) {
            val openRouterId = AiProviders.toOpenRouterModelId(provider, enteredModelId)
            if (
                provider?.catalogAuthor != null &&
                '/' in openRouterId &&
                !openRouterId.startsWith("${provider.catalogAuthor}/")
            ) {
                throw AiModelCatalogException("That OpenRouter ID belongs to a different provider")
            }
            cacheMutex.withLock {
                cache.asSequence()
                    .filter { it.key.first == provider?.id }
                    .flatMap { it.value.asSequence() }
                    .firstOrNull { it.openRouterId == openRouterId || it.requestId == openRouterId }
            }?.let { return@withContext it }
            if (provider == null && '/' !in openRouterId) {
                return@withContext fetchModels(null, AiModelSort.POPULAR)
                    .firstOrNull { it.requestId == openRouterId }
                    ?: throw AiModelCatalogException("Price not found on OpenRouter")
            }

            val author = openRouterId.substringBefore('/', "")
            val modelName = openRouterId.substringAfter('/', "")
            if (author.isEmpty() || modelName.isEmpty()) {
                throw AiModelCatalogException("Use an OpenRouter ID in provider/model-name format")
            }
            // The single-model endpoint nests the ID's slashes; encode each segment.
            val url = "$MODEL_URL/${encodeSegment(author)}/${encodeSegment(modelName)}"
            val body = httpGet(url) { code ->
                if (code == 404) "Price not found on OpenRouter" else "Price unavailable (HTTP $code)"
            }
            try {
                val data = JSONObject(body).optJSONObject("data")
                    ?: throw IllegalArgumentException("Missing price data")
                parseModel(data, provider)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw AiModelCatalogException("Price data could not be read", e)
            }
        }

    // Internal, not private: the parsing tests in app/src/test exercise these directly.
    internal fun parseModels(data: org.json.JSONArray, provider: AiProviders.Provider?): List<AiModel> {
        val uniqueModels = linkedMapOf<String, AiModel>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val model = parseModel(item, provider)
            if (
                provider?.catalogAuthor != null &&
                !model.openRouterId.startsWith("${provider.catalogAuthor}/")
            ) {
                continue
            }
            uniqueModels[model.requestId] = model
        }
        return uniqueModels.values.toList()
    }

    internal fun parseModel(item: JSONObject, provider: AiProviders.Provider?): AiModel {
        val openRouterId = item.optString("id").orEmpty()
        val requestId = AiProviders.toProviderModelId(provider, openRouterId)
        val pricing = item.optJSONObject("pricing")
        val modalities = item.optJSONObject("architecture")
            ?.optJSONArray("input_modalities")
            ?.let { arr -> List(arr.length()) { arr.optString(it) } }
            .orEmpty()
        return AiModel(
            openRouterId = openRouterId,
            requestId = requestId,
            name = item.optString("name").ifEmpty { requestId },
            created = item.optLong("created"),
            inputPrice = pricing.price("prompt"),
            outputPrice = pricing.price("completion"),
            contextLength = item.optLong("context_length"),
            inputModalities = modalities,
        )
    }

    private fun httpGet(url: String, serverKey: String? = null, httpError: (Int) -> String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "GET"
            if (serverKey != null) {
                connection.instanceFollowRedirects = false
                if (serverKey.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer $serverKey")
            }
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            val code = connection.responseCode
            if (code !in 200..299) throw AiModelCatalogException(httpError(code))
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (serverKey != null || e is AiModelCatalogException) throw e
            throw AiModelCatalogException(
                e.message?.trim()?.takeIf { it.isNotEmpty() }?.let { "Could not reach OpenRouter: $it" }
                    ?: "Could not reach OpenRouter",
                e,
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun encodeSegment(segment: String): String =
        java.net.URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private fun JSONObject?.price(key: String): Double =
        this?.optString(key)?.toDoubleOrNull() ?: Double.NaN

    companion object {
        private const val MODELS_URL = "https://openrouter.ai/api/v1/models"
        private const val MODEL_URL = "https://openrouter.ai/api/v1/model"
    }
}

/** Compact token counts for the picker's context chip: 128000 → "128K". */
internal fun compactTokens(value: Long): String {
    val (divisor, suffix) = when {
        value >= 1_000_000_000 -> 1_000_000_000L to "B"
        value >= 1_000_000 -> 1_000_000L to "M"
        value >= 1_000 -> 1_000L to "K"
        else -> return value.toString()
    }
    val hundredths = (value.toDouble() / divisor * 100).roundToLong()
    val whole = hundredths / 100
    val remainder = hundredths % 100
    val decimal = remainder.toString().padStart(2, '0').trimEnd('0')
    return if (decimal.isEmpty()) "$whole$suffix" else "$whole.$decimal$suffix"
}