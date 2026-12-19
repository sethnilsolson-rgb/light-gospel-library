package com.thelightphone.gospellibrary

import com.thelightphone.gospellibrary.data.WifiGospelStudioServer
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WifiGospelStudioServerTest {

    @Test
    fun serverStartsOnEphemeralPortAndServesOfflineStudioHtml() {
        val tempDir: File = Files.createTempDirectory("gospel-studio-test").toFile()
        val server = WifiGospelStudioServer(repository = null, filesDir = tempDir)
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
            assertTrue(html.contains("/api/overview"))
            assertTrue(html.contains("/api/chapter"))
            assertTrue(html.contains("/api/notes"))
            assertTrue(html.contains("/api/backup/export"))
            assertFalse(html.contains("https://cdn"), "Studio HTML must be 100% offline with no external CDN links")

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
}
