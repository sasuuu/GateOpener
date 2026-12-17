package com.gateopener.data

import androidx.annotation.StringRes
import com.gateopener.R
import com.gateopener.UiText
import com.gateopener.model.Device
import com.gateopener.model.HomeEntity
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Serializable
class Connection(val baseUrl: String, val token: String)

class HaException(@StringRes id: Int, vararg args: Any) : Exception() {
    val uiText = UiText(id, *args)
}

fun normalizeBaseUrl(input: String): String {
    val text = input.trim()
    val authority = text.drop("https://".length).substringBefore('/')
    val url = text.toHttpUrlOrNull()
    if (!text.startsWith("https://", ignoreCase = true) || url == null ||
        authority.isEmpty() || '@' in authority ||
        text.any { it.isWhitespace() || it.isISOControl() || it == '\\' } ||
        url.username.isNotEmpty() || url.password.isNotEmpty() ||
        url.query != null || url.fragment != null
    ) {
        throw HaException(R.string.error_invalid_address)
    }
    return url.toString().trimEnd('/')
}

interface HomeApi {
    suspend fun test(connection: Connection)
    suspend fun entities(connection: Connection): List<HomeEntity>
    suspend fun execute(connection: Connection, device: Device)
}

class HomeAssistantClient(client: OkHttpClient = OkHttpClient()) : HomeApi {
    private val http = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .apply { if (client.callTimeoutMillis == 0) callTimeout(15, TimeUnit.SECONDS) }
        .build()

    override suspend fun test(connection: Connection) {
        send(connection.request("").build()) { json ->
            require((json as? JsonObject)?.text("message") == "API running.")
        }
    }

    override suspend fun entities(connection: Connection): List<HomeEntity> =
        send(connection.request("states").build()) { json ->
            require(json is JsonArray)
            json.map { item ->
                require(item is JsonObject)
                val entityId = requireNotNull(item.text("entity_id"))
                val attributes = item["attributes"] as? JsonObject
                HomeEntity(
                    entityId = entityId,
                    name = attributes?.text("friendly_name") ?: entityId,
                    state = item.text("state") ?: "unknown",
                    deviceClass = attributes?.text("device_class"),
                    supportedFeatures = (attributes?.get("supported_features") as? JsonPrimitive)?.intOrNull
                )
            }
        }

    override suspend fun execute(connection: Connection, device: Device) {
        val action = device.action
        if (!action.matches(device.entityId)) {
            throw HaException(R.string.error_invalid_action)
        }
        val request = connection.request("services/${action.domain}/${action.service}")
            .post(CommandBody(device.entityId))
            .build()
        send(request) { json -> require(json is JsonArray) }
    }

    private fun Connection.request(path: String): Request.Builder {
        val bearer = token.trim()
        if (bearer.isEmpty() || bearer.any { it !in '!'..'~' }) {
            throw HaException(R.string.error_token_format)
        }
        return Request.Builder()
            .url("${normalizeBaseUrl(baseUrl)}/api/$path")
            .header("Authorization", "Bearer $bearer")
            .header("Accept", "application/json")
    }

    private suspend fun <T> send(request: Request, parse: (JsonElement) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(networkError(request, e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use {
                            if (!it.isSuccessful) throw httpError(it.code)
                            parse(Json.parseToJsonElement(it.body?.string().orEmpty()))
                        }
                    } catch (e: Exception) {
                        // Never expose the response, URL or the underlying exception to the UI.
                        val error = when (e) {
                            is HaException -> e
                            is IOException -> networkError(request, e)
                            else -> HaException(R.string.error_invalid_response)
                        }
                        continuation.resumeWithException(error)
                        return
                    }
                    continuation.resume(result)
                }
            })
        }

    private fun httpError(code: Int) = when (code) {
        in 300..399 -> HaException(R.string.error_http_redirect)
        401 -> HaException(R.string.error_invalid_token)
        403 -> HaException(R.string.error_access_denied)
        404 -> HaException(R.string.error_not_found)
        else -> HaException(R.string.error_http, code)
    }

    private fun networkError(request: Request, error: IOException) = when {
        error is SSLException -> HaException(R.string.error_tls)
        request.method == "POST" -> HaException(R.string.error_command_unconfirmed)
        error is InterruptedIOException -> HaException(R.string.error_timeout)
        else -> HaException(R.string.error_connection)
    }

    private fun JsonObject.text(key: String) =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content

    // OkHttp can retry a 503 with Retry-After: 0 even when connection retries are disabled.
    private class CommandBody(entityId: String) : RequestBody() {
        private val bytes = buildJsonObject { put("entity_id", entityId) }.toString().encodeToByteArray()
        override fun isOneShot() = true
        override fun contentType() = "application/json; charset=utf-8".toMediaType()
        override fun contentLength() = bytes.size.toLong()
        override fun writeTo(sink: BufferedSink) {
            sink.write(bytes)
        }
    }
}
