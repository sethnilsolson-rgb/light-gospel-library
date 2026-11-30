package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.model.ComeFollowMeWeek
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.util.Calendar
import java.util.Locale

data class ComeFollowMeSyncResult(
    val updatedWeeks: List<ComeFollowMeWeek>,
    val syncedYears: List<Int>,
    val hadNetworkError: Boolean,
)

/**
 * Checks churchofjesuschrist.org for Come, Follow Me schedules & lessons for the current
 * and upcoming year (following the Church's 4-year cycle: OT -> NT -> BofM -> D&C) so
 * Gospel Library stays up-to-date automatically in 2027, 2028, 2029, and beyond.
 */
object ComeFollowMeSyncService {

    private const val CHURCH_API_BASE =
        "https://www.churchofjesuschrist.org/study/api/v3/language-pages/type/content?lang=eng&uri="

    private val MONTHS = mapOf(
        "january" to 1, "february" to 2, "march" to 3, "april" to 4,
        "may" to 5, "june" to 6, "july" to 7, "august" to 8,
        "september" to 9, "october" to 10, "november" to 11, "december" to 12,
    )

    private fun manualInfoForYear(year: Int): Pair<String, String> {
        // Official 4-year Come, Follow Me cycle:
        // 2025: D&C, 2026: Old Testament, 2027: New Testament, 2028: Book of Mormon, 2029: D&C...
        return when (((year - 2026) % 4 + 4) % 4) {
            0 -> "Old Testament" to "/manual/come-follow-me-for-home-and-church-old-testament-$year"
            1 -> "New Testament" to "/manual/come-follow-me-for-home-and-church-new-testament-$year"
            2 -> "Book of Mormon" to "/manual/come-follow-me-for-home-and-church-book-of-mormon-$year"
            else -> "Doctrine and Covenants" to "/manual/come-follow-me-for-home-and-church-doctrine-and-covenants-$year"
        }
    }

    suspend fun fetchUpdates(
        existingWeeks: List<ComeFollowMeWeek>,
    ): ComeFollowMeSyncResult = withContext(Dispatchers.IO) {
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        val candidateYears = listOf(currentYear, currentYear + 1).distinct()
        val existingYearsWithFullData = existingWeeks
            .groupBy { it.year }
            .filterValues { it.size >= 50 }
            .keys

        // Always allow refreshing any year missing full data, or refresh currentYear if requested
        val targetYears = candidateYears.filter { it !in existingYearsWithFullData }
            .ifEmpty { listOf(currentYear) }

        val updated = ArrayList<ComeFollowMeWeek>()
        val syncedYears = ArrayList<Int>()
        var anyNetworkError = false
        val existingById = existingWeeks.associateBy { it.id }

        for (year in targetYears) {
            val (volumeName, tocUri) = manualInfoForYear(year)
            val tocHtml = runCatching {
                val tocJson = fetchApiPage(tocUri)
                ConferenceSyncService.extractContentBody(tocJson)
            }.getOrElse {
                anyNetworkError = true
                continue
            }

            val tocEntries = parseTocWeeklyEntries(tocHtml)
            if (tocEntries.isEmpty()) continue

            val semaphore = Semaphore(4)
            val fetched = coroutineScope {
                tocEntries.map { entry ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            runCatching {
                                val pageJson = fetchApiPage(entry.uri)
                                val htmlBody = ConferenceSyncService.extractContentBody(pageJson)
                                val metaTitle = ConferenceSyncService.extractMetaTitle(pageJson)
                                buildWeek(year, volumeName, entry, metaTitle, htmlBody)
                            }.getOrNull()
                        }
                    }
                }.awaitAll().filterNotNull()
            }

            val changed = fetched.filter { remote ->
                val local = existingById[remote.id]
                local == null || local.reading != remote.reading || local.title != remote.title || local.paragraphs != remote.paragraphs
            }
            if (changed.isNotEmpty()) {
                updated.addAll(changed)
                syncedYears.add(year)
            }
        }

        ComeFollowMeSyncResult(
            updatedWeeks = updated,
            syncedYears = syncedYears,
            hadNetworkError = anyNetworkError && updated.isEmpty(),
        )
    }

    private data class TocWeekEntry(
        val uri: String,
        val slug: String,
        val dateRange: String,
        val reading: String,
        val theme: String,
    )

    private fun parseTocWeeklyEntries(tocHtml: String): List<TocWeekEntry> {
        val anchorRegex = Regex("""<a[^>]*href="(/study/manual/[^"?#]+)[^"]*"[^>]*>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val pRegex = Regex("""<p[^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val seen = LinkedHashSet<String>()
        val entries = ArrayList<TocWeekEntry>()

        for (am in anchorRegex.findAll(tocHtml)) {
            val uri = am.groupValues[1].removePrefix("/study").trimEnd('/')
            val slug = uri.substringAfterLast('/')
            if (!slug.matches(Regex("""\d{2}""")) || slug == "00") continue
            if (!seen.add(uri)) continue

            val inner = am.groupValues[2]
            val pTags = pRegex.findAll(inner)
                .map { ConferenceSyncService.cleanHtmlText(it.groupValues[1]) }
                .filter { it.isNotBlank() }
                .toList()
            if (pTags.isEmpty()) continue

            val dateRange: String
            var reading = ""
            var theme = ""
            if (pTags.size >= 2) {
                val first = pTags[0]
                val colonIdx = first.indexOf(':')
                if (colonIdx > 0) {
                    dateRange = first.substring(0, colonIdx).trim()
                    theme = first.substring(colonIdx + 1).trim()
                } else {
                    dateRange = first
                }
                reading = pTags[1]
            } else {
                dateRange = pTags[0]
            }

            if (dateRange.isNotBlank() && reading.isNotBlank()) {
                entries.add(TocWeekEntry(uri, slug, dateRange, reading, theme))
            }
        }
        return entries
    }

    private fun buildWeek(
        year: Int,
        volumeName: String,
        entry: TocWeekEntry,
        metaTitle: String,
        htmlBody: String,
    ): ComeFollowMeWeek? {
        val (startIso, endIso) = parseDateRange(entry.dateRange, year) ?: return null
        val h1Regex = Regex("""<h1[^>]*>(.*?)</h1>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val h1Text = h1Regex.find(htmlBody)?.groupValues?.getOrNull(1)
            ?.let { ConferenceSyncService.cleanHtmlText(it) }.orEmpty()

        var theme = entry.theme
        if (theme.isBlank() && ':' in h1Text) {
            val after = h1Text.substringAfter(':').trim()
            if (after.isNotBlank() && !after.equals(entry.reading, ignoreCase = true)) {
                theme = after
            }
        }
        if (theme.isBlank() && metaTitle.isNotBlank()) {
            var t = metaTitle.trim()
            if (t.lowercase(Locale.US).startsWith(entry.dateRange.lowercase(Locale.US))) {
                t = t.substring(entry.dateRange.length).trimStart('.', ':', '\u2013', '\u2014', ' ')
            }
            if (t.lowercase(Locale.US).endsWith(entry.reading.lowercase(Locale.US))) {
                t = t.substring(0, t.length - entry.reading.length).trimEnd('.', ':', '\u2013', '\u2014', ' ')
            }
            if (t.isNotBlank() && !t.equals(entry.reading, ignoreCase = true)) {
                theme = t
            }
        }

        val paragraphs = HandbookSyncService.parseBodyParagraphs(htmlBody)
            .filterNot { it == "Open PDF" || it == "Click to see more." }

        return ComeFollowMeWeek(
            id = "cfm/$year/${entry.slug}",
            year = year,
            weekNumber = entry.slug.toIntOrNull() ?: 0,
            volume = volumeName,
            uri = entry.uri,
            dateRange = entry.dateRange,
            startDate = startIso,
            endDate = endIso,
            reading = entry.reading,
            title = theme,
            paragraphs = paragraphs,
        )
    }

    internal fun parseDateRange(dateText: String, manualYear: Int): Pair<String, String>? {
        val normalized = dateText
            .replace('\u00A0', ' ')
            .replace('\u2014', '-')
            .replace('\u2013', '-')
            .trim()
        val m = Regex("""([A-Za-z]+)\s+(\d+)\s*-\s*(?:([A-Za-z]+)\s+)?(\d+)""").find(normalized)
            ?: return null
        val sm = MONTHS[m.groupValues[1].lowercase(Locale.US)] ?: return null
        val sd = m.groupValues[2].toIntOrNull() ?: return null
        val em = if (m.groupValues[3].isNotBlank()) {
            MONTHS[m.groupValues[3].lowercase(Locale.US)] ?: return null
        } else sm
        val ed = m.groupValues[4].toIntOrNull() ?: return null

        val sy = if (sm == 12 && em == 1) manualYear - 1 else manualYear
        val start = String.format(Locale.US, "%04d-%02d-%02d", sy, sm, sd)
        val end = String.format(Locale.US, "%04d-%02d-%02d", manualYear, em, ed)
        return start to end
    }

    private fun fetchApiPage(uriPath: String): String {
        val fullUrl = "$CHURCH_API_BASE$uriPath"
        var connection: HttpURLConnection? = null
        try {
            val url = URI(fullUrl).toURL()
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 20000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Mozilla/5.0 (LightPhone GospelLibrary/1.6)")
            }
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                error("HTTP $code for $uriPath")
            }
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection?.disconnect()
        }
    }
}
