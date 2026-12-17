package com.thelightphone.gospellibrary.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Built-in local Wi-Fi HTTP server for Gospel Library so users can:
 * 1. Download a complete portable backup (.zip) of all notes, underlines, bookmarks,
 *    highlights, reading progress, per-volume/per-book favorite dictionaries, and settings.
 * 2. Upload & restore any backup (.zip / .json) — seamlessly migrating data into a
 *    Light-specified Gospel Library build or another Light Phone.
 */
class GospelWifiTransferServer(
    private val repository: GospelRepository,
    private val onEvent: (String) -> Unit,
) {
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null

    val isRunning: Boolean
        get() = serverSocket != null && !(serverSocket?.isClosed ?: true)

    var boundPort: Int = 0
        private set

    fun start(): Result<String> = runCatching {
        stop()
        val socket = bindFirstAvailablePort(listOf(8081, 8766, 8889, 0))
        serverSocket = socket
        boundPort = socket.localPort

        val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = serverScope
        acceptJob = serverScope.launch {
            while (isActive && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    launch { handleClient(client) }
                } catch (_: Throwable) {
                    if (socket.isClosed) break
                }
            }
        }

        val ip = findLocalIpv4Address()
            ?: throw IllegalStateException("No Wi-Fi IP found. Connect your Light Phone to Wi-Fi and try again.")
        "http://$ip:$boundPort"
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        scope?.cancel()
        scope = null
        boundPort = 0
    }

    private fun bindFirstAvailablePort(ports: List<Int>): ServerSocket {
        var lastError: Throwable? = null
        for (port in ports) {
            try {
                return ServerSocket(port).apply { reuseAddress = true }
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw lastError ?: IllegalStateException("Could not open local Wi-Fi port.")
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 120_000
            val input = BufferedInputStream(client.getInputStream(), 32 * 1024)
            val output = client.getOutputStream()

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase(Locale.US)
            val rawTarget = parts[1]
            val path = rawTarget.substringBefore('?')
            val query = rawTarget.substringAfter('?', "")

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                        line.substring(colon + 1).trim()
                }
            }

            val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    sendResponse(output, 200, "text/html; charset=utf-8", PAGE_HTML.toByteArray(Charsets.UTF_8))
                }
                method == "GET" && path == "/api/status" -> {
                    val notes = repository.getAllNotesSync().size
                    val bookmarks = repository.getAllBookmarksSync().size
                    val highlights = repository.getAllHighlightsSync().size
                    val settingsCount = repository.getPortableSettingsSync().size
                    val body = """{"notes":$notes,"bookmarks":$bookmarks,"highlights":$highlights,"settings":$settingsCount}"""
                    sendResponse(output, 200, "application/json; charset=utf-8", body.toByteArray(Charsets.UTF_8))
                }
                method == "GET" && path == "/api/backup/full" -> {
                    handleDownloadFullBackup(output)
                }
                method == "POST" && path == "/api/backup/restore" -> {
                    handleRestoreUpload(input, output, query, contentLength)
                }
                else -> {
                    sendResponse(output, 404, "text/plain; charset=utf-8", "Not found".toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    private suspend fun handleDownloadFullBackup(output: OutputStream) {
        val bookmarks = repository.getAllBookmarksSync()
        val notes = repository.getAllNotesSync()
        val highlights = repository.getAllHighlightsSync()
        val lastRead = repository.getLastReadSync()
        val settings = repository.getPortableSettingsSync()
        val studyDir = repository.filesDirOrNull()?.let { GospelStudyBackup.studyBooksDir(it) }
        val zipBytes = GospelStudyBackup.exportStudyZipBytes(
            bookmarks = bookmarks,
            notes = notes,
            highlights = highlights,
            lastRead = lastRead,
            settings = settings,
            studyBooksDir = studyDir,
        )
        val dateStamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val fileName = "GospelLibrary-FullBackup-$dateStamp.zip"
        sendDownloadResponse(output, fileName, "application/zip", zipBytes)
        onEvent("Exported full backup (${notes.size} notes, ${bookmarks.size} bookmarks)")
    }

    private suspend fun handleRestoreUpload(
        input: BufferedInputStream,
        output: OutputStream,
        query: String,
        contentLength: Long,
    ) {
        val maxBytes = 64L * 1024L * 1024L
        if (contentLength <= 0L || contentLength > maxBytes) {
            sendJson(output, 400, """{"ok":false,"error":"Invalid file size"}""")
            return
        }
        val rawName = parseQueryParam(query, "name") ?: "backup.zip"
        val baos = ByteArrayOutputStream(contentLength.toInt().coerceAtMost(1_048_576))
        val buf = ByteArray(16 * 1024)
        var remaining = contentLength
        while (remaining > 0) {
            val read = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (read <= 0) break
            baos.write(buf, 0, read)
            remaining -= read
        }

        val result = runCatching {
            GospelStudyBackup.restoreUploadedBytes(rawName, baos.toByteArray(), repository)
        }.getOrElse { err ->
            val msg = (err.message ?: "Restore failed").replace("\"", "'")
            sendJson(output, 400, """{"ok":false,"error":"$msg"}""")
            return
        }

        val summary = result.summaryText()
        onEvent(summary)
        sendJson(
            output,
            200,
            """{"ok":true,"summary":"${summary.replace("\"", "'")}","notesAdded":${result.notesAdded},"bookmarksAdded":${result.bookmarksAdded},"settingsRestored":${result.settingsRestored}}""",
        )
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("UTF-8")
            }
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
        }
        return baos.toString("UTF-8")
    }

    private fun parseQueryParam(query: String, key: String): String? {
        if (query.isBlank()) return null
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            if (idx > 0 && pair.substring(0, idx) == key) {
                return runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrNull()
            }
        }
        return null
    }

    private fun sendJson(output: OutputStream, status: Int, jsonBody: String) {
        sendResponse(output, status, "application/json; charset=utf-8", jsonBody.toByteArray(Charsets.UTF_8))
    }

    private fun sendResponse(output: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Error"
        }
        val header = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun sendDownloadResponse(output: OutputStream, fileName: String, contentType: String, body: ByteArray) {
        val safeName = fileName.replace("\"", "")
        val header = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Disposition: attachment; filename=\"$safeName\"\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun findLocalIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
            var fallback: String? = null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (iface.name.startsWith("wlan", ignoreCase = true) || ip.startsWith("192.168.") || ip.startsWith("10.")) {
                            return@runCatching ip
                        }
                        if (fallback == null) fallback = ip
                    }
                }
            }
            fallback
        }.getOrNull()
    }

    companion object {
        private val PAGE_HTML = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>Gospel Library — Backup &amp; Transfer</title>
              <style>
                body { font-family: -apple-system, BlinkMacSystemFont, sans-serif; background:#0d0d0d; color:#f2f2f2; max-width:620px; margin:32px auto; padding:0 18px; line-height:1.5; }
                h1 { font-size:22px; margin-bottom:4px; font-weight:600; }
                p.sub { color:#9c9c9c; font-size:14px; margin-top:0; }
                .card { border:1px solid #333; border-radius:8px; padding:18px; margin:16px 0; background:#141414; }
                .btn { display:inline-block; background:#f2f2f2; color:#0d0d0d; text-decoration:none; border:none; border-radius:6px; padding:10px 16px; font-weight:600; font-size:14px; cursor:pointer; }
                .btn:hover { opacity:0.9; }
                .drop { border:1.5px dashed #666; border-radius:8px; padding:26px 16px; text-align:center; cursor:pointer; margin-top:10px; }
                .drop.over { border-color:#fff; background:#1f1f1f; }
                .meta { font-size:13px; color:#b8b8b8; margin-top:8px; }
                #log { font-size:13px; color:#d8d8d8; margin-top:12px; white-space:pre-wrap; }
              </style>
            </head>
            <body>
              <h1>Gospel Library — Backup &amp; Transfer</h1>
              <p class="sub">Export or restore your notes, underlines, bookmarks, highlights, reading position, and favorite dictionaries between Light Phone builds.</p>

              <div class="card">
                <div id="stats" class="meta">Loading library stats...</div>
                <div style="margin-top:14px;">
                  <a class="btn" href="/api/backup/full">Download Full Backup (.zip)</a>
                </div>
              </div>

              <div class="card">
                <strong>Restore Backup or Upload Study Notes</strong>
                <div class="meta">Accepts <code>.zip</code> full backups, <code>gospel_study_backup.json</code>, or <code>.txt</code> / <code>.md</code> study files.</div>
                <div id="drop" class="drop">Drop backup file here or click to choose</div>
                <input id="fileInput" type="file" accept=".zip,.json,.txt,.md" style="display:none" />
                <div id="log"></div>
              </div>

              <script>
                async function refreshStats() {
                  try {
                    const r = await fetch('/api/status');
                    const d = await r.json();
                    document.getElementById('stats').textContent =
                      d.notes + ' notes • ' + d.bookmarks + ' bookmarks • ' + d.highlights + ' highlights • ' + d.settings + ' saved settings';
                  } catch (e) {}
                }
                async function uploadFile(file) {
                  const log = document.getElementById('log');
                  log.textContent = 'Uploading ' + file.name + '...';
                  try {
                    const res = await fetch('/api/backup/restore?name=' + encodeURIComponent(file.name), {
                      method: 'POST',
                      body: file
                    });
                    const data = await res.json();
                    if (data.ok) {
                      log.textContent = '✓ ' + data.summary;
                      refreshStats();
                    } else {
                      log.textContent = 'Error: ' + (data.error || 'Restore failed');
                    }
                  } catch (e) {
                    log.textContent = 'Upload failed: ' + e.message;
                  }
                }
                const drop = document.getElementById('drop');
                const input = document.getElementById('fileInput');
                drop.onclick = () => input.click();
                input.onchange = () => { if (input.files[0]) uploadFile(input.files[0]); input.value = ''; };
                drop.ondragover = (e) => { e.preventDefault(); drop.classList.add('over'); };
                drop.ondragleave = () => drop.classList.remove('over');
                drop.ondrop = (e) => { e.preventDefault(); drop.classList.remove('over'); if (e.dataTransfer.files[0]) uploadFile(e.dataTransfer.files[0]); };
                refreshStats();
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
