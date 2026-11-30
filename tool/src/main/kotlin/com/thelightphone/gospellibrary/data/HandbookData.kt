package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.db.SyncedHandbookChapterEntity
import com.thelightphone.gospellibrary.model.ContentChapter
import com.thelightphone.gospellibrary.model.ContentType
import com.thelightphone.gospellibrary.model.ContentVerse
import com.thelightphone.gospellibrary.model.HandbookChapterItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.util.zip.GZIPInputStream

@Serializable
private data class BundledHandbookChapterJson(
    val id: String = "",
    val slug: String = "",
    val uri: String = "",
    val order: Int = 0,
    val number: Int = -1,
    val title: String = "",
    val label: String = "",
    val paragraphs: List<String> = emptyList(),
)

@Serializable
private data class BundledHandbookJson(
    val edition: String = "General Handbook",
    val chapters: List<BundledHandbookChapterJson> = emptyList(),
)

object HandbookData {

    private const val ASSET_PATH = "handbook/general-handbook.bin"
    private const val PARA_SEP = "\u001E"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Volatile
    private var bundledChapters: List<HandbookChapterItem> = emptyList()

    fun encodeParagraphs(paragraphs: List<String>): String = paragraphs.joinToString(PARA_SEP)

    fun decodeParagraphs(encoded: String): List<String> =
        encoded.split(PARA_SEP).map { it.trim() }.filter { it.isNotBlank() }

    fun ensureBundledLoaded(assetStreamProvider: ((String) -> InputStream?)?) {
        if (assetStreamProvider == null || bundledChapters.isNotEmpty()) return
        synchronized(this) {
            if (bundledChapters.isEmpty()) {
                bundledChapters = loadAsset(assetStreamProvider)
            }
        }
    }

    private fun loadAsset(assetStreamProvider: (String) -> InputStream?): List<HandbookChapterItem> {
        val rawStream = runCatching { assetStreamProvider(ASSET_PATH) }.getOrNull() ?: return emptyList()
        return runCatching {
            val text = GZIPInputStream(rawStream).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val parsed = json.decodeFromString<BundledHandbookJson>(text)
            parsed.chapters
                .filter { it.id.isNotBlank() && it.label.isNotBlank() }
                .map { c ->
                    HandbookChapterItem(
                        id = c.id,
                        slug = c.slug,
                        uri = c.uri,
                        order = c.order,
                        number = c.number,
                        title = c.title.ifBlank { c.label },
                        label = c.label,
                        paragraphs = c.paragraphs.filter { it.isNotBlank() },
                    )
                }
                .sortedBy { it.order }
        }.getOrDefault(emptyList())
    }

    fun entityToItem(entity: SyncedHandbookChapterEntity): HandbookChapterItem = HandbookChapterItem(
        id = entity.id,
        slug = entity.slug,
        uri = entity.uri,
        order = entity.orderIndex,
        number = entity.number,
        title = entity.title,
        label = entity.label,
        paragraphs = decodeParagraphs(entity.paragraphsEncoded),
    )

    fun getChapters(synced: List<SyncedHandbookChapterEntity> = emptyList()): List<HandbookChapterItem> {
        val byId = LinkedHashMap<String, HandbookChapterItem>()
        bundledChapters.forEach { byId[it.id] = it }
        synced.forEach { entity ->
            val item = entityToItem(entity)
            if (item.id.isNotBlank() && item.paragraphs.isNotEmpty()) {
                byId[item.id] = item
            }
        }
        return byId.values.sortedWith(compareBy<HandbookChapterItem> { it.order }.thenBy { it.number })
    }

    fun getChapterContent(
        contentId: String,
        synced: List<SyncedHandbookChapterEntity> = emptyList(),
    ): ContentChapter? {
        if (!contentId.startsWith("handbook/")) return null
        val list = getChapters(synced)
        val idx = list.indexOfFirst { it.id == contentId }
        if (idx < 0) return null

        val target = list[idx]
        val prev = if (idx > 0) list[idx - 1] else null
        val next = if (idx < list.lastIndex) list[idx + 1] else null

        val verses = target.paragraphs
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { ContentVerse(number = null, text = it) }

        return ContentChapter(
            id = target.id,
            type = ContentType.HANDBOOK,
            title = target.label,
            subtitle = "General Handbook",
            verses = verses,
            prevId = prev?.id,
            nextId = next?.id,
            prevLabel = prev?.label,
            nextLabel = next?.label,
        )
    }
}
