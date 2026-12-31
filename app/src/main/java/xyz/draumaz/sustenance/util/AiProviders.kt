package xyz.draumaz.sustenance.util

import java.net.URI
import java.net.URISyntaxException
import java.net.URL

/**
 * The AI providers Sustenance can log food and summarise days through, ported from Harmonic-HN's
 * AiSummaryProviders. "gemini" is Sustenance's own native-SDK provider (the legacy generativeai
 * client, kept for Google Search grounding on typed-food lookups); the other providers all talk
 * through the chat-completions clients in [AiAnalyzers], with Anthropic on its own messages API.
 *
 * Harmonic also lists Google's OpenAI-compatible AI Studio endpoint as a separate provider; it's
 * deliberately not here, because it would be the same key and the same models as "gemini" with
 * fewer features (no Search grounding). Anyone wanting Gemini models through another door picks
 * OpenRouter and types a "google/..." ID.
 */
object AiProviders {
    const val PROVIDER_GEMINI: String = "gemini"
    const val PROVIDER_SELF_HOSTED = "self_hosted"
    const val PROVIDER_OPENAI: String = "openai"
    const val PROVIDER_ANTHROPIC: String = "anthropic"
    const val PROVIDER_OPENROUTER: String = "openrouter"

    // OpenRouter routing variants are not part of direct-provider model IDs. Only these known
    // suffixes are stripped, so direct IDs with other colons (e.g. OpenAI fine-tunes beginning
    // with "ft:") survive.
    private val ROUTING_VARIANTS = listOf(":free", ":floor", ":nitro", ":online", ":extended", ":exacto")

    val GEMINI: Provider = Provider(PROVIDER_GEMINI, "Gemini", null, null, null)

    val OPENAI: Provider = Provider(
        PROVIDER_OPENAI, "OpenAI", "https://api.openai.com/v1", "OpenAI", "openai",
    )

    val ANTHROPIC: Provider = Provider(
        PROVIDER_ANTHROPIC, "Anthropic", "https://api.anthropic.com/v1", "Anthropic", "anthropic",
    )

    val OPENROUTER: Provider = Provider(
        PROVIDER_OPENROUTER, "OpenRouter", "https://openrouter.ai/api/v1", null, null,
    )

    val SELF_HOSTED = Provider(PROVIDER_SELF_HOSTED, "Self-hosted", null, null, null)

    // Accept a full OpenAI base path, including reverse proxy prefixes and explicit ports.
    fun validBaseUrl(input: String): Boolean {
        val uri = try {
            URI(input.trim())
        } catch (_: URISyntaxException) {
            return false
        }
        return (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
            !uri.host.isNullOrBlank() && uri.userInfo == null && uri.query == null && uri.fragment == null &&
            !uri.rawAuthority.endsWith(":") && (uri.port == -1 || uri.port in 1..65535)
    }

    /** Order shown in the Settings provider picker. */
    val ALL: List<Provider> = listOf(GEMINI, OPENROUTER, OPENAI, ANTHROPIC, SELF_HOSTED)

    fun byId(id: String?): Provider? = ALL.firstOrNull { it.id == id } ?: GEMINI

    /**
     * The model ID to actually put on the wire. OpenRouter IDs ("author/model") are used as-is;
     * direct providers get their own ID with the author prefix and routing variants removed.
     */
    fun getModelForRequest(provider: Provider?, model: String?): String =
        toProviderModelId(provider, model)

    fun toProviderModelId(provider: Provider?, openRouterModelId: String?): String {
        if (provider == null || provider.catalogAuthor == null) return openRouterModelId.orEmpty()
        var modelId = openRouterModelId.orEmpty().trim()
        if (provider.id == PROVIDER_OPENROUTER) return modelId

        modelId = modelId.removePrefix("${provider.catalogAuthor}/")

        for (routingVariant in ROUTING_VARIANTS) {
            if (modelId.endsWith(routingVariant)) {
                modelId = modelId.substring(0, modelId.length - routingVariant.length)
                break
            }
        }
        // Anthropic's own IDs are fully dash-delimited ("claude-haiku-5-5"), whereas OpenRouter
        // uses dots in version numbers ("claude-haiku-5.5").
        if (provider.id == PROVIDER_ANTHROPIC) {
            modelId = modelId.replace('.', '-')
        }
        return modelId
    }

    /** The OpenRouter catalog ID for a provider's own model ID, e.g. for price lookups. */
    fun toOpenRouterModelId(provider: Provider?, providerModelId: String?): String {
        val modelId = providerModelId.orEmpty().trim()
        if (modelId.isEmpty() || provider?.catalogAuthor == null || modelId.contains("/")) {
            return modelId
        }
        if (provider.id == PROVIDER_ANTHROPIC) {
            return provider.catalogAuthor + "/" + restoreVersionDots(modelId)
        }
        return provider.catalogAuthor + "/" + modelId
    }

    private fun restoreVersionDots(dashedModelId: String): String {
        val segments = dashedModelId.split('-')
        return buildString {
            segments.forEachIndexed { index, segment ->
                if (index > 0) {
                    // "haiku-5-5" is version 5.5, but "claude-3-5-sonnet" keeps its dashes.
                    val joinsVersionDigits = isSingleDigit(segments[index - 1]) && isSingleDigit(segment)
                    append(if (joinsVersionDigits) '.' else '-')
                }
                append(segment)
            }
        }
    }

    private fun isSingleDigit(segment: String): Boolean = segment.length == 1 && segment[0].isDigit()

    /**
     * A model ID as it should be shown to the user: no "models/" prefix (Gemini's
     * modelVersion carries one) and no OpenRouter routing variants — ":free" describes an
     * endpoint, not the model that did the work.
     */
    fun displayModelName(model: String?): String {
        var name = model.orEmpty().trim()
        if (name.startsWith("models/")) name = name.removePrefix("models/")
        for (routingVariant in ROUTING_VARIANTS) {
            if (name.endsWith(routingVariant)) {
                name = name.substring(0, name.length - routingVariant.length)
                break
            }
        }
        return name
    }

    fun normalizeUrl(url: String?): String {
        var normalized = url.orEmpty().trim()
        while (normalized.endsWith("/") && normalized.length > 1) {
            normalized = normalized.substring(0, normalized.length - 1)
        }
        return normalized
    }

    class Provider internal constructor(
        val id: String,
        val label: String,
        val baseUrl: String?,
        /** OpenRouter's "providers" filter value for this provider's catalog, when it has one. */
        val catalogProvider: String?,
        /** The author prefix OpenRouter uses for this provider's models, e.g. "openai". */
        val catalogAuthor: String?,
    ) {
        /** True when requests go through an OpenAI-compatible chat/completions endpoint. */
        val usesOpenAiCompat: Boolean
            get() = id == PROVIDER_SELF_HOSTED || id == PROVIDER_OPENAI || id == PROVIDER_OPENROUTER

        val host: String?
            get() = baseUrl?.let { runCatching { URL(it).host }.getOrNull() }
    }
}