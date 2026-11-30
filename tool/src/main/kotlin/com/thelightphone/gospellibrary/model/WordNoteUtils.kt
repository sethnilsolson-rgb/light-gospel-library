package com.thelightphone.gospellibrary.model

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.thelightphone.gospellibrary.data.StandardWorksData
import com.thelightphone.gospellibrary.db.NoteEntity

/**
 * Exact word anchor within a chapter/talk/hymn paragraph.
 * [startChar] is inclusive and [endChar] is exclusive within the full paragraph text.
 */
data class WordAnchor(
    val paragraphIndex: Int,
    val startChar: Int,
    val endChar: Int,
) : Comparable<WordAnchor> {
    override fun compareTo(other: WordAnchor): Int {
        if (paragraphIndex != other.paragraphIndex) return paragraphIndex - other.paragraphIndex
        if (startChar != other.startChar) return startChar - other.startChar
        return endChar - other.endChar
    }

    fun overlaps(other: WordAnchor): Boolean =
        paragraphIndex == other.paragraphIndex && startChar < other.endChar && other.startChar < endChar
}

data class NoteChapterGroup(
    val contentId: String,
    val chapterTitle: String,
    val latestUpdatedAt: Long,
    val notes: List<NoteEntity>,
)

data class NoteBookGroup(
    val bookTitle: String,
    val latestUpdatedAt: Long,
    val totalNoteCount: Int,
    val chapters: List<NoteChapterGroup>,
)

data class NoteBookFlatGroup(
    val bookKey: String,
    val bookTitle: String,
    val canonicalOrder: Int,
    val latestUpdatedAt: Long,
    val notes: List<NoteEntity>,
)

data class NoteVolumeGroup(
    val volumeKey: String,
    val volumeTitle: String,
    val canonicalOrder: Int,
    val isSingleBook: Boolean,
    val latestUpdatedAt: Long,
    val totalNoteCount: Int,
    val books: List<NoteBookFlatGroup>,
    val allNotes: List<NoteEntity>,
)

object WordNoteUtils {

    private fun isCjkChar(c: Char): Boolean {
        val code = c.code
        return (code in 0x4E00..0x9FFF) ||
            (code in 0x3400..0x4DBF) ||
            (code in 0x3040..0x30FF) ||
            (code in 0xF900..0xFAFF)
    }

    private fun isWordCoreChar(c: Char): Boolean = c.isLetterOrDigit()

    private fun isWordConnector(c: Char): Boolean =
        c == '\'' || c == '\u2019' || c == '-'

    /**
     * Extracts the exact [WordAnchor] around [charIndex] in [text], snapping cleanly to the nearest
     * word character if the tap landed on adjacent whitespace or punctuation.
     */
    fun extractWordAnchor(text: String, paragraphIndex: Int, charIndex: Int): WordAnchor? {
        if (text.isEmpty()) return null
        val clamped = charIndex.coerceIn(0, text.lastIndex)

        var idx = clamped
        if (!isWordCoreChar(text[idx])) {
            var found = -1
            for (delta in 1..4) {
                val left = clamped - delta
                val right = clamped + delta
                if (left >= 0 && isWordCoreChar(text[left])) {
                    found = left
                    break
                }
                if (right < text.length && isWordCoreChar(text[right])) {
                    found = right
                    break
                }
            }
            if (found < 0) return null
            idx = found
        }

        if (isCjkChar(text[idx])) {
            return WordAnchor(paragraphIndex = paragraphIndex, startChar = idx, endChar = idx + 1)
        }

        var start = idx
        while (start > 0) {
            val prev = text[start - 1]
            if (isWordCoreChar(prev) && !isCjkChar(prev)) {
                start--
            } else if (isWordConnector(prev) && start >= 2 && isWordCoreChar(text[start - 2]) && !isCjkChar(text[start - 2])) {
                start--
            } else {
                break
            }
        }

        var end = idx + 1
        while (end < text.length) {
            val next = text[end]
            if (isWordCoreChar(next) && !isCjkChar(next)) {
                end++
            } else if (isWordConnector(next) && end + 1 < text.length && isWordCoreChar(text[end + 1]) && !isCjkChar(text[end + 1])) {
                end++
            } else {
                break
            }
        }

        if (start >= end) return null
        return WordAnchor(paragraphIndex = paragraphIndex, startChar = start, endChar = end)
    }

    fun extractWordText(text: String, anchor: WordAnchor): String {
        if (text.isEmpty()) return ""
        val s = anchor.startChar.coerceIn(0, text.length)
        val e = anchor.endChar.coerceIn(s, text.length)
        return text.substring(s, e)
    }

    /**
     * Toggles [target] in [current]: removes it if already underlined/selected, or adds it in sorted order.
     */
    fun toggleWordAnchor(current: List<WordAnchor>, target: WordAnchor): List<WordAnchor> {
        val hasOverlap = current.any { it.overlaps(target) }
        return if (hasOverlap) {
            current.filterNot { it.overlaps(target) }
        } else {
            (current + target).distinct().sorted()
        }
    }

    fun encodeAnchors(anchors: List<WordAnchor>): String =
        anchors.distinct().sorted().joinToString(";") { "${it.paragraphIndex}:${it.startChar}:${it.endChar}" }

    fun decodeAnchors(encoded: String): List<WordAnchor> {
        if (encoded.isBlank()) return emptyList()
        return encoded.split(";").mapNotNull { token ->
            val parts = token.split(":")
            if (parts.size != 3) return@mapNotNull null
            val p = parts[0].toIntOrNull() ?: return@mapNotNull null
            val s = parts[1].toIntOrNull() ?: return@mapNotNull null
            val e = parts[2].toIntOrNull() ?: return@mapNotNull null
            if (p >= 0 && s >= 0 && e > s) WordAnchor(p, s, e) else null
        }.distinct().sorted()
    }

    /**
     * Builds a clean human-readable quote from the user's selected underlined words in reading order.
     * Adjacent words in the same paragraph are joined smoothly; non-adjacent selections use "…".
     */
    fun buildQuotedExcerpt(
        anchors: List<WordAnchor>,
        paragraphLookup: (Int) -> String?,
        maxLength: Int = 180,
    ): String {
        val sorted = anchors.distinct().sorted()
        if (sorted.isEmpty()) return ""

        val segments = ArrayList<String>()
        var idx = 0
        while (idx < sorted.size) {
            val first = sorted[idx]
            val paragraph = paragraphLookup(first.paragraphIndex)
            if (paragraph.isNullOrEmpty()) {
                idx++
                continue
            }
            val runStart = first.startChar.coerceIn(0, paragraph.length)
            var runEnd = first.endChar.coerceIn(runStart, paragraph.length)
            var j = idx + 1
            while (j < sorted.size && sorted[j].paragraphIndex == first.paragraphIndex) {
                val next = sorted[j]
                val nextStart = next.startChar.coerceIn(0, paragraph.length)
                val nextEnd = next.endChar.coerceIn(nextStart, paragraph.length)
                if (nextStart >= runEnd) {
                    val gap = paragraph.substring(runEnd, nextStart)
                    // Merge into one continuous phrase if separated only by whitespace/punctuation (no word chars)
                    if (gap.none { isWordCoreChar(it) }) {
                        runEnd = nextEnd
                        j++
                        continue
                    }
                }
                break
            }
            val snippet = paragraph.substring(runStart, runEnd).trim()
            if (snippet.isNotEmpty()) {
                segments.add(snippet)
            }
            idx = j
        }

        val joined = segments.joinToString(" \u2026 ")
        return if (joined.length <= maxLength) {
            joined
        } else {
            joined.take(maxLength - 1).trimEnd() + "\u2026"
        }
    }

    fun findNotesForAnchor(notes: List<NoteEntity>, anchor: WordAnchor): List<NoteEntity> =
        notes.filter { note ->
            decodeAnchors(note.anchorsEncoded).any { it.overlaps(anchor) }
        }.sortedByDescending { it.updatedAt }

    /**
     * Builds an [AnnotatedString] underlining all saved note words and highlighting
     * actively selected words during "Where?" selection mode.
     */
    fun buildUnderlinedText(
        text: String,
        paragraphIndex: Int,
        sliceOffsetInParagraph: Int,
        savedAnchors: List<WordAnchor>,
        selectedAnchors: List<WordAnchor>,
    ): AnnotatedString {
        val sliceStart = sliceOffsetInParagraph
        val sliceEnd = sliceOffsetInParagraph + text.length
        val hasSaved = savedAnchors.any {
            it.paragraphIndex == paragraphIndex && it.endChar > sliceStart && it.startChar < sliceEnd
        }
        val hasSelected = selectedAnchors.any {
            it.paragraphIndex == paragraphIndex && it.endChar > sliceStart && it.startChar < sliceEnd
        }
        if (!hasSaved && !hasSelected) {
            return AnnotatedString(text)
        }

        return buildAnnotatedString {
            append(text)
            for (anchor in savedAnchors) {
                if (anchor.paragraphIndex != paragraphIndex) continue
                val localStart = (anchor.startChar - sliceStart).coerceIn(0, text.length)
                val localEnd = (anchor.endChar - sliceStart).coerceIn(localStart, text.length)
                if (localEnd > localStart) {
                    addStyle(
                        style = SpanStyle(textDecoration = TextDecoration.Underline),
                        start = localStart,
                        end = localEnd,
                    )
                }
            }
            for (anchor in selectedAnchors) {
                if (anchor.paragraphIndex != paragraphIndex) continue
                val localStart = (anchor.startChar - sliceStart).coerceIn(0, text.length)
                val localEnd = (anchor.endChar - sliceStart).coerceIn(localStart, text.length)
                if (localEnd > localStart) {
                    addStyle(
                        style = SpanStyle(
                            textDecoration = TextDecoration.Underline,
                            fontWeight = FontWeight.Bold,
                        ),
                        start = localStart,
                        end = localEnd,
                    )
                }
            }
        }
    }

    /**
     * Derives clean (bookTitle, chapterTitle) labels for hierarchical Book -> Chapter -> Notes grouping.
     */
    fun deriveGospelBookAndChapter(chapter: ContentChapter): Pair<String, String> {
        val id = chapter.id
        return when (chapter.type) {
            ContentType.SCRIPTURE -> {
                val bookTitle = when {
                    id.startsWith("scripture/") -> {
                        val parts = id.split("/")
                        if (parts.size >= 3) {
                            StandardWorksData.findBook(parts[1], parts[2])?.shortTitle
                        } else null
                    }
                    id.startsWith("bofm/") -> {
                        val parts = id.split("/")
                        if (parts.size >= 2) {
                            StandardWorksData.findBook("bofm", parts[1])?.shortTitle
                        } else null
                    }
                    else -> null
                } ?: chapter.title.replace(Regex("\\s+\\d+$"), "").ifBlank { chapter.title }
                bookTitle to chapter.title
            }
            ContentType.GENERAL_CONFERENCE -> {
                "General Conference" to chapter.title
            }
            ContentType.HYMN -> {
                val bookTitle = if (id.contains("/1985/") || id.contains("1985")) {
                    HymnBook.CLASSIC_1985.title
                } else {
                    HymnBook.HOME_AND_CHURCH.title
                }
                bookTitle to chapter.title
            }
            ContentType.HANDBOOK -> {
                "General Handbook" to chapter.title
            }
            ContentType.COME_FOLLOW_ME -> {
                "Come, Follow Me" to chapter.title
            }
        }
    }

    private data class ResolvedNoteLocation(
        val volumeKey: String,
        val volumeTitle: String,
        val volumeOrder: Int,
        val isSingleBook: Boolean,
        val bookKey: String,
        val bookTitle: String,
        val bookOrder: Int,
    )

    private fun resolveVolumeOrder(volumeId: String): Pair<Int, String> = when (volumeId) {
        "bofm" -> 0 to "Book of Mormon"
        "ot" -> 1 to "Old Testament"
        "nt" -> 2 to "New Testament"
        "dc" -> 3 to "Doctrine & Covenants"
        "pgp" -> 4 to "Pearl of Great Price"
        else -> 9 to "Other"
    }

    private fun resolveNoteLocation(note: NoteEntity): ResolvedNoteLocation {
        val id = note.contentId.trim()
        if (id.startsWith("scripture/")) {
            val parts = id.split("/")
            if (parts.size >= 3) {
                val volId = parts[1]
                val bookId = parts[2]
                val (volOrder, volTitle) = resolveVolumeOrder(volId)
                val booksInVol = StandardWorksData.getBooksForVolume(volId)
                val bookIdx = booksInVol.indexOfFirst { it.id == bookId }
                val bookObj = booksInVol.getOrNull(bookIdx)
                val isSingle = volId == "dc"
                return ResolvedNoteLocation(
                    volumeKey = volId,
                    volumeTitle = volTitle,
                    volumeOrder = volOrder,
                    isSingleBook = isSingle,
                    bookKey = bookId,
                    bookTitle = bookObj?.shortTitle ?: note.bookTitle.ifBlank { bookId },
                    bookOrder = if (bookIdx >= 0) bookIdx else Int.MAX_VALUE,
                )
            }
        }
        if (id.startsWith("bofm/")) {
            val parts = id.split("/")
            val bookId = parts.getOrNull(1).orEmpty()
            val booksInVol = StandardWorksData.getBooksForVolume("bofm")
            val bookIdx = booksInVol.indexOfFirst { it.id == bookId }
            val bookObj = booksInVol.getOrNull(bookIdx)
            return ResolvedNoteLocation(
                volumeKey = "bofm",
                volumeTitle = "Book of Mormon",
                volumeOrder = 0,
                isSingleBook = false,
                bookKey = bookId.ifBlank { note.bookTitle },
                bookTitle = bookObj?.shortTitle ?: note.bookTitle.ifBlank { "Book of Mormon" },
                bookOrder = if (bookIdx >= 0) bookIdx else Int.MAX_VALUE,
            )
        }
        if (id.startsWith("gc/")) {
            return ResolvedNoteLocation(
                volumeKey = "gc",
                volumeTitle = "General Conference",
                volumeOrder = 5,
                isSingleBook = true,
                bookKey = "gc",
                bookTitle = "General Conference",
                bookOrder = 0,
            )
        }
        if (id.startsWith("handbook/")) {
            return ResolvedNoteLocation(
                volumeKey = "handbook",
                volumeTitle = "General Handbook",
                volumeOrder = 6,
                isSingleBook = true,
                bookKey = "handbook",
                bookTitle = "General Handbook",
                bookOrder = 0,
            )
        }
        if (id.startsWith("cfm/")) {
            return ResolvedNoteLocation(
                volumeKey = "cfm",
                volumeTitle = "Come, Follow Me",
                volumeOrder = 6,
                isSingleBook = true,
                bookKey = "cfm",
                bookTitle = "Come, Follow Me",
                bookOrder = 0,
            )
        }
        if (id.startsWith("hymn/")) {
            val isClassic = id.contains("/1985/") || id.contains("1985")
            return if (isClassic) {
                ResolvedNoteLocation(
                    volumeKey = "hymn-1985",
                    volumeTitle = HymnBook.CLASSIC_1985.title,
                    volumeOrder = 8,
                    isSingleBook = true,
                    bookKey = "hymn-1985",
                    bookTitle = HymnBook.CLASSIC_1985.title,
                    bookOrder = 0,
                )
            } else {
                ResolvedNoteLocation(
                    volumeKey = "hymn-hc",
                    volumeTitle = HymnBook.HOME_AND_CHURCH.title,
                    volumeOrder = 7,
                    isSingleBook = true,
                    bookKey = "hymn-hc",
                    bookTitle = HymnBook.HOME_AND_CHURCH.title,
                    bookOrder = 0,
                )
            }
        }
        val fallbackBook = note.bookTitle.ifBlank { "Other" }
        return ResolvedNoteLocation(
            volumeKey = "other",
            volumeTitle = "Other",
            volumeOrder = 9,
            isSingleBook = false,
            bookKey = fallbackBook,
            bookTitle = fallbackBook,
            bookOrder = Int.MAX_VALUE,
        )
    }

    /**
     * Groups notes by Book of Scripture / Volume (Book of Mormon, Old Testament, New Testament,
     * Doctrine & Covenants, Pearl of Great Price, General Conference, General Handbook, Hymns)
     * in canonical order, then by Book (e.g., 1 Nephi, 2 Nephi, Alma) in canonical book order,
     * with NO chapter breakdown — notes within each book are sorted newest first.
     */
    fun groupNotesByVolumeAndBook(notes: List<NoteEntity>): List<NoteVolumeGroup> {
        if (notes.isEmpty()) return emptyList()
        val tagged = notes.map { it to resolveNoteLocation(it) }
        return tagged
            .groupBy { it.second.volumeKey }
            .values
            .map { volumePairs ->
                val sample = volumePairs.first().second
                val sortedAllNotes = volumePairs.map { it.first }.sortedByDescending { it.updatedAt }
                val books = volumePairs
                    .groupBy { it.second.bookKey }
                    .values
                    .map { bookPairs ->
                        val bSample = bookPairs.first().second
                        val sortedBookNotes = bookPairs.map { it.first }.sortedByDescending { it.updatedAt }
                        NoteBookFlatGroup(
                            bookKey = bSample.bookKey,
                            bookTitle = bSample.bookTitle,
                            canonicalOrder = bSample.bookOrder,
                            latestUpdatedAt = sortedBookNotes.first().updatedAt,
                            notes = sortedBookNotes,
                        )
                    }
                    .sortedWith(
                        compareBy<NoteBookFlatGroup> { it.canonicalOrder }
                            .thenBy { it.bookTitle.lowercase() }
                    )
                NoteVolumeGroup(
                    volumeKey = sample.volumeKey,
                    volumeTitle = sample.volumeTitle,
                    canonicalOrder = sample.volumeOrder,
                    isSingleBook = sample.isSingleBook,
                    latestUpdatedAt = sortedAllNotes.first().updatedAt,
                    totalNoteCount = sortedAllNotes.size,
                    books = books,
                    allNotes = sortedAllNotes,
                )
            }
            .sortedBy { it.canonicalOrder }
    }

    /**
     * Groups notes into Books (containing notes) -> Chapters (containing notes) -> Notes,
     * with the most recent notes ordered highest at every level.
     */
    fun groupNotesByBookAndChapter(notes: List<NoteEntity>): List<NoteBookGroup> {
        if (notes.isEmpty()) return emptyList()
        return notes
            .groupBy { it.bookTitle.ifBlank { "Other" } }
            .map { (bookTitle, bookNotes) ->
                val chapters = bookNotes
                    .groupBy { it.contentId }
                    .map { (contentId, chapterNotes) ->
                        val sortedNotes = chapterNotes.sortedByDescending { it.updatedAt }
                        val latest = sortedNotes.first()
                        NoteChapterGroup(
                            contentId = contentId,
                            chapterTitle = latest.chapterTitle.ifBlank { contentId },
                            latestUpdatedAt = latest.updatedAt,
                            notes = sortedNotes,
                        )
                    }
                    .sortedByDescending { it.latestUpdatedAt }
                NoteBookGroup(
                    bookTitle = bookTitle,
                    latestUpdatedAt = chapters.maxOf { it.latestUpdatedAt },
                    totalNoteCount = bookNotes.size,
                    chapters = chapters,
                )
            }
            .sortedByDescending { it.latestUpdatedAt }
    }
}
