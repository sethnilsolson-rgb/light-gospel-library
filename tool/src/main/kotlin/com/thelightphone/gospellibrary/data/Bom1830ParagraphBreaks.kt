package com.thelightphone.gospellibrary.data

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

/**
 * Provides the authentic original 1830 Palmyra (E. B. Grandin) edition paragraph breaks
 * mapped to modern Book of Mormon chapters and verse numbers.
 *
 * Asset format (`scriptures/bom-1830-paragraphs.txt`):
 *   `<bookId>/<chapter>=<v1>,<v2>,<v3>,...`
 * Example:
 *   `1-ne/1=1,4,6,7,9,12,14,18,19,20`
 */
object Bom1830ParagraphBreaks {

    internal const val ASSET_PATH = "scriptures/bom-1830-paragraphs.txt"

    private val lock = Any()

    @Volatile
    private var breaksByChapter: Map<String, Set<Int>>? = null

    fun ensureLoaded(assetStreamProvider: ((String) -> InputStream?)?) {
        if (breaksByChapter != null) return
        val provider = assetStreamProvider ?: return
        synchronized(lock) {
            if (breaksByChapter != null) return
            val stream = runCatching { provider(ASSET_PATH) }.getOrNull() ?: return
            stream.use { loadFromStream(it) }
        }
    }

    internal fun loadFromStream(inputStream: InputStream) {
        val parsed = parseStream(inputStream)
        if (parsed.isNotEmpty()) {
            breaksByChapter = parsed
        }
    }

    internal fun parseStream(inputStream: InputStream): Map<String, Set<Int>> {
        val result = HashMap<String, Set<Int>>(256)
        BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).useLines { lines ->
            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                val key = line.substring(0, eq).trim().lowercase()
                val verses = line.substring(eq + 1)
                    .split(',')
                    .mapNotNull { it.trim().toIntOrNull() }
                    .toSet()
                if (key.isNotEmpty() && verses.isNotEmpty()) {
                    result[key] = verses
                }
            }
        }
        return result
    }

    /**
     * Returns the set of verse numbers that begin a new paragraph in the 1830 Book of Mormon
     * for [contentId] (e.g. `"scripture/bofm/1-ne/1"` or `"bofm/1-ne/1"`), or `null` if
     * [contentId] is not a Book of Mormon chapter or the asset has not been loaded.
     */
    fun getParagraphStartVerses(contentId: String): Set<Int>? {
        val map = breaksByChapter ?: return null
        val key = normalizeContentIdToKey(contentId) ?: return null
        return map[key]
    }

    internal fun chapterCount(): Int = breaksByChapter?.size ?: 0

    internal fun normalizeContentIdToKey(contentId: String): String? {
        val parts = contentId.trim().lowercase().split('/')
        val (bookRaw, chapterRaw) = when {
            parts.size == 4 && parts[0] == "scripture" && parts[1] == "bofm" -> parts[2] to parts[3]
            parts.size == 3 && parts[0] == "bofm" -> parts[1] to parts[2]
            else -> return null
        }
        val book = if (bookRaw == "moro") "moroni" else bookRaw
        val chapterNum = chapterRaw.toIntOrNull() ?: return null
        return "$book/$chapterNum"
    }
}
