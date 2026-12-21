package xyz.draumaz.sustenance.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import xyz.draumaz.sustenance.util.AiProviders
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Plain HttpURLConnection client for the Sustenance Docker sync server. Mirrors the zero-extra-dep
 * style of [xyz.draumaz.sustenance.util.AiAnalyzers].
 */
class SyncApiClient(
    baseUrl: String,
    private val authToken: String,
) {
    private val base = AiProviders.normalizeUrl(baseUrl)

    suspend fun ping(): Result<PingResponse> = request("GET", "/v1/ping", null)
        .mapCatching { SyncModels.parsePingResponse(it) }

    suspend fun push(body: JSONObject): Result<PushResponse> =
        request("POST", "/v1/sync/push", body.toString())
            .mapCatching { SyncModels.parsePushResponse(it) }

    suspend fun pull(since: Long, limit: Int, excludeDevice: String): Result<PullResponse> {
        val encoded = URLEncoder.encode(excludeDevice, "UTF-8")
        return request("GET", "/v1/sync/pull?since=$since&limit=$limit&exclude_device=$encoded", null)
            .mapCatching { SyncModels.parsePullResponse(it) }
    }

    private suspend fun request(method: String, path: String, jsonBody: String?): Result<String> =
        withContext(Dispatchers.IO) {
            if (base.isBlank()) return@withContext Result.failure(Exception("Server URL is empty"))
            val url = try {
                URL("$base$path")
            } catch (e: Exception) {
                return@withContext Result.failure(Exception("Invalid server URL"))
            }
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = 15_000
                connection.readTimeout = 60_000
                connection.setRequestProperty("Accept", "application/json")
                if (authToken.isNotBlank()) {
                    connection.setRequestProperty("Authorization", "Bearer $authToken")
                }
                if (jsonBody != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val msg = runCatching { JSONObject(text).optString("error") }.getOrNull()
                        ?.takeIf { it.isNotBlank() } ?: "HTTP $code"
                    return@withContext Result.failure(Exception(msg))
                }
                Result.success(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                connection.disconnect()
            }
        }
}
