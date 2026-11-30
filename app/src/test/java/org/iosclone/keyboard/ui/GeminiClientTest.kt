package org.iosclone.keyboard.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.iosclone.keyboard.writingtools.GeminiWritingToolsClient
import org.iosclone.keyboard.writingtools.WritingToolsTask
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Writing Tools against a fake Gemini server: retired-model fallback, auth header, errors. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GeminiClientTest {
    private val server = ServerSocket(0)
    private val seen = ArrayList<String>()
    private var keyHeader: String? = null

    /** Minimal HTTP/1.1 server: one request per connection. */
    private fun start(handler: (model: String) -> Pair<Int, String>) {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                sock.use { s ->
                    val input = s.getInputStream().bufferedReader()
                    val requestLine = input.readLine() ?: return@use
                    var len = 0
                    while (true) {
                        val h = input.readLine() ?: break
                        if (h.isEmpty()) break
                        val (k, v) = h.split(":", limit = 2).let { it[0].trim().lowercase() to it.getOrElse(1) { "" }.trim() }
                        if (k == "content-length") len = v.toInt()
                        if (k == "x-goog-api-key") keyHeader = v
                    }
                    val buf = CharArray(len); var r = 0
                    while (r < len) { val n = input.read(buf, r, len - r); if (n < 0) break; r += n }
                    val model = requestLine.split(" ")[1].substringAfter("/models/").substringBefore(":")
                    synchronized(seen) { seen += model }
                    val (code, body) = handler(model)
                    val bytes = body.toByteArray()
                    val out = s.getOutputStream()
                    out.write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(bytes); out.flush()
                }
            }
        }
        GeminiWritingToolsClient.baseUrl = "http://127.0.0.1:${server.localPort}"
    }

    @After fun stop() {
        server.close()
        GeminiWritingToolsClient.baseUrl = "https://generativelanguage.googleapis.com"
    }

    private fun client() = GeminiWritingToolsClient(ApplicationProvider.getApplicationContext<Context>()).apply { skipNetworkCheck = true }

    @Test fun fallsBackFromRetiredModelAndSendsKeyInHeader() = runBlocking {
        start { m -> if (m == "gemini-2.0-flash-lite") 404 to "{}" else 200 to """{"candidates":[{"content":{"parts":[{"text":"I have gone to the store."}]}}]}""" }
        val r = client().executeTask("AIzaTEST", "gemini-2.0-flash-lite", WritingToolsTask.PROOFREAD, "i has went to the store")
        assertEquals("I have gone to the store.", r.getOrThrow())
        assertEquals(listOf("gemini-2.0-flash-lite", "gemini-flash-lite-latest"), seen)
        assertEquals("AIzaTEST", keyHeader)
    }

    @Test fun badKeyIsReportedNotRetried() = runBlocking {
        start { 400 to """{"error":{"status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}""" }
        val r = client().executeTask("bad", "gemini-flash-lite-latest", WritingToolsTask.REWRITE, "hello")
        assertTrue(r.exceptionOrNull()!!.message!!.contains("Invalid Gemini API Key"))
        assertEquals(1, seen.size)
    }

    @Test fun missingKey() = runBlocking {
        val r = client().executeTask("", "x", WritingToolsTask.REWRITE, "hello")
        assertTrue(r.exceptionOrNull() is GeminiWritingToolsClient.MissingApiKeyException)
    }
}
