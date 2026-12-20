package com.thelightphone.gospellibrary

import com.thelightphone.gospellibrary.data.StudioFontFace
import com.thelightphone.gospellibrary.data.WifiGospelStudioServer
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WifiGospelStudioServerTest {

    @Test
    fun serverStartsOnEphemeralPortAndServesDarkModeLightFontStudioHtml() {
        val tempDir: File = Files.createTempDirectory("gospel-studio-test").toFile()
        val fakeFont = File(tempDir, "Akkurat-Regular.ttf").apply { writeBytes(byteArrayOf(0, 1, 2, 3)) }
        val server = WifiGospelStudioServer(
            repository = null,
            filesDir = tempDir,
            fontFacesProvider = {
                listOf(
                    StudioFontFace(
                        index = 0,
                        file = fakeFont,
                        weight = 400,
                        italic = false,
                        mimeType = "font/ttf",
                        formatHint = "truetype",
                    ),
                )
            },
        )
        try {
            val result = server.start(preferredPorts = listOf(0))
            assertTrue(result.isSuccess, "Server should start: ${result.exceptionOrNull()}")
            assertTrue(server.isRunning)
            assertTrue(server.boundPort > 0)

            val conn = (URL("http://127.0.0.1:${server.boundPort}/").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
            }
            assertEquals(200, conn.responseCode)
            val html = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            assertTrue(html.contains("Gospel Library"))
            assertTrue(html.contains("data-theme=\"dark\""), "Studio must start in dark mode")
            assertTrue(html.contains("/api/fonts.css"), "Studio must load Light Phone system font CSS")
            assertTrue(html.contains("LightAkkurat"), "Studio must use LightAkkurat font family")
            assertTrue(html.contains("preserveScroll"), "Studio must preserve scroll position on edits")
            assertFalse(html.contains("popHighlight"), "Highlight option must be removed from Studio")
            assertTrue(html.contains("/api/overview"))
            assertTrue(html.contains("/api/chapter"))
            assertTrue(html.contains("/api/notes"))
            assertTrue(html.contains("/api/backup/export"))
            assertFalse(html.contains("https://cdn"), "Studio HTML must be 100% offline with no external CDN links")

            val cssConn = (URL("http://127.0.0.1:${server.boundPort}/api/fonts.css").openConnection() as HttpURLConnection)
            assertEquals(200, cssConn.responseCode)
            val css = cssConn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            assertTrue(css.contains("font-family: 'LightAkkurat'"))
            assertTrue(css.contains("/api/font?i=0"))

            val fontConn = (URL("http://127.0.0.1:${server.boundPort}/api/font?i=0").openConnection() as HttpURLConnection)
            assertEquals(200, fontConn.responseCode)
            assertEquals(4, fontConn.inputStream.readBytes().size)

            val pingConn = (URL("http://127.0.0.1:${server.boundPort}/api/ping").openConnection() as HttpURLConnection)
            assertEquals(200, pingConn.responseCode)
            assertTrue(pingConn.inputStream.bufferedReader(Charsets.UTF_8).readText().contains("\"ok\":true"))

            val notFound = (URL("http://127.0.0.1:${server.boundPort}/nope").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
            }
            assertEquals(404, notFound.responseCode)
        } finally {
            server.stop()
            assertFalse(server.isRunning)
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun serverAutoStopsAfterIdleTimeoutWhenNoActivityOccurs() {
        val tempDir: File = Files.createTempDirectory("gospel-studio-idle-test").toFile()
        val latch = CountDownLatch(1)
        val server = WifiGospelStudioServer(
            repository = null,
            filesDir = tempDir,
            idleTimeoutMs = 250L,
            onIdleTimeout = { latch.countDown() },
        )
        try {
            val result = server.start(preferredPorts = listOf(0))
            assertTrue(result.isSuccess)
            assertTrue(server.isRunning)

            // Activity resets the idle timer
            Thread.sleep(120L)
            val pingConn = (URL("http://127.0.0.1:${server.boundPort}/api/ping").openConnection() as HttpURLConnection)
            assertEquals(200, pingConn.responseCode)
            assertTrue(server.isRunning)

            // After full idle timeout with no activity, server stops automatically
            assertTrue(latch.await(2, TimeUnit.SECONDS), "Idle timeout callback should fire")
            assertFalse(server.isRunning, "Server should stop automatically after idle timeout")
        } finally {
            server.stop()
            tempDir.deleteRecursively()
        }
    }
}
