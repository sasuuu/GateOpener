package com.gateopener.data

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

class HaException(message: String) : Exception(message)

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
        throw HaException("Podaj adres HTTPS Home Assistant bez danych logowania, parametrów i fragmentu.")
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
            throw HaException("Sprawdź encję i przypisaną do niej akcję.")
        }
        val request = connection.request("services/${action.domain}/${action.service}")
            .post(CommandBody(device.entityId))
            .build()
        send(request) { json -> require(json is JsonArray) }
    }

    private fun Connection.request(path: String): Request.Builder {
        val bearer = token.trim()
        if (bearer.isEmpty() || bearer.any { it !in '!'..'~' }) {
            throw HaException("Podaj prawidłowy token dostępu Home Assistant.")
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
                            else -> HaException("Nieprawidłowa odpowiedź Home Assistant. Sprawdź adres serwera.")
                        }
                        continuation.resumeWithException(error)
                        return
                    }
                    continuation.resume(result)
                }
            })
        }

    private fun httpError(code: Int) = HaException(when (code) {
        in 300..399 -> "Serwer zwrócił przekierowanie. Podaj docelowy adres HTTPS."
        401 -> "Home Assistant odrzucił token. Sprawdź go w ustawieniach telefonu."
        403 -> "Brak uprawnień w Home Assistant."
        404 -> "Nie znaleziono adresu API lub akcji Home Assistant."
        else -> "Błąd Home Assistant (HTTP $code)."
    })

    private fun networkError(request: Request, error: IOException) = HaException(when {
        error is SSLException -> "Nie udało się potwierdzić bezpiecznego połączenia HTTPS."
        request.method == "POST" -> "Brak potwierdzenia. Sprawdź stan urządzenia przed ponowieniem."
        error is InterruptedIOException -> "Upłynął czas oczekiwania na odpowiedź Home Assistant."
        else -> "Nie udało się połączyć z Home Assistant. Sprawdź adres i połączenie z siecią."
    })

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
