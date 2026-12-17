package com.thelightphone.gospellibrary.model

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit

/**
 * Maps one original [ContentVerse] inside a merged [FlowingParagraph].
 * All indices are character offsets within [FlowingParagraph.combinedText].
 */
data class VerseSegment(
    val sourceIndex: Int,
    val verseNumber: Int?,
    val numberStart: Int,
    val numberEnd: Int,
    val textStart: Int,
    val textEnd: Int,
)

data class MappedSourceChar(
    val sourceIndex: Int,
    val verseNumber: Int?,
    val charIndexInSource: Int,
)

data class FlowingParagraph(
    val paragraphIndex: Int,
    val combinedText: String,
    val segments: List<VerseSegment>,
) {
    val firstSourceIndex: Int
        get() = segments.firstOrNull()?.sourceIndex ?: 0

    val firstVerseNumber: Int?
        get() = segments.firstNotNullOfOrNull { it.verseNumber }

    val verseNumbers: Set<Int>
        get() = segments.mapNotNull { it.verseNumber }.toSet()

    /**
     * Maps a character offset in [combinedText] back to the exact original
     * `(sourceIndex, verseNumber, charIndexInSource)` so word lookup, notes, and
     * underlines behave identically in Paragraph Mode and Verse Mode.
     */
    fun mapCombinedOffsetToSource(combinedCharIndex: Int): MappedSourceChar? {
        if (segments.isEmpty() || combinedText.isEmpty()) return null
        val clamped = combinedCharIndex.coerceIn(0, combinedText.lastIndex)

        // Exact match inside a verse's body text
        for (seg in segments) {
            if (clamped in seg.textStart until seg.textEnd) {
                return MappedSourceChar(
                    sourceIndex = seg.sourceIndex,
                    verseNumber = seg.verseNumber,
                    charIndexInSource = clamped - seg.textStart,
                )
            }
        }

        // Tap landed on the inline verse number or joining space -> snap to that segment's start/end
        for (seg in segments) {
            if (clamped in seg.numberStart until seg.textStart) {
                return MappedSourceChar(
                    sourceIndex = seg.sourceIndex,
                    verseNumber = seg.verseNumber,
                    charIndexInSource = 0,
                )
            }
        }

        // Nearest segment by distance
        val nearest = segments.minByOrNull { seg ->
            when {
                clamped < seg.textStart -> seg.textStart - clamped
                clamped >= seg.textEnd -> clamped - (seg.textEnd - 1)
                else -> 0
            }
        } ?: return null

        val sourceLen = (nearest.textEnd - nearest.textStart).coerceAtLeast(1)
        val local = (clamped - nearest.textStart).coerceIn(0, sourceLen - 1)
        return MappedSourceChar(
            sourceIndex = nearest.sourceIndex,
            verseNumber = nearest.verseNumber,
            charIndexInSource = local,
        )
    }

    /**
     * Builds an [AnnotatedString] for a slice `[sliceStart, sliceEnd)` of [combinedText] with:
     * 1. Inline verse/paragraph numbers styled cleanly (bold, subtly smaller & dimmed) so verses
     *    remain immediately legible inside flowing prose.
     * 2. Saved note underlines and active word-selection highlights mapped from original
     *    [WordAnchor] coordinates.
     */
    fun buildAnnotatedText(
        sliceStart: Int = 0,
        sliceEnd: Int = combinedText.length,
        savedAnchors: List<WordAnchor> = emptyList(),
        selectedAnchors: List<WordAnchor> = emptyList(),
        verseNumberColor: Color,
        verseNumberFontSize: TextUnit,
    ): AnnotatedString {
        val safeStart = sliceStart.coerceIn(0, combinedText.length)
        val safeEnd = sliceEnd.coerceIn(safeStart, combinedText.length)
        val sliceText = combinedText.substring(safeStart, safeEnd)
        if (sliceText.isEmpty()) return AnnotatedString("")

        return buildAnnotatedString {
            append(sliceText)

            val numberStyle = SpanStyle(
                color = verseNumberColor,
                fontWeight = FontWeight.Bold,
                fontSize = verseNumberFontSize,
            )

            // 1. Style inline verse numbers
            for (seg in segments) {
                if (seg.numberEnd > seg.numberStart) {
                    val localStart = (seg.numberStart - safeStart).coerceIn(0, sliceText.length)
                    val localEnd = (seg.numberEnd - safeStart).coerceIn(localStart, sliceText.length)
                    if (localEnd > localStart) {
                        addStyle(numberStyle, localStart, localEnd)
                    }
                }
            }

            // 2. Map saved note underlines into combinedText coordinates
            if (savedAnchors.isNotEmpty() || selectedAnchors.isNotEmpty()) {
                val segmentBySource = HashMap<Int, VerseSegment>(segments.size * 2)
                for (seg in segments) {
                    segmentBySource[seg.sourceIndex] = seg
                }

                for (anchor in savedAnchors) {
                    val seg = segmentBySource[anchor.paragraphIndex] ?: continue
                    val combinedStart = seg.textStart + anchor.startChar
                    val combinedEnd = seg.textStart + anchor.endChar
                    val localStart = (combinedStart - safeStart).coerceIn(0, sliceText.length)
                    val localEnd = (combinedEnd - safeStart).coerceIn(localStart, sliceText.length)
                    if (localEnd > localStart) {
                        addStyle(
                            style = SpanStyle(textDecoration = TextDecoration.Underline),
                            start = localStart,
                            end = localEnd,
                        )
                    }
                }

                for (anchor in selectedAnchors) {
                    val seg = segmentBySource[anchor.paragraphIndex] ?: continue
                    val combinedStart = seg.textStart + anchor.startChar
                    val combinedEnd = seg.textStart + anchor.endChar
                    val localStart = (combinedStart - safeStart).coerceIn(0, sliceText.length)
                    val localEnd = (combinedEnd - safeStart).coerceIn(localStart, sliceText.length)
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
    }
}

/**
 * Converts scripture verses or conference talk segments into comfortable, readable flowing
 * paragraphs while keeping inline verse/paragraph numbers clearly visible and preserving exact
 * character-offset mappings back to original [ContentVerse] indices.
 */
object ParagraphModeFormatter {

    private val SCRIPTURE_BREAK_STARTERS = listOf(
        "and it came to pass",
        "now ",
        "now,",
        "behold,",
        "behold ",
        "wherefore,",
        "therefore,",
        "and now,",
        "and now ",
        "again,",
        "thus ",
        "verily,",
        "for behold,",
        "hearken,",
        "listen,",
    )

    fun supportsParagraphMode(type: ContentType): Boolean = type != ContentType.HYMN

    fun groupVerses(
        verses: List<ContentVerse>,
        type: ContentType,
        paragraphStartVerses: Set<Int>? = null,
    ): List<FlowingParagraph> {
        if (verses.isEmpty()) return emptyList()
        if (!supportsParagraphMode(type)) {
            return verses.mapIndexed { idx, v -> singleParagraph(idx, idx, v, includeInlineNumber = v.number != null) }
        }
        return when (type) {
            ContentType.SCRIPTURE -> {
                if (!paragraphStartVerses.isNullOrEmpty()) {
                    groupScriptureVersesByBreaks(verses, paragraphStartVerses)
                } else {
                    groupScriptureVerses(verses)
                }
            }
            else -> groupProseTalks(verses)
        }
    }

    /**
     * Groups scripture verses strictly according to an authoritative paragraph-break list
     * (such as the original 1830 E. B. Grandin Book of Mormon edition).
     */
    private fun groupScriptureVersesByBreaks(
        verses: List<ContentVerse>,
        paragraphStartVerses: Set<Int>,
    ): List<FlowingParagraph> {
        val result = ArrayList<FlowingParagraph>()
        val buffer = ArrayList<Pair<Int, ContentVerse>>()

        fun flushBuffer() {
            if (buffer.isEmpty()) return
            result.add(buildFlowingParagraph(result.size, buffer))
            buffer.clear()
        }

        for ((idx, verse) in verses.withIndex()) {
            val trimmed = verse.text.trim()
            if (trimmed.isEmpty()) continue

            if (verse.number == null) {
                flushBuffer()
                result.add(singleParagraph(result.size, idx, verse, includeInlineNumber = false))
                continue
            }

            if (buffer.isNotEmpty() && verse.number in paragraphStartVerses) {
                flushBuffer()
            }
            buffer.add(idx to verse)
        }

        flushBuffer()
        return result
    }

    private fun groupScriptureVerses(verses: List<ContentVerse>): List<FlowingParagraph> {
        val result = ArrayList<FlowingParagraph>()
        val buffer = ArrayList<Pair<Int, ContentVerse>>()
        var bufferChars = 0

        fun flushBuffer() {
            if (buffer.isEmpty()) return
            result.add(buildFlowingParagraph(result.size, buffer))
            buffer.clear()
            bufferChars = 0
        }

        for ((idx, verse) in verses.withIndex()) {
            val trimmed = verse.text.trim()
            if (trimmed.isEmpty()) continue

            // Unnumbered chapter headings / study summaries stand alone
            if (verse.number == null) {
                flushBuffer()
                result.add(singleParagraph(result.size, idx, verse, includeInlineNumber = false))
                continue
            }

            if (buffer.isNotEmpty()) {
                val prevText = buffer.last().second.text.trimEnd()
                val prevEndedSentence = endsWithSentenceStop(prevText)
                val nextLower = trimmed.lowercase()
                val startsNewThought = SCRIPTURE_BREAK_STARTERS.any { nextLower.startsWith(it) }

                val shouldBreak = when {
                    buffer.size >= 5 -> true
                    bufferChars >= 520 -> true
                    bufferChars >= 360 && prevEndedSentence -> true
                    bufferChars >= 220 && buffer.size >= 2 && prevEndedSentence && startsNewThought -> true
                    bufferChars >= 180 && trimmed.length >= 400 -> true
                    else -> false
                }
                if (shouldBreak) {
                    flushBuffer()
                }
            }

            buffer.add(idx to verse)
            bufferChars += trimmed.length + 4
        }

        flushBuffer()
        return result
    }

    private fun groupProseTalks(verses: List<ContentVerse>): List<FlowingParagraph> {
        val result = ArrayList<FlowingParagraph>()
        val buffer = ArrayList<Pair<Int, ContentVerse>>()
        var bufferChars = 0

        fun flushBuffer() {
            if (buffer.isEmpty()) return
            result.add(buildFlowingParagraph(result.size, buffer))
            buffer.clear()
            bufferChars = 0
        }

        for ((idx, verse) in verses.withIndex()) {
            val trimmed = verse.text.trim()
            if (trimmed.isEmpty()) continue

            // Keep headings, section headers, and scripture citations standalone
            if (isLikelyHeadingOrStandalone(trimmed)) {
                flushBuffer()
                result.add(singleParagraph(result.size, idx, verse, includeInlineNumber = verse.number != null))
                continue
            }

            if (buffer.isNotEmpty()) {
                val shouldBreak = when {
                    buffer.size >= 3 -> true
                    bufferChars >= 480 -> true
                    bufferChars + trimmed.length > 680 -> true
                    bufferChars >= 280 && trimmed.length >= 260 -> true
                    else -> false
                }
                if (shouldBreak) {
                    flushBuffer()
                }
            }

            buffer.add(idx to verse)
            bufferChars += trimmed.length + 4
        }

        flushBuffer()
        return result
    }

    private fun singleParagraph(
        paragraphIndex: Int,
        sourceIndex: Int,
        verse: ContentVerse,
        includeInlineNumber: Boolean,
    ): FlowingParagraph {
        val sb = StringBuilder()
        val numStart = 0
        val numEnd = if (includeInlineNumber && verse.number != null) {
            sb.append(verse.number).append('\u00A0')
            sb.length
        } else {
            0
        }
        val textStart = sb.length
        sb.append(verse.text)
        val textEnd = sb.length
        return FlowingParagraph(
            paragraphIndex = paragraphIndex,
            combinedText = sb.toString(),
            segments = listOf(
                VerseSegment(
                    sourceIndex = sourceIndex,
                    verseNumber = verse.number,
                    numberStart = numStart,
                    numberEnd = numEnd,
                    textStart = textStart,
                    textEnd = textEnd,
                )
            ),
        )
    }

    private fun buildFlowingParagraph(
        paragraphIndex: Int,
        entries: List<Pair<Int, ContentVerse>>,
    ): FlowingParagraph {
        val sb = StringBuilder()
        val segments = ArrayList<VerseSegment>(entries.size)
        for ((entryIdx, pair) in entries.withIndex()) {
            val (sourceIndex, verse) = pair
            if (entryIdx > 0) {
                sb.append(' ')
            }
            val numStart = sb.length
            val numEnd = if (verse.number != null) {
                sb.append(verse.number).append('\u00A0')
                sb.length
            } else {
                numStart
            }
            val textStart = sb.length
            sb.append(verse.text)
            val textEnd = sb.length
            segments.add(
                VerseSegment(
                    sourceIndex = sourceIndex,
                    verseNumber = verse.number,
                    numberStart = numStart,
                    numberEnd = numEnd,
                    textStart = textStart,
                    textEnd = textEnd,
                )
            )
        }
        return FlowingParagraph(
            paragraphIndex = paragraphIndex,
            combinedText = sb.toString(),
            segments = segments,
        )
    }

    private fun endsWithSentenceStop(text: String): Boolean {
        val last = text.lastOrNull() ?: return true
        return last == '.' || last == '!' || last == '?' || last == '\u201D' || last == '"' || last == ';'
    }

    private fun isLikelyHeadingOrStandalone(text: String): Boolean {
        if (text.length <= 85 && !endsWithSentenceStop(text)) return true
        val letters = text.filter { it.isLetter() }
        if (letters.length in 3..60 && letters.all { it.isUpperCase() }) return true
        if (text.startsWith("•") || text.startsWith("- ") || text.startsWith("—")) return true
        return false
    }
}
