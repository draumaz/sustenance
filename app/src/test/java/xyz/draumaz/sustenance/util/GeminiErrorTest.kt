package xyz.draumaz.sustenance.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Classification of Gemini REST errors, so busy models aren't reported as invalid model names.
 * Runs under Robolectric because GeminiManager's companion builds org.json objects.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35], qualifiers = "en-rUS")
class GeminiErrorTest {

    @Test
    fun `high demand 503 is busy and transient`() {
        val error = GeminiHttpException(
            503,
            "UNAVAILABLE",
            "This model is currently experiencing high demand. Spikes in demand are usually temporary. Please try again later.",
        )
        assertEquals(GeminiErrorKind.BUSY, error.kind)
        assertTrue(error.isTransient)
        assertEquals(GeminiErrorKind.BUSY, error.geminiErrorKind())
    }

    @Test
    fun `503 without the high demand wording is still busy`() {
        val error = GeminiHttpException(503, "UNAVAILABLE", "The service is temporarily running out of capacity.")
        assertEquals(GeminiErrorKind.BUSY, error.kind)
        assertTrue(error.isTransient)
    }

    @Test
    fun `retired or unknown models are model errors and not retried`() {
        listOf(
            GeminiHttpException(404, "NOT_FOUND", "models/gemini-2.5-flash is no longer available to new users."),
            GeminiHttpException(400, "INVALID_ARGUMENT", "Invalid model name"),
            GeminiHttpException(400, "INVALID_ARGUMENT", "models/x is not supported for generateContent"),
        ).forEach { error ->
            assertEquals(GeminiErrorKind.MODEL, error.kind)
            assertFalse(error.isTransient)
        }
    }

    @Test
    fun `quota and auth errors keep their own kinds`() {
        assertEquals(GeminiErrorKind.QUOTA, GeminiHttpException(429, "RESOURCE_EXHAUSTED", "quota").kind)
        assertEquals(GeminiErrorKind.AUTH, GeminiHttpException(400, "API_KEY_INVALID", "API key not valid").kind)
        assertEquals(GeminiErrorKind.AUTH, GeminiHttpException(403, "PERMISSION_DENIED", "denied").kind)
        assertEquals(GeminiErrorKind.AUTH, GeminiHttpException(401, "UNAUTHENTICATED", "unauthenticated").kind)
    }

    @Test
    fun `unrelated failures stay OTHER and non-Gemini errors have no kind`() {
        val internal = GeminiHttpException(500, "INTERNAL", "unexpected error")
        assertEquals(GeminiErrorKind.OTHER, internal.kind)
        assertFalse(internal.isTransient)

        val badRequest = GeminiHttpException(400, "INVALID_ARGUMENT", "Invalid JSON payload received.")
        assertEquals(GeminiErrorKind.OTHER, badRequest.kind)

        assertNull(Exception("HTTP 503").geminiErrorKind())
        assertNull(ProviderQuotaException().geminiErrorKind())
    }

    @Test
    fun `gemini model name normalization keeps one prefix`() {
        assertEquals("gemini-3.5-flash-lite", GeminiManager.modelName("3.5-flash-lite"))
        assertEquals("gemini-3.8-flash", GeminiManager.modelName("gemini-3.8-flash"))
        assertEquals("gemini-3.5-flash-lite", GeminiManager.modelName("  "))
    }
}
