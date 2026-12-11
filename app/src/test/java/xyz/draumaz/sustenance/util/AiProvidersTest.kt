package xyz.draumaz.sustenance.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Model-ID translation between OpenRouter catalog IDs and each provider's own IDs, ported from
 * Harmonic-HN's AiSummaryProviders tests.
 */
class AiProvidersTest {

    @Test
    fun `openrouter ids pass through untouched`() {
        assertEquals("openai/gpt-4o", AiProviders.toProviderModelId(AiProviders.OPENROUTER, "openai/gpt-4o"))
        assertEquals("anthropic/claude-haiku-4.5:free", AiProviders.toProviderModelId(AiProviders.OPENROUTER, "anthropic/claude-haiku-4.5:free"))
    }

    @Test
    fun `direct providers drop the author prefix and routing variants`() {
        assertEquals("gpt-4o", AiProviders.toProviderModelId(AiProviders.OPENAI, "openai/gpt-4o"))
        assertEquals("gpt-4o", AiProviders.toProviderModelId(AiProviders.OPENAI, "openai/gpt-4o:free"))
        assertEquals("claude-haiku-4-5", AiProviders.toProviderModelId(AiProviders.ANTHROPIC, "anthropic/claude-haiku-4.5"))
    }

    @Test
    fun `unknown colons survive routing-variant stripping`() {
        // OpenAI fine-tunes begin with "ft:" and must not be mistaken for a routing variant.
        assertEquals("ft:gpt-35-turbo", AiProviders.toProviderModelId(AiProviders.OPENAI, "ft:gpt-35-turbo"))
    }

    @Test
    fun `gemini and unknown providers keep the entered id`() {
        assertEquals("3.5-flash-lite", AiProviders.toProviderModelId(AiProviders.GEMINI, "3.5-flash-lite"))
        assertEquals("gemini-3.5-flash-lite", AiProviders.toProviderModelId(null, "gemini-3.5-flash-lite"))
    }

    @Test
    fun `provider ids map back to openrouter catalog ids`() {
        assertEquals("openai/gpt-4o", AiProviders.toOpenRouterModelId(AiProviders.OPENAI, "gpt-4o"))
        // Anthropic dashes version numbers back into OpenRouter's dotted ones.
        assertEquals("anthropic/claude-haiku-4.5", AiProviders.toOpenRouterModelId(AiProviders.ANTHROPIC, "claude-haiku-4-5"))
        assertEquals("anthropic/claude-3.5-sonnet", AiProviders.toOpenRouterModelId(AiProviders.ANTHROPIC, "claude-3-5-sonnet"))
        // Already an OpenRouter ID: left alone.
        assertEquals("openai/gpt-4o", AiProviders.toOpenRouterModelId(AiProviders.OPENAI, "openai/gpt-4o"))
    }

    @Test
    fun `google's openai-compat endpoint keeps full model names`() {
        assertEquals("gemini-3.5-flash-lite", AiProviders.getModelForRequest(AiProviders.GOOGLE, "gemini-3.5-flash-lite"))
    }

    @Test
    fun `byId falls back to gemini for unknown or missing providers`() {
        assertEquals(AiProviders.GEMINI, AiProviders.byId(null))
        assertEquals(AiProviders.GEMINI, AiProviders.byId("nonsense"))
        assertEquals(AiProviders.ANTHROPIC, AiProviders.byId(AiProviders.PROVIDER_ANTHROPIC))
    }

    @Test
    fun `normalizeUrl trims trailing slashes`() {
        assertEquals("https://openrouter.ai/api/v1", AiProviders.normalizeUrl("https://openrouter.ai/api/v1/"))
        assertEquals("", AiProviders.normalizeUrl(null))
    }
}