package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.model.ComeFollowMeChapterLink
import com.thelightphone.gospellibrary.model.ComeFollowMeWeek
import com.thelightphone.gospellibrary.model.ContentChapter
import com.thelightphone.gospellibrary.model.ContentType
import com.thelightphone.gospellibrary.model.ContentVerse
import com.thelightphone.gospellibrary.model.ScriptureBook
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

@Serializable
internal data class BundledCfmWeekJson(
    val id: String = "",
    val year: Int = 2026,
    val weekNumber: Int = 0,
    val volume: String = "",
    val uri: String = "",
    val dateRange: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val reading: String = "",
    val title: String = "",
    val paragraphs: List<String> = emptyList(),
)

@Serializable
internal data class BundledCfmJson(
    val weeks: List<BundledCfmWeekJson> = emptyList(),
)

object ComeFollowMeData {

    private const val ASSET_PATH = "cfm/come-follow-me.bin"
    private const val SYNC_FILE_NAME = "cfm_synced.bin"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Volatile
    private var bundledWeeks: List<ComeFollowMeWeek> = emptyList()

    @Volatile
    private var syncedWeeks: List<ComeFollowMeWeek> = emptyList()

    @Volatile
    private var syncedLoaded = false

    fun ensureLoaded(
        assetStreamProvider: ((String) -> InputStream?)?,
        filesDir: File? = null,
    ) {
        if (assetStreamProvider != null && bundledWeeks.isEmpty()) {
            synchronized(this) {
                if (bundledWeeks.isEmpty()) {
                    bundledWeeks = loadBundledAsset(assetStreamProvider)
                }
            }
        }
        if (filesDir != null && !syncedLoaded) {
            synchronized(this) {
                if (!syncedLoaded) {
                    syncedWeeks = loadSyncedFile(File(filesDir, SYNC_FILE_NAME))
                    syncedLoaded = true
                }
            }
        }
    }

    private fun loadBundledAsset(assetStreamProvider: (String) -> InputStream?): List<ComeFollowMeWeek> {
        val stream = runCatching { assetStreamProvider(ASSET_PATH) }.getOrNull() ?: return emptyList()
        return parseGzipStream(stream)
    }

    private fun loadSyncedFile(file: File): List<ComeFollowMeWeek> {
        if (!file.isFile) return emptyList()
        return runCatching {
            file.inputStream().use { parseGzipStream(it) }
        }.getOrDefault(emptyList())
    }

    private fun parseGzipStream(stream: InputStream): List<ComeFollowMeWeek> {
        return runCatching {
            val text = GZIPInputStream(stream).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val parsed = json.decodeFromString<BundledCfmJson>(text)
            parsed.weeks
                .filter { it.id.isNotBlank() && it.reading.isNotBlank() }
                .map { w ->
                    ComeFollowMeWeek(
                        id = w.id,
                        year = w.year,
                        weekNumber = w.weekNumber,
                        volume = w.volume,
                        uri = w.uri,
                        dateRange = w.dateRange,
                        startDate = w.startDate,
                        endDate = w.endDate,
                        reading = w.reading,
                        title = w.title,
                        paragraphs = w.paragraphs.filter { it.isNotBlank() },
                    )
                }
                .sortedWith(compareBy<ComeFollowMeWeek> { it.startDate }.thenBy { it.year }.thenBy { it.weekNumber })
        }.getOrDefault(emptyList())
    }

    internal fun saveSyncedWeeks(filesDir: File?, newWeeks: List<ComeFollowMeWeek>) {
        if (newWeeks.isEmpty()) return
        synchronized(this) {
            val merged = LinkedHashMap<String, ComeFollowMeWeek>()
            syncedWeeks.forEach { merged[it.id] = it }
            newWeeks.forEach { merged[it.id] = it }
            val list = merged.values.sortedWith(compareBy<ComeFollowMeWeek> { it.startDate }.thenBy { it.weekNumber })
            syncedWeeks = list
            syncedLoaded = true

            if (filesDir != null) {
                runCatching {
                    val target = File(filesDir, SYNC_FILE_NAME)
                    val tmp = File(filesDir, "$SYNC_FILE_NAME.tmp")
                    val payload = BundledCfmJson(
                        weeks = list.map { w ->
                            BundledCfmWeekJson(
                                id = w.id,
                                year = w.year,
                                weekNumber = w.weekNumber,
                                volume = w.volume,
                                uri = w.uri,
                                dateRange = w.dateRange,
                                startDate = w.startDate,
                                endDate = w.endDate,
                                reading = w.reading,
                                title = w.title,
                                paragraphs = w.paragraphs,
                            )
                        }
                    )
                    val encoded = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
                    GZIPOutputStream(tmp.outputStream()).use { it.write(encoded) }
                    if (target.exists()) target.delete()
                    tmp.renameTo(target)
                }
            }
        }
    }

    fun getAllWeeks(): List<ComeFollowMeWeek> {
        val byId = LinkedHashMap<String, ComeFollowMeWeek>()
        bundledWeeks.forEach { byId[it.id] = it }
        syncedWeeks.forEach { byId[it.id] = it }
        return byId.values.sortedWith(compareBy<ComeFollowMeWeek> { it.startDate }.thenBy { it.year }.thenBy { it.weekNumber })
    }

    fun getAvailableYears(weeks: List<ComeFollowMeWeek> = getAllWeeks()): List<Int> =
        weeks.map { it.year }.distinct().sorted()

    fun getWeeksForYear(year: Int, weeks: List<ComeFollowMeWeek> = getAllWeeks()): List<ComeFollowMeWeek> =
        weeks.filter { it.year == year }.sortedWith(compareBy<ComeFollowMeWeek> { it.startDate }.thenBy { it.weekNumber })

    fun todayIso(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /**
     * Returns the Come, Follow Me lesson covering [dateIso] (`YYYY-MM-DD`).
     * Falls back cleanly to the closest upcoming or most recent week if outside known dates.
     */
    fun getWeekForDate(
        dateIso: String = todayIso(),
        weeks: List<ComeFollowMeWeek> = getAllWeeks(),
    ): ComeFollowMeWeek? {
        if (weeks.isEmpty()) return null
        // 1. Exact Monday-through-Sunday match
        weeks.firstOrNull { w ->
            w.startDate.isNotBlank() && w.endDate.isNotBlank() &&
                dateIso >= w.startDate && dateIso <= w.endDate
        }?.let { return it }

        // 2. Nearest upcoming week if before schedule start, or most recent week if after schedule end
        val upcoming = weeks.firstOrNull { it.startDate.isNotBlank() && it.startDate >= dateIso }
        return upcoming ?: weeks.lastOrNull()
    }

    fun getWeekContent(contentId: String): ContentChapter? {
        if (!contentId.startsWith("cfm/")) return null
        val all = getAllWeeks()
        val idx = all.indexOfFirst { it.id == contentId }
        if (idx < 0) return null

        val target = all[idx]
        val prev = if (idx > 0) all[idx - 1] else null
        val next = if (idx < all.lastIndex) all[idx + 1] else null

        val verses = buildList {
            if (target.title.isNotBlank()) {
                add(ContentVerse(number = null, text = "${target.dateRange} • ${target.title}"))
            }
            target.paragraphs
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .forEach { add(ContentVerse(number = null, text = it)) }
        }

        val subtitle = buildString {
            append("Come, Follow Me • ${target.dateRange}")
            if (target.volume.isNotBlank()) append(" • ${target.volume} ${target.year}")
        }

        return ContentChapter(
            id = target.id,
            type = ContentType.COME_FOLLOW_ME,
            title = target.reading,
            subtitle = subtitle,
            verses = verses,
            prevId = prev?.id,
            nextId = next?.id,
            prevLabel = prev?.reading,
            nextLabel = next?.reading,
        )
    }

    /**
     * Parses an official Come, Follow Me reading assignment string into direct
     * 1-tap scripture jump links (e.g. "Genesis 1–2; Moses 2–3; Abraham 4–5",
     * "Exodus 19–20; 24; 31–34", "Amos; Obadiah; Jonah", "1 and 2 Peter",
     * "1–3 John; Jude", "Joseph Smith—Matthew 1; Matthew 24–25").
     */
    fun parseChapterLinks(reading: String): List<ComeFollowMeChapterLink> {
        val cleaned = reading
            .replace('\u00A0', ' ')
            .replace('\u2013', '-') // en-dash
            .replace('\u2014', '-') // em-dash
            .trim()
        if (cleaned.isBlank()) return emptyList()

        val allBooks = StandardWorksData.volumes.flatMap { StandardWorksData.getBooksForVolume(it.id) }
        val links = ArrayList<ComeFollowMeChapterLink>()
        val seenIds = LinkedHashSet<String>()

        fun addLink(label: String, book: ScriptureBook, chapter: Int) {
            val ch = chapter.coerceIn(1, book.chapterCount)
            val id = "scripture/${book.volumeId}/${book.id}/$ch"
            if (seenIds.add(id)) {
                links.add(ComeFollowMeChapterLink(label = label, contentId = id))
            }
        }

        var currentBook: ScriptureBook? = null
        val segments = cleaned.split(';').map { it.trim() }.filter { it.isNotBlank() }

        for (seg in segments) {
            // Case 1: Combined numbered epistles/books like "1 and 2 Thessalonians", "1 and 2 Timothy", "1 and 2 Peter"
            val multiAndMatch = Regex("""^(\d)\s+and\s+(\d)\s+(.+)$""", RegexOption.IGNORE_CASE).find(seg)
            if (multiAndMatch != null) {
                val n1 = multiAndMatch.groupValues[1]
                val n2 = multiAndMatch.groupValues[2]
                val baseName = multiAndMatch.groupValues[3].trim()
                val b1 = matchBook(allBooks, "$n1 $baseName")
                val b2 = matchBook(allBooks, "$n2 $baseName")
                if (b1 != null) {
                    addLink(formatWholeBookLabel(b1), b1, 1)
                    currentBook = b1
                }
                if (b2 != null) {
                    addLink(formatWholeBookLabel(b2), b2, 1)
                    currentBook = b2
                }
                continue
            }

            // Case 2: Combined range of numbered books like "1-3 John"
            val multiRangeMatch = Regex("""^(\d)\s*-\s*(\d)\s+([A-Za-z][A-Za-z\s]*)$""").find(seg)
            if (multiRangeMatch != null) {
                val startN = multiRangeMatch.groupValues[1].toIntOrNull()
                val endN = multiRangeMatch.groupValues[2].toIntOrNull()
                val baseName = multiRangeMatch.groupValues[3].trim()
                if (startN != null && endN != null && startN <= endN && endN - startN <= 4) {
                    var matchedAny = false
                    for (n in startN..endN) {
                        val b = matchBook(allBooks, "$n $baseName")
                        if (b != null) {
                            addLink(formatWholeBookLabel(b), b, 1)
                            currentBook = b
                            matchedAny = true
                        }
                    }
                    if (matchedAny) continue
                }
            }

            // Case 3: Pure chapter/range continuation for the previous book (e.g. "24" or "31-34" or "116-19")
            val pureNumMatch = Regex("""^(\d+)(?:\s*-\s*(\d+))?$""").find(seg)
            if (pureNumMatch != null && currentBook != null) {
                val startCh = pureNumMatch.groupValues[1].toIntOrNull() ?: continue
                val endRaw = pureNumMatch.groupValues[2].takeIf { it.isNotBlank() }
                val label = if (endRaw != null) {
                    val endCh = expandRangeEnd(startCh, endRaw)
                    "${currentBook.shortTitle} $startCh–$endCh"
                } else {
                    "${currentBook.shortTitle} $startCh"
                }
                addLink(label, currentBook, startCh)
                continue
            }

            // Case 4: "<Book Name> <chapter[-end]>" or "<Book Name>" (whole book)
            val bookAndChapter = Regex("""^(.+?)\s+(\d+)(?:\s*-\s*(\d+))?$""").find(seg)
            if (bookAndChapter != null) {
                val rawBook = bookAndChapter.groupValues[1].trim()
                val matched = matchBook(allBooks, rawBook)
                if (matched != null) {
                    currentBook = matched
                    val startCh = bookAndChapter.groupValues[2].toIntOrNull() ?: 1
                    val endRaw = bookAndChapter.groupValues[3].takeIf { it.isNotBlank() }
                    val label = if (endRaw != null) {
                        val endCh = expandRangeEnd(startCh, endRaw)
                        "${matched.shortTitle} $startCh–$endCh"
                    } else if (matched.volumeId == "dc") {
                        "D&C $startCh"
                    } else {
                        "${matched.shortTitle} $startCh"
                    }
                    addLink(label, matched, startCh)
                    continue
                }
            }

            // Case 5: Whole book without chapter numbers (e.g., "Amos", "Obadiah", "Jonah", "Esther", "Ruth", "Galatians")
            val wholeBook = matchBook(allBooks, seg)
            if (wholeBook != null) {
                currentBook = wholeBook
                addLink(formatWholeBookLabel(wholeBook), wholeBook, 1)
            }
        }

        return links
    }

    private fun formatWholeBookLabel(book: ScriptureBook): String =
        if (book.chapterCount > 1) "${book.shortTitle} 1–${book.chapterCount}" else book.shortTitle

    /**
     * Expands abbreviated ranges used in Come, Follow Me (e.g. `102-3` -> `103`, `116-19` -> `119`).
     */
    private fun expandRangeEnd(start: Int, endRaw: String): Int {
        val parsed = endRaw.toIntOrNull() ?: return start
        if (parsed >= start) return parsed
        val startStr = start.toString()
        if (endRaw.length < startStr.length) {
            val prefix = startStr.substring(0, startStr.length - endRaw.length)
            val expanded = (prefix + endRaw).toIntOrNull()
            if (expanded != null && expanded >= start) return expanded
        }
        return parsed
    }

    private fun matchBook(allBooks: List<ScriptureBook>, rawName: String): ScriptureBook? {
        val norm = normalizeBookName(rawName)
        if (norm.isBlank()) return null

        // Special aliases
        when (norm) {
            "doctrine and covenants", "d and c", "d c", "dc" ->
                return StandardWorksData.findBook("dc", "sections")
            "joseph smith matthew", "js matthew", "js m" ->
                return StandardWorksData.findBook("pgp", "js-m")
            "joseph smith history", "js history", "js h" ->
                return StandardWorksData.findBook("pgp", "js-h")
            "articles of faith", "a of f" ->
                return StandardWorksData.findBook("pgp", "a-of-f")
            "psalm", "psalms" ->
                return StandardWorksData.findBook("ot", "ps")
            "song of solomon", "songs of solomon" ->
                return StandardWorksData.findBook("ot", "song")
            "words of mormon" ->
                return StandardWorksData.findBook("bofm", "w-of-m")
        }

        return allBooks.firstOrNull { book ->
            normalizeBookName(book.shortTitle) == norm ||
                normalizeBookName(book.title) == norm ||
                book.id.equals(norm.replace(' ', '-'), ignoreCase = true)
        }
    }

    private fun normalizeBookName(name: String): String =
        name.lowercase(Locale.US)
            .replace('\u2014', ' ')
            .replace('\u2013', ' ')
            .replace('-', ' ')
            .replace('&', ' ')
            .replace(".", "")
            .replace(Regex("""\s+"""), " ")
            .trim()
}
