package com.gateopener.data

import com.gateopener.R
import com.gateopener.model.Device
import com.gateopener.model.DeviceAction
import com.gateopener.model.HomeEntity
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class HomeAssistantClientTest {
    private val server = MockWebServer()
    private val gate = Device("1", "Gate", "cover.driveway", DeviceAction.COVER_OPEN)
    private lateinit var connection: Connection
    private lateinit var http: OkHttpClient
    private lateinit var api: HomeAssistantClient

    @Before
    fun setUp() {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("127.0.0.1").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        server.useHttps(serverTls.sslSocketFactory(), false)
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        http = OkHttpClient.Builder()
            .sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager)
            .build()
        api = HomeAssistantClient(http)
        connection = Connection("https://127.0.0.1:${server.port}/home/", "test-credential")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun normalizesHttpsAndRejectsUnsafeUrls() {
        assertEquals("https://example.org:8123/ha", normalizeBaseUrl("  HTTPS://EXAMPLE.ORG:8123/ha/// "))
        assertEquals("https://[::1]", normalizeBaseUrl("https://[::1]/"))
        listOf(
            "http://example.org", "example.org", "https:///example.org", "https://user:pass@example.org",
            "https://@example.org", "https://example.org/?token=test", "https://example.org/#section",
            "https://example.org\n.host", "https://example.org\\host"
        ).forEach { url -> assertThrows(HaException::class.java) { normalizeBaseUrl(url) } }
    }

    @Test
    fun testChecksApiWithoutSendingCommandsAndReadsTheLatestToken() = runBlocking {
        repeat(2) { server.enqueue(MockResponse().setBody("""{"message":"API running."}""")) }
        api.test(connection)
        api.test(Connection(connection.baseUrl, "replacement"))
        listOf("test-credential", "replacement").forEach { token ->
            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/home/api/", request.path)
            assertEquals("Bearer $token", request.getHeader("Authorization"))
        }
        assertFalse(connection.toString().contains(connection.token))
    }

    @Test
    fun readsAllEntityTypesAndOptionalAttributes() = runBlocking {
        server.enqueue(MockResponse().setBody("""
            [
              {"entity_id":"cover.driveway","state":"closed","attributes":{
                "friendly_name":"Driveway","device_class":"gate","supported_features":11}},
              {"entity_id":"sensor.outside","state":"unavailable","attributes":{"friendly_name":null}}
            ]
        """.trimIndent()))
        assertEquals(
            listOf(
                HomeEntity("cover.driveway", "Driveway", "closed", "gate", 11),
                HomeEntity("sensor.outside", "sensor.outside", "unavailable")
            ),
            api.entities(connection)
        )
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/home/api/states", request.path)
    }

    @Test
    fun postsOnlyTheChosenActionAndEntity() = runBlocking {
        server.enqueue(MockResponse().setBody("[]"))
        api.execute(connection, gate)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/home/api/services/cover/open_cover", request.path)
        assertEquals("Bearer ${connection.token}", request.getHeader("Authorization"))
        assertEquals("application/json", request.getHeader("Content-Type")?.substringBefore(';'))
        assertEquals("""{"entity_id":"cover.driveway"}""", request.body.readUtf8())
    }

    @Test
    fun refusesInvalidCredentialsOrTargetsBeforeSending() {
        expectFailure { api.test(Connection(connection.baseUrl, "")) }
        expectFailure { api.test(Connection(connection.baseUrl, "abc\r\nX-Test: injected")) }
        listOf("all", "switch.garage", "cover.gate,cover.garage").forEach { target ->
            expectFailure { api.execute(connection, gate.copy(entityId = target)) }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun neverReplaysACommandWhenTheServerRequestsAnImmediateRetry() {
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
        server.enqueue(MockResponse().setBody("[]"))
        val error = expectFailure { api.execute(connection, gate.copy(action = DeviceAction.COVER_TOGGLE)) }
        assertEquals(R.string.error_http, error.uiText.id)
        assertEquals(503, error.uiText.args.single())
        assertEquals(1, server.requestCount)
        assertEquals("/home/api/services/cover/toggle", server.takeRequest().path)
    }

    @Test
    fun refusesRedirectsEvenOnTheSameHost() {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/other"))
        server.enqueue(MockResponse().setBody("""{"message":"API running."}"""))
        expectFailure { api.test(connection) }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun rejectsUnauthorizedAndUnexpectedResponsesWithoutExposingTheirContents() {
        server.enqueue(MockResponse().setResponseCode(401).setBody(connection.token))
        server.enqueue(MockResponse().setBody("<html>${connection.token}</html>"))
        server.enqueue(MockResponse().setBody("""{"message":"unrelated service"}"""))
        val unauthorized = expectFailure { api.test(connection) }
        val invalid = expectFailure { api.entities(connection) }
        val unexpected = expectFailure { api.test(connection) }
        assertEquals(R.string.error_invalid_token, unauthorized.uiText.id)
        assertEquals(R.string.error_invalid_response, invalid.uiText.id)
        assertEquals(R.string.error_invalid_response, unexpected.uiText.id)
        listOf(unauthorized, invalid, unexpected).forEach { error ->
            assertTrue(error.uiText.args.isEmpty())
            assertFalse(error.toString().contains(connection.token))
            assertNull(error.cause)
        }
    }

    @Test
    fun missingCommandResponseIsInconclusiveAndNeverRetried() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val shortTimeout = HomeAssistantClient(http.newBuilder().callTimeout(1, TimeUnit.SECONDS).build())
        val error = expectFailure { shortTimeout.execute(connection, gate) }
        assertEquals(R.string.error_command_unconfirmed, error.uiText.id)
        assertTrue(error.uiText.args.isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun cancellationStopsTheUnderlyingHttpCall() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val canceled = AtomicBoolean()
        val listener = object : EventListener() {
            override fun canceled(call: Call) {
                canceled.set(true)
            }
        }
        val client = HomeAssistantClient(http.newBuilder().eventListener(listener).build())
        val job = launch(start = CoroutineStart.UNDISPATCHED) { client.entities(connection) }
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
        job.cancelAndJoin()
        assertTrue(canceled.get())
    }

    private fun expectFailure(block: suspend () -> Unit): HaException =
        assertThrows(HaException::class.java) { runBlocking { block() } }
}
