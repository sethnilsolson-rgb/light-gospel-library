package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.db.SyncedHandbookChapterEntity
import com.thelightphone.gospellibrary.model.HandbookChapterItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI

data class HandbookSyncResult(
    val updatedChapters: List<SyncedHandbookChapterEntity>,
    val totalRemoteCount: Int,
    val hadNetworkError: Boolean,
)

/**
 * Checks churchofjesuschrist.org for updates to the General Handbook and persists
 * any newly added or revised chapters into Room for full offline reading.
 */
object HandbookSyncService {

    private const val CHURCH_API_BASE =
        "https://www.churchofjesuschrist.org/study/api/v3/language-pages/type/content?lang=eng&uri="

    private const val HANDBOOK_TOC_URI = "/manual/general-handbook"

    suspend fun fetchHandbookUpdates(
        existingChapters: List<HandbookChapterItem>,
    ): HandbookSyncResult = withContext(Dispatchers.IO) {
        val tocUris = runCatching {
            val tocJson = fetchApiPage(HANDBOOK_TOC_URI)
            val tocHtml = ConferenceSyncService.extractContentBody(tocJson)
            parseTocUris(tocHtml)
        }.getOrElse {
            return@withContext HandbookSyncResult(emptyList(), 0, hadNetworkError = true)
        }

        if (tocUris.isEmpty()) {
            return@withContext HandbookSyncResult(emptyList(), 0, hadNetworkError = false)
        }

        val existingById = existingChapters.associateBy { it.id }
        val semaphore = Semaphore(4)
        var anyFailure = false

        val fetchedAll = coroutineScope {
            tocUris.mapIndexed { order, uri ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        runCatching {
                            val pageJson = fetchApiPage(uri)
                            val htmlBody = ConferenceSyncService.extractContentBody(pageJson)
                            val metaTitle = ConferenceSyncService.extractMetaTitle(pageJson)
                            parseChapter(order, uri, metaTitle, htmlBody)
                        }.onFailure {
                            anyFailure = true
                        }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull()
        }

        val changed = fetchedAll.filter { remote ->
            val local = existingById[remote.id]
            local == null ||
                local.label != remote.label ||
                HandbookData.encodeParagraphs(local.paragraphs) != remote.paragraphsEncoded
        }

        HandbookSyncResult(
            updatedChapters = changed,
            totalRemoteCount = tocUris.size,
            hadNetworkError = anyFailure && fetchedAll.isEmpty(),
        )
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
                setRequestProperty("User-Agent", "Mozilla/5.0 (LightPhone GospelLibrary/1.5)")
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

    internal fun parseTocUris(tocHtml: String): List<String> {
        val linkRegex = Regex("""href="(/study/manual/general-handbook/[^"?#]+)[^"]*"""")
        val seen = LinkedHashSet<String>()
        for (match in linkRegex.findAll(tocHtml)) {
            val raw = match.groupValues[1].trimEnd('/')
            val uri = raw.removePrefix("/study")
            if (uri.count { it == '/' } == 3) {
                seen.add(uri)
            }
        }
        return seen.toList()
    }

    internal fun parseChapter(
        order: Int,
        uri: String,
        metaTitle: String,
        htmlBody: String,
    ): SyncedHandbookChapterEntity? {
        val slug = uri.substringAfterLast('/')
        if (slug.isBlank()) return null

        val numMatch = Regex("""^(\d+)(?:-|$)""").find(slug)
        val chNum = numMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1
        val cleanMeta = metaTitle.trim()
        val cleanTitle = if (chNum >= 0) {
            cleanMeta.replace(Regex("""^\d+\.\s*"""), "").trim().ifBlank { slug }
        } else {
            cleanMeta.ifBlank { "Summary of Recent Updates" }
        }
        val label = if (chNum >= 0) "$chNum. $cleanTitle" else cleanTitle

        val paragraphs = parseBodyParagraphs(htmlBody)
        if (paragraphs.isEmpty()) return null

        return SyncedHandbookChapterEntity(
            id = "handbook/$slug",
            slug = slug,
            uri = uri,
            orderIndex = order,
            number = chNum,
            title = cleanTitle,
            label = label,
            paragraphsEncoded = HandbookData.encodeParagraphs(paragraphs),
        )
    }

    internal fun parseBodyParagraphs(bodyHtml: String): List<String> {
        val bodyBlockRegex = Regex(
            """<div[^>]*class="[^"]*body-block[^"]*"[^>]*>(.*)""",
            setOf(RegexOption.DOT_MATCHES_ALL),
        )
        var chunk = bodyBlockRegex.find(bodyHtml)?.groupValues?.getOrNull(1) ?: bodyHtml
        chunk = chunk.replace(
            Regex("""<(script|style)[^>]*>.*?</\1>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)),
            "",
        )

        val headerRegex = Regex("""<header[^>]*>(.*?)</header>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val titleNumRegex = Regex("""<p[^>]*class="[^"]*title-number[^"]*"[^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val hTagRegex = Regex("""<h([2-6])[^>]*>(.*?)</h\1>""", setOf(RegexOption.DOT_MATCHES_ALL))
        chunk = headerRegex.replace(chunk) { hm ->
            val inner = hm.groupValues[1]
            val num = titleNumRegex.find(inner)?.groupValues?.getOrNull(1)
                ?.let { ConferenceSyncService.cleanHtmlText(it) }.orEmpty()
            val title = hTagRegex.find(inner)?.groupValues?.getOrNull(2)
                ?.let { ConferenceSyncService.cleanHtmlText(it) }.orEmpty()
            val combined = listOf(num, title).filter { it.isNotBlank() }.joinToString(" ")
            if (combined.isNotBlank()) "<p data-hdr=\"1\">$combined</p>" else ""
        }

        val tableRegex = Regex("""<table[^>]*>(.*?)</table>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val trRegex = Regex("""<tr[^>]*>(.*?)</tr>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val cellRegex = Regex("""<t[hd][^>]*>(.*?)</t[hd]>""", setOf(RegexOption.DOT_MATCHES_ALL))
        chunk = tableRegex.replace(chunk) { tm ->
            trRegex.findAll(tm.groupValues[1]).mapNotNull { tr ->
                val cells = cellRegex.findAll(tr.groupValues[1])
                    .map { ConferenceSyncService.cleanHtmlText(it.groupValues[1]) }
                    .filter { it.isNotBlank() }
                    .toList()
                if (cells.isNotEmpty()) "<p>${cells.joinToString(" • ")}</p>" else null
            }.joinToString("\n")
        }

        val liRegex = Regex("""<li[^>]*>(.*?)</li>""", setOf(RegexOption.DOT_MATCHES_ALL))
        chunk = liRegex.replace(chunk) { lm ->
            val inner = lm.groupValues[1].replace(Regex("""</p>\s*<p[^>]*>"""), " ")
            val text = ConferenceSyncService.cleanHtmlText(inner)
            if (text.isNotBlank()) "<p data-li=\"1\">• $text</p>" else ""
        }

        val blockRegex = Regex("""<(p|h2|h3|h4|h5|h6)([^>]*)>(.*?)</\1>""", setOf(RegexOption.DOT_MATCHES_ALL))
        val result = ArrayList<String>()
        for (m in blockRegex.findAll(chunk)) {
            val attrs = m.groupValues[2]
            if ("reference" in attrs || "title-number" in attrs) continue
            val text = ConferenceSyncService.cleanHtmlText(m.groupValues[3])
            if (text.isBlank()) continue
            if (result.lastOrNull() == text) continue
            result.add(text)
        }
        return result
    }
}
