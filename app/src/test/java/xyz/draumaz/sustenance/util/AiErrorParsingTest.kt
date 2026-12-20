package xyz.draumaz.sustenance.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Error-envelope parsing for the chat-completions providers, especially OpenRouter's nested
 * "Provider returned error" body, plus the schema-rejection retry decision. Runs under
 * Robolectric because org.json is stubbed in plain JVM unit tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35], qualifiers = "en-rUS")
class AiErrorParsingTest {

    @Test
    fun `unwraps openrouter nested upstream message from metadata raw`() {
        val body = """
            {"error":{"message":"Provider returned error","code":400,"metadata":{
              "raw":"{\"error\":{\"message\":\"Invalid schema for response_format 'food_nutrients': additionalProperties is not supported\",\"type\":\"invalid_request_error\"}}",
              "provider_name":"Google AI Studio"}}}
        """.trimIndent()

        val error = parseProviderError(400, body)

        assertEquals(400, error.status)
        assertTrue(error.message!!.startsWith("Google AI Studio: "))
        assertTrue(error.message!!.contains("Invalid schema for response_format"))
        assertTrue(error.rawDetail.contains("additionalProperties"))
        assertTrue(looksLikeSchemaRejection(error))
    }

    @Test
    fun `openrouter image rejection is surfaced without triggering schema retry`() {
        val body = """
            {"error":{"message":"Provider returned error","code":400,"metadata":{
              "raw":"{\"error\":{\"message\":\"Unable to process input image\",\"type\":\"invalid_request_error\"}}",
              "provider_name":"Anthropic"}}}
        """.trimIndent()

        val error = parseProviderError(400, body)

        assertEquals("Anthropic: Unable to process input image", error.message)
        assertFalse(looksLikeSchemaRejection(error))
    }

    @Test
    fun `metadata raw that is already an object or plain text is read too`() {
        val objectRaw = """{"error":{"message":"Provider returned error","metadata":{"raw":{"error":{"message":"bad image"},"provider_name":"x"}}}}"""
        assertEquals("bad image", parseProviderError(400, objectRaw).message)

        val plainRaw = """{"error":{"message":"Provider returned error","metadata":{"raw":"upstream timed out","provider_name":"Meta"}}}"""
        assertEquals("Meta: upstream timed out", parseProviderError(502, plainRaw).message)
    }

    @Test
    fun `direct provider envelope keeps its message`() {
        val anthropic = """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}"""
        val error = parseProviderError(401, anthropic)
        assertEquals("invalid x-api-key", error.message)
        assertFalse(looksLikeSchemaRejection(error))
    }

    @Test
    fun `unreadable or placeholder bodies fall back to the http status`() {
        assertEquals("HTTP 502", parseProviderError(502, "").message)
        assertEquals("HTTP 502", parseProviderError(502, "<html>bad gateway</html>").message)
        assertEquals(
            "Provider returned error (HTTP 503)",
            parseProviderError(503, """{"error":{"message":"Provider returned error"}}""").message,
        )
    }

    @Test
    fun `schema rejection is only retried for validation-style statuses`() {
        // Direct-provider exception whose message names response_format.
        assertTrue(looksLikeSchemaRejection(Exception("response_format is not supported")))
        assertTrue(looksLikeSchemaRejection(ProviderHttpException(400, "Unsupported json_schema")))

        // Auth, payment, missing model and quota failures must not double up.
        assertFalse(looksLikeSchemaRejection(ProviderHttpException(401, "response_format invalid")))
        assertFalse(looksLikeSchemaRejection(ProviderHttpException(402, "Insufficient credits")))
        assertFalse(looksLikeSchemaRejection(ProviderHttpException(404, "No endpoints found")))
        assertFalse(looksLikeSchemaRejection(ProviderQuotaException()))
    }

    @Test
    fun `schema rejection inspects the raw detail when the outer message is generic`() {
        val error = ProviderHttpException(
            status = 400,
            message = "Provider returned error (HTTP 400)",
            rawDetail = """{"error":{"message":"This model does not support structured output"}}""",
        )
        assertTrue(looksLikeSchemaRejection(error))
    }
}
