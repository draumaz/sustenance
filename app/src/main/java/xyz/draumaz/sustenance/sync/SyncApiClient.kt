package xyz.draumaz.sustenance.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import xyz.draumaz.sustenance.util.AiProviders
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Plain HttpURLConnection client for the Sustenance Docker sync server. Mirrors the zero-extra-dep
 * style of [xyz.draumaz.sustenance.util.AiAnalyzers], with gzip compression on push and pull.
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

    suspend fun pull(
        since: Long,
        limit: Int,
        excludeDevice: String,
        recordType: String? = null,
    ): Result<PullResponse> {
        val encoded = URLEncoder.encode(excludeDevice, "UTF-8")
        val typeParam = recordType?.let { "&record_type=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        return request("GET", "/v1/sync/pull?since=$since&limit=$limit&exclude_device=$encoded$typeParam", null)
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
                connection.setRequestProperty("Accept-Encoding", "gzip")
                if (authToken.isNotBlank()) {
                    connection.setRequestProperty("Authorization", "Bearer $authToken")
                }
                if (jsonBody != null) {
                    val compressed = gzipBytes(jsonBody.toByteArray(Charsets.UTF_8))
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.setRequestProperty("Content-Encoding", "gzip")
                    connection.outputStream.use { it.write(compressed) }
                }
                val code = connection.responseCode
                val rawStream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = rawStream?.let { stream ->
                    val isGzip = connection.contentEncoding.orEmpty().contains("gzip", ignoreCase = true)
                    val decoded = if (isGzip) GZIPInputStream(stream) else stream
                    decoded.bufferedReader(Charsets.UTF_8).use { it.readText() }
                }.orEmpty()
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

    private fun gzipBytes(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(input) }
        return out.toByteArray()
    }
}
