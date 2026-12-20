package com.thelightphone.gospellibrary.data

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

/**
 * Provides real modern Bible paragraph & poetic stanza breaks for all 66 canonical books
 * (39 Old Testament + 27 New Testament, 1,189 chapters), derived from Berean Standard Bible
 * (CC0 1.0 Public Domain) USFM structural markup.
 *
 * Asset format (`scriptures/bible-paragraphs.txt`):
 *   `<canonicalBookNum 1..66>/<chapter>=<v1>,<v2>,<v3>,...`
 * Example:
 *   `45/8=1,5,9,12,15,18,22,26,28,31,35,37` (Romans 8)
 */
object BibleParagraphBreaks {

    internal const val ASSET_PATH = "scriptures/bible-paragraphs.txt"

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
        val result = HashMap<String, Set<Int>>(1_200)
        BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).useLines { lines ->
            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                val key = line.substring(0, eq).trim()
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
     * Returns the set of verse numbers that begin a new paragraph or poetic stanza for a Bible
     * [contentId] (e.g. `"scripture/ot/gen/1"`, `"scripture/nt/rom/8"`), or `null` if not a
     * Bible chapter or the asset has not been loaded.
     */
    fun getParagraphStartVerses(contentId: String): Set<Int>? {
        val map = breaksByChapter ?: return null
        val key = normalizeContentIdToKey(contentId) ?: return null
        return map[key]
    }

    internal fun chapterCount(): Int = breaksByChapter?.size ?: 0

    internal fun normalizeContentIdToKey(contentId: String): String? {
        val parts = contentId.trim().lowercase().split('/')
        val (volumeId, bookId, chapterRaw) = when {
            parts.size == 4 && parts[0] == "scripture" && (parts[1] == "ot" || parts[1] == "nt") ->
                Triple(parts[1], parts[2], parts[3])
            parts.size == 3 && (parts[0] == "ot" || parts[0] == "nt") ->
                Triple(parts[0], parts[1], parts[2])
            else -> return null
        }
        val bookNum = BibleTranslationService.bookNumberFor(volumeId, bookId) ?: return null
        val chapterNum = chapterRaw.toIntOrNull() ?: return null
        return "$bookNum/$chapterNum"
    }
}
