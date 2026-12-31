package xyz.draumaz.sustenance.util

import android.app.Application
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import xyz.draumaz.sustenance.data.SettingsRepository

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class SelfHostedTest {
    private val provider = AiProviders.PROVIDER_SELF_HOSTED
    private val model = "qwen3-vl:4b"

    @Test fun `only self-hosted accepts a blank key and requires a valid base URL`() {
        for (cloud in AiProviders.ALL.filter { it.id != provider }) {
            assertNull(AiAnalyzers.forProvider(cloud.id, "", model, "http://server/v1"))
        }
        for (url in listOf("", "server:11434", "file:///tmp", "http://user:secret@host", "https://host:65536",
            "http://host:0", "http://host/v1?key=secret", "http://host/v1#fragment")) {
            assertNull(url, AiAnalyzers.forProvider(provider, "", model, url))
        }
        assertNull(AiAnalyzers.forProvider(provider, "", "  ", "http://server:11434/v1"))
        assertNotNull(AiAnalyzers.forProvider(provider, "", model, "https://[::1]:11434/v1"))
    }

    @Test fun `server model discovery refreshes each time and preserves exact usable IDs`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val calls = java.util.concurrent.ConcurrentLinkedQueue<String>()
        server.createContext("/proxy/v1/models") { request ->
            val auth = request.requestHeaders.getFirst("Authorization")
            calls.add("${request.requestMethod} ${request.requestURI} $auth")
            val json = if (auth == null) {
                """{"data":[{"id":"qwen3-vl:4b"},{"id":null},{},{"id":42},{"id":"  "},
                    {"id":"org/local:free","name":"Local"},{"id":"qwen3-vl:4b"}]}"""
            } else """{"data":[{"id":"private/model:latest"}]}"""
            val response = json.toByteArray()
            request.sendResponseHeaders(200, response.size.toLong())
            request.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val catalog = AiModelCatalog()
            val url = "http://127.0.0.1:${server.address.port}/proxy/v1/"
            val models = catalog.fetchServerModels(url, "")
            assertEquals(listOf(model, "org/local:free"), models.map { it.requestId })
            assertEquals("Local", models.last().displayName())
            assertEquals("private/model:latest", catalog.fetchServerModels(url, " local ").single().requestId)
            assertEquals(listOf("GET /proxy/v1/models null", "GET /proxy/v1/models Bearer local"), calls.toList())
        } finally {
            server.stop(0)
        }
    }

    @Test fun `model discovery refuses redirects instead of forwarding credentials`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val redirected = java.util.concurrent.atomic.AtomicBoolean()
        server.createContext("/v1/models") { request ->
            request.responseHeaders.set("Location", "/other")
            request.sendResponseHeaders(302, -1)
            request.close()
        }
        server.createContext("/other") { request ->
            redirected.set(true)
            request.sendResponseHeaders(403, -1)
            request.close()
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/v1"
            try {
                AiModelCatalog().fetchServerModels(url, "private")
                fail("Expected a redirect error")
            } catch (error: AiModelCatalogException) {
                assertEquals("HTTP 302", error.message)
            }
            assertFalse(redirected.get())
        } finally {
            server.stop(0)
        }
    }

    @Test fun `streaming skips reasoning and assembles the final answer across chunks`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/chat/completions") { request ->
            val body = JSONObject(request.requestBody.bufferedReader().use { it.readText() })
            request.responseHeaders.set("Content-Type", "text/event-stream; charset=utf-8")
            request.sendResponseHeaders(if (body.optBoolean("stream")) 200 else 400, 0)
            request.responseBody.bufferedWriter().use { out ->
                fun send(delta: JSONObject) {
                    val choice = JSONObject().put("delta", delta)
                    val event = JSONObject().put("model", model).put("choices", org.json.JSONArray().put(choice))
                    out.write("data: $event\n\n")
                }
                send(JSONObject().put("reasoning", "internal").put("content", JSONObject.NULL))
                val result = JSONObject().put("food_item", "Pear").put("serving_size", "100g")
                    .put("calories", 57).put("carbs", 15).put("protein", 0.4).put("fat", 0.1)
                result.toString().chunked(12).forEach { send(JSONObject().put("content", it)) }
                out.write("data: [DONE]\n\n")
            }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/v1"
            val client = checkNotNull(AiAnalyzers.forProvider(provider, "", model, url))
            val food = client.analyzeFoodImages(emptyList(), "Pear").getOrThrow()
            assertEquals("Pear", food.foodItem)
            assertEquals(model, food.servedModel)
        } finally {
            server.stop(0)
        }
    }

    @Test fun `verification preserves custom path and model tag and sends only the selected key`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val calls = java.util.concurrent.ConcurrentLinkedQueue<Pair<String, String?>>()
        server.createContext("/proxy/v1/chat/completions") { request ->
            val body = JSONObject(request.requestBody.bufferedReader().use { it.readText() })
            calls.add(body.getString("model") to request.requestHeaders.getFirst("Authorization"))
            val response = """{"choices":[{"message":{"content":"pong"}}]}""".toByteArray()
            request.sendResponseHeaders(200, response.size.toLong())
            request.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val settings = SettingsRepository(RuntimeEnvironment.getApplication())
            val url = "http://127.0.0.1:${server.address.port}/proxy/v1/"
            settings.setApiKeyEnabled(true)
            settings.setApiKeyFor(AiProviders.PROVIDER_OPENAI, "cloud-only")
            settings.setAiProvider(provider)
            settings.setModelFor(provider, model)
            assertNull(settings.aiConfig.first())
            settings.setSelfHostedUrl(url)
            settings.aiConfig.first()!!.analyzer()!!.verifyModel().getOrThrow()
            settings.setApiKeyFor(provider, "local-only")
            settings.aiConfig.first()!!.analyzer()!!.verifyModel().getOrThrow()
            assertEquals(listOf(model to null, model to "Bearer local-only"), calls.toList())
            val snapshot = settings.syncableSettingsSnapshot().first
            assertEquals(model, snapshot.getString("model_self_hosted"))
            assertFalse(snapshot.toString().contains("127.0.0.1"))
            assertFalse(snapshot.toString().contains("local-only"))
            settings.setSelfHostedUrl("https://another-server/v1")
            assertEquals("", settings.apiKeyFor(provider).first())
            assertEquals("cloud-only", settings.apiKeyFor(AiProviders.PROVIDER_OPENAI).first())
        } finally {
            server.stop(0)
        }
    }
}
