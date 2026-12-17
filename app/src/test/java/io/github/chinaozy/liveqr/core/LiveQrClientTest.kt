package io.github.chinaozy.liveqr.core

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LiveQrClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: LiveQrClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = LiveQrClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun pollDataAndVerifyAuthHeader() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"ok":true,"seq":5,"iv":"abc","ct":"def","at":123456,"viewers":2}""")
        )
        val baseUrl = server.url("").toString().trimEnd('/')
        val res = client.poll(baseUrl, "my-auth-token", since = 4L, timeoutMs = 5000)

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/api/poll?since=4&timeout=5000", recorded.path)
        assertEquals("my-auth-token", recorded.getHeader("x-auth"))

        assertTrue(res is PollResult.Data)
        val data = res as PollResult.Data
        assertEquals(5L, data.seq)
        assertEquals("abc", data.iv)
        assertEquals("def", data.ct)
        assertEquals(2, data.viewers)
    }

    @Test
    fun pollUnchangedClearedAndUnauthorized() = runBlocking {
        val baseUrl = server.url("").toString().trimEnd('/')

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"unchanged":true,"seq":5,"viewers":1}"""))
        assertTrue(client.poll(baseUrl, "tok", 5L) is PollResult.Unchanged)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"seq":6,"iv":"","ct":"","cleared":true,"viewers":1}"""))
        assertTrue(client.poll(baseUrl, "tok", 5L) is PollResult.Cleared)

        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"UNAUTHORIZED","message":"bad key"}"""))
        assertTrue(client.poll(baseUrl, "tok", 6L) is PollResult.Unauthorized)
    }

    @Test
    fun pushAndClearRequestsMatchWorkerContract() = runBlocking {
        val baseUrl = server.url("").toString().trimEnd('/')

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"seq":7,"viewers":1}"""))
        val pushRes = client.push(baseUrl, "tok", EncryptedPayload(iv = "iv1", ct = "ct1"))
        val pushReq = server.takeRequest()
        assertEquals("POST", pushReq.method)
        assertEquals("/api/push", pushReq.path)
        assertEquals("tok", pushReq.getHeader("x-auth"))
        val pushJson = JSONObject(pushReq.body.readUtf8())
        assertEquals("iv1", pushJson.getString("iv"))
        assertEquals("ct1", pushJson.getString("ct"))
        assertEquals(7L, (pushRes as PushResult.Success).seq)

        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":"RATE_LIMITED"}"""))
        assertTrue(client.push(baseUrl, "tok", EncryptedPayload("iv2", "ct2")) is PushResult.RateLimited)
        server.takeRequest()

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"seq":8,"cleared":true,"viewers":1}"""))
        val clearRes = client.clear(baseUrl, "tok")
        val clearReq = server.takeRequest()
        assertEquals("POST", clearReq.method)
        assertEquals("/api/clear", clearReq.path)
        assertEquals(8L, (clearRes as ClearResult.Success).seq)
    }
}
