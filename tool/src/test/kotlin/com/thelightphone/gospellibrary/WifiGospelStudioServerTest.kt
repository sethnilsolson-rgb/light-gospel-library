package com.thelightphone.gospellibrary

import com.thelightphone.gospellibrary.data.BibleTranslationService
import com.thelightphone.gospellibrary.data.StudioFontFace
import com.thelightphone.gospellibrary.data.WifiGospelStudioServer
import com.thelightphone.gospellibrary.model.BibleTranslation
import java.io.BufferedInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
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
                setRequestProperty("Accept-Encoding", "gzip")
            }
            assertEquals(200, conn.responseCode)
            assertEquals("gzip", conn.contentEncoding, "Studio HTML should be gzip-compressed when client accepts gzip")
            val html = GZIPInputStream(conn.inputStream).bufferedReader(Charsets.UTF_8).readText()
            assertTrue(html.contains("Gospel Library"))
            assertTrue(html.contains("data-theme=\"dark\""), "Studio must start in dark mode")
            assertTrue(html.contains("/api/fonts.css"), "Studio must load Light Phone system font CSS")
            assertTrue(html.contains("LightAkkurat"), "Studio must use LightAkkurat font family")
            assertTrue(html.contains("preserveScroll"), "Studio must preserve scroll position on edits")
            assertFalse(html.contains("popHighlight"), "Highlight option must be removed from Studio")
            assertTrue(html.contains("popDefine"), "Studio must include Define option in selection bar")
            assertTrue(html.contains("/api/define"), "Studio must wire /api/define endpoint")
            assertTrue(html.contains("/api/dict/override"), "Studio must wire dictionary favorite pinning endpoint")
            assertTrue(html.contains("mainTrPills"), "Studio must show inline Bible translation switcher pills")
            assertTrue(html.contains("/api/translations/download"), "Studio must support 1-click Bible translation download")
            assertTrue(html.contains("resizerNotebook"), "Studio must include draggable Notes column resizer")
            assertTrue(html.contains("resizerRail"), "Studio must include draggable Library rail resizer")
            assertTrue(html.contains("resizerSplit"), "Studio must include draggable Split View resizer")
            assertTrue(html.contains("btnToggleNotes"), "Studio must include Notes hide/show button")
            assertTrue(html.contains("btnHideNotes"), "Studio must include Hide button inside Notes header")
            assertTrue(html.contains("btnToggleRail"), "Studio must include Library hide/show button")
            assertTrue(html.contains("para-group"), "Studio paragraph mode must wrap paragraphs in .para-group blocks")
            assertFalse(html.contains("1830 Paragraph Mode"), "Paragraph mode tooltip must apply to all scriptures including Bible")
            assertTrue(html.contains("railTargetBar"), "Studio must show Left/Right active-pane navigation toggle in Split View")
            assertTrue(html.contains("btnSplitPrev") && html.contains("btnSplitNext"), "Right split pane must include Prev/Next chapter navigation")
            assertTrue(html.contains("setActivePane"), "Studio must track active split pane when clicking either side")
            assertTrue(html.contains("chapterCache"), "Studio must cache chapters client-side for fast navigation")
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
    fun serverSupportsHttp11KeepAliveAcrossMultipleRequestsOnSingleSocket() {
        val tempDir: File = Files.createTempDirectory("gospel-studio-keepalive-test").toFile()
        val server = WifiGospelStudioServer(repository = null, filesDir = tempDir)
        try {
            val result = server.start(preferredPorts = listOf(0))
            assertTrue(result.isSuccess)
            Socket("127.0.0.1", server.boundPort).use { socket ->
                socket.soTimeout = 5_000
                val out = socket.getOutputStream()
                val input = BufferedInputStream(socket.getInputStream())

                fun sendAndRead(req: String): Pair<String, String> {
                    out.write(req.toByteArray(Charsets.US_ASCII))
                    out.flush()
                    val headerBuf = StringBuilder()
                    while (!headerBuf.endsWith("\r\n\r\n")) {
                        val b = input.read()
                        assertTrue(b >= 0, "Unexpected EOF reading headers")
                        headerBuf.append(b.toChar())
                    }
                    val headers = headerBuf.toString()
                    val contentLength = Regex("Content-Length:\\s*(\\d+)", RegexOption.IGNORE_CASE)
                        .find(headers)?.groupValues?.get(1)?.toInt() ?: 0
                    val bodyBytes = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = input.read(bodyBytes, read, contentLength - read)
                        assertTrue(n > 0, "Unexpected EOF reading body")
                        read += n
                    }
                    return headers to String(bodyBytes, Charsets.UTF_8)
                }

                val (h1, b1) = sendAndRead("GET /api/ping HTTP/1.1\r\nHost: localhost\r\nConnection: keep-alive\r\n\r\n")
                assertTrue(h1.startsWith("HTTP/1.1 200 OK"), "First response should be 200 OK: $h1")
                assertTrue(h1.contains("Connection: keep-alive", ignoreCase = true), "First response should keep connection alive")
                assertTrue(b1.contains("\"ok\":true"))

                val (h2, b2) = sendAndRead("GET /api/ping HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                assertTrue(h2.startsWith("HTTP/1.1 200 OK"), "Second response on same socket should be 200 OK: $h2")
                assertTrue(h2.contains("Connection: close", ignoreCase = true), "Second response should honor Connection: close")
                assertTrue(b2.contains("\"ok\":true"))
            }
        } finally {
            server.stop()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun downloadedBibleTranslationsIncludesInstalledEsvAlongsideKjvAndJst() {
        val tempDir: File = Files.createTempDirectory("gospel-bible-tr-test").toFile()
        try {
            val esvDir = File(tempDir, "bible_translations/esv").apply { mkdirs() }
            File(esvDir, "ready.ok").writeText("ok")
            val nltDir = File(tempDir, "bible_translations/nlt").apply { mkdirs() }
            for (bookNum in 1..66) {
                File(nltDir, "$bookNum.txt").writeText("1\t1\tVerse text\n")
            }
            val partialDir = File(tempDir, "bible_translations/nrsv").apply { mkdirs() }
            File(partialDir, "1.txt").writeText("1\t1\tPartial only\n")
            val downloaded = BibleTranslationService.getDownloadedTranslations(tempDir)
            assertTrue(BibleTranslation.KJV in downloaded, "KJV should always be bundled")
            assertTrue(BibleTranslation.JST in downloaded, "JST should always be bundled")
            assertTrue(BibleTranslation.ESV in downloaded, "Downloaded ESV pack must be detected immediately")
            assertTrue(BibleTranslation.NLT in downloaded, "Full 66-book pack without ready.ok must also be detected")
            assertFalse(BibleTranslation.NRSV in downloaded, "Partial download without ready.ok must not be reported")
        } finally {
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
