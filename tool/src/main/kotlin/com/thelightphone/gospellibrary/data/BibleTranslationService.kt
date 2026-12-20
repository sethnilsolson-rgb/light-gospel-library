package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.model.BibleTranslation
import com.thelightphone.gospellibrary.model.ContentVerse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * Downloads, stores, and reads offline Bible translations (Old & New Testament, 66 books)
 * as compact per-book files under `<filesDir>/bible_translations/<translationId>/<bookNum>.txt`.
 *
 * Per-book files keep chapter reads instantaneous (< 5 ms, < 150 KB read) with near-zero RAM
 * usage and clean 1-tap removal without any Room schema changes.
 */
object BibleTranslationService {

    private const val BASE_DIR_NAME = "bible_translations"
    private const val READY_MARKER = "ready.ok"
    internal const val JST_ASSET_PATH = "scriptures/jst-bible.bin"
    private const val SONG_OF_SOLOMON_BOOK_NUM = 22
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MIN_EXPECTED_BOOKS = 60
    private const val MIN_EXPECTED_VERSES = 25_000

    private val jstLock = Any()

    @Volatile
    private var jstChaptersByBook: Map<Int, Map<Int, List<ContentVerse>>>? = null

    private val SUP_TAG_REGEX = Regex("<sup\\b[^>]*>.*?</sup>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val STRONGS_TAG_REGEX = Regex("<[sf]\\b[^>]*>.*?</[sf]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val BR_TAG_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val ANY_TAG_REGEX = Regex("<[^>]*>")
    private val NUMERIC_HEX_ENTITY_REGEX = Regex("&#x([0-9a-fA-F]+);")
    private val NUMERIC_DEC_ENTITY_REGEX = Regex("&#([0-9]+);")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    // Maps "ot/<bookId>" -> 1..39 and "nt/<bookId>" -> 40..66 in canonical Bible order.
    private val bookNumberByKey: Map<String, Int> by lazy {
        val map = LinkedHashMap<String, Int>(66)
        StandardWorksData.getBooksForVolume("ot").forEachIndexed { index, book ->
            map["ot/${book.id}"] = index + 1
        }
        StandardWorksData.getBooksForVolume("nt").forEachIndexed { index, book ->
            map["nt/${book.id}"] = 40 + index
        }
        map
    }

    fun isBibleContentId(contentId: String): Boolean {
        return contentId.startsWith("scripture/ot/") || contentId.startsWith("scripture/nt/")
    }

    internal fun bookNumberFor(volumeId: String, bookId: String): Int? {
        return bookNumberByKey["$volumeId/$bookId"]
    }

    private fun translationDir(filesDir: File, translation: BibleTranslation): File {
        return File(File(filesDir, BASE_DIR_NAME), translation.id)
    }

    fun isDownloaded(filesDir: File?, translation: BibleTranslation): Boolean {
        if (translation.isBuiltIn) return true
        val dir = filesDir ?: return false
        val trDir = translationDir(dir, translation)
        if (File(trDir, READY_MARKER).isFile) return true
        // Resilient fallback if a full translation is intact on disk without ready.ok
        val bookCount = trDir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }?.size ?: 0
        return bookCount >= MIN_EXPECTED_BOOKS
    }

    fun getDownloadedTranslations(filesDir: File?): List<BibleTranslation> {
        val result = BibleTranslation.entries.filter { it.isBuiltIn }.toMutableList()
        if (filesDir != null) {
            BibleTranslation.downloadable.forEach { translation ->
                if (isDownloaded(filesDir, translation)) {
                    result.add(translation)
                }
            }
        }
        return result
    }

    fun removeTranslation(filesDir: File?, translation: BibleTranslation) {
        if (translation.isBuiltIn || filesDir == null) return
        val dir = translationDir(filesDir, translation)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    internal fun ensureJstLoaded(assetStreamProvider: ((String) -> InputStream?)?): Map<Int, Map<Int, List<ContentVerse>>>? {
        jstChaptersByBook?.let { return it }
        val provider = assetStreamProvider ?: return null
        return synchronized(jstLock) {
            jstChaptersByBook?.let { return@synchronized it }
            val stream = runCatching { provider(JST_ASSET_PATH) }.getOrNull() ?: return@synchronized null
            val parsed = runCatching {
                stream.use { parseJstGzipStream(it) }
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) {
                jstChaptersByBook = parsed
            }
            parsed
        }
    }

    internal fun parseJstGzipStream(rawStream: InputStream): Map<Int, Map<Int, List<ContentVerse>>> {
        val books = HashMap<Int, HashMap<Int, ArrayList<ContentVerse>>>(66)
        GZIPInputStream(BufferedInputStream(rawStream, 32 * 1024)).use { gz ->
            BufferedReader(InputStreamReader(gz, Charsets.UTF_8), 32 * 1024).useLines { lines ->
                for (line in lines) {
                    val t1 = line.indexOf('\t')
                    if (t1 <= 0) continue
                    val t2 = line.indexOf('\t', t1 + 1)
                    if (t2 <= t1 + 1) continue
                    val t3 = line.indexOf('\t', t2 + 1)
                    if (t3 <= t2 + 1) continue
                    val bookNum = line.substring(0, t1).toIntOrNull() ?: continue
                    val chapterNum = line.substring(t1 + 1, t2).toIntOrNull() ?: continue
                    val verseNum = line.substring(t2 + 1, t3).toIntOrNull() ?: continue
                    val text = line.substring(t3 + 1).trim()
                    if (text.isEmpty()) continue
                    val chMap = books.getOrPut(bookNum) { HashMap() }
                    val vList = chMap.getOrPut(chapterNum) { ArrayList() }
                    vList.add(ContentVerse(number = verseNum, text = text))
                }
            }
        }
        return books
    }

    private fun loadJstChapterVerses(
        assetStreamProvider: ((String) -> InputStream?)?,
        volumeId: String,
        bookId: String,
        chapterNum: Int,
    ): List<ContentVerse>? {
        val bookNum = bookNumberFor(volumeId, bookId) ?: return null
        if (bookNum == SONG_OF_SOLOMON_BOOK_NUM) {
            return listOf(
                ContentVerse(
                    number = null,
                    text = "Joseph Smith wrote that \"the Songs of Solomon are not inspired writings\" and omitted this book from the Joseph Smith Translation (Inspired Version). Tap JST at the top to switch back to the King James Version.",
                )
            )
        }
        val books = ensureJstLoaded(assetStreamProvider) ?: return null
        return books[bookNum]?.get(chapterNum)?.ifEmpty { null }
    }

    fun loadChapterVerses(
        filesDir: File?,
        translation: BibleTranslation,
        volumeId: String,
        bookId: String,
        chapterNum: Int,
        assetStreamProvider: ((String) -> InputStream?)? = null,
    ): List<ContentVerse>? {
        if (translation == BibleTranslation.JST) {
            return loadJstChapterVerses(assetStreamProvider, volumeId, bookId, chapterNum)
        }
        if (translation.isBuiltIn || filesDir == null) return null
        val bookNum = bookNumberFor(volumeId, bookId) ?: return null
        val dir = translationDir(filesDir, translation)
        if (!isDownloaded(filesDir, translation)) return null
        val bookFile = File(dir, "$bookNum.txt")
        if (!bookFile.isFile) return null

        val prefix = "$chapterNum\t"
        val verses = mutableListOf<ContentVerse>()
        return runCatching {
            bookFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (!line.startsWith(prefix)) continue
                    val secondTab = line.indexOf('\t', startIndex = prefix.length)
                    if (secondTab <= prefix.length) continue
                    val verseNum = line.substring(prefix.length, secondTab).toIntOrNull() ?: continue
                    val text = line.substring(secondTab + 1).trim()
                    if (text.isNotEmpty()) {
                        verses.add(ContentVerse(number = verseNum, text = text))
                    }
                }
            }
            verses.sortBy { it.number ?: Int.MAX_VALUE }
            verses.ifEmpty { null }
        }.getOrNull()
    }

    suspend fun downloadTranslation(
        filesDir: File,
        translation: BibleTranslation,
        onProgress: (String) -> Unit,
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (translation.isBuiltIn || translation.remoteCode.isBlank()) {
            return@withContext Result.success(0)
        }
        val baseDir = File(filesDir, BASE_DIR_NAME)
        baseDir.mkdirs()
        val stagingDir = File(baseDir, "${translation.id}.tmp")
        val finalDir = translationDir(filesDir, translation)

        var conn: HttpURLConnection? = null
        try {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            stagingDir.mkdirs()

            onProgress("Downloading ${translation.shortBadge}...")
            val urlStr = "https://bolls.life/static/translations/${translation.remoteCode}.zip"
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "LightPhoneGospelLibrary/1.8")
            }
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP $code downloading ${translation.shortBadge}")
            }

            val stats = conn.inputStream.use { rawIn ->
                ZipInputStream(BufferedInputStream(rawIn, 32 * 1024)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null && (entry.isDirectory || !entry.name.endsWith(".json", ignoreCase = true))) {
                        entry = zis.nextEntry
                    }
                    if (entry == null) {
                        throw IOException("No translation JSON found in archive")
                    }
                    onProgress("Indexing ${translation.shortBadge} books...")
                    parseAndWriteBooksFromJsonStream(
                        inputStream = zis,
                        targetDir = stagingDir,
                        onBookProgress = { booksDone ->
                            onProgress("Saving ${translation.shortBadge}: $booksDone / 66 books")
                        },
                    )
                }
            }

            if (stats.bookCount < MIN_EXPECTED_BOOKS || stats.verseCount < MIN_EXPECTED_VERSES) {
                throw IOException(
                    "Incomplete translation data (${stats.bookCount} books, ${stats.verseCount} verses)"
                )
            }

            File(stagingDir, READY_MARKER).writeText("${stats.verseCount}\n", Charsets.UTF_8)

            if (finalDir.exists()) finalDir.deleteRecursively()
            if (!stagingDir.renameTo(finalDir)) {
                stagingDir.copyRecursively(finalDir, overwrite = true)
                stagingDir.deleteRecursively()
            }

            onProgress("${translation.shortBadge} ready (${stats.verseCount} verses)")
            Result.success(stats.verseCount)
        } catch (e: CancellationException) {
            stagingDir.deleteRecursively()
            throw e
        } catch (e: Exception) {
            stagingDir.deleteRecursively()
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    internal data class ImportStats(
        val bookCount: Int,
        val verseCount: Int,
    )

    /**
     * Streams a JSON array of verse objects (`{"book": 1, "chapter": 1, "verse": 1, "text": "..."}`)
     * directly into per-book tab-delimited files (`<bookNum>.txt`) with minimal memory usage.
     */
    internal suspend fun parseAndWriteBooksFromJsonStream(
        inputStream: InputStream,
        targetDir: File,
        onBookProgress: (Int) -> Unit = {},
    ): ImportStats {
        val reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8), 32 * 1024)
        val scanner = StreamingJsonScanner(reader)

        var currentBook = -1
        var currentWriter: BufferedWriter? = null
        val seenBooks = HashSet<Int>(66)
        var verseCount = 0

        try {
            scanner.skipWhitespace()
            if (scanner.readChar() != '['.code) {
                throw IOException("Expected JSON array '[' at start of translation file")
            }

            while (true) {
                currentCoroutineContext().ensureActive()
                scanner.skipWhitespace()
                val next = scanner.peekChar()
                if (next == -1 || next == ']'.code) break
                if (next == ','.code) {
                    scanner.readChar()
                    continue
                }
                if (next != '{'.code) {
                    throw IOException("Expected JSON object '{' in translation array")
                }

                val verse = scanner.readVerseObject()
                val book = verse.book
                val chapter = verse.chapter
                val verseNum = verse.verse
                if (book !in 1..66 || chapter <= 0 || verseNum <= 0) continue

                val cleaned = cleanVerseHtml(verse.text)
                if (cleaned.isEmpty()) continue
                if (verseCount == 0 && cleaned.contains("prohibited me from using", ignoreCase = true)) {
                    throw IOException("Translation is restricted by publisher")
                }

                if (book != currentBook) {
                    currentWriter?.flush()
                    currentWriter?.close()
                    currentBook = book
                    val outFile = File(targetDir, "$book.txt")
                    currentWriter = BufferedWriter(
                        OutputStreamWriter(FileOutputStream(outFile, true), Charsets.UTF_8),
                        16 * 1024,
                    )
                    if (seenBooks.add(book)) {
                        if (seenBooks.size % 6 == 0) {
                            onBookProgress(seenBooks.size)
                        }
                    }
                }

                currentWriter?.apply {
                    write(chapter.toString())
                    write('\t'.code)
                    write(verseNum.toString())
                    write('\t'.code)
                    write(cleaned)
                    write('\n'.code)
                }
                verseCount++
            }
        } finally {
            runCatching { currentWriter?.flush() }
            runCatching { currentWriter?.close() }
        }

        return ImportStats(bookCount = seenBooks.size, verseCount = verseCount)
    }

    internal fun cleanVerseHtml(raw: String): String {
        if (raw.isBlank()) return ""
        var s = raw
        if (s.indexOf('<') >= 0) {
            s = SUP_TAG_REGEX.replace(s, " ")
            s = STRONGS_TAG_REGEX.replace(s, " ")
            s = BR_TAG_REGEX.replace(s, " ")
            s = ANY_TAG_REGEX.replace(s, "")
        }
        if (s.indexOf('&') >= 0) {
            s = decodeHtmlEntities(s)
        }
        return MULTI_SPACE_REGEX.replace(s, " ").trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        var s = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&rsquo;", "’")
            .replace("&lsquo;", "‘")
            .replace("&rdquo;", "”")
            .replace("&ldquo;", "“")
            .replace("&hellip;", "…")
        if (s.contains("&#")) {
            s = NUMERIC_HEX_ENTITY_REGEX.replace(s) { m ->
                val cp = m.groupValues[1].toIntOrNull(16)
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else ""
            }
            s = NUMERIC_DEC_ENTITY_REGEX.replace(s) { m ->
                val cp = m.groupValues[1].toIntOrNull(10)
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else ""
            }
        }
        return s
    }

    private data class RawVerseObject(
        val book: Int,
        val chapter: Int,
        val verse: Int,
        val text: String,
    )

    /**
     * Lightweight RFC-8259 streaming JSON scanner for flat verse objects, avoiding loading
     * multi-megabyte JSON files into memory at once.
     */
    private class StreamingJsonScanner(private val reader: BufferedReader) {
        private var pushed: Int = -2
        private val sb = StringBuilder(256)

        fun peekChar(): Int {
            if (pushed == -2) {
                pushed = reader.read()
            }
            return pushed
        }

        fun readChar(): Int {
            if (pushed != -2) {
                val c = pushed
                pushed = -2
                return c
            }
            return reader.read()
        }

        fun skipWhitespace() {
            while (true) {
                val c = peekChar()
                if (c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code || c == 0xFEFF) {
                    readChar()
                } else {
                    break
                }
            }
        }

        fun readVerseObject(): RawVerseObject {
            if (readChar() != '{'.code) throw IOException("Expected '{'")
            var book = -1
            var chapter = -1
            var verse = -1
            var text = ""

            while (true) {
                skipWhitespace()
                val c = peekChar()
                if (c == -1 || c == '}'.code) {
                    readChar()
                    break
                }
                if (c == ','.code) {
                    readChar()
                    continue
                }
                val key = readJsonString()
                skipWhitespace()
                if (readChar() != ':'.code) throw IOException("Expected ':' after key $key")
                skipWhitespace()
                when (key) {
                    "book" -> book = readJsonInt()
                    "chapter" -> chapter = readJsonInt()
                    "verse" -> verse = readJsonInt()
                    "text" -> text = readJsonStringOrNull()
                    else -> skipJsonValue()
                }
            }
            return RawVerseObject(book, chapter, verse, text)
        }

        private fun readJsonStringOrNull(): String {
            return if (peekChar() == '"'.code) {
                readJsonString()
            } else {
                skipJsonValue()
                ""
            }
        }

        private fun readJsonString(): String {
            if (readChar() != '"'.code) throw IOException("Expected '\"'")
            sb.setLength(0)
            while (true) {
                val c = readChar()
                if (c == -1) throw IOException("Unterminated JSON string")
                if (c == '"'.code) break
                if (c == '\\'.code) {
                    val esc = readChar()
                    when (esc) {
                        '"'.code -> sb.append('"')
                        '\\'.code -> sb.append('\\')
                        '/'.code -> sb.append('/')
                        'b'.code -> sb.append('\b')
                        'f'.code -> sb.append('\u000C')
                        'n'.code -> sb.append('\n')
                        'r'.code -> sb.append('\r')
                        't'.code -> sb.append('\t')
                        'u'.code -> {
                            var code = 0
                            repeat(4) {
                                val h = readChar()
                                val digit = Character.digit(h, 16)
                                if (digit < 0) throw IOException("Invalid unicode escape")
                                code = (code shl 4) or digit
                            }
                            sb.append(code.toChar())
                        }
                        else -> if (esc >= 0) sb.append(esc.toChar())
                    }
                } else {
                    sb.append(c.toChar())
                }
            }
            return sb.toString()
        }

        private fun readJsonInt(): Int {
            sb.setLength(0)
            val first = peekChar()
            if (first == '"'.code) {
                return readJsonString().trim().toIntOrNull() ?: -1
            }
            while (true) {
                val c = peekChar()
                if (c == -1) break
                if (c == '-'.code || c in '0'.code..'9'.code) {
                    sb.append(readChar().toChar())
                } else {
                    break
                }
            }
            return sb.toString().toIntOrNull() ?: -1
        }

        private fun skipJsonValue() {
            skipWhitespace()
            when (peekChar()) {
                -1 -> return
                '"'.code -> readJsonString()
                '{'.code -> {
                    readChar()
                    var depth = 1
                    while (depth > 0) {
                        val ch = readChar()
                        when (ch) {
                            -1 -> return
                            '"'.code -> {
                                pushed = ch
                                readJsonString()
                            }
                            '{'.code -> depth++
                            '}'.code -> depth--
                        }
                    }
                }
                '['.code -> {
                    readChar()
                    var depth = 1
                    while (depth > 0) {
                        val ch = readChar()
                        when (ch) {
                            -1 -> return
                            '"'.code -> {
                                pushed = ch
                                readJsonString()
                            }
                            '['.code -> depth++
                            ']'.code -> depth--
                        }
                    }
                }
                else -> {
                    while (true) {
                        val ch = peekChar()
                        if (ch == -1 || ch == ','.code || ch == '}'.code || ch == ']'.code ||
                            ch == ' '.code || ch == '\n'.code || ch == '\r'.code || ch == '\t'.code
                        ) {
                            break
                        }
                        readChar()
                    }
                }
            }
        }
    }
}
