package xyz.draumaz.sustenance.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Price/context formatting and OpenRouter catalog parsing, ported from Harmonic-HN's
 * AiModelCatalog tests. Parsing runs under Robolectric because org.json is stubbed in plain JVM
 * unit tests.
 */
@RunWith(RobolectricTestRunner::class)
// Plain Application: SustenanceApp.onCreate needs WorkManager, which unit tests don't initialize.
@Config(application = android.app.Application::class, sdk = [35], qualifiers = "en-rUS")
class AiModelTest {

    @Test
    fun `prices format per million tokens`() {
        val model = model(inputPrice = 0.0000025, outputPrice = 0.00001)
        assertEquals("$2.50", model.formattedInputPrice())
        assertEquals("$10.00", model.formattedOutputPrice())
    }

    @Test
    fun `zero prices mean free and the free suffix is dropped from the name`() {
        val model = model(inputPrice = 0.0, outputPrice = 0.0, name = "Some Model (free)")
        assertTrue(model.isFree)
        assertEquals("Some Model", model.displayName())
        assertEquals("$0", model.formattedInputPrice())
    }

    @Test
    fun `unknown prices render as a dash`() {
        val model = model(inputPrice = Double.NaN, outputPrice = Double.NaN)
        assertEquals("—", model.formattedInputPrice())
        assertFalse(model.isFree)
        assertFalse(model.hasPrices())
    }

    @Test
    fun `vision models are the ones photo logging can use`() {
        assertTrue(model(inputModalities = listOf("text", "image")).acceptsImages)
        assertFalse(model(inputModalities = listOf("text")).acceptsImages)
    }

    @Test
    fun `context lengths compact to K, M and B`() {
        assertEquals("128K", compactTokens(128_000))
        assertEquals("1M", compactTokens(1_000_000))
        assertEquals("1.5M", compactTokens(1_500_000))
        assertEquals("1B", compactTokens(1_000_000_000))
        assertEquals("512", compactTokens(512))
    }

    @Test
    fun `catalog parsing keeps prices, context and modalities`() {
        val data = JSONArray(
            """[
                {"id":"openai/gpt-4o","name":"OpenAI: GPT-4o","created":1715000000,
                 "pricing":{"prompt":"0.0000025","completion":"0.00001"},"context_length":128000,
                 "architecture":{"input_modalities":["text","image"]}},
                {"id":"some-other/model","name":"Other","created":1715000000,
                 "pricing":{"prompt":"0.000001","completion":"0.000002"},"context_length":8192}
            ]"""
        )
        val models = AiModelCatalog().parseModels(data, null)
        assertEquals(2, models.size)
        val gpt = models.first { it.openRouterId == "openai/gpt-4o" }
        // Without a provider, the request ID stays the full OpenRouter ID.
        assertEquals("openai/gpt-4o", gpt.requestId)
        assertEquals(128_000L, gpt.contextLength)
        assertTrue(gpt.acceptsImages)
        assertEquals("openai", gpt.providerSlug())
    }

    @Test
    fun `per-provider parsing filters the catalog to that provider's models`() {
        val data = JSONArray(
            """[
                {"id":"openai/gpt-4o","name":"OpenAI: GPT-4o","created":1715000000,
                 "pricing":{"prompt":"0.0000025","completion":"0.00001"},"context_length":128000},
                {"id":"anthropic/claude-haiku-4.5","name":"Anthropic: Claude Haiku 4.5","created":1715000000,
                 "pricing":{"prompt":"0.000001","completion":"0.000005"},"context_length":200000}
            ]"""
        )
        val models = AiModelCatalog().parseModels(data, AiProviders.OPENAI)
        assertEquals(1, models.size)
        assertEquals("gpt-4o", models.single().requestId)
    }

    private fun model(
        inputPrice: Double = 0.0,
        outputPrice: Double = 0.0,
        name: String = "Model",
        inputModalities: List<String> = emptyList(),
    ) = AiModel(
        openRouterId = "author/model",
        requestId = "model",
        name = name,
        created = 0,
        inputPrice = inputPrice,
        outputPrice = outputPrice,
        contextLength = 0,
        inputModalities = inputModalities,
    )
}