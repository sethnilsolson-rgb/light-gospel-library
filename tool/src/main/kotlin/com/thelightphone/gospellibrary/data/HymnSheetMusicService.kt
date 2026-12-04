package com.thelightphone.gospellibrary.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.thelightphone.gospellibrary.model.HymnItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

sealed interface SheetMusicLoadResult {
    data class Ready(
        val pages: List<Bitmap>,
        val fromCache: Boolean,
    ) : SheetMusicLoadResult

    data class Unavailable(val message: String) : SheetMusicLoadResult
    data class Error(val message: String) : SheetMusicLoadResult
}

data class BatchSheetMusicResult(
    val downloaded: Int,
    val alreadyCached: Int,
    val unavailable: Int,
    val failed: Int,
) {
    val totalAvailableCached: Int get() = downloaded + alreadyCached
}

/**
 * Fetches, caches permanently on device, auto-crops margins, and renders official
 * Church hymn sheet music PDFs using native Android [PdfRenderer] (zero external deps).
 */
object HymnSheetMusicService {

    private const val CHURCH_API_BASE =
        "https://www.churchofjesuschrist.org/study/api/v3/language-pages/type/content?lang=eng&uri="
    private const val CACHE_DIR_NAME = "sheet_music"
    private const val MAX_RENDER_WIDTH_PX = 1920
    private const val MAX_RENDER_SIDE_PX = 4400
    private const val MAX_PAGE_PIXELS = 10_500_000L
    private const val MIN_VALID_PDF_BYTES = 512L

    private sealed interface PdfDownloadResult {
        data class Ready(val file: File, val fromCache: Boolean) : PdfDownloadResult
        data class Unavailable(val message: String) : PdfDownloadResult
        data class Error(val message: String) : PdfDownloadResult
    }

    internal fun cacheFileName(hymn: HymnItem): String {
        val safeBook = hymn.bookId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return "${safeBook}_${hymn.number}.pdf"
    }

    fun cacheDir(filesDir: File): File = File(filesDir, CACHE_DIR_NAME)

    fun getCacheFile(filesDir: File, hymn: HymnItem): File =
        File(cacheDir(filesDir), cacheFileName(hymn))

    fun isCached(filesDir: File?, hymn: HymnItem): Boolean {
        if (filesDir == null) return false
        val f = getCacheFile(filesDir, hymn)
        return f.isFile && f.length() >= MIN_VALID_PDF_BYTES
    }

    fun countCached(filesDir: File?, hymns: List<HymnItem>): Int {
        if (filesDir == null || hymns.isEmpty()) return 0
        val dir = cacheDir(filesDir)
        if (!dir.isDirectory) return 0
        val names = dir.list()?.toHashSet() ?: return 0
        return hymns.count { cacheFileName(it) in names }
    }

    internal fun extractSheetMusicPdfUrl(apiJson: String): String? {
        val root = runCatching { Json.parseToJsonElement(apiJson).jsonObject }.getOrNull() ?: return null
        val meta = root["meta"]?.let { runCatching { it.jsonObject }.getOrNull() } ?: return null
        val sheetUrl = meta["sheetMusicPdf"]
            ?.let { runCatching { it.jsonObject["source"]?.jsonPrimitive?.contentOrNull }.getOrNull() }
            ?.trim()
        if (!sheetUrl.isNullOrBlank() && sheetUrl.startsWith("http")) return sheetUrl
        val pdfUrl = meta["pdf"]
            ?.let { runCatching { it.jsonObject["source"]?.jsonPrimitive?.contentOrNull }.getOrNull() }
            ?.trim()
        if (!pdfUrl.isNullOrBlank() && pdfUrl.startsWith("http")) return pdfUrl
        return null
    }

    suspend fun loadAndRenderSheetMusic(
        filesDir: File,
        hymn: HymnItem,
        targetWidthPx: Int = MAX_RENDER_WIDTH_PX,
    ): SheetMusicLoadResult = withContext(Dispatchers.IO) {
        when (val dl = downloadPdfIfNeeded(filesDir, hymn)) {
            is PdfDownloadResult.Unavailable -> SheetMusicLoadResult.Unavailable(dl.message)
            is PdfDownloadResult.Error -> SheetMusicLoadResult.Error(dl.message)
            is PdfDownloadResult.Ready -> {
                val rendered = runCatching { renderPdfPages(dl.file, targetWidthPx) }
                val pages = rendered.getOrNull()
                if (pages.isNullOrEmpty()) {
                    // Corrupt cached file — remove so next retry downloads fresh
                    if (dl.fromCache) {
                        runCatching { dl.file.delete() }
                    }
                    SheetMusicLoadResult.Error("Unable to render sheet music. Tap Retry to download again.")
                } else {
                    SheetMusicLoadResult.Ready(pages = pages, fromCache = dl.fromCache)
                }
            }
        }
    }

    suspend fun downloadAllForBook(
        filesDir: File,
        hymns: List<HymnItem>,
        onProgress: (done: Int, total: Int) -> Unit,
    ): BatchSheetMusicResult = withContext(Dispatchers.IO) {
        if (hymns.isEmpty()) {
            return@withContext BatchSheetMusicResult(0, 0, 0, 0)
        }
        val dir = cacheDir(filesDir).apply { mkdirs() }
        val existingNames = dir.list()?.toHashSet().orEmpty()
        val toDownload = hymns.filter { cacheFileName(it) !in existingNames }
        val alreadyCached = hymns.size - toDownload.size
        val total = hymns.size
        val completed = AtomicInteger(alreadyCached)
        val downloaded = AtomicInteger(0)
        val unavailable = AtomicInteger(0)
        val failed = AtomicInteger(0)

        onProgress(completed.get(), total)
        if (toDownload.isEmpty()) {
            return@withContext BatchSheetMusicResult(
                downloaded = 0,
                alreadyCached = alreadyCached,
                unavailable = 0,
                failed = 0,
            )
        }

        val semaphore = Semaphore(4)
        coroutineScope {
            toDownload.map { hymn ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        when (downloadPdfIfNeeded(filesDir, hymn)) {
                            is PdfDownloadResult.Ready -> downloaded.incrementAndGet()
                            is PdfDownloadResult.Unavailable -> unavailable.incrementAndGet()
                            is PdfDownloadResult.Error -> failed.incrementAndGet()
                        }
                        onProgress(completed.incrementAndGet(), total)
                    }
                }
            }.awaitAll()
        }

        BatchSheetMusicResult(
            downloaded = downloaded.get(),
            alreadyCached = alreadyCached,
            unavailable = unavailable.get(),
            failed = failed.get(),
        )
    }

    private fun downloadPdfIfNeeded(filesDir: File, hymn: HymnItem): PdfDownloadResult {
        val dir = cacheDir(filesDir)
        val target = getCacheFile(filesDir, hymn)
        if (target.isFile && isValidPdfFile(target)) {
            return PdfDownloadResult.Ready(target, fromCache = true)
        }
        if (hymn.uri.isBlank()) {
            return PdfDownloadResult.Unavailable("Sheet music isn't available for this hymn.")
        }

        return try {
            val apiJson = fetchText("$CHURCH_API_BASE${hymn.uri}")
            val pdfUrl = extractSheetMusicPdfUrl(apiJson)
                ?: return PdfDownloadResult.Unavailable(
                    "Sheet music isn't available online for this hymn (copyright restricted)."
                )

            dir.mkdirs()
            val tmp = File(dir, "${target.name}.tmp")
            downloadBinaryToFile(pdfUrl, tmp)
            if (!isValidPdfFile(tmp)) {
                tmp.delete()
                return PdfDownloadResult.Error("Downloaded sheet music was incomplete. Tap Retry.")
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            PdfDownloadResult.Ready(target, fromCache = false)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            PdfDownloadResult.Error("Connect to Wi-Fi once to download this hymn's sheet music.")
        }
    }

    private fun isValidPdfFile(file: File): Boolean {
        if (!file.isFile || file.length() < MIN_VALID_PDF_BYTES) return false
        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(4)
                val read = input.read(header)
                read == 4 &&
                    header[0] == '%'.code.toByte() &&
                    header[1] == 'P'.code.toByte() &&
                    header[2] == 'D'.code.toByte() &&
                    header[3] == 'F'.code.toByte()
            }
        }.getOrDefault(false)
    }

    private fun fetchText(fullUrl: String): String {
        var connection: HttpURLConnection? = null
        try {
            val url = URI(fullUrl).toURL()
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 15000
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Mozilla/5.0 (LightPhone GospelLibrary/1.8)")
            }
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                error("HTTP $code")
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection?.disconnect()
        }
    }

    private fun downloadBinaryToFile(fullUrl: String, dest: File) {
        var connection: HttpURLConnection? = null
        try {
            val url = URI(fullUrl).toURL()
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 20000
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (LightPhone GospelLibrary/1.8)")
            }
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                error("HTTP $code")
            }
            connection.inputStream.use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out, bufferSize = 16 * 1024)
                }
            }
        } finally {
            connection?.disconnect()
        }
    }

    internal fun renderPdfPages(
        pdfFile: File,
        targetWidthPx: Int = MAX_RENDER_WIDTH_PX,
    ): List<Bitmap> {
        val result = mutableListOf<Bitmap>()
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val count = renderer.pageCount.coerceAtMost(8)
                for (i in 0 until count) {
                    renderer.openPage(i).use { page ->
                        val rawW = page.width.coerceAtLeast(1)
                        val rawH = page.height.coerceAtLeast(1)
                        val scaleByWidth = targetWidthPx.coerceIn(720, MAX_RENDER_WIDTH_PX).toFloat() / rawW.toFloat()
                        val scaleByMaxSide = MAX_RENDER_SIDE_PX.toFloat() / max(rawW, rawH).toFloat()
                        val scaleByPixels = sqrt(MAX_PAGE_PIXELS.toDouble() / (rawW.toDouble() * rawH.toDouble())).toFloat()
                        val scale = min(scaleByWidth, min(scaleByMaxSide, scaleByPixels)).coerceAtLeast(0.5f)

                        val bmpW = (rawW * scale).roundToInt().coerceAtLeast(1)
                        val bmpH = (rawH * scale).roundToInt().coerceAtLeast(1)
                        val rawBitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(rawBitmap)
                        canvas.drawColor(Color.WHITE)

                        val matrix = Matrix().apply {
                            postScale(bmpW.toFloat() / rawW.toFloat(), bmpH.toFloat() / rawH.toFloat())
                        }
                        page.render(rawBitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        result.add(autoCropWhitespace(rawBitmap))
                    }
                }
            }
        }
        return result
    }

    /**
     * Strips excess white PDF page margins so musical staves span almost edge-to-edge
     * across the Light Phone III screen for maximum note and lyric legibility.
     */
    private fun autoCropWhitespace(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 64 || h < 64) return src

        val stride = 4
        val row = IntArray(w)
        var minX = w
        var maxX = -1
        var minY = h
        var maxY = -1

        var y = 0
        while (y < h) {
            src.getPixels(row, 0, w, 0, y, w, 1)
            var x = 0
            while (x < w) {
                val px = row[x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                if (r < 242 || g < 242 || b < 242) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                x += stride
            }
            y += stride
        }

        if (maxX <= minX || maxY <= minY) return src

        val padX = (w * 0.018f).roundToInt().coerceAtLeast(8)
        val padY = (h * 0.014f).roundToInt().coerceAtLeast(10)
        val left = (minX - padX).coerceAtLeast(0)
        val top = (minY - padY).coerceAtLeast(0)
        val right = (maxX + stride + padX).coerceAtMost(w)
        val bottom = (maxY + stride + padY).coerceAtMost(h)
        val cropW = right - left
        val cropH = bottom - top

        // Only crop if we actually trim a meaningful amount of blank margin
        if (cropW >= w - 16 && cropH >= h - 16) return src
        if (cropW < 64 || cropH < 64) return src

        return runCatching {
            val cropped = Bitmap.createBitmap(src, left, top, cropW, cropH)
            if (cropped !== src) src.recycle()
            cropped
        }.getOrDefault(src)
    }
}
