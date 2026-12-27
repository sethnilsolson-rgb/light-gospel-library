package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.db.ConferenceTalkEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.Calendar
import java.util.concurrent.atomic.AtomicInteger

@Serializable
data class RemoteConferenceResponse(
    val periods: List<RemotePeriod> = emptyList(),
)

@Serializable
data class RemotePeriod(
    val id: String = "",
    val name: String = "",
    val year: Int = 2026,
    val month: String = "",
    val sessions: List<RemoteSession> = emptyList(),
)

@Serializable
data class RemoteSession(
    val sessionName: String = "",
    val talks: List<RemoteTalk> = emptyList(),
)

@Serializable
data class RemoteTalk(
    val id: String = "",
    val title: String = "",
    val speaker: String = "",
    val speakerTitle: String = "",
    val summary: String = "",
    val paragraphs: List<String> = emptyList(),
    val content: String = "",
    val audioUrl: String = "",
)

data class ParsedSessionManifest(
    val sessionName: String,
    val talkUris: List<String>,
)

data class ConferenceSyncResult(
    val downloadedTalks: List<ConferenceTalkEntity>,
    val downloadedPeriods: List<String>,
    val hadNetworkError: Boolean,
)

object ConferenceSyncService {

    private const val CHURCH_STUDY_BASE =
        "https://www.churchofjesuschrist.org/study"

    private val SCRIPT_TAG_REGEX =
        Regex("""<script\b[^>]*>.*?</script>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val ARTICLE_TAG_REGEX =
        Regex("""<article\b[^>]*>(.*?)</article>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val BODY_BLOCK_OPEN_REGEX =
        Regex("""<div\b[^>]*class="[^"]*\bbody-block\b[^"]*"[^>]*>""", RegexOption.IGNORE_CASE)
    private val DIV_TAG_REGEX =
        Regex("""<(/?)div\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val BLOCK_TAG_REGEX =
        Regex("""<(p|h2|h3|h4|h5|h6|li)(\s[^>]*)?>(.*?)</\1>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val DATA_MARKER_REGEX = Regex("""data-marker="([^"]+)"""")
    private val BINARY_LOOKUP_MP3_REGEX =
        Regex("""https://binary-lookup\.churchofjesuschrist\.org/[^"'\\\s<>]+?\.mp3(?:\?[^"'\\\s<>]*)?""")
    private val GENERIC_MP3_REGEX =
        Regex("""https?://[^"'\\\s<>]+?\.mp3(?:\?[^"'\\\s<>]*)?""")
    private val SUP_MARKER_REGEX =
        Regex("""<sup[^>]*class="[^"]*marker[^"]*"[^>]*>.*?</sup>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val SUP_NUMBER_REGEX =
        Regex("""<sup[^>]*>\s*\d+\s*</sup>""", setOf(RegexOption.DOT_MATCHES_ALL))
    private val BR_TAG_REGEX = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val HORIZONTAL_WHITESPACE_REGEX = Regex("""[ \t]+""")
    private val NUMERIC_ENTITY_REGEX = Regex("""&#(\d+);""")
    private val HEX_ENTITY_REGEX = Regex("""&#[xX]([0-9a-fA-F]+);""")

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /**
     * Returns all conference periods (year, monthNum) from October 2026 up to the current date.
     * General Conference takes place in April (4) and October (10) each year.
     */
    fun getCandidateConferencePeriods(
        currentYear: Int = Calendar.getInstance().get(Calendar.YEAR),
        currentMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    ): List<Pair<Int, Int>> {
        val result = mutableListOf<Pair<Int, Int>>()
        var y = 2026
        var m = 10
        while (y < currentYear || (y == currentYear && m <= currentMonth)) {
            result.add(y to m)
            if (m == 4) {
                m = 10
            } else {
                y += 1
                m = 4
            }
        }
        return result
    }

    /**
     * Checks churchofjesuschrist.org for any new General Conference periods (April or October)
     * from October 2026 onward that are not already in [existingPeriodIds].
     */
    suspend fun fetchMissingConferences(
        existingPeriodIds: Set<String>,
    ): ConferenceSyncResult = withContext(Dispatchers.IO) {
        val candidates = getCandidateConferencePeriods()
            .filter { (year, month) ->
                val periodId = "$year-${"%02d".format(month)}"
                periodId !in existingPeriodIds
            }

        if (candidates.isEmpty()) {
            return@withContext ConferenceSyncResult(
                downloadedTalks = emptyList(),
                downloadedPeriods = emptyList(),
                hadNetworkError = false,
            )
        }

        val allDownloaded = mutableListOf<ConferenceTalkEntity>()
        val downloadedNames = mutableListOf<String>()
        var anyNetworkFailure = false

        for ((year, month) in candidates) {
            val result = fetchConferenceFromChurchOrg(year, month)
            result.onSuccess { talks ->
                if (talks.isNotEmpty()) {
                    allDownloaded.addAll(talks)
                    val monthName = if (month == 4) "April" else "October"
                    downloadedNames.add("$monthName $year")
                }
            }.onFailure {
                anyNetworkFailure = true
            }
        }

        ConferenceSyncResult(
            downloadedTalks = allDownloaded,
            downloadedPeriods = downloadedNames,
            hadNetworkError = anyNetworkFailure && allDownloaded.isEmpty(),
        )
    }

    /**
     * Fetches an entire General Conference (all sessions and full talk text) directly from
     * churchofjesuschrist.org's study content API.
     */
    suspend fun fetchConferenceFromChurchOrg(
        year: Int,
        monthNum: Int,
    ): Result<List<ConferenceTalkEntity>> = fetchConferenceFromChurchOrg(
        year = year,
        monthNum = monthNum,
        pageFetcher = ::fetchApiPage,
    )

    internal suspend fun fetchConferenceFromChurchOrg(
        year: Int,
        monthNum: Int,
        pageFetcher: suspend (String) -> String?,
    ): Result<List<ConferenceTalkEntity>> = withContext(Dispatchers.IO) {
        try {
            val monthStr = "%02d".format(monthNum)
            val monthName = if (monthNum == 4) "April" else "October"
            val periodId = "$year-$monthStr"
            val periodName = "$monthName $year"

            val manifestJson = pageFetcher("/general-conference/$year/$monthStr")
                ?: return@withContext Result.success(emptyList())
            val manifestBody = extractContentBody(manifestJson)
            if (manifestBody.isBlank()) {
                return@withContext Result.success(emptyList())
            }

            val sessions = parseChurchOrgManifest(manifestBody, year, monthStr)
            if (sessions.isEmpty()) {
                return@withContext Result.success(emptyList())
            }

            val semaphore = Semaphore(4)
            val entities = mutableListOf<ConferenceTalkEntity>()
            val expectedTalks = sessions.sumOf { it.talkUris.size }
            val failedTalks = AtomicInteger(0)

            sessions.forEachIndexed { sIdx, session ->
                val talkEntities = coroutineScope {
                    session.talkUris.mapIndexed { tIdx, talkUri ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                try {
                                    val talkJson = pageFetcher(talkUri) ?: return@withPermit null
                                    val talkBody = extractContentBody(talkJson)
                                    val metaTitle = extractMetaTitle(talkJson)
                                    val audioUrl = extractAudioUrl(talkJson)
                                    parseChurchOrgTalkHtml(
                                        talkUri = talkUri,
                                        htmlBody = talkBody,
                                        fallbackTitle = metaTitle,
                                        periodId = periodId,
                                        periodName = periodName,
                                        year = year,
                                        monthName = monthName,
                                        sessionName = session.sessionName,
                                        sessionOrder = sIdx,
                                        talkOrder = tIdx,
                                        audioUrl = audioUrl,
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    failedTalks.incrementAndGet()
                                    null
                                }
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                entities.addAll(talkEntities)
            }

            if (failedTalks.get() > 0) {
                return@withContext Result.failure(
                    IOException("Incomplete conference sync for $periodName (${entities.size}/$expectedTalks talks)")
                )
            }

            Result.success(entities)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun fetchStudyPage(uriPath: String, langCode: String = "eng"): String? {
        val normalizedPath = if (uriPath.startsWith("/")) uriPath else "/$uriPath"
        val fullUrl = "$CHURCH_STUDY_BASE$normalizedPath?lang=$langCode"
        var connection: HttpURLConnection? = null
        try {
            val url = URI(fullUrl).toURL()
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 20000
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36")
            }

            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return null
            }
            if (code != HttpURLConnection.HTTP_OK) {
                error("HTTP $code for $uriPath")
            }

            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection?.disconnect()
        }
    }

    private fun fetchApiPage(uriPath: String): String? = fetchStudyPage(uriPath, langCode = "eng")

    internal fun extractContentBody(rawResponse: String): String {
        val trimmed = rawResponse.trimStart()
        if (trimmed.startsWith("{")) {
            val root = json.parseToJsonElement(trimmed).jsonObject
            val content = root["content"]?.jsonObject ?: return ""
            return content["body"]?.jsonPrimitive?.content ?: ""
        }
        val withoutScripts = rawResponse.replace(SCRIPT_TAG_REGEX, "")
        ARTICLE_TAG_REGEX.find(withoutScripts)?.groupValues?.getOrNull(1)?.let { return it }
        return withoutScripts
    }

    internal fun extractMetaTitle(rawResponse: String): String {
        val trimmed = rawResponse.trimStart()
        if (trimmed.startsWith("{")) {
            val root = json.parseToJsonElement(trimmed).jsonObject
            val meta = root["meta"]?.jsonObject ?: return ""
            return meta["title"]?.jsonPrimitive?.content?.trim() ?: ""
        }
        val withoutScripts = rawResponse.replace(SCRIPT_TAG_REGEX, "")
        val h1 = Regex("""<h1[^>]*>(.*?)</h1>""", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(withoutScripts)?.groupValues?.getOrNull(1)?.let { cleanHtmlText(it) }
        if (!h1.isNullOrBlank()) return h1
        val titleTag = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(withoutScripts)?.groupValues?.getOrNull(1)?.let { cleanHtmlText(it) }
        return titleTag?.substringBefore(" | ")?.trim().orEmpty()
    }

    internal fun extractAudioUrl(rawResponse: String): String {
        val normalized = rawResponse
            .replace("\\/", "/")
            .replace("\\u002F", "/", ignoreCase = true)
        BINARY_LOOKUP_MP3_REGEX.find(normalized)?.value?.let { return it }
        GENERIC_MP3_REGEX.find(normalized)?.value?.let { return it }
        return ""
    }

    /**
     * Fetches the official MP3 audio URL for a talk in the requested [langCode] on demand.
     */
    suspend fun fetchTalkAudioUrl(
        talkId: String,
        langCode: String = "eng",
    ): String? = withContext(Dispatchers.IO) {
        val parts = talkId.split("/")
        if (parts.size != 3 || parts[0] != "gc") return@withContext null
        val periodParts = parts[1].split("-")
        if (periodParts.size != 2) return@withContext null
        val talkUri = "/general-conference/${periodParts[0]}/${periodParts[1]}/${parts[2]}"
        runCatching {
            val raw = fetchStudyPage(talkUri, langCode = langCode) ?: return@runCatching null
            extractAudioUrl(raw).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /**
     * Extracts the exact inner HTML of `<div class="...body-block...">...</div>` using balanced
     * `<div>` depth tracking so embedded `<footer>` tags inside quotes or figures can never
     * truncate the talk.
     */
    internal fun extractBalancedBodyBlock(htmlBody: String): String {
        val openMatch = BODY_BLOCK_OPEN_REGEX.find(htmlBody)
        if (openMatch != null) {
            val start = openMatch.range.last + 1
            var depth = 1
            var pos = start
            while (depth > 0) {
                val divMatch = DIV_TAG_REGEX.find(htmlBody, pos) ?: return htmlBody.substring(start)
                if (divMatch.groupValues[1] == "/") {
                    depth -= 1
                    if (depth == 0) {
                        return htmlBody.substring(start, divMatch.range.first)
                    }
                } else {
                    depth += 1
                }
                pos = divMatch.range.last + 1
            }
            return htmlBody.substring(start)
        }
        val footerIdx = htmlBody.indexOf("<footer", ignoreCase = true)
        return if (footerIdx != -1) htmlBody.substring(0, footerIdx) else htmlBody
    }

    internal fun parseChurchOrgManifest(
        manifestHtml: String,
        year: Int,
        monthStr: String,
    ): List<ParsedSessionManifest> {
        val cleanManifest = manifestHtml.replace(SCRIPT_TAG_REGEX, "")
        val sessionSplitRegex = Regex("""<li[^>]*data-content-type="general-conference-session"[^>]*>""")
        val rawChunks = sessionSplitRegex.split(cleanManifest).drop(1)

        val sessionTitleRegex = Regex(
            """<h2[^>]*>.*?<p[^>]*class="[^"]*title[^"]*"[^>]*>(.*?)</p>""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        val hrefRegex = Regex("""href="(?:/study)?(/general-conference/$year/$monthStr/[^"?#]+)""")

        val sessions = mutableListOf<ParsedSessionManifest>()

        if (rawChunks.isNotEmpty()) {
            rawChunks.forEachIndexed { idx, chunk ->
                val sessionName = sessionTitleRegex.find(chunk)
                    ?.groupValues?.getOrNull(1)
                    ?.let { cleanHtmlText(it) }
                    ?.takeIf { it.isNotBlank() }
                    ?: "Session ${idx + 1}"

                val seen = LinkedHashSet<String>()
                hrefRegex.findAll(chunk).forEach { match ->
                    val uri = match.groupValues[1]
                    val slug = uri.substringAfterLast("/")
                    if (!slug.endsWith("-session") && slug.isNotBlank()) {
                        seen.add(uri)
                    }
                }

                if (seen.isNotEmpty()) {
                    sessions.add(ParsedSessionManifest(sessionName = sessionName, talkUris = seen.toList()))
                }
            }
            if (sessions.isNotEmpty()) return sessions
        }

        // Fallback for accordion/SSR markup where sessions are separated by <h2><p class="title">...</p></h2>
        val headingMatches = sessionTitleRegex.findAll(cleanManifest).toList()
        if (headingMatches.isNotEmpty()) {
            headingMatches.forEachIndexed { idx, headingMatch ->
                val sessionName = cleanHtmlText(headingMatch.groupValues[1]).ifBlank { "Session ${idx + 1}" }
                val chunkStart = headingMatch.range.last + 1
                val chunkEnd = headingMatches.getOrNull(idx + 1)?.range?.first ?: cleanManifest.length
                val chunk = cleanManifest.substring(chunkStart, chunkEnd)
                val seen = LinkedHashSet<String>()
                hrefRegex.findAll(chunk).forEach { match ->
                    val uri = match.groupValues[1]
                    val slug = uri.substringAfterLast("/")
                    if (!slug.endsWith("-session") && slug.isNotBlank()) {
                        seen.add(uri)
                    }
                }
                if (seen.isNotEmpty()) {
                    sessions.add(ParsedSessionManifest(sessionName = sessionName, talkUris = seen.toList()))
                }
            }
        }
        return sessions
    }

    internal fun parseChurchOrgTalkHtml(
        talkUri: String,
        htmlBody: String,
        fallbackTitle: String,
        periodId: String,
        periodName: String,
        year: Int,
        monthName: String,
        sessionName: String,
        sessionOrder: Int,
        talkOrder: Int,
        audioUrl: String = "",
    ): ConferenceTalkEntity? {
        val slug = talkUri.trimEnd('/').substringAfterLast('/')
        val talkId = "gc/$periodId/$slug"

        val h1Regex = Regex("""<h1[^>]*>(.*?)</h1>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val title = h1Regex.find(htmlBody)?.groupValues?.getOrNull(1)
            ?.let { cleanHtmlText(it) }
            ?.takeIf { it.isNotBlank() }
            ?: fallbackTitle

        val authorRegex = Regex("""<p[^>]*class="[^"]*author-name[^"]*"[^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val rawSpeaker = authorRegex.find(htmlBody)?.groupValues?.getOrNull(1)?.let { cleanHtmlText(it) } ?: ""
        val speaker = rawSpeaker.replace(Regex("""^(?:By|Presented by)\s+""", RegexOption.IGNORE_CASE), "").trim()

        val roleRegex = Regex("""<p[^>]*class="[^"]*author-role[^"]*"[^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val speakerTitle = roleRegex.find(htmlBody)?.groupValues?.getOrNull(1)?.let { cleanHtmlText(it) } ?: ""

        val kickerRegex = Regex("""<p[^>]*class="[^"]*kicker[^"]*"[^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val kicker = kickerRegex.find(htmlBody)?.groupValues?.getOrNull(1)?.let { cleanHtmlText(it) } ?: ""

        val bodyHtml = extractBalancedBodyBlock(htmlBody)

        val paragraphs = mutableListOf<String>()
        val bulletUlRanges = Regex("""<ul\b[^>]*class="[^"]*\bbullet\b[^"]*"[^>]*>.*?</ul>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .findAll(bodyHtml)
            .map { it.range }
            .toList()
        fun extractBlocks(html: String) {
            BLOCK_TAG_REGEX.findAll(html).forEach { match ->
                val tag = match.groupValues[1]
                val attrs = match.groupValues[2]
                val inner = match.groupValues[3]
                if (tag == "li") {
                    val dataMarker = DATA_MARKER_REGEX.find(attrs)?.groupValues?.getOrNull(1)?.trim()
                    val isBulleted = bulletUlRanges.any { match.range.first in it }
                    val prefix = when {
                        !dataMarker.isNullOrBlank() -> "$dataMarker "
                        isBulleted -> "• "
                        else -> ""
                    }
                    if (inner.contains("<p", ignoreCase = true)) {
                        var firstInLi = true
                        BLOCK_TAG_REGEX.findAll(inner).forEach { innerMatch ->
                            val cleaned = cleanHtmlText(innerMatch.groupValues[3])
                            if (cleaned.isNotBlank()) {
                                val text = if (firstInLi &&
                                    prefix.isNotEmpty() &&
                                    !cleaned.startsWith(prefix.trim()) &&
                                    !cleaned.startsWith("•")
                                ) {
                                    "$prefix$cleaned"
                                } else {
                                    cleaned
                                }
                                paragraphs.add(text)
                                firstInLi = false
                            }
                        }
                    } else {
                        val cleaned = cleanHtmlText(inner)
                        if (cleaned.isNotBlank()) {
                            val text = if (prefix.isNotEmpty() &&
                                !cleaned.startsWith(prefix.trim()) &&
                                !cleaned.startsWith("•")
                            ) {
                                "$prefix$cleaned"
                            } else {
                                cleaned
                            }
                            paragraphs.add(text)
                        }
                    }
                    return@forEach
                }
                val cleaned = cleanHtmlText(inner)
                if (cleaned.isNotBlank()) {
                    paragraphs.add(cleaned)
                }
            }
        }
        extractBlocks(bodyHtml)

        if (title.isBlank() || paragraphs.isEmpty()) return null

        val summary = kicker.ifBlank { paragraphs.first().take(140) }
        val resolvedAudio = audioUrl.ifBlank { extractAudioUrl(htmlBody) }

        return ConferenceTalkEntity(
            talkId = talkId,
            periodId = periodId,
            periodName = periodName,
            year = year,
            month = monthName,
            sessionName = sessionName,
            sessionOrder = sessionOrder,
            talkOrder = talkOrder,
            title = title,
            speaker = speaker,
            speakerTitle = speakerTitle,
            summary = summary,
            paragraphs = paragraphs.joinToString("\n\n"),
            audioUrl = resolvedAudio,
        )
    }

    internal fun cleanHtmlText(rawHtml: String): String {
        var s = rawHtml
        // Remove footnote marker superscripts
        s = s.replace(SUP_MARKER_REGEX, "")
        s = s.replace(SUP_NUMBER_REGEX, "")
        // Replace <br> with newline
        s = s.replace(BR_TAG_REGEX, "\n")
        // Strip remaining HTML tags
        s = s.replace(HTML_TAG_REGEX, "")
        // Decode common HTML entities
        s = decodeHtmlEntities(s)
        // Normalize spaces
        s = s.replace('\u00A0', ' ').replace('\u202F', ' ')
        return s.split("\n")
            .map { it.replace(HORIZONTAL_WHITESPACE_REGEX, " ").trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .trim()
    }

    internal fun decodeHtmlEntities(input: String): String {
        var s = input
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
            .replace("&lsquo;", "‘")
            .replace("&rsquo;", "’")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "…")

        // Numeric decimal entities &#123;
        s = NUMERIC_ENTITY_REGEX.replace(s) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code > 0 && Character.isValidCodePoint(code)) {
                String(Character.toChars(code))
            } else {
                m.value
            }
        }
        // Numeric hex entities &#x1F600;
        s = HEX_ENTITY_REGEX.replace(s) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code > 0 && Character.isValidCodePoint(code)) {
                String(Character.toChars(code))
            } else {
                m.value
            }
        }
        // Decode &amp; last to avoid double-decoding escaped entities such as &amp;mdash;
        return s.replace("&amp;", "&")
    }

    fun parseConferenceJson(jsonString: String): List<ConferenceTalkEntity> {
        val response = json.decodeFromString<RemoteConferenceResponse>(jsonString)
        val entities = mutableListOf<ConferenceTalkEntity>()

        response.periods.forEach { period ->
            period.sessions.forEachIndexed { sIdx, session ->
                session.talks.forEachIndexed { tIdx, talk ->
                    val paragraphsText = if (talk.paragraphs.isNotEmpty()) {
                        talk.paragraphs.joinToString("\n\n")
                    } else {
                        talk.content
                    }

                    if (talk.id.isNotBlank() && talk.title.isNotBlank()) {
                        entities.add(
                            ConferenceTalkEntity(
                                talkId = talk.id,
                                periodId = period.id,
                                periodName = period.name,
                                year = period.year,
                                month = period.month,
                                sessionName = session.sessionName,
                                sessionOrder = sIdx,
                                talkOrder = tIdx,
                                title = talk.title,
                                speaker = talk.speaker,
                                speakerTitle = talk.speakerTitle,
                                summary = talk.summary,
                                paragraphs = paragraphsText,
                                audioUrl = talk.audioUrl,
                            )
                        )
                    }
                }
            }
        }
        return entities
    }
}
