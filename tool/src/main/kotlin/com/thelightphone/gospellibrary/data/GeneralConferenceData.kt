package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.db.ConferenceTalkEntity
import com.thelightphone.gospellibrary.model.ConferencePeriod
import com.thelightphone.gospellibrary.model.ConferenceSessionGroup
import com.thelightphone.gospellibrary.model.ConferenceTalk
import com.thelightphone.gospellibrary.model.ContentChapter
import com.thelightphone.gospellibrary.model.ContentType
import com.thelightphone.gospellibrary.model.ContentVerse
import java.io.InputStream

object GeneralConferenceData {

    const val BUNDLED_CONFERENCE_ASSET = "conference/2026-10.json"

    @Volatile
    private var bundledEntities: List<ConferenceTalkEntity> = emptyList()

    /**
     * Loads the bundled complete October 2026 General Conference talks from app assets once.
     */
    fun ensureBundledLoaded(assetStreamProvider: ((String) -> InputStream?)?): List<ConferenceTalkEntity> {
        if (bundledEntities.isNotEmpty()) return bundledEntities
        return synchronized(this) {
            if (bundledEntities.isEmpty()) {
                val stream = assetStreamProvider?.invoke(BUNDLED_CONFERENCE_ASSET) ?: return@synchronized bundledEntities
                val jsonText = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                bundledEntities = ConferenceSyncService.parseConferenceJson(jsonText)
            }
            bundledEntities
        }
    }

    /**
     * Returns all bundled October 2026 entities (empty if not yet loaded).
     */
    fun getBundledTalkEntities(): List<ConferenceTalkEntity> = bundledEntities

    private fun mergedEntitiesById(
        dbTalks: List<ConferenceTalkEntity>,
    ): LinkedHashMap<String, ConferenceTalkEntity> {
        val mergedById = LinkedHashMap<String, ConferenceTalkEntity>()
        // Start with synced DB talks (ignoring legacy 2024-10)
        dbTalks
            .filter { it.periodId >= "2026-10" && !it.talkId.contains("2024-10") }
            .forEach { mergedById[it.talkId] = it }
        // Bundled verified talks always win over any older cached DB rows for the same talkId
        bundledEntities.forEach { mergedById[it.talkId] = it }
        return mergedById
    }

    /**
     * Merges bundled talks (October 2026) with any dynamically synced talks from Room DB.
     * Newer conferences appear first; within each period, sessions and talks preserve conference order.
     */
    fun getConferencePeriods(
        dbTalks: List<ConferenceTalkEntity> = emptyList(),
    ): List<ConferencePeriod> {
        val mergedById = mergedEntitiesById(dbTalks)

        val allEntities = mergedById.values.toList()
        if (allEntities.isEmpty()) return emptyList()

        return allEntities
            .groupBy { it.periodId }
            .entries
            .sortedByDescending { it.key } // e.g. "2027-04" > "2026-10"
            .map { (periodId, talksInPeriod) ->
                val first = talksInPeriod.first()
                val sessions = talksInPeriod
                    .groupBy { it.sessionOrder to it.sessionName }
                    .entries
                    .sortedBy { it.key.first }
                    .map { (_, sessionTalks) ->
                        val sortedTalks = sessionTalks.sortedBy { it.talkOrder }
                        ConferenceSessionGroup(
                            sessionName = sortedTalks.first().sessionName,
                            talks = sortedTalks.map { entity ->
                                ConferenceTalk(
                                    id = entity.talkId,
                                    title = entity.title,
                                    speaker = entity.speaker,
                                    speakerTitle = entity.speakerTitle,
                                    session = entity.sessionName,
                                    period = entity.periodName,
                                    summary = entity.summary,
                                    audioUrl = entity.audioUrl.takeIf { it.isNotBlank() },
                                )
                            }
                        )
                    }

                ConferencePeriod(
                    id = periodId,
                    name = first.periodName,
                    year = first.year,
                    month = first.month,
                    sessions = sessions,
                )
            }
    }

    /**
     * Returns all talks in the same conference period as [talkId], ordered by session and talk order,
     * for continuous audio playback across the conference.
     */
    fun getTalkQueueForTalk(
        talkId: String,
        dbTalks: List<ConferenceTalkEntity> = emptyList(),
    ): List<ConferenceTalk> {
        val mergedById = mergedEntitiesById(dbTalks)
        val target = mergedById[talkId] ?: return emptyList()
        return mergedById.values
            .filter { it.periodId == target.periodId }
            .sortedWith(compareBy<ConferenceTalkEntity> { it.sessionOrder }.thenBy { it.talkOrder })
            .map { entity ->
                ConferenceTalk(
                    id = entity.talkId,
                    title = entity.title,
                    speaker = entity.speaker,
                    speakerTitle = entity.speakerTitle,
                    session = entity.sessionName,
                    period = entity.periodName,
                    summary = entity.summary,
                    audioUrl = entity.audioUrl.takeIf { it.isNotBlank() },
                )
            }
    }

    /**
     * Builds a full [ContentChapter] for a conference talk with proper previous/next talk navigation
     * within the same conference period.
     */
    fun getTalkContent(
        talkId: String,
        dbTalks: List<ConferenceTalkEntity> = emptyList(),
    ): ContentChapter? {
        val mergedById = mergedEntitiesById(dbTalks)

        val target = mergedById[talkId] ?: return null

        val periodTalks = mergedById.values
            .filter { it.periodId == target.periodId }
            .sortedWith(compareBy<ConferenceTalkEntity> { it.sessionOrder }.thenBy { it.talkOrder })

        val idx = periodTalks.indexOfFirst { it.talkId == target.talkId }
        val prevTalk = if (idx > 0) periodTalks[idx - 1] else null
        val nextTalk = if (idx in 0 until periodTalks.lastIndex) periodTalks[idx + 1] else null

        val paragraphs = ConferenceParagraphFormatter.toNumberedVerses(target.paragraphs)

        val subtitle = buildString {
            if (target.speaker.isNotBlank()) append(target.speaker)
            if (target.periodName.isNotBlank()) {
                if (isNotEmpty()) append(" • ")
                append(target.periodName)
            }
        }

        return ContentChapter(
            id = target.talkId,
            type = ContentType.GENERAL_CONFERENCE,
            title = target.title,
            subtitle = subtitle,
            verses = paragraphs,
            prevId = prevTalk?.talkId,
            nextId = nextTalk?.talkId,
            prevLabel = prevTalk?.title,
            nextLabel = nextTalk?.title,
            audioUrl = target.audioUrl.takeIf { it.isNotBlank() },
        )
    }
}

/**
 * Converts stored conference talk paragraph blocks into numbered [ContentVerse] entries
 * matching official Gospel Library numbering: body paragraphs are numbered sequentially
 * (`1, 2, 3, ...`), while section subheadings and standalone artwork captions remain
 * unnumbered (`number = null`).
 *
 * Keeps list length and exact `verse.text` strings untouched so saved word-level notes
 * and highlights remain anchored at their exact `(paragraphIndex, charStart, charEnd)`.
 */
object ConferenceParagraphFormatter {

    private const val MAX_HEADING_LENGTH = 95

    private val OPEN_QUOTES = setOf('“', '"', '‘', '\'', '«', '「', '『', '„', '‹')

    private val TERMINAL_BODY_PUNCTUATION = setOf(
        '.', ',', ';', ':', '—', '–', '…', '!',
        '"', '”', '\'', '’', '»',
        '。', '，', '、', '；', '：', '！', '？', '」', '』',
    )

    private val MINOR_TITLE_WORDS = setOf(
        "a", "an", "the", "and", "or", "but", "nor", "for", "yet", "so",
        "in", "on", "at", "to", "of", "by", "as", "with", "from", "into",
        "onto", "per", "via", "is", "are", "was", "be", "not",
    )

    fun toNumberedVerses(rawParagraphs: String): List<ContentVerse> {
        val blocks = rawParagraphs
            .split("\n\n")
            .map { it.trim() }
            .filter { it.isNotBlank() }
        return numberBlocks(blocks)
    }

    /**
     * Upgrades legacy cached conference talk [ContentVerse] lists (where all items had
     * `number = null`) to sequential paragraph numbering without modifying any text.
     */
    fun applyParagraphNumbersIfMissing(verses: List<ContentVerse>): List<ContentVerse> {
        if (verses.isEmpty() || verses.any { it.number != null }) return verses
        return numberBlocks(verses.map { it.text })
    }

    private fun numberBlocks(blocks: List<String>): List<ContentVerse> {
        var nextNumber = 1
        return blocks.map { paragraph ->
            if (isSectionHeading(paragraph)) {
                ContentVerse(number = null, text = paragraph)
            } else {
                ContentVerse(number = nextNumber++, text = paragraph)
            }
        }
    }

    internal fun isSectionHeading(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_HEADING_LENGTH || '\n' in trimmed) {
            return false
        }
        val first = trimmed.first()
        if (first in OPEN_QUOTES || first.isLowerCase()) {
            return false
        }
        if (trimmed.contains(". ") || trimmed.contains("? ") || trimmed.contains("! ") || trimmed.contains("。")) {
            return false
        }
        val last = trimmed.last()
        if (last == '?') {
            return isTitleCaseQuestion(trimmed)
        }
        return last !in TERMINAL_BODY_PUNCTUATION
    }

    private fun isTitleCaseQuestion(trimmed: String): Boolean {
        val words = trimmed
            .split(Regex("\\s+"))
            .map { token -> token.trim { !it.isLetter() } }
            .filter { it.isNotEmpty() }
        if (words.size < 2) return false
        val significant = words.filterIndexed { index, word ->
            index == 0 || word.lowercase() !in MINOR_TITLE_WORDS
        }
        if (significant.size < 2) return false
        return significant.all { it.first().isUpperCase() }
    }
}
