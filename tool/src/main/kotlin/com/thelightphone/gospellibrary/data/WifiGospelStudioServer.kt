package com.thelightphone.gospellibrary.data

import android.graphics.fonts.SystemFonts
import com.thelightphone.gospellibrary.db.BookmarkEntity
import com.thelightphone.gospellibrary.db.NoteEntity
import com.thelightphone.gospellibrary.model.BibleTranslation
import com.thelightphone.gospellibrary.model.ContentChapter
import com.thelightphone.gospellibrary.model.ContentType
import com.thelightphone.gospellibrary.model.DictionaryScopeHelper
import com.thelightphone.gospellibrary.model.EnglishDictionaryPack
import com.thelightphone.gospellibrary.model.GospelLanguage
import com.thelightphone.gospellibrary.model.HymnBook
import com.thelightphone.gospellibrary.model.ParagraphModeFormatter
import com.thelightphone.gospellibrary.model.WordNoteUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPOutputStream

@Serializable
private data class StudioVolumeDto(
    val id: String,
    val title: String,
    val shortTitle: String,
    val books: List<StudioBookDto>,
)

@Serializable
private data class StudioBookDto(
    val id: String,
    val volumeId: String,
    val title: String,
    val shortTitle: String,
    val chapterCount: Int,
)

@Serializable
private data class StudioTalkDto(
    val id: String,
    val title: String,
    val speaker: String,
    val session: String,
)

@Serializable
private data class StudioPeriodDto(
    val id: String,
    val name: String,
    val talks: List<StudioTalkDto>,
)

@Serializable
private data class StudioSimpleItemDto(
    val id: String,
    val title: String,
    val subtitle: String = "",
)

@Serializable
private data class StudioTranslationDto(
    val id: String,
    val badge: String,
    val name: String,
    val approxSizeMb: String = "",
)

@Serializable
private data class StudioDownloadTranslationResponseDto(
    val ok: Boolean,
    val translation: StudioTranslationDto? = null,
    val translations: List<StudioTranslationDto> = emptyList(),
    val availableTranslations: List<StudioTranslationDto> = emptyList(),
    val error: String? = null,
)

@Serializable
private data class StudioStudyScreenDto(
    val contentId: String,
    val title: String,
    val subtitle: String,
)

@Serializable
private data class StudioOverviewDto(
    val volumes: List<StudioVolumeDto>,
    val conferencePeriods: List<StudioPeriodDto>,
    val comeFollowMe: List<StudioSimpleItemDto>,
    val hymnsHomeAndChurch: List<StudioSimpleItemDto>,
    val hymnsClassic: List<StudioSimpleItemDto>,
    val handbook: List<StudioSimpleItemDto>,
    val translations: List<StudioTranslationDto>,
    val availableTranslations: List<StudioTranslationDto> = emptyList(),
    val activeTranslationId: String,
    val lastReadId: String?,
    val lastReadTitle: String?,
    val studyScreens: List<StudioStudyScreenDto>,
    val noteCount: Int,
    val bookmarkCount: Int,
    val highlightCount: Int,
)

@Serializable
private data class StudioVerseDto(
    val index: Int,
    val number: Int?,
    val text: String,
    val isHeading: Boolean,
    val highlighted: Boolean,
    val paragraphBreakBefore: Boolean,
)

@Serializable
private data class StudioAnchorDto(
    val p: Int,
    val s: Int,
    val e: Int,
)

@Serializable
private data class StudioNoteDto(
    val id: Long,
    val contentId: String,
    val bookTitle: String,
    val chapterTitle: String,
    val anchorsEncoded: String,
    val anchors: List<StudioAnchorDto>,
    val quotedText: String,
    val noteText: String,
    val scrollPermille: Int,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
private data class StudioBookmarkDto(
    val id: Long,
    val contentId: String,
    val title: String,
    val snippet: String,
    val verseNumber: Int?,
    val scrollPermille: Int,
    val createdAt: Long,
)

@Serializable
private data class StudioChapterDto(
    val id: String,
    val title: String,
    val subtitle: String,
    val type: String,
    val isBible: Boolean,
    val translationId: String,
    val prevId: String?,
    val prevLabel: String?,
    val nextId: String?,
    val nextLabel: String?,
    val bookmarked: Boolean,
    val verses: List<StudioVerseDto>,
    val notes: List<StudioNoteDto>,
)

@Serializable
private data class StudioSearchItemDto(
    val contentId: String,
    val title: String,
    val subtitle: String,
    val snippet: String,
    val badge: String,
    val topicLabel: String?,
)

@Serializable
private data class StudioSearchDto(
    val query: String,
    val matchedTopics: List<String>,
    val results: List<StudioSearchItemDto>,
)

@Serializable
private data class SaveNoteRequest(
    val id: Long? = null,
    val contentId: String,
    val bookTitle: String = "",
    val chapterTitle: String = "",
    val anchorsEncoded: String = "",
    val quotedText: String = "",
    val noteText: String = "",
    val scrollPermille: Int = 0,
)

@Serializable
private data class ToggleBookmarkRequest(
    val contentId: String,
    val title: String = "",
    val snippet: String = "",
    val verseNumber: Int? = null,
)

@Serializable
private data class ToggleHighlightRequest(
    val contentId: String,
    val verseNumber: Int,
)

@Serializable
private data class ToggleBookmarkResponse(
    val ok: Boolean,
    val bookmarked: Boolean,
    val bookmark: StudioBookmarkDto? = null,
    val removedId: Long? = null,
)

@Serializable
private data class StudioDictHitDto(
    val dictId: String,
    val shortLabel: String,
    val sourceLabel: String,
    val headword: String,
    val reading: String = "",
    val definition: String,
)

@Serializable
private data class StudioDictScopeDto(
    val volumeScopeKey: String,
    val volumeLabel: String,
    val bookScopeKey: String? = null,
    val bookLabel: String? = null,
)

@Serializable
private data class StudioDefineDto(
    val found: Boolean,
    val query: String,
    val headword: String = "",
    val reading: String = "",
    val definition: String = "",
    val sourceLabel: String = "",
    val hits: List<StudioDictHitDto> = emptyList(),
    val scope: StudioDictScopeDto,
    val dictOverrides: Map<String, String> = emptyMap(),
    val globalDictId: String = EnglishDictionaryPack.WEBSTER_1828.id,
    val installedDicts: List<String> = emptyList(),
)

@Serializable
private data class SetDictOverrideRequest(
    val scopeKey: String,
    val dictId: String? = null,
)

data class StudioFontFace(
    val index: Int,
    val file: File,
    val weight: Int,
    val italic: Boolean,
    val mimeType: String,
    val formatHint: String,
)

/**
 * Local Wi-Fi HTTP server powering the **Gospel Library Desktop Study Studio**.
 *
 * Lets Light Phone users open a clean, full-screen browser workspace on any computer on the same
 * Wi-Fi network to read scriptures & talks (with KJV/JST side-by-side comparison and split-pane
 * cross-referencing), search offline, underline exact words, write full keyboard study notes,
 * manage bookmarks, and export full study backups — all synced live to the phone's Room DB.
 */
class WifiGospelStudioServer(
    private val repository: GospelRepository?,
    private val filesDir: File,
    private val onActivity: (String) -> Unit = {},
    private val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    private val onIdleTimeout: () -> Unit = {},
    private val fontFacesProvider: () -> List<StudioFontFace> = { discoverLightSystemFonts() },
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val fontFaces: List<StudioFontFace> by lazy { fontFacesProvider() }

    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null
    private var idleWatchdogJob: Job? = null
    private val idleTriggered = AtomicBoolean(false)

    @Volatile
    private var lastActivityMs: Long = System.currentTimeMillis()

    val isRunning: Boolean
        get() = serverSocket != null && !(serverSocket?.isClosed ?: true)

    var boundPort: Int = 0
        private set

    fun touchActivity() {
        lastActivityMs = System.currentTimeMillis()
    }

    fun markPhoneForeground(inForeground: Boolean) {
        if (!inForeground || isRunning) {
            touchActivity()
        }
    }

    fun start(preferredPorts: List<Int> = listOf(8080, 8765, 8888, 0)): Result<String> = runCatching {
        stop()
        val socket = bindFirstAvailablePort(preferredPorts)
        serverSocket = socket
        boundPort = socket.localPort
        idleTriggered.set(false)
        touchActivity()

        val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = serverScope
        acceptJob = serverScope.launch {
            while (isActive && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    launch { handleClient(client) }
                } catch (_: Throwable) {
                    if (socket.isClosed) break
                }
            }
        }

        if (idleTimeoutMs > 0L) {
            idleWatchdogJob = serverScope.launch {
                val checkIntervalMs = minOf(15_000L, (idleTimeoutMs / 4L).coerceAtLeast(40L))
                while (isActive && !socket.isClosed) {
                    delay(checkIntervalMs)
                    if (System.currentTimeMillis() - lastActivityMs >= idleTimeoutMs) {
                        if (idleTriggered.compareAndSet(false, true)) {
                            onActivity("Auto-stopped after inactivity")
                            runCatching { serverSocket?.close() }
                            serverSocket = null
                            boundPort = 0
                            acceptJob?.cancel()
                            acceptJob = null
                            onIdleTimeout()
                            val oldScope = scope
                            scope = null
                            oldScope?.cancel()
                        }
                        break
                    }
                }
            }
        }

        val ip = findLocalIpv4Address() ?: "127.0.0.1"
        "http://$ip:$boundPort"
    }

    fun stop() {
        idleTriggered.set(true)
        runCatching { serverSocket?.close() }
        serverSocket = null
        idleWatchdogJob?.cancel()
        idleWatchdogJob = null
        acceptJob?.cancel()
        acceptJob = null
        scope?.cancel()
        scope = null
        boundPort = 0
    }

    private fun bindFirstAvailablePort(ports: List<Int>): ServerSocket {
        var lastError: Throwable? = null
        for (port in ports) {
            try {
                return ServerSocket(port).apply { reuseAddress = true }
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw lastError ?: IllegalStateException("Could not open local Wi-Fi port.")
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            runCatching { client.tcpNoDelay = true }
            client.soTimeout = 25_000
            val input = BufferedInputStream(client.getInputStream(), 32 * 1024)
            val output = client.getOutputStream()

            var handled = 0
            while (handled < 100) {
                val requestLine = try {
                    readAsciiLine(input)
                } catch (_: Throwable) {
                    null
                } ?: break
                if (requestLine.isBlank()) continue
                handled++
                touchActivity()
                val parts = requestLine.split(' ')
                if (parts.size < 2) break
                val method = parts[0].uppercase(Locale.US)
                val rawTarget = parts[1]
                val httpVersion = parts.getOrNull(2)?.uppercase(Locale.US) ?: "HTTP/1.1"
                val path = rawTarget.substringBefore('?')
                val query = rawTarget.substringAfter('?', "")

                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                            line.substring(colon + 1).trim()
                    }
                }
                val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                val acceptGzip = headers["accept-encoding"]?.contains("gzip", ignoreCase = true) == true
                val connHeader = headers["connection"]?.lowercase(Locale.US)
                val keepAlive = when {
                    connHeader == "close" -> false
                    httpVersion == "HTTP/1.0" -> connHeader == "keep-alive"
                    else -> true
                }

                if (method == "GET" && (path == "/" || path == "/index.html")) {
                    sendStudioHtml(output, acceptGzip, keepAlive)
                    if (!keepAlive) break
                    continue
                }
                if ((method == "GET" || method == "POST") && path == "/api/ping") {
                    if (contentLength > 0L) drainBody(input, contentLength)
                    sendJson(output, 200, """{"ok":true}""", acceptGzip = false, keepAlive = keepAlive)
                    if (!keepAlive) break
                    continue
                }
                if (method == "GET" && path == "/api/fonts.css") {
                    handleFontsCss(output, acceptGzip, keepAlive)
                    if (!keepAlive) break
                    continue
                }
                if (method == "GET" && path == "/api/font") {
                    handleFontFile(output, query, keepAlive)
                    if (!keepAlive) break
                    continue
                }
                val repo = repository
                if (repo == null && path.startsWith("/api/")) {
                    if (contentLength > 0L) drainBody(input, contentLength)
                    sendJson(output, 500, """{"ok":false,"error":"Studio repository unavailable"}""", acceptGzip, keepAlive)
                    if (!keepAlive) break
                    continue
                }

                when {
                    method == "GET" && path == "/api/overview" -> {
                        handleOverview(repo!!, output, acceptGzip, keepAlive)
                    }
                    method == "GET" && path == "/api/chapter" -> {
                        handleGetChapter(repo!!, output, query, acceptGzip, keepAlive)
                    }
                    method == "GET" && path == "/api/define" -> {
                        handleDefine(repo!!, output, query, acceptGzip, keepAlive)
                    }
                    method == "POST" && path == "/api/dict/override" -> {
                        handleSetDictOverride(repo!!, input, output, contentLength, acceptGzip, keepAlive)
                    }
                    method == "POST" && path == "/api/translations/download" -> {
                        handleDownloadTranslation(repo!!, input, output, query, contentLength, acceptGzip, keepAlive)
                    }
                    method == "GET" && path == "/api/search" -> {
                        handleSearch(repo!!, output, query, acceptGzip, keepAlive)
                    }
                    method == "GET" && path == "/api/notes" -> {
                        val notes = repo!!.getAllNotesSync().map { it.toDto() }
                        sendJson(output, 200, json.encodeToString(notes), acceptGzip, keepAlive)
                    }
                    method == "POST" && path == "/api/notes" -> {
                        handleSaveNote(repo!!, input, output, contentLength, acceptGzip, keepAlive)
                    }
                    method == "POST" && path == "/api/notes/delete" -> {
                        if (contentLength > 0L) drainBody(input, contentLength)
                        val id = parseQueryParam(query, "id")?.toLongOrNull()
                        if (id == null) {
                            sendJson(output, 400, """{"ok":false,"error":"Missing note id"}""", acceptGzip, keepAlive)
                        } else {
                            repo!!.deleteNoteById(id)
                            onActivity("Deleted study note #$id")
                            sendJson(output, 200, """{"ok":true}""", acceptGzip, keepAlive)
                        }
                    }
                    method == "GET" && path == "/api/bookmarks" -> {
                        val bms = repo!!.getAllBookmarksSync().map { it.toDto() }
                        sendJson(output, 200, json.encodeToString(bms), acceptGzip, keepAlive)
                    }
                    method == "POST" && path == "/api/bookmark/toggle" -> {
                        handleToggleBookmark(repo!!, input, output, contentLength, acceptGzip, keepAlive)
                    }
                    method == "POST" && path == "/api/bookmark/delete" -> {
                        if (contentLength > 0L) drainBody(input, contentLength)
                        val id = parseQueryParam(query, "id")?.toLongOrNull()
                        if (id == null) {
                            sendJson(output, 400, """{"ok":false,"error":"Missing bookmark id"}""", acceptGzip, keepAlive)
                        } else {
                            repo!!.deleteBookmarkById(id)
                            onActivity("Removed bookmark")
                            sendJson(output, 200, """{"ok":true}""", acceptGzip, keepAlive)
                        }
                    }
                    method == "POST" && path == "/api/highlight/toggle" -> {
                        handleToggleHighlight(repo!!, input, output, contentLength, acceptGzip, keepAlive)
                    }
                    method == "GET" && path == "/api/backup/export" -> {
                        handleExportBackup(repo!!, output)
                        break // attachment download closes cleanly
                    }
                    else -> {
                        if (contentLength > 0L) drainBody(input, contentLength)
                        sendResponse(output, 404, "text/plain; charset=utf-8", "Not found".toByteArray(Charsets.UTF_8), keepAlive = keepAlive)
                    }
                }
                if (!keepAlive) break
            }
        }
    }

    private suspend fun handleOverview(
        repository: GospelRepository,
        output: OutputStream,
        acceptGzip: Boolean,
        keepAlive: Boolean,
    ) {
        repository.refreshDownloadedBibleTranslations()
        repository.ensureConferenceAssetLoaded()
        repository.ensureHymnsLoaded()
        repository.ensureHandbookLoaded()
        repository.ensureComeFollowMeLoaded()

        val volumes = StandardWorksData.volumes.map { v ->
            StudioVolumeDto(
                id = v.id,
                title = v.title,
                shortTitle = v.shortTitle,
                books = StandardWorksData.getBooksForVolume(v.id).map { b ->
                    StudioBookDto(
                        id = b.id,
                        volumeId = b.volumeId,
                        title = b.title,
                        shortTitle = b.shortTitle,
                        chapterCount = b.chapterCount,
                    )
                },
            )
        }

        val confPeriods = repository.getConferencePeriods(GospelLanguage.ENG.code).map { p ->
            StudioPeriodDto(
                id = p.id,
                name = p.name,
                talks = p.sessions.flatMap { session ->
                    session.talks.map { t ->
                        StudioTalkDto(
                            id = t.id,
                            title = t.title,
                            speaker = t.speaker,
                            session = session.sessionName,
                        )
                    }
                },
            )
        }

        val cfm = repository.comeFollowMeWeeks.value.map { w ->
            StudioSimpleItemDto(
                id = w.id,
                title = "${w.dateRange} · ${w.reading}",
                subtitle = w.title,
            )
        }

        val hymnsHc = repository.getHymnsForBook(HymnBook.HOME_AND_CHURCH).map { h ->
            StudioSimpleItemDto(
                id = h.id,
                title = "${h.number}. ${h.title}",
                subtitle = h.topic,
            )
        }
        val hymns1985 = repository.getHymnsForBook(HymnBook.CLASSIC_1985).map { h ->
            StudioSimpleItemDto(
                id = h.id,
                title = "${h.number}. ${h.title}",
                subtitle = h.topic,
            )
        }
        val handbook = repository.getHandbookChapters().map { c ->
            StudioSimpleItemDto(
                id = c.id,
                title = c.label,
                subtitle = c.title,
            )
        }

        val (translations, availableTranslations) = collectTranslationLists(repository)

        val lastRead = repository.getLastReadSync()
        val notes = repository.getAllNotesSync()
        val bookmarks = repository.getAllBookmarksSync()
        val highlights = repository.getAllHighlightsSync()
        val screens = repository.studySession.value.screens.map { s ->
            StudioStudyScreenDto(contentId = s.contentId, title = s.title, subtitle = s.subtitle)
        }

        val dto = StudioOverviewDto(
            volumes = volumes,
            conferencePeriods = confPeriods,
            comeFollowMe = cfm,
            hymnsHomeAndChurch = hymnsHc,
            hymnsClassic = hymns1985,
            handbook = handbook,
            translations = translations,
            availableTranslations = availableTranslations,
            activeTranslationId = repository.activeBibleTranslation.value.id,
            lastReadId = lastRead?.contentId,
            lastReadTitle = lastRead?.title,
            studyScreens = screens,
            noteCount = notes.size,
            bookmarkCount = bookmarks.size,
            highlightCount = highlights.size,
        )
        sendJson(output, 200, json.encodeToString(dto), acceptGzip, keepAlive)
    }

    private fun collectTranslationLists(
        repository: GospelRepository,
    ): Pair<List<StudioTranslationDto>, List<StudioTranslationDto>> {
        // Always inspect disk directly (both server filesDir and repo filesDir) so downloaded
        // translations (ESV, NRSV, NLT, etc.) are guaranteed to appear immediately.
        val downloadedSet = (
            BibleTranslationService.getDownloadedTranslations(filesDir) +
                BibleTranslationService.getDownloadedTranslations(repository.filesDirOrNull()) +
                repository.downloadedBibleTranslations.value
            ).toSet()
        val downloaded = BibleTranslation.entries
            .filter { it in downloadedSet }
            .map { t -> StudioTranslationDto(id = t.id, badge = t.shortBadge, name = t.displayName, approxSizeMb = t.approxSizeMb) }
        val available = BibleTranslation.downloadable
            .filter { it !in downloadedSet }
            .map { t -> StudioTranslationDto(id = t.id, badge = t.shortBadge, name = t.displayName, approxSizeMb = t.approxSizeMb) }
        return downloaded to available
    }

    private suspend fun handleDownloadTranslation(
        repository: GospelRepository,
        input: BufferedInputStream,
        output: OutputStream,
        query: String,
        contentLength: Long,
        acceptGzip: Boolean,
        keepAlive: Boolean,
    ) {
        if (contentLength > 0L) drainBody(input, contentLength)
        val trId = parseQueryParam(query, "id").orEmpty().trim()
        val target = BibleTranslation.entries.firstOrNull { it.id.equals(trId, ignoreCase = true) }
        if (target == null) {
            val resp = StudioDownloadTranslationResponseDto(ok = false, error = "Unknown translation: $trId")
            sendJson(output, 400, json.encodeToString(resp), acceptGzip, keepAlive)
            return
        }
        onActivity("Downloading ${target.shortBadge} Bible…")
        val downloadRes = if (target.isBuiltIn || BibleTranslationService.isDownloaded(filesDir, target)) {
            Result.success(0)
        } else {
            val res = BibleTranslationService.downloadTranslation(filesDir, target) { _ -> }
            repository.refreshDownloadedBibleTranslations()
            res
        }
        val (downloaded, available) = collectTranslationLists(repository)
        if (downloadRes.isSuccess) {
            onActivity("${target.shortBadge} ready")
            val resp = StudioDownloadTranslationResponseDto(
                ok = true,
                translation = StudioTranslationDto(target.id, target.shortBadge, target.displayName, target.approxSizeMb),
                translations = downloaded,
                availableTranslations = available,
            )
            sendJson(output, 200, json.encodeToString(resp), acceptGzip, keepAlive)
        } else {
            val errMsg = downloadRes.exceptionOrNull()?.message ?: "Download failed"
            val resp = StudioDownloadTranslationResponseDto(
                ok = false,
                translations = downloaded,
                availableTranslations = available,
                error = errMsg,
            )
            sendJson(output, 500, json.encodeToString(resp), acceptGzip, keepAlive)
        }
    }

    private suspend fun handleGetChapter(
        repository: GospelRepository,
        output: OutputStream,
        query: String,
        acceptGzip: Boolean,
        keepAlive: Boolean,
    ) {
        val rawId = parseQueryParam(query, "id").orEmpty().ifBlank { "scripture/bofm/1-ne/1" }
        val trId = parseQueryParam(query, "translation")
        val translation = if (!trId.isNullOrBlank()) {
            BibleTranslation.fromId(trId)
        } else {
            repository.activeBibleTranslation.value
        }

        val chapter: ContentChapter = repository.getContentInLanguage(
            contentId = rawId,
            langCode = GospelLanguage.ENG.code,
            bibleTranslation = translation,
        ) ?: run {
            sendJson(output, 404, """{"ok":false,"error":"Chapter not found"}""", acceptGzip, keepAlive)
            return
        }

        val highlightedVerses = repository.getHighlightedVerseNumbersSync(chapter.id)
        val isBookmarked = repository.getBookmarksForContentSync(chapter.id).isNotEmpty()
        val chapterNotes = repository.getNotesForContentSync(chapter.id).map { it.toDto() }

        val breakVerses: Set<Int> = when {
            chapter.id.startsWith("scripture/bofm/") ->
                Bom1830ParagraphBreaks.getParagraphStartVerses(chapter.id).orEmpty()
            BibleTranslationService.isBibleContentId(chapter.id) ->
                BibleParagraphBreaks.getParagraphStartVerses(chapter.id).orEmpty()
            chapter.type == ContentType.SCRIPTURE ->
                ParagraphModeFormatter.groupVerses(chapter.verses, chapter.type)
                    .mapNotNull { it.segments.firstOrNull()?.verseNumber }
                    .toSet()
            else -> emptySet()
        }

        val verses = chapter.verses.mapIndexed { idx, v ->
            StudioVerseDto(
                index = idx,
                number = v.number,
                text = v.text,
                isHeading = v.number == null && chapter.type == ContentType.SCRIPTURE && idx == 0,
                highlighted = v.number != null && v.number in highlightedVerses,
                paragraphBreakBefore = v.number != null && v.number in breakVerses,
            )
        }

        val dto = StudioChapterDto(
            id = chapter.id,
            title = chapter.title,
            subtitle = chapter.subtitle.orEmpty(),
            type = chapter.type.name,
            isBible = BibleTranslationService.isBibleContentId(chapter.id),
            translationId = translation.id,
            prevId = chapter.prevId,
            prevLabel = chapter.prevLabel,
            nextId = chapter.nextId,
            nextLabel = chapter.nextLabel,
            bookmarked = isBookmarked,
            verses = verses,
            notes = chapterNotes,
        )
        onActivity("Opened ${chapter.title}")
        sendJson(output, 200, json.encodeToString(dto), acceptGzip, keepAlive)
    }

    private suspend fun handleDefine(
        repository: GospelRepository,
        output: OutputStream,
        query: String,
        acceptGzip: Boolean,
        keepAlive: Boolean,
    ) {
        val contentId = parseQueryParam(query, "contentId").orEmpty()
        val pidx = parseQueryParam(query, "pidx")?.toIntOrNull()
        val offset = parseQueryParam(query, "offset")?.toIntOrNull() ?: 0
        val rawWord = parseQueryParam(query, "word").orEmpty().trim()
        val vnum = parseQueryParam(query, "vnum")?.toIntOrNull()
        val trId = parseQueryParam(query, "translation")
        val translation = if (!trId.isNullOrBlank()) {
            BibleTranslation.fromId(trId)
        } else {
            repository.activeBibleTranslation.value
        }

        val chapter = if (contentId.isNotBlank()) {
            repository.getContentInLanguage(contentId, GospelLanguage.ENG.code, translation)
        } else {
            null
        }
        val verseText = if (chapter != null && pidx != null) {
            chapter.verses.getOrNull(pidx)?.text
        } else {
            null
        }
        val useVerseText = !verseText.isNullOrBlank() && offset in 0 until verseText.length
        val lookupText = when {
            useVerseText -> verseText
            rawWord.isNotBlank() -> rawWord
            else -> verseText.orEmpty()
        }
        val lookupOffset = if (useVerseText) {
            offset.coerceIn(0, (lookupText.length - 1).coerceAtLeast(0))
        } else {
            0
        }

        val counts = repository.englishDictCounts.value.ifEmpty { repository.refreshEnglishDictCounts() }
        val installedNames = EnglishDictionaryPack.entries
            .filter { pack -> if (pack.isOnline) repository.onlineEnglishDictEnabled.value else (counts[pack.id] ?: 0) > 0 }
            .map { it.displayName }

        val bookName = chapter?.let { WordNoteUtils.deriveGospelBookAndChapter(it).first }
        val scope = DictionaryScopeHelper.resolveScope(contentId, bookDisplayName = bookName)
        val scopeDto = StudioDictScopeDto(
            volumeScopeKey = scope.volumeScopeKey,
            volumeLabel = scope.volumeLabel,
            bookScopeKey = scope.bookScopeKey,
            bookLabel = scope.bookLabel,
        )

        val result = if (lookupText.isNotBlank()) {
            repository.lookupWordInLanguage(
                text = lookupText,
                charIndex = lookupOffset,
                langCode = GospelLanguage.ENG.code,
                contentId = contentId,
                verseNumber = vnum,
            )
        } else {
            null
        }

        val dto = StudioDefineDto(
            found = result != null && !result.notFound,
            query = result?.query?.ifBlank { rawWord } ?: rawWord,
            headword = result?.headword.orEmpty().ifBlank { rawWord },
            reading = result?.reading.orEmpty(),
            definition = result?.definition.orEmpty(),
            sourceLabel = result?.sourceLabel.orEmpty(),
            hits = result?.hits.orEmpty().map { h ->
                StudioDictHitDto(
                    dictId = h.dictId,
                    shortLabel = h.shortLabel,
                    sourceLabel = h.sourceLabel,
                    headword = h.headword,
                    reading = h.reading,
                    definition = h.definition,
                )
            },
            scope = scopeDto,
            dictOverrides = repository.dictOverrides.value,
            globalDictId = repository.globalEnglishDict.value.id,
            installedDicts = installedNames,
        )
        if (dto.headword.isNotBlank()) {
            onActivity("Defined “${dto.headword}”")
        }
        sendJson(output, 200, json.encodeToString(dto), acceptGzip, keepAlive)
    }

    private fun handleSetDictOverride(
        repository: GospelRepository,
        input: BufferedInputStream,
        output: OutputStream,
        contentLength: Long,
        acceptGzip: Boolean,
        keepAlive: Boolean,
    ) {
        val body = readBodyUtf8(input, contentLength) ?: run {
            sendJson(output, 400, """{"ok":false,"error":"Invalid body"}""", acceptGzip, keepAlive)
            return
        }
        val req = runCatching { json.decodeFromString<SetDictOverrideRequest>(body) }.getOrNull() ?: run {
            sendJson(output, 400, """{"ok":false,"error":"Invalid JSON"}""", acceptGzip, keepAlive)
            return
        }
        if (req.scopeKey.isBlank()) {
            sendJson(output, 400, """{"ok":false,"error":"scopeKey is required"}""", acceptGzip, keepAlive)
            return
        }
        repository.setDictOverride(req.scopeKey, req.dictId)
        sendJson(output, 200, json.encodeToString(repository.dictOverrides.value), acceptGzip, keepAlive)
    }

    private suspend fun handleSearch(
        repository: GospelRepository,
        output: OutputStream,
        query: String,
        acceptGzip: Boolean,
        keepAlive: Boolean,
    ) {
        val q = parseQueryParam(query, "q").orEmpty().trim()
        val scopeStr = parseQueryParam(query, "scope").orEmpty().uppercase(Locale.US)
        val scope = SearchScope.entries.firstOrNull { it.name == scopeStr } ?: SearchScope.ALL
        if (q.isBlank()) {
            sendJson(output, 200, json.encodeToString(StudioSearchDto(q, emptyList(), emptyList())), acceptGzip, keepAlive)
            return
        }
        val response = repository.searchGospel(q, scope)
        val dto = StudioSearchDto(
            query = response.query,
            matchedTopics = response.matchedTopics,
            results = response.results.map { r ->
                StudioSearchItemDto(
                    contentId = r.contentId,
                    title = r.title,
                    subtitle = r.subtitle,
                    snippet = r.snippet,
                    badge = r.matchKind.badge,
                    topicLabel = r.topicLabel,
                )
            },
        )
        sendJson(output, 200, json.encodeToString(dto), acceptGzip, keepAlive)
    }

    private suspend fun handleSaveNote(
        repository: GospelRepository,
        input: BufferedInputStream,
        output: OutputStream,
        contentLength: Long,
        acceptGzip: Boolean,
        keepAlive: Boolean,
    ) {
        val body = readBodyUtf8(input, contentLength) ?: run {
            sendJson(output, 400, """{"ok":false,"error":"Invalid request body"}""", acceptGzip, keepAlive)
            return
        }
        val req = runCatching { json.decodeFromString<SaveNoteRequest>(body) }.getOrNull() ?: run {
            sendJson(output, 400, """{"ok":false,"error":"Invalid JSON"}""", acceptGzip, keepAlive)
            return
        }
        if (req.contentId.isBlank()) {
            sendJson(output, 400, """{"ok":false,"error":"contentId is required"}""", acceptGzip, keepAlive)
            return
        }
        val existing = req.id?.let { id ->
            repository.getNotesForContentSync(req.contentId).firstOrNull { it.id == id }
                ?: repository.getAllNotesSync().firstOrNull { it.id == id }
        }
        val now = System.currentTimeMillis()
        val bookTitle = req.bookTitle.ifBlank { existing?.bookTitle ?: deriveBookTitle(req.contentId) }
        val chapterTitle = req.chapterTitle.ifBlank { existing?.chapterTitle ?: req.contentId }
        val entity = NoteEntity(
            id = existing?.id ?: 0L,
            contentId = req.contentId,
            bookTitle = bookTitle,
            chapterTitle = chapterTitle,
            anchorsEncoded = req.anchorsEncoded.ifBlank { existing?.anchorsEncoded.orEmpty() },
            quotedText = req.quotedText.ifBlank { existing?.quotedText.orEmpty() },
            noteText = req.noteText.trim(),
            scrollPermille = req.scrollPermille.coerceIn(0, 1000),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        val savedId = repository.saveNote(entity)
        val saved = entity.copy(id = if (savedId > 0L) savedId else entity.id)
        onActivity(if (existing == null) "Saved note on $chapterTitle" else "Updated note on $chapterTitle")
        sendJson(output, 200, json.encodeToString(saved.toDto()), acceptGzip, keepAlive)
    }

    private suspend fun handleToggleBookmark(
        repository: GospelRepository,
        input: BufferedInputStream,
        output: OutputStream,
        contentLength: Long,
        acceptGzip: Boolean,
        keepAlive: Boolean,
    ) {
        val body = readBodyUtf8(input, contentLength) ?: run {
            sendJson(output, 400, """{"ok":false,"error":"Invalid body"}""", acceptGzip, keepAlive)
            return
        }
        val req = runCatching { json.decodeFromString<ToggleBookmarkRequest>(body) }.getOrNull() ?: run {
            sendJson(output, 400, """{"ok":false,"error":"Invalid JSON"}""", acceptGzip, keepAlive)
            return
        }
        val existing = repository.getBookmarksForContentSync(req.contentId).firstOrNull {
            it.verseNumber == req.verseNumber
        }
        if (existing != null) {
            repository.deleteBookmark(existing)
            onActivity("Removed bookmark: ${existing.title}")
            sendJson(
                output,
                200,
                json.encodeToString(ToggleBookmarkResponse(ok = true, bookmarked = false, removedId = existing.id)),
                acceptGzip,
                keepAlive,
            )
        } else {
            val chapter = repository.getContent(req.contentId)
            val title = req.title.ifBlank {
                if (req.verseNumber != null && chapter != null) "${chapter.title}:${req.verseNumber}"
                else chapter?.title ?: req.contentId
            }
            val snippet = req.snippet.ifBlank {
                chapter?.verses?.firstOrNull { it.number == req.verseNumber }?.text
                    ?: chapter?.verses?.firstOrNull()?.text
                    ?: ""
            }.take(100)
            if (chapter != null && req.verseNumber == null) {
                repository.toggleChapterBookmark(chapter, isCurrentlyBookmarked = false)
            } else {
                repository.toggleScrollBookmark(
                    chapter = chapter ?: ContentChapter(
                        id = req.contentId,
                        type = ContentType.SCRIPTURE,
                        title = title,
                        subtitle = null,
                        verses = emptyList(),
                    ),
                    scrollPermille = if (req.verseNumber != null) 50 else 0,
                    visibleVerseNumber = req.verseNumber,
                    visibleSnippet = snippet,
                    matchingBookmark = null,
                )
            }
            val created = repository.getBookmarksForContentSync(req.contentId).firstOrNull()?.toDto()
            onActivity("Bookmarked $title")
            sendJson(
                output,
                200,
                json.encodeToString(ToggleBookmarkResponse(ok = true, bookmarked = true, bookmark = created)),
                acceptGzip,
                keepAlive,
            )
        }
    }

    private suspend fun handleToggleHighlight(
        repository: GospelRepository,
        input: BufferedInputStream,
        output: OutputStream,
        contentLength: Long,
        acceptGzip: Boolean,
        keepAlive: Boolean,
    ) {
        val body = readBodyUtf8(input, contentLength) ?: run {
            sendJson(output, 400, """{"ok":false,"error":"Invalid body"}""", acceptGzip, keepAlive)
            return
        }
        val req = runCatching { json.decodeFromString<ToggleHighlightRequest>(body) }.getOrNull() ?: run {
            sendJson(output, 400, """{"ok":false,"error":"Invalid JSON"}""", acceptGzip, keepAlive)
            return
        }
        val nowHighlighted = repository.toggleHighlight(req.contentId, req.verseNumber)
        onActivity(if (nowHighlighted) "Highlighted verse ${req.verseNumber}" else "Removed highlight on verse ${req.verseNumber}")
        sendJson(output, 200, """{"ok":true,"highlighted":$nowHighlighted}""", acceptGzip, keepAlive)
    }

    private suspend fun handleExportBackup(repository: GospelRepository, output: OutputStream) {
        val bookmarks = repository.getAllBookmarksSync()
        val notes = repository.getAllNotesSync()
        val highlights = repository.getAllHighlightsSync()
        val lastRead = repository.getLastReadSync()
        val settings = repository.getPortableSettingsSync()
        val zipBytes = GospelStudyBackup.exportStudyZipBytes(
            bookmarks = bookmarks,
            notes = notes,
            highlights = highlights,
            lastRead = lastRead,
            settings = settings,
            studyBooksDir = GospelStudyBackup.studyBooksDir(filesDir),
        )
        val dateStamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val fileName = "GospelLibrary-FullBackup-$dateStamp.zip"
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: application/zip\r\n")
            append("Content-Disposition: attachment; filename=\"$fileName\"\r\n")
            append("Content-Length: ${zipBytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(zipBytes)
        output.flush()
        onActivity("Exported study backup (${notes.size} notes, ${bookmarks.size} bookmarks)")
    }

    private fun deriveBookTitle(contentId: String): String {
        val parts = contentId.split("/")
        return when {
            contentId.startsWith("scripture/") && parts.size >= 3 ->
                StandardWorksData.findBook(parts[1], parts[2])?.shortTitle ?: "Scriptures"
            contentId.startsWith("gc/") -> "General Conference"
            contentId.startsWith("hymn/") -> "Hymns"
            contentId.startsWith("handbook/") -> "General Handbook"
            contentId.startsWith("cfm/") -> "Come, Follow Me"
            else -> "Gospel Library"
        }
    }

    private fun NoteEntity.toDto(): StudioNoteDto {
        val decoded = WordNoteUtils.decodeAnchors(anchorsEncoded).map {
            StudioAnchorDto(p = it.paragraphIndex, s = it.startChar, e = it.endChar)
        }
        return StudioNoteDto(
            id = id,
            contentId = contentId,
            bookTitle = bookTitle,
            chapterTitle = chapterTitle,
            anchorsEncoded = anchorsEncoded,
            anchors = decoded,
            quotedText = quotedText,
            noteText = noteText,
            scrollPermille = scrollPermille,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    }

    private fun BookmarkEntity.toDto(): StudioBookmarkDto = StudioBookmarkDto(
        id = id,
        contentId = contentId,
        title = title,
        snippet = snippet,
        verseNumber = verseNumber,
        scrollPermille = scrollPermille,
        createdAt = createdAt,
    )

    private fun readBodyUtf8(input: BufferedInputStream, contentLength: Long): String? {
        if (contentLength <= 0L || contentLength > 2 * 1024 * 1024L) return null
        val bytes = ByteArray(contentLength.toInt())
        var offset = 0
        while (offset < bytes.size) {
            val read = input.read(bytes, offset, bytes.size - offset)
            if (read == -1) break
            offset += read
        }
        return String(bytes, 0, offset, Charsets.UTF_8)
    }

    private fun drainBody(input: BufferedInputStream, contentLength: Long) {
        if (contentLength <= 0L || contentLength > 2 * 1024 * 1024L) return
        var remaining = contentLength
        val buf = ByteArray(4096)
        while (remaining > 0L) {
            val read = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (read == -1) break
            remaining -= read
        }
    }

    private fun sendStudioHtml(output: OutputStream, acceptGzip: Boolean, keepAlive: Boolean) {
        val bytes = if (acceptGzip) STUDIO_HTML_GZIP else STUDIO_HTML_BYTES
        sendPreEncodedResponse(
            output = output,
            status = 200,
            contentType = "text/html; charset=utf-8",
            body = bytes,
            isGzipped = acceptGzip,
            cacheControl = "no-store",
            keepAlive = keepAlive,
        )
    }

    private fun handleFontsCss(output: OutputStream, acceptGzip: Boolean, keepAlive: Boolean) {
        val css = buildString {
            if (fontFaces.isEmpty()) {
                append("/* Light system Akkurat font not present on this device */\n")
            } else {
                for (face in fontFaces) {
                    val styleStr = if (face.italic) "italic" else "normal"
                    append("@font-face {\n")
                    append("  font-family: 'LightAkkurat';\n")
                    append("  src: url('/api/font?i=${face.index}') format('${face.formatHint}');\n")
                    append("  font-weight: ${face.weight};\n")
                    append("  font-style: $styleStr;\n")
                    append("  font-display: swap;\n")
                    append("}\n")
                }
            }
        }
        sendResponse(
            output = output,
            status = 200,
            contentType = "text/css; charset=utf-8",
            body = css.toByteArray(Charsets.UTF_8),
            cacheControl = "public, max-age=86400",
            acceptGzip = acceptGzip,
            keepAlive = keepAlive,
        )
    }

    private fun handleFontFile(output: OutputStream, query: String, keepAlive: Boolean) {
        val idx = parseQueryParam(query, "i")?.toIntOrNull()
        val face = idx?.let { i -> fontFaces.firstOrNull { it.index == i } }
        if (face == null || !face.file.exists() || !face.file.canRead()) {
            sendResponse(output, 404, "text/plain; charset=utf-8", "Font not found".toByteArray(Charsets.UTF_8), keepAlive = keepAlive)
            return
        }
        val bytes = runCatching { face.file.readBytes() }.getOrNull()
        if (bytes == null) {
            sendResponse(output, 404, "text/plain; charset=utf-8", "Font unreadable".toByteArray(Charsets.UTF_8), keepAlive = keepAlive)
            return
        }
        sendResponse(
            output = output,
            status = 200,
            contentType = face.mimeType,
            body = bytes,
            cacheControl = "public, max-age=604800, immutable",
            acceptGzip = false,
            keepAlive = keepAlive,
        )
    }

    private fun sendJson(
        output: OutputStream,
        status: Int,
        body: String,
        acceptGzip: Boolean = false,
        keepAlive: Boolean = false,
    ) {
        sendResponse(
            output = output,
            status = status,
            contentType = "application/json; charset=utf-8",
            body = body.toByteArray(Charsets.UTF_8),
            cacheControl = "no-store",
            acceptGzip = acceptGzip,
            keepAlive = keepAlive,
        )
    }

    private fun sendResponse(
        output: OutputStream,
        status: Int,
        contentType: String,
        body: ByteArray,
        cacheControl: String = "no-store",
        acceptGzip: Boolean = false,
        keepAlive: Boolean = false,
    ) {
        val useGzip = acceptGzip && body.size >= 512
        val payload = if (useGzip) gzipBytes(body) else body
        sendPreEncodedResponse(
            output = output,
            status = status,
            contentType = contentType,
            body = payload,
            isGzipped = useGzip,
            cacheControl = cacheControl,
            keepAlive = keepAlive,
        )
    }

    private fun sendPreEncodedResponse(
        output: OutputStream,
        status: Int,
        contentType: String,
        body: ByteArray,
        isGzipped: Boolean,
        cacheControl: String,
        keepAlive: Boolean,
    ) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Internal Server Error"
        }
        val header = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            if (isGzipped) append("Content-Encoding: gzip\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: $cacheControl\r\n")
            if (keepAlive) {
                append("Connection: keep-alive\r\n")
                append("Keep-Alive: timeout=25, max=100\r\n\r\n")
            } else {
                append("Connection: close\r\n\r\n")
            }
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("ISO-8859-1")
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
            if (baos.size() > 8192) break
        }
        return baos.toString("ISO-8859-1")
    }

    private fun parseQueryParam(query: String, key: String): String? {
        if (query.isBlank()) return null
        for (pair in query.split('&')) {
            val k = pair.substringBefore('=')
            if (k == key) {
                val v = pair.substringAfter('=', "")
                return runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
            }
        }
        return null
    }

    companion object {
        const val DEFAULT_IDLE_TIMEOUT_MS: Long = 5L * 60L * 1000L

        fun discoverLightSystemFonts(): List<StudioFontFace> {
            return runCatching {
                val seen = HashSet<Pair<Int, Boolean>>()
                SystemFonts.getAvailableFonts()
                    .filter { it.file?.name?.contains("Akkurat", ignoreCase = true) == true }
                    .sortedWith(compareBy({ it.style.weight }, { it.style.slant }))
                    .mapNotNull { font ->
                        val file = font.file ?: return@mapNotNull null
                        if (!file.exists() || !file.canRead()) return@mapNotNull null
                        val weight = font.style.weight
                        val italic = font.style.slant != 0
                        if (!seen.add(weight to italic)) return@mapNotNull null
                        val ext = file.extension.lowercase(Locale.US)
                        val (mime, fmt) = when (ext) {
                            "otf" -> "font/otf" to "opentype"
                            "woff2" -> "font/woff2" to "woff2"
                            else -> "font/ttf" to "truetype"
                        }
                        Triple(file, weight to italic, mime to fmt)
                    }
                    .mapIndexed { idx, (file, stylePair, typePair) ->
                        StudioFontFace(
                            index = idx,
                            file = file,
                            weight = stylePair.first,
                            italic = stylePair.second,
                            mimeType = typePair.first,
                            formatHint = typePair.second,
                        )
                    }
            }.getOrDefault(emptyList())
        }

        fun findLocalIpv4Address(): String? {
            val candidates = mutableListOf<Pair<Int, String>>()
            val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }.getOrNull() ?: return null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val name = iface.name.lowercase(Locale.US)
                val priority = when {
                    name.startsWith("wlan") || name.startsWith("en") -> 0
                    name.startsWith("ap") || name.startsWith("swlan") -> 1
                    name.startsWith("eth") -> 2
                    else -> 3
                }
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        candidates.add(priority to (addr.hostAddress ?: continue))
                    }
                }
            }
            return candidates.minByOrNull { it.first }?.second
        }

        private fun gzipBytes(input: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(input.size / 2)
            GZIPOutputStream(out).use { gz -> gz.write(input) }
            return out.toByteArray()
        }

        private val STUDIO_HTML_BYTES: ByteArray by lazy { STUDIO_HTML.toByteArray(Charsets.UTF_8) }
        private val STUDIO_HTML_GZIP: ByteArray by lazy { gzipBytes(STUDIO_HTML_BYTES) }

        private val STUDIO_HTML: String = """
<!DOCTYPE html>
<html lang="en" data-theme="dark">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Gospel Library — Light Desktop Study Studio</title>
<link rel="stylesheet" href="/api/fonts.css">
<style>
  :root {
    --bg: #f8f7f4;
    --surface: #ffffff;
    --surface-2: #f1efe9;
    --ink: #111111;
    --ink-muted: #66635c;
    --border: #dfdcd4;
    --accent: #111111;
    --accent-fg: #ffffff;
    --ul: #111111;
    --ul-bg: rgba(17, 17, 17, 0.08);
    --ul-bg-hover: rgba(17, 17, 17, 0.16);
    --reader-size: 19px;
    --font-ui: "LightAkkurat", -apple-system, BlinkMacSystemFont, "Inter", "Segoe UI", sans-serif;
    --reader-font: var(--font-ui);
    --serif-font: Georgia, "Iowan Old Style", "Palatino Linotype", serif;
  }
  [data-theme="dark"] {
    --bg: #0e0e0e;
    --surface: #161616;
    --surface-2: #1f1f1f;
    --ink: #f2f1ed;
    --ink-muted: #9a9790;
    --border: #2c2c2c;
    --accent: #f2f1ed;
    --accent-fg: #111111;
    --ul: #f2f1ed;
    --ul-bg: rgba(242, 241, 237, 0.12);
    --ul-bg-hover: rgba(242, 241, 237, 0.22);
  }
  * { box-sizing: border-box; }
  html, body { height: 100%; margin: 0; padding: 0; background: var(--bg); color: var(--ink); font-family: var(--font-ui); -webkit-font-smoothing: antialiased; }
  button, input, textarea, select { font-family: inherit; color: inherit; }
  button { cursor: pointer; }

  .app { display: flex; flex-direction: column; height: 100vh; overflow: hidden; }

  /* Top Bar */
  .topbar {
    height: 54px; flex-shrink: 0; display: flex; align-items: center; justify-content: space-between;
    padding: 0 18px; border-bottom: 1px solid var(--border); background: var(--surface); gap: 12px;
  }
  .brand { display: flex; align-items: center; gap: 10px; min-width: 0; }
  .brand-dot { width: 10px; height: 10px; border-radius: 50%; background: var(--ink); flex-shrink: 0; }
  .brand-title { font-weight: 600; font-size: 15px; letter-spacing: -0.01em; white-space: nowrap; }
  .brand-sub { font-size: 11px; text-transform: uppercase; letter-spacing: 0.08em; color: var(--ink-muted); padding: 2px 7px; border: 1px solid var(--border); border-radius: 999px; white-space: nowrap; }
  .sync-pill { display: inline-flex; align-items: center; gap: 6px; font-size: 12px; color: var(--ink-muted); }
  .sync-led { width: 7px; height: 7px; border-radius: 50%; background: #2e9d5b; }

  .toolbar { display: flex; align-items: center; gap: 6px; flex-wrap: nowrap; }
  .btn {
    border: 1px solid var(--border); background: var(--surface); color: var(--ink);
    padding: 6px 11px; border-radius: 6px; font-size: 12.5px; font-weight: 500;
    transition: background .12s, border-color .12s; white-space: nowrap;
  }
  .btn:hover { background: var(--surface-2); border-color: var(--ink-muted); }
  .btn.active, .btn.primary { background: var(--accent); color: var(--accent-fg); border-color: var(--accent); }
  .btn.primary:hover { opacity: 0.9; }
  .btn.sm { padding: 4px 8px; font-size: 12px; }
  .select {
    border: 1px solid var(--border); background: var(--surface); color: var(--ink);
    padding: 5px 8px; border-radius: 6px; font-size: 12.5px; font-weight: 500;
  }

  /* 3-Column Studio Grid with Resizable / Collapsible Panels */
  .workspace { flex: 1; display: flex; min-height: 0; overflow: hidden; }
  body.resizing, body.resizing * { cursor: col-resize !important; user-select: none !important; }

  .resizer {
    width: 6px; margin: 0 -3px; flex-shrink: 0; cursor: col-resize; position: relative; z-index: 20;
    background: transparent;
  }
  .resizer::after {
    content: ""; position: absolute; top: 0; bottom: 0; left: 2px; width: 2px;
    background: transparent; transition: background .12s;
  }
  .resizer:hover::after, .resizer.dragging::after { background: var(--ink-muted); }

  /* Left Rail */
  .rail {
    width: 276px; min-width: 180px; max-width: 440px; flex-shrink: 0;
    border-right: 1px solid var(--border); background: var(--surface);
    display: flex; flex-direction: column; min-height: 0;
  }
  .rail.hidden { display: none !important; }
  .rail-tabs { display: grid; grid-template-columns: repeat(4, 1fr); border-bottom: 1px solid var(--border); }
  .rail-tab {
    border: none; background: transparent; padding: 11px 4px; font-size: 12px; font-weight: 500;
    color: var(--ink-muted); border-bottom: 2px solid transparent; transition: color .12s;
  }
  .rail-tab.active { color: var(--ink); border-bottom-color: var(--ink); font-weight: 600; }
  .rail-target-bar {
    display: flex; align-items: center; justify-content: space-between; gap: 8px;
    padding: 7px 12px; border-bottom: 1px solid var(--border); background: var(--surface-2);
    font-size: 11.5px; color: var(--ink-muted); flex-shrink: 0;
  }
  .rail-body { flex: 1; overflow-y: auto; padding: 12px; }

  .section-label { font-size: 10.5px; font-weight: 600; letter-spacing: 0.09em; text-transform: uppercase; color: var(--ink-muted); margin: 14px 0 6px; }
  .section-label:first-child { margin-top: 2px; }

  .tree-btn {
    width: 100%; text-align: left; border: none; background: transparent; padding: 7px 9px;
    border-radius: 6px; font-size: 13.5px; display: flex; align-items: center; justify-content: space-between;
    color: var(--ink);
  }
  .tree-btn:hover { background: var(--surface-2); }
  .tree-btn.active { background: var(--accent); color: var(--accent-fg); font-weight: 500; }
  .tree-sub { font-size: 11.5px; color: var(--ink-muted); }
  .tree-btn.active .tree-sub { color: var(--accent-fg); opacity: 0.8; }

  .chap-grid { display: grid; grid-template-columns: repeat(6, 1fr); gap: 4px; padding: 6px 4px 10px; }
  .chap-pill {
    border: 1px solid var(--border); background: var(--bg); padding: 5px 0; border-radius: 5px;
    font-size: 12px; text-align: center;
  }
  .chap-pill:hover { border-color: var(--ink); }
  .chap-pill.active { background: var(--accent); color: var(--accent-fg); border-color: var(--accent); font-weight: 600; }

  /* Search */
  .search-box { width: 100%; border: 1px solid var(--border); background: var(--bg); border-radius: 6px; padding: 8px 10px; font-size: 13.5px; outline: none; }
  .search-box:focus { border-color: var(--ink); }
  .chips { display: flex; flex-wrap: wrap; gap: 5px; margin: 8px 0 10px; }
  .chip {
    border: 1px solid var(--border); background: var(--bg); padding: 3px 8px; border-radius: 999px;
    font-size: 11.5px; color: var(--ink-muted);
  }
  .chip.active { background: var(--accent); color: var(--accent-fg); border-color: var(--accent); }
  .list-card {
    border: 1px solid var(--border); background: var(--bg); border-radius: 8px; padding: 10px 11px;
    margin-bottom: 8px; cursor: pointer; transition: border-color .12s;
  }
  .list-card:hover { border-color: var(--ink); }
  .list-card-title { font-size: 13.5px; font-weight: 600; margin-bottom: 2px; display: flex; justify-content: space-between; gap: 6px; }
  .list-card-sub { font-size: 11.5px; color: var(--ink-muted); margin-bottom: 4px; }
  .list-card-body { font-size: 12.5px; color: var(--ink); opacity: 0.88; line-height: 1.45; display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; }
  .badge { font-size: 10px; text-transform: uppercase; letter-spacing: 0.05em; padding: 1px 6px; border: 1px solid var(--border); border-radius: 4px; color: var(--ink-muted); flex-shrink: 0; }

  /* Center Reader Stage (supports single + split pane) */
  .stage { flex: 1; display: flex; min-width: 0; min-height: 0; background: var(--bg); }
  .pane { flex: 1; display: flex; flex-direction: column; min-width: 0; min-height: 0; position: relative; }
  .pane + .pane { border-left: 1px solid var(--border); }

  .pane-header {
    padding: 12px 24px; border-top: 2px solid transparent; border-bottom: 1px solid var(--border); background: var(--surface);
    display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-shrink: 0;
    transition: border-top-color .14s;
  }
  .stage.split-active .pane.pane-active .pane-header { border-top-color: var(--accent); }
  .stage.split-active .pane:not(.pane-active) .pane-header { opacity: 0.78; }
  .pane-title-wrap { min-width: 0; }
  .pane-title-row { display: flex; align-items: center; gap: 8px; min-width: 0; }
  .pane-badge {
    font-size: 10px; font-weight: 600; letter-spacing: 0.06em; text-transform: uppercase;
    padding: 2px 6px; border-radius: 4px; border: 1px solid var(--border);
    color: var(--ink-muted); background: var(--bg); flex-shrink: 0;
  }
  .pane-badge.active { background: var(--accent); color: var(--accent-fg); border-color: var(--accent); }
  .pane-title { font-size: 18px; font-weight: 600; letter-spacing: -0.015em; margin: 0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .pane-subtitle { font-size: 12.5px; color: var(--ink-muted); margin-top: 2px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .pane-actions { display: flex; align-items: center; gap: 6px; flex-shrink: 0; flex-wrap: wrap; justify-content: flex-end; }
  .tr-pills { display: inline-flex; align-items: center; gap: 3px; padding: 2px; border: 1px solid var(--border); border-radius: 6px; background: var(--bg); }
  .tr-pill {
    border: none; background: transparent; color: var(--ink-muted); font-size: 11.5px; font-weight: 600;
    padding: 3px 7px; border-radius: 4px; transition: background .1s, color .1s;
  }
  .tr-pill:hover { color: var(--ink); background: var(--surface-2); }
  .tr-pill.active { background: var(--accent); color: var(--accent-fg); }

  .reader-scroll { flex: 1; overflow-y: auto; padding: 34px 28px 96px; }
  .stage.split-active .reader-scroll { padding: 24px 20px 88px; }
  .reader-col { max-width: 680px; margin: 0 auto; font-family: var(--reader-font); font-size: var(--reader-size); line-height: 1.72; }
  .reader-col.serif { font-family: var(--serif-font); }

  .verse {
    padding: 4px 8px; margin: 0 -8px 6px; border-radius: 6px; transition: background .12s;
    position: relative;
  }
  .verse.heading { font-family: var(--font-ui); font-size: 0.78em; font-weight: 600; letter-spacing: 0.04em; text-transform: uppercase; color: var(--ink-muted); margin-top: 18px; margin-bottom: 8px; }
  .verse.para-break { margin-top: 18px; }
  .vnum {
    font-family: var(--font-ui);
    font-size: 0.68em; font-weight: 600; color: var(--ink-muted); vertical-align: super;
    margin-right: 6px; user-select: none; padding: 1px 2px;
  }
  .vtext { user-select: text; }

  /* Paragraph mode inline flow inside real paragraph blocks */
  .para-group { margin: 0; padding: 0; }
  .reader-col.para-mode .para-group { display: block; margin: 0 0 18px 0; }
  .reader-col.para-mode .para-group .verse { display: inline; padding: 2px 0; margin: 0; }
  .reader-col.para-mode .para-group .verse::after { content: " "; }

  .ul-span {
    text-decoration: underline; text-decoration-thickness: 1.8px; text-underline-offset: 3px;
    text-decoration-color: var(--ul); background: var(--ul-bg); border-radius: 2px;
    cursor: pointer; padding: 0 1px;
  }
  .ul-span:hover { background: var(--ul-bg-hover); }

  .chapter-nav {
    max-width: 680px; margin: 42px auto 0; padding-top: 22px; border-top: 1px solid var(--border);
    display: flex; justify-content: space-between; gap: 12px;
  }

  /* Right Study Notebook & Dictionary */
  .notebook {
    width: 340px; min-width: 200px; max-width: 540px; flex-shrink: 0;
    border-left: 1px solid var(--border); background: var(--surface);
    display: flex; flex-direction: column; min-height: 0;
  }
  .notebook.hidden { display: none !important; }
  .nb-head-actions { display: flex; align-items: center; gap: 5px; flex-shrink: 0; }
  .nb-head {
    padding: 13px 16px; border-bottom: 1px solid var(--border); display: flex;
    align-items: center; justify-content: space-between; gap: 8px;
  }
  .nb-title { font-size: 13px; font-weight: 600; letter-spacing: 0.02em; text-transform: uppercase; }
  .nb-body { flex: 1; overflow-y: auto; padding: 14px 16px; }

  .dict-card {
    border: 1.5px solid var(--ink); border-radius: 8px; padding: 12px 13px; background: var(--bg);
    margin-bottom: 16px;
  }
  .dict-top { display: flex; align-items: flex-start; justify-content: space-between; gap: 8px; }
  .dict-headword { font-size: 16px; font-weight: 600; letter-spacing: -0.01em; }
  .dict-reading { font-size: 12.5px; color: var(--ink-muted); margin-left: 6px; font-weight: 400; }
  .dict-source { font-size: 11px; color: var(--ink-muted); margin-top: 2px; }
  .dict-tabs { display: flex; flex-wrap: wrap; gap: 5px; margin-top: 9px; }
  .dict-tab {
    border: 1px solid var(--border); background: var(--surface); color: var(--ink);
    padding: 3px 8px; border-radius: 5px; font-size: 11.5px; font-weight: 500;
  }
  .dict-tab.active { background: var(--accent); color: var(--accent-fg); border-color: var(--accent); }
  .dict-pins { display: flex; flex-wrap: wrap; gap: 5px; margin-top: 7px; }
  .dict-pin {
    border: 1px solid var(--border); background: transparent; color: var(--ink-muted);
    padding: 2px 7px; border-radius: 4px; font-size: 11px;
  }
  .dict-pin.active { background: var(--accent); color: var(--accent-fg); border-color: var(--accent); }
  .dict-def { font-size: 13.5px; line-height: 1.58; margin-top: 10px; padding-top: 9px; border-top: 1px solid var(--border); white-space: pre-wrap; max-height: 240px; overflow-y: auto; }
  .dict-foot { display: flex; align-items: center; justify-content: space-between; gap: 6px; margin-top: 10px; padding-top: 8px; border-top: 1px solid var(--border); }

  .composer {
    border: 1px solid var(--ink); border-radius: 8px; padding: 12px; background: var(--bg);
    margin-bottom: 16px;
  }
  .composer-quote {
    font-family: var(--reader-font); font-size: 13px; font-style: italic; color: var(--ink-muted);
    border-left: 2px solid var(--ink); padding-left: 10px; margin-bottom: 10px; line-height: 1.45;
  }
  .composer textarea {
    width: 100%; min-height: 112px; resize: vertical; border: 1px solid var(--border);
    border-radius: 6px; padding: 9px 10px; background: var(--surface); font-size: 13.5px;
    line-height: 1.5; outline: none;
  }
  .composer textarea:focus { border-color: var(--ink); }
  .composer-foot { display: flex; align-items: center; justify-content: space-between; margin-top: 9px; gap: 8px; }
  .hint { font-size: 11.5px; color: var(--ink-muted); }

  .note-card {
    border: 1px solid var(--border); border-radius: 8px; padding: 12px; margin-bottom: 10px;
    background: var(--bg); transition: border-color .12s;
  }
  .note-card.active { border-color: var(--ink); }
  .note-quote {
    font-family: var(--reader-font); font-size: 13px; color: var(--ink-muted);
    border-left: 2px solid var(--ink-muted); padding-left: 9px; margin-bottom: 7px; line-height: 1.45;
  }
  .note-text { font-size: 13.5px; line-height: 1.55; white-space: pre-wrap; margin-bottom: 8px; }
  .note-meta { display: flex; align-items: center; justify-content: space-between; font-size: 11px; color: var(--ink-muted); }

  /* Floating Text Selection Popover */
  .sel-pop {
    position: fixed; z-index: 999; display: none; align-items: center; gap: 3px;
    background: var(--ink); color: var(--bg); padding: 5px 6px; border-radius: 8px;
    box-shadow: 0 10px 28px rgba(0,0,0,0.28); transform: translate(-50%, -100%);
  }
  .sel-pop button {
    border: none; background: transparent; color: inherit; font-size: 12px; font-weight: 500;
    padding: 5px 9px; border-radius: 5px; white-space: nowrap;
  }
  .sel-pop button:hover { background: rgba(255,255,255,0.16); }
  [data-theme="dark"] .sel-pop button:hover { background: rgba(0,0,0,0.16); }
  .sel-sep { width: 1px; height: 15px; background: currentColor; opacity: 0.25; margin: 0 1px; }

  /* Toast */
  .toast {
    position: fixed; bottom: 20px; left: 50%; transform: translateX(-50%);
    background: var(--ink); color: var(--bg); padding: 9px 16px; border-radius: 999px;
    font-size: 13px; font-weight: 500; opacity: 0; pointer-events: none; transition: opacity .18s;
    z-index: 1000;
  }
  .toast.show { opacity: 1; }

  .empty-state { text-align: center; padding: 36px 14px; color: var(--ink-muted); font-size: 13px; line-height: 1.55; }
  @media (max-width: 1100px) {
    .rail { width: 240px; }
    .notebook { width: 300px; }
  }
</style>
</head>
<body>
<div class="app">
  <header class="topbar">
    <div class="brand">
      <div class="brand-dot"></div>
      <div class="brand-title">Gospel Library</div>
      <div class="brand-sub">Desktop Study Studio</div>
      <span class="sync-pill" id="syncPill" title="Connected to your Light Phone over local Wi-Fi"><span class="sync-led" id="syncLed"></span><span id="syncText">Live on Light Phone</span></span>
    </div>
    <div class="toolbar">
      <button id="btnToggleRail" class="btn sm active" title="Show or hide Library sidebar (shortcut: [)">Library</button>
      <select id="trSelect" class="select" title="Bible Translation (or download more to your Light Phone)" style="display:none"></select>
      <button id="btnSplit" class="btn" title="Compare Bible translations or cross-reference two chapters side by side">Split View</button>
      <button id="btnPara" class="btn" title="Toggle Paragraph Mode vs Verse Mode">Paragraphs</button>
      <button id="btnFontDec" class="btn sm" title="Smaller text">A−</button>
      <button id="btnFontInc" class="btn sm" title="Larger text">A+</button>
      <button id="btnSerif" class="btn sm" title="Toggle Light Font / Serif">Font: Light</button>
      <button id="btnTheme" class="btn sm" title="Toggle Dark / Light">Light</button>
      <button id="btnToggleNotes" class="btn sm active" title="Show or hide Notes panel (shortcut: ])">Notes</button>
      <a class="btn" href="/api/backup/export" style="text-decoration:none">Export ZIP</a>
    </div>
  </header>

  <div class="workspace">
    <!-- LEFT RAIL -->
    <aside class="rail" id="railPanel">
      <div class="rail-tabs">
        <button class="rail-tab active" data-tab="library">Library</button>
        <button class="rail-tab" data-tab="search">Search</button>
        <button class="rail-tab" data-tab="notes">Notes</button>
        <button class="rail-tab" data-tab="bookmarks">Saved</button>
      </div>
      <div id="railTargetBar" class="rail-target-bar" style="display:none">
        <span>Navigating</span>
        <div class="tr-pills">
          <button id="btnTargetMain" class="tr-pill active" type="button" title="Navigate Left pane">Left</button>
          <button id="btnTargetSplit" class="tr-pill" type="button" title="Navigate Right pane">Right</button>
        </div>
      </div>
      <div id="railBody" class="rail-body"></div>
    </aside>
    <div id="resizerRail" class="resizer" title="Drag to resize Library (double-click to reset)"></div>

    <!-- CENTER READING STAGE -->
    <main class="stage" id="stageArea">
      <section class="pane" id="paneMain">
        <div class="pane-header">
          <div class="pane-title-wrap">
            <div class="pane-title-row">
              <span id="mainPaneBadge" class="pane-badge active" style="display:none">Left</span>
              <h1 id="mainTitle" class="pane-title">Loading…</h1>
            </div>
            <div id="mainSub" class="pane-subtitle"></div>
          </div>
          <div class="pane-actions">
            <div id="mainTrPills" class="tr-pills" style="display:none"></div>
            <button id="btnCompareAlt" class="btn sm" style="display:none" title="Open another downloaded translation side by side">Compare</button>
            <button id="btnBookmark" class="btn sm">Bookmark</button>
            <button id="btnPrev" class="btn sm">← Prev</button>
            <button id="btnNext" class="btn sm">Next →</button>
          </div>
        </div>
        <div id="mainScroll" class="reader-scroll">
          <div id="mainContent" class="reader-col"></div>
        </div>
      </section>

      <div id="resizerSplit" class="resizer" style="display:none" title="Drag to resize split panes (double-click to reset)"></div>

      <section class="pane" id="paneSplit" style="display:none">
        <div class="pane-header">
          <div class="pane-title-wrap">
            <div class="pane-title-row">
              <span id="splitPaneBadge" class="pane-badge" style="display:none">Right</span>
              <h1 id="splitTitle" class="pane-title">Side-by-Side Study</h1>
            </div>
            <div id="splitSub" class="pane-subtitle">Click this side to navigate it from Library, Search, or arrow keys</div>
          </div>
          <div class="pane-actions">
            <select id="splitTrSelect" class="select" style="display:none"></select>
            <button id="btnSplitPrev" class="btn sm" disabled>← Prev</button>
            <button id="btnSplitNext" class="btn sm" disabled>Next →</button>
            <button id="btnCloseSplit" class="btn sm">Close</button>
          </div>
        </div>
        <div id="splitScroll" class="reader-scroll">
          <div id="splitContent" class="reader-col"></div>
        </div>
      </section>
    </main>

    <div id="resizerNotebook" class="resizer" title="Drag to resize Notes (double-click to reset)"></div>

    <!-- RIGHT STUDY NOTEBOOK & DICTIONARY -->
    <aside class="notebook" id="notebookPanel">
      <div class="nb-head">
        <div class="nb-title" id="nbHeading">Chapter Notes</div>
        <div class="nb-head-actions">
          <button id="btnNewNote" class="btn sm primary">+ Note</button>
          <button id="btnHideNotes" class="btn sm" title="Hide Notes panel (shortcut: ])">Hide</button>
        </div>
      </div>
      <div id="nbBody" class="nb-body"></div>
    </aside>
  </div>
</div>

<div id="selPop" class="sel-pop">
  <button id="popDefine" title="Define using downloaded dictionaries on your Light Phone (shortcut: D)">Define</button>
  <span class="sel-sep" id="popSep"></span>
  <button id="popNote">Underline &amp; Note</button>
  <button id="popUnderline">Underline</button>
  <button id="popCopy">Copy</button>
</div>
<div id="toast" class="toast"></div>

<script>
const state = {
  overview: null,
  activeTab: 'library',
  expandedVol: 'bofm',
  expandedBook: null,
  expandedSection: 'standard',
  chapter: null,
  splitChapter: null,
  splitOpen: false,
  activePane: 'main', // 'main' | 'split'
  translationId: 'kjv',
  splitTranslationId: 'jst',
  allNotes: [],
  allBookmarks: [],
  searchQuery: '',
  searchScope: 'ALL',
  searchData: null,
  noteFilter: '',
  composer: null,
  activeNoteId: null,
  dictLookup: null, // { loading, word, data, activeHitIdx, selection }
  paraMode: false,
  serifFont: false,
  fontSize: 19,
  theme: 'dark',
  pendingSelection: null,
};

const chapterCache = new Map();
const defineCache = new Map();

const $ = id => document.getElementById(id);

function setSyncStatus(connected) {
  const led = $('syncLed');
  const txt = $('syncText');
  if (!led || !txt) return;
  led.style.background = connected ? '#2e9d5b' : '#b5523b';
  txt.textContent = connected ? 'Live on Light Phone' : 'Paused on Phone (tap Start)';
}

function esc(s) {
  return (s || '').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');
}

function toast(msg) {
  const el = $('toast');
  el.textContent = msg;
  el.classList.add('show');
  clearTimeout(toast._t);
  toast._t = setTimeout(() => el.classList.remove('show'), 2300);
}

function fmtDate(ms) {
  if (!ms) return '';
  return new Date(ms).toLocaleDateString(undefined, { month: 'short', day: 'numeric', year: 'numeric' });
}

async function api(url, opts) {
  try {
    const res = await fetch(url, opts);
    if (!res.ok) throw new Error(await res.text());
    setSyncStatus(true);
    return res.json();
  } catch (e) {
    setSyncStatus(false);
    throw e;
  }
}

function cacheKey(contentId, trId) {
  return contentId + '|' + (trId || 'kjv');
}

function syncCachedChapterNotes(contentId, updater) {
  chapterCache.forEach((ch, key) => {
    if (ch && ch.id === contentId) {
      ch.notes = updater(ch.notes || []);
    }
  });
  if (state.chapter && state.chapter.id === contentId) {
    state.chapter.notes = updater(state.chapter.notes || []);
  }
  if (state.splitChapter && state.splitChapter.id === contentId) {
    state.splitChapter.notes = updater(state.splitChapter.notes || []);
  }
}

function syncCachedChapterBookmark(contentId, bookmarked) {
  chapterCache.forEach(ch => {
    if (ch && ch.id === contentId) ch.bookmarked = bookmarked;
  });
  if (state.chapter && state.chapter.id === contentId) state.chapter.bookmarked = bookmarked;
  if (state.splitChapter && state.splitChapter.id === contentId) state.splitChapter.bookmarked = bookmarked;
}

function preferredCompareTranslation(currentTrId) {
  const trs = (state.overview && state.overview.translations) || [];
  // Prefer a downloaded modern translation (like ESV) over JST when reading KJV; otherwise JST/KJV
  const downloadedModern = trs.find(t => t.id !== currentTrId && t.id !== 'kjv' && t.id !== 'jst');
  if (downloadedModern) return downloadedModern;
  const fallback = trs.find(t => t.id !== currentTrId);
  return fallback || { id: currentTrId === 'jst' ? 'kjv' : 'jst', badge: currentTrId === 'jst' ? 'KJV' : 'JST' };
}

async function boot() {
  try {
    const [ov, notes, bms] = await Promise.all([
      api('/api/overview'),
      api('/api/notes'),
      api('/api/bookmarks'),
    ]);
    state.overview = ov;
    state.allNotes = notes;
    state.allBookmarks = bms;
    state.translationId = ov.activeTranslationId || 'kjv';
    state.splitTranslationId = preferredCompareTranslation(state.translationId).id;
    populateTranslationSelects();
    renderRail();
    const initialId = ov.lastReadId || (ov.studyScreens[0] && ov.studyScreens[0].contentId) || 'scripture/bofm/1-ne/1';
    await openChapter(initialId, false, { preserveScroll: false });
  } catch (e) {
    $('mainTitle').textContent = 'Connection Lost';
    $('mainContent').innerHTML = '<div class="empty-state">Make sure Gospel Library Desktop Study Studio is active on your Light Phone.</div>';
  }
}

function populateTranslationSelects() {
  const trs = (state.overview && state.overview.translations) || [];
  const avail = (state.overview && state.overview.availableTranslations) || [];
  ['trSelect', 'splitTrSelect'].forEach((id, idx) => {
    const sel = $(id);
    let html = trs.map(t => '<option value="' + esc(t.id) + '">' + esc(t.badge + ' · ' + t.name) + '</option>').join('');
    if (avail.length) {
      html += '<optgroup label="Download to Light Phone">'
        + avail.map(t => '<option value="dl:' + esc(t.id) + '">+ Download ' + esc(t.badge + ' · ' + t.name + (t.approxSizeMb ? ' (' + t.approxSizeMb + ')' : '')) + '</option>').join('')
        + '</optgroup>';
    }
    sel.innerHTML = html;
    sel.value = idx === 0 ? state.translationId : state.splitTranslationId;
  });
}

async function downloadAndSelectTranslation(trId, inSplit) {
  const avail = (state.overview && state.overview.availableTranslations) || [];
  const meta = avail.find(t => t.id === trId);
  const label = meta ? meta.badge : trId.toUpperCase();
  toast('Downloading ' + label + ' to Light Phone…');
  try {
    const res = await api('/api/translations/download?id=' + encodeURIComponent(trId), { method: 'POST' });
    if (res && res.ok) {
      if (state.overview) {
        state.overview.translations = res.translations || state.overview.translations;
        state.overview.availableTranslations = res.availableTranslations || [];
      }
      if (inSplit) {
        state.splitTranslationId = trId;
      } else {
        state.translationId = trId;
      }
      populateTranslationSelects();
      toast(label + ' downloaded & ready');
      if (inSplit && state.splitChapter) {
        openChapter(state.splitChapter.id, true, { preserveScroll: true, forceRefresh: true });
      } else if (!inSplit && state.chapter) {
        openChapter(state.chapter.id, false, { preserveScroll: true, keepComposer: true, forceRefresh: true });
      }
    } else {
      populateTranslationSelects();
      toast((res && res.error) || ('Could not download ' + label));
    }
  } catch (e) {
    populateTranslationSelects();
    toast('Download failed — check phone Wi-Fi');
  }
}

function renderMainTranslationPills(ch) {
  const wrap = $('mainTrPills');
  const trs = (state.overview && state.overview.translations) || [];
  if (!ch.isBible || trs.length <= 1) {
    wrap.style.display = 'none';
    return;
  }
  wrap.style.display = 'inline-flex';
  wrap.innerHTML = trs.map(t =>
    '<button class="tr-pill' + (t.id === ch.translationId ? ' active' : '') + '" data-tr="' + esc(t.id) + '" title="' + esc(t.name) + '">' + esc(t.badge) + '</button>'
  ).join('');
  wrap.querySelectorAll('[data-tr]').forEach(btn => {
    btn.onclick = () => {
      const nextTr = btn.dataset.tr;
      if (nextTr === state.translationId) return;
      state.translationId = nextTr;
      $('trSelect').value = nextTr;
      openChapter(state.chapter.id, false, { preserveScroll: true, keepComposer: true });
    };
  });
}

async function fetchChapterCached(contentId, trId, forceRefresh) {
  const key = cacheKey(contentId, trId);
  if (!forceRefresh && chapterCache.has(key)) {
    return chapterCache.get(key);
  }
  const ch = await api('/api/chapter?id=' + encodeURIComponent(contentId) + '&translation=' + encodeURIComponent(trId));
  // Keep cache bounded
  if (chapterCache.size > 48) {
    const firstKey = chapterCache.keys().next().value;
    if (firstKey) chapterCache.delete(firstKey);
  }
  chapterCache.set(key, ch);
  return ch;
}

function prefetchNextChapter(ch, trId) {
  if (!ch || !ch.nextId || document.hidden) return;
  const key = cacheKey(ch.nextId, trId);
  if (chapterCache.has(key)) return;
  clearTimeout(prefetchNextChapter._t);
  prefetchNextChapter._t = setTimeout(() => {
    fetchChapterCached(ch.nextId, trId, false).catch(() => {});
  }, 450);
}

function isRightActive() {
  return !!(state.splitOpen && state.activePane === 'split');
}

function resolveTargetSplit(shiftKey) {
  if (!state.splitOpen) return !!shiftKey;
  return shiftKey ? !isRightActive() : isRightActive();
}

function updateActivePaneUi() {
  const splitOn = !!state.splitOpen;
  const rightActive = isRightActive();
  $('paneMain').classList.toggle('pane-active', splitOn && !rightActive);
  $('paneSplit').classList.toggle('pane-active', rightActive);
  const mainBadge = $('mainPaneBadge');
  const splitBadge = $('splitPaneBadge');
  if (mainBadge) {
    mainBadge.style.display = splitOn ? 'inline-block' : 'none';
    mainBadge.classList.toggle('active', !rightActive);
  }
  if (splitBadge) {
    splitBadge.style.display = splitOn ? 'inline-block' : 'none';
    splitBadge.classList.toggle('active', rightActive);
  }
  const bar = $('railTargetBar');
  if (bar) {
    bar.style.display = splitOn ? 'flex' : 'none';
    $('btnTargetMain').classList.toggle('active', !rightActive);
    $('btnTargetSplit').classList.toggle('active', rightActive);
  }
}

function setActivePane(pane) {
  const next = (pane === 'split' && state.splitOpen) ? 'split' : 'main';
  const changed = state.activePane !== next;
  state.activePane = next;
  updateActivePaneUi();
  if (changed && state.activeTab === 'library') {
    renderRail();
  }
}

async function openChapter(contentId, inSplit, opts) {
  const o = opts || {};
  const tr = inSplit ? state.splitTranslationId : state.translationId;
  const sameChapter = inSplit
    ? !!(state.splitChapter && state.splitChapter.id === contentId)
    : !!(state.chapter && state.chapter.id === contentId);
  const preserveScroll = o.preserveScroll != null ? o.preserveScroll : sameChapter;
  const scrollEl = inSplit ? $('splitScroll') : $('mainScroll');
  const savedScroll = preserveScroll ? scrollEl.scrollTop : 0;

  const ch = await fetchChapterCached(contentId, tr, !!o.forceRefresh);
  if (inSplit) {
    state.splitChapter = ch;
    state.splitOpen = true;
    $('paneSplit').style.display = 'flex';
    $('resizerSplit').style.display = 'block';
    $('stageArea').classList.add('split-active');
    $('btnSplit').classList.add('active');
    updateActivePaneUi();
    renderPane(ch, true, preserveScroll ? savedScroll : 0);
    prefetchNextChapter(ch, tr);
  } else {
    state.chapter = ch;
    if (!sameChapter && !o.keepComposer) {
      state.composer = null;
      state.activeNoteId = null;
    }
    renderPane(ch, false, preserveScroll ? savedScroll : 0);
    renderNotebook();
    prefetchNextChapter(ch, tr);
  }
  if (state.activeTab === 'library') renderRail();
}

function renderVerseWithAnchors(text, verseIndex, notes) {
  const ranges = [];
  notes.forEach(n => {
    (n.anchors || []).forEach(a => {
      if (a.p === verseIndex && a.e > a.s) {
        ranges.push({ s: Math.max(0, a.s), e: Math.min(text.length, a.e), noteId: n.id });
      }
    });
  });
  if (!ranges.length) return esc(text);
  ranges.sort((a, b) => a.s - b.s);
  let out = '', cur = 0;
  for (const r of ranges) {
    if (r.e <= cur) continue;
    const s = Math.max(r.s, cur);
    if (s > cur) out += esc(text.slice(cur, s));
    out += '<span class="ul-span" data-note-id="' + r.noteId + '">' + esc(text.slice(s, r.e)) + '</span>';
    cur = r.e;
  }
  if (cur < text.length) out += esc(text.slice(cur));
  return out;
}

function renderPane(ch, isSplit, restoreScrollTop) {
  const titleEl = isSplit ? $('splitTitle') : $('mainTitle');
  const subEl = isSplit ? $('splitSub') : $('mainSub');
  const colEl = isSplit ? $('splitContent') : $('mainContent');
  const scrollEl = isSplit ? $('splitScroll') : $('mainScroll');
  const targetScroll = restoreScrollTop != null ? restoreScrollTop : scrollEl.scrollTop;

  titleEl.textContent = ch.title;
  subEl.textContent = ch.subtitle || '';
  colEl.className = 'reader-col' + (state.paraMode ? ' para-mode' : '') + (state.serifFont ? ' serif' : '');

  if (!isSplit) {
    $('trSelect').style.display = ch.isBible ? 'inline-block' : 'none';
    $('trSelect').value = ch.translationId;
    renderMainTranslationPills(ch);
    const cmpBtn = $('btnCompareAlt');
    if (ch.isBible) {
      const alt = preferredCompareTranslation(ch.translationId);
      cmpBtn.style.display = 'inline-block';
      cmpBtn.textContent = 'Compare ' + alt.badge;
      cmpBtn.dataset.altTr = alt.id;
    } else {
      cmpBtn.style.display = 'none';
    }
    $('btnBookmark').classList.toggle('active', !!ch.bookmarked);
    $('btnBookmark').textContent = ch.bookmarked ? 'Bookmarked ★' : 'Bookmark';
    $('btnPrev').disabled = !ch.prevId;
    $('btnNext').disabled = !ch.nextId;
  } else {
    $('splitTrSelect').style.display = ch.isBible ? 'inline-block' : 'none';
    $('splitTrSelect').value = ch.translationId;
    $('btnSplitPrev').disabled = !ch.prevId;
    $('btnSplitNext').disabled = !ch.nextId;
  }

  let html = '';
  let inParaGroup = false;
  ch.verses.forEach(v => {
    const numHtml = v.number != null ? '<span class="vnum" data-vnum="' + v.number + '">' + v.number + '</span>' : '';
    const bodyHtml = renderVerseWithAnchors(v.text, v.index, ch.notes || []);
    if (v.isHeading) {
      if (inParaGroup) { html += '</div>'; inParaGroup = false; }
      html += '<div class="verse heading" data-pidx="' + v.index + '" data-vnum="">'
        + numHtml + '<span class="vtext">' + bodyHtml + '</span></div>';
      return;
    }
    if (!inParaGroup || v.paragraphBreakBefore) {
      if (inParaGroup) html += '</div>';
      html += '<div class="para-group">';
      inParaGroup = true;
    }
    const cls = ['verse'];
    if (v.paragraphBreakBefore) cls.push('para-break');
    html += '<div class="' + cls.join(' ') + '" data-pidx="' + v.index + '" data-vnum="' + (v.number != null ? v.number : '') + '">'
      + numHtml + '<span class="vtext">' + bodyHtml + '</span></div>';
  });
  if (inParaGroup) html += '</div>';

  const prevFootId = isSplit ? 'navSplitPrevFoot' : 'navPrevFoot';
  const nextFootId = isSplit ? 'navSplitNextFoot' : 'navNextFoot';
  html += '<div class="chapter-nav">';
  html += ch.prevId ? '<button class="btn" id="' + prevFootId + '">← ' + esc(ch.prevLabel || 'Previous') + '</button>' : '<span></span>';
  html += ch.nextId ? '<button class="btn" id="' + nextFootId + '">' + esc(ch.nextLabel || 'Next') + ' →</button>' : '<span></span>';
  html += '</div>';

  colEl.innerHTML = html;
  scrollEl.scrollTop = targetScroll;
  requestAnimationFrame(() => { scrollEl.scrollTop = targetScroll; });

  if ($(prevFootId)) $(prevFootId).onclick = () => openChapter(ch.prevId, isSplit, { preserveScroll: false });
  if ($(nextFootId)) $(nextFootId).onclick = () => openChapter(ch.nextId, isSplit, { preserveScroll: false });

  colEl.querySelectorAll('.ul-span').forEach(sp => {
    sp.onclick = e => {
      e.stopPropagation();
      const nid = Number(sp.dataset.noteId);
      state.activeNoteId = nid;
      ensureNotesVisible();
      renderNotebook();
      const card = document.querySelector('.note-card[data-id="' + nid + '"]');
      if (card) card.scrollIntoView({ behavior: 'smooth', block: 'center' });
    };
  });
}

function renderRail() {
  const body = $('railBody');
  const ov = state.overview;
  if (!ov) return;

  if (state.activeTab === 'library') {
    const activeCh = isRightActive() ? state.splitChapter : state.chapter;
    let html = '';
    if (ov.studyScreens && ov.studyScreens.length) {
      html += '<div class="section-label">Open on Light Phone</div>';
      ov.studyScreens.forEach(s => {
        const active = activeCh && activeCh.id === s.contentId;
        html += '<button class="tree-btn' + (active ? ' active' : '') + '" data-open="' + esc(s.contentId) + '"><span>' + esc(s.title) + '</span><span class="tree-sub">' + esc(s.subtitle) + '</span></button>';
      });
    }

    html += '<div class="section-label">Standard Works</div>';
    ov.volumes.forEach(vol => {
      const open = state.expandedVol === vol.id;
      html += '<button class="tree-btn" data-vol="' + esc(vol.id) + '"><span>' + esc(vol.shortTitle) + '</span><span class="tree-sub">' + (open ? '▾' : '▸') + '</span></button>';
      if (open) {
        vol.books.forEach(b => {
          const bKey = vol.id + '/' + b.id;
          const bOpen = state.expandedBook === bKey;
          html += '<button class="tree-btn" style="padding-left:20px" data-book="' + esc(bKey) + '"><span>' + esc(b.shortTitle) + '</span><span class="tree-sub">' + b.chapterCount + '</span></button>';
          if (bOpen) {
            html += '<div class="chap-grid">';
            for (let c = 1; c <= b.chapterCount; c++) {
              const cid = 'scripture/' + vol.id + '/' + b.id + '/' + c;
              const act = activeCh && activeCh.id === cid;
              html += '<button class="chap-pill' + (act ? ' active' : '') + '" data-open="' + esc(cid) + '">' + c + '</button>';
            }
            html += '</div>';
          }
        });
      }
    });

    if (ov.comeFollowMe.length) {
      const open = state.expandedSection === 'cfm';
      html += '<div class="section-label">Study &amp; Church</div>';
      html += '<button class="tree-btn" data-sec="cfm"><span>Come, Follow Me</span><span class="tree-sub">' + ov.comeFollowMe.length + '</span></button>';
      if (open) {
        ov.comeFollowMe.slice(0, 60).forEach(w => {
          html += '<button class="tree-btn" style="padding-left:18px;font-size:12.5px" data-open="' + esc(w.id) + '"><span>' + esc(w.title) + '</span></button>';
        });
      }
    }

    if (ov.conferencePeriods.length) {
      const open = state.expandedSection === 'gc';
      html += '<button class="tree-btn" data-sec="gc"><span>General Conference</span><span class="tree-sub">' + ov.conferencePeriods.length + '</span></button>';
      if (open) {
        ov.conferencePeriods.forEach(p => {
          html += '<div class="section-label" style="padding-left:14px">' + esc(p.name) + '</div>';
          p.talks.forEach(t => {
            html += '<button class="tree-btn" style="padding-left:18px;font-size:12.5px" data-open="' + esc(t.id) + '"><span>' + esc(t.title) + '</span></button>';
          });
        });
      }
    }

    if (ov.handbook.length) {
      const open = state.expandedSection === 'handbook';
      html += '<button class="tree-btn" data-sec="handbook"><span>General Handbook</span><span class="tree-sub">' + ov.handbook.length + '</span></button>';
      if (open) {
        ov.handbook.forEach(h => {
          html += '<button class="tree-btn" style="padding-left:18px;font-size:12.5px" data-open="' + esc(h.id) + '"><span>' + esc(h.title) + '</span></button>';
        });
      }
    }

    if (ov.hymnsHomeAndChurch.length) {
      const open = state.expandedSection === 'hymns';
      html += '<button class="tree-btn" data-sec="hymns"><span>Hymns—Home &amp; Church</span><span class="tree-sub">' + ov.hymnsHomeAndChurch.length + '</span></button>';
      if (open) {
        ov.hymnsHomeAndChurch.forEach(h => {
          html += '<button class="tree-btn" style="padding-left:18px;font-size:12.5px" data-open="' + esc(h.id) + '"><span>' + esc(h.title) + '</span></button>';
        });
      }
    }

    if (ov.hymnsClassic && ov.hymnsClassic.length) {
      const open = state.expandedSection === 'hymns1985';
      html += '<button class="tree-btn" data-sec="hymns1985"><span>Hymns (1985)</span><span class="tree-sub">' + ov.hymnsClassic.length + '</span></button>';
      if (open) {
        ov.hymnsClassic.forEach(h => {
          html += '<button class="tree-btn" style="padding-left:18px;font-size:12.5px" data-open="' + esc(h.id) + '"><span>' + esc(h.title) + '</span></button>';
        });
      }
    }

    body.innerHTML = html;
    body.querySelectorAll('[data-vol]').forEach(el => el.onclick = () => {
      state.expandedVol = state.expandedVol === el.dataset.vol ? null : el.dataset.vol;
      renderRail();
    });
    body.querySelectorAll('[data-book]').forEach(el => el.onclick = () => {
      state.expandedBook = state.expandedBook === el.dataset.book ? null : el.dataset.book;
      renderRail();
    });
    body.querySelectorAll('[data-sec]').forEach(el => el.onclick = () => {
      state.expandedSection = state.expandedSection === el.dataset.sec ? null : el.dataset.sec;
      renderRail();
    });
    body.querySelectorAll('[data-open]').forEach(el => el.onclick = e => {
      openChapter(el.dataset.open, resolveTargetSplit(e.shiftKey));
    });
  } else if (state.activeTab === 'search') {
    const scopes = [['ALL','All'],['BOFM','BofM'],['NT','NT'],['OT','OT'],['DC','D&C'],['PGP','PGP'],['CONFERENCE','Conf']];
    let html = '<input id="searchInput" class="search-box" placeholder="Alma 32:21, charity, peace…" value="' + esc(state.searchQuery) + '">';
    html += '<div class="chips">' + scopes.map(([k,lbl]) =>
      '<button class="chip' + (state.searchScope === k ? ' active' : '') + '" data-scope="' + k + '">' + lbl + '</button>'
    ).join('') + '</div>';
    if (state.searchData && state.searchData.results.length) {
      if (state.searchData.matchedTopics.length) {
        html += '<div class="section-label">Topics: ' + esc(state.searchData.matchedTopics.join(' · ')) + '</div>';
      }
      html += '<div class="hint" style="margin-bottom:8px">'
        + (state.splitOpen
          ? 'Click to open in active pane · Shift+Click for other pane'
          : 'Click to open · Shift+Click to open in Split View')
        + '</div>';
      state.searchData.results.forEach(r => {
        html += '<div class="list-card" data-open="' + esc(r.contentId) + '">'
          + '<div class="list-card-title"><span>' + esc(r.title) + '</span><span class="badge">' + esc(r.badge) + '</span></div>'
          + (r.subtitle ? '<div class="list-card-sub">' + esc(r.subtitle) + '</div>' : '')
          + '<div class="list-card-body">' + esc(r.snippet) + '</div>'
          + '</div>';
      });
    } else if (state.searchQuery) {
      html += '<div class="empty-state">No matches found for "' + esc(state.searchQuery) + '".</div>';
    } else {
      html += '<div class="empty-state">Search all 5 Standard Works, General Conference, Hymns, &amp; Handbook — or type a direct reference like <b>Alma 32:21</b> or <b>D&amp;C 121</b>.</div>';
    }
    body.innerHTML = html;
    const inp = $('searchInput');
    inp.focus();
    inp.onkeydown = async e => {
      if (e.key === 'Enter') {
        state.searchQuery = inp.value.trim();
        state.searchData = await api('/api/search?q=' + encodeURIComponent(state.searchQuery) + '&scope=' + encodeURIComponent(state.searchScope));
        renderRail();
      }
    };
    body.querySelectorAll('[data-scope]').forEach(el => el.onclick = async () => {
      state.searchScope = el.dataset.scope;
      if (state.searchQuery) {
        state.searchData = await api('/api/search?q=' + encodeURIComponent(state.searchQuery) + '&scope=' + encodeURIComponent(state.searchScope));
      }
      renderRail();
    });
    body.querySelectorAll('[data-open]').forEach(el => el.onclick = e => {
      openChapter(el.dataset.open, resolveTargetSplit(e.shiftKey));
    });
  } else if (state.activeTab === 'notes') {
    const q = state.noteFilter.toLowerCase();
    const filtered = state.allNotes.filter(n => !q ||
      (n.chapterTitle + ' ' + n.bookTitle + ' ' + n.quotedText + ' ' + n.noteText).toLowerCase().includes(q));
    let html = '<input id="noteFilterInput" class="search-box" placeholder="Filter ' + state.allNotes.length + ' notes or #tags…" value="' + esc(state.noteFilter) + '" style="margin-bottom:10px">';
    if (!filtered.length) {
      html += '<div class="empty-state">No study notes yet. Select any phrase while reading to define, underline, or write a note.</div>';
    } else {
      filtered.forEach(n => {
        html += '<div class="list-card" data-open="' + esc(n.contentId) + '" data-nid="' + n.id + '">'
          + '<div class="list-card-title"><span>' + esc(n.chapterTitle) + '</span><span class="badge">' + esc(fmtDate(n.updatedAt)) + '</span></div>'
          + (n.quotedText ? '<div class="list-card-sub">“' + esc(n.quotedText.slice(0, 90)) + '”</div>' : '')
          + '<div class="list-card-body">' + esc(n.noteText || '(Underlined passage)') + '</div>'
          + '</div>';
      });
    }
    body.innerHTML = html;
    $('noteFilterInput').oninput = e => { state.noteFilter = e.target.value; renderRail(); };
    body.querySelectorAll('[data-open]').forEach(el => el.onclick = async e => {
      await openChapter(el.dataset.open, resolveTargetSplit(e.shiftKey));
      state.activeNoteId = Number(el.dataset.nid);
      renderNotebook();
    });
  } else if (state.activeTab === 'bookmarks') {
    let html = '<div class="section-label">Bookmarks (' + state.allBookmarks.length + ')</div>';
    if (!state.allBookmarks.length) {
      html += '<div class="empty-state">No bookmarks yet. Click Bookmark on any chapter to save it here and on your Light Phone.</div>';
    } else {
      state.allBookmarks.forEach(b => {
        html += '<div class="list-card" data-open="' + esc(b.contentId) + '">'
          + '<div class="list-card-title"><span>' + esc(b.title) + '</span><button class="btn sm" data-del-bm="' + b.id + '">×</button></div>'
          + (b.snippet ? '<div class="list-card-body">' + esc(b.snippet) + '</div>' : '')
          + '</div>';
      });
    }
    body.innerHTML = html;
    body.querySelectorAll('[data-del-bm]').forEach(el => el.onclick = async e => {
      e.stopPropagation();
      const bmId = Number(el.dataset.delBm);
      const removed = state.allBookmarks.find(b => b.id === bmId);
      await api('/api/bookmark/delete?id=' + bmId, { method: 'POST' });
      state.allBookmarks = state.allBookmarks.filter(b => b.id !== bmId);
      if (removed) {
        const stillBookmarked = state.allBookmarks.some(b => b.contentId === removed.contentId);
        syncCachedChapterBookmark(removed.contentId, stillBookmarked);
        if (state.chapter && state.chapter.id === removed.contentId) {
          $('btnBookmark').classList.toggle('active', stillBookmarked);
          $('btnBookmark').textContent = stillBookmarked ? 'Bookmarked ★' : 'Bookmark';
        }
      }
      toast('Bookmark removed');
      renderRail();
    });
    body.querySelectorAll('[data-open]').forEach(el => el.onclick = e => openChapter(el.dataset.open, resolveTargetSplit(e.shiftKey)));
  }
}

function renderDictionaryCardHtml() {
  const dl = state.dictLookup;
  if (!dl) return '';
  if (dl.loading) {
    return '<div class="dict-card"><div class="dict-top"><div><div class="dict-headword">' + esc(dl.word) + '</div><div class="dict-source">Looking up in phone dictionaries…</div></div><button class="btn sm" id="btnCloseDict">×</button></div></div>';
  }
  const d = dl.data;
  if (!d) return '';
  const hits = d.hits || [];
  const activeHit = hits[dl.activeHitIdx] || hits[0] || null;
  const headword = (activeHit && activeHit.headword) || d.headword || dl.word;
  const reading = (activeHit && activeHit.reading) || d.reading || '';
  const sourceLabel = (activeHit && activeHit.sourceLabel) || d.sourceLabel || '';
  const defText = (activeHit && activeHit.definition) || d.definition || '';

  let html = '<div class="dict-card">';
  html += '<div class="dict-top"><div>'
    + '<div class="dict-headword">' + esc(headword) + (reading ? '<span class="dict-reading">' + esc(reading) + '</span>' : '') + '</div>'
    + (sourceLabel ? '<div class="dict-source">' + esc(sourceLabel) + '</div>' : '')
    + '</div><button class="btn sm" id="btnCloseDict" title="Close definition">×</button></div>';

  if (hits.length > 1) {
    html += '<div class="dict-tabs">' + hits.map((h, i) =>
      '<button class="dict-tab' + (i === (dl.activeHitIdx || 0) ? ' active' : '') + '" data-hit="' + i + '">' + esc(h.shortLabel) + '</button>'
    ).join('') + '</div>';
  }

  if (activeHit && d.scope) {
    const ov = d.dictOverrides || {};
    const bookKey = d.scope.bookScopeKey;
    const volKey = d.scope.volumeScopeKey;
    const isBookPin = bookKey && ov[bookKey] === activeHit.dictId;
    const isVolPin = volKey && ov[volKey] === activeHit.dictId;
    html += '<div class="dict-pins">';
    if (bookKey && d.scope.bookLabel) {
      html += '<button class="dict-pin' + (isBookPin ? ' active' : '') + '" data-pin-scope="' + esc(bookKey) + '" data-pin-dict="' + (isBookPin ? '' : esc(activeHit.dictId)) + '">'
        + (isBookPin ? '★ ' : '☆ ') + esc(d.scope.bookLabel) + '</button>';
    }
    if (volKey && d.scope.volumeLabel) {
      html += '<button class="dict-pin' + (isVolPin ? ' active' : '') + '" data-pin-scope="' + esc(volKey) + '" data-pin-dict="' + (isVolPin ? '' : esc(activeHit.dictId)) + '">'
        + (isVolPin ? '★ ' : '☆ ') + esc(d.scope.volumeLabel) + '</button>';
    }
    html += '</div>';
  }

  if (d.found && defText) {
    html += '<div class="dict-def">' + esc(defText) + '</div>';
  } else if (!(d.installedDicts && d.installedDicts.length)) {
    html += '<div class="dict-def" style="color:var(--ink-muted)">No offline dictionaries downloaded on your Light Phone yet. Download Webster’s 1828, Modern English, or Classic Literary in Gospel Library → Settings → Dictionaries.</div>';
  } else {
    html += '<div class="dict-def" style="color:var(--ink-muted)">No entry found for “' + esc(dl.word) + '” in ' + esc(d.installedDicts.join(', ')) + '.</div>';
  }

  if (d.found && defText) {
    html += '<div class="dict-foot"><span class="hint">From phone dictionary</span><div>'
      + '<button class="btn sm" id="btnCopyDef">Copy</button> '
      + (dl.selection && !dl.selection.inSplit ? '<button class="btn sm primary" id="btnDefToNote">Add to Note</button>' : '')
      + '</div></div>';
  }
  html += '</div>';
  return html;
}

function renderNotebook() {
  const body = $('nbBody');
  const prevNbScroll = body.scrollTop;
  const ch = state.chapter;
  $('nbHeading').textContent = ch ? ('Notes · ' + ch.title + ' (' + (ch.notes ? ch.notes.length : 0) + ')') : 'Study Notes';
  let html = '';

  html += renderDictionaryCardHtml();

  if (state.composer) {
    const c = state.composer;
    html += '<div class="composer">'
      + (c.quotedText ? '<div class="composer-quote">“' + esc(c.quotedText) + '”</div>' : '')
      + '<textarea id="noteEditor" placeholder="Write your study note, impressions, cross-references, or #tags…">' + esc(c.noteText) + '</textarea>'
      + '<div class="composer-foot">'
      + '<span class="hint">⌘S / Ctrl+S to save</span>'
      + '<div><button id="btnCancelNote" class="btn sm">Cancel</button> <button id="btnSaveNote" class="btn sm primary">Save to Phone</button></div>'
      + '</div></div>';
  }

  const notes = (ch && ch.notes) ? ch.notes : [];
  if (!notes.length && !state.composer && !state.dictLookup) {
    html += '<div class="empty-state">Select any word or phrase to <b>Define</b> (using your phone’s downloaded dictionaries), <b>Underline</b>, or take a <b>Note</b> — or click <b>+ Note</b> above.<br><br>Everything syncs live to your Light Phone.</div>';
  } else {
    notes.forEach(n => {
      html += '<div class="note-card' + (state.activeNoteId === n.id ? ' active' : '') + '" data-id="' + n.id + '">'
        + (n.quotedText ? '<div class="note-quote">“' + esc(n.quotedText) + '”</div>' : '')
        + '<div class="note-text">' + esc(n.noteText || '(Underlined passage — click Edit to add thoughts)') + '</div>'
        + '<div class="note-meta"><span>' + esc(fmtDate(n.updatedAt)) + '</span>'
        + '<div><button class="btn sm" data-edit-note="' + n.id + '">Edit</button> <button class="btn sm" data-del-note="' + n.id + '">Delete</button></div>'
        + '</div></div>';
    });
  }
  body.innerHTML = html;
  body.scrollTop = (state.composer || state.dictLookup) ? 0 : prevNbScroll;

  if ($('btnCloseDict')) {
    $('btnCloseDict').onclick = () => { state.dictLookup = null; renderNotebook(); };
  }
  body.querySelectorAll('[data-hit]').forEach(el => el.onclick = () => {
    if (!state.dictLookup) return;
    state.dictLookup.activeHitIdx = Number(el.dataset.hit);
    renderNotebook();
  });
  body.querySelectorAll('[data-pin-scope]').forEach(el => el.onclick = async () => {
    if (!state.dictLookup || !state.dictLookup.data) return;
    const scopeKey = el.dataset.pinScope;
    const dictId = el.dataset.pinDict || null;
    const updatedOverrides = await api('/api/dict/override', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ scopeKey, dictId }),
    });
    state.dictLookup.data.dictOverrides = updatedOverrides;
    defineCache.clear();
    toast(dictId ? 'Favorite dictionary pinned on Light Phone' : 'Dictionary override cleared');
    renderNotebook();
  });
  if ($('btnCopyDef')) {
    $('btnCopyDef').onclick = () => {
      const dl = state.dictLookup;
      if (!dl || !dl.data) return;
      const hit = (dl.data.hits || [])[dl.activeHitIdx || 0] || dl.data;
      navigator.clipboard.writeText(hit.headword + ' (' + (hit.sourceLabel || 'Dictionary') + '): ' + hit.definition);
      toast('Definition copied');
    };
  }
  if ($('btnDefToNote')) {
    $('btnDefToNote').onclick = () => {
      const dl = state.dictLookup;
      if (!dl || !dl.data || !state.chapter) return;
      const hit = (dl.data.hits || [])[dl.activeHitIdx || 0] || dl.data;
      const sel = dl.selection;
      const shortSource = hit.shortLabel || hit.sourceLabel || 'Dictionary';
      const prefill = hit.headword + ' (' + shortSource + '): ' + hit.definition;
      state.composer = {
        id: null,
        contentId: state.chapter.id,
        chapterTitle: state.chapter.title,
        anchorsEncoded: sel ? sel.anchorsEncoded : '',
        quotedText: sel ? sel.quotedText : hit.headword,
        noteText: prefill,
      };
      renderNotebook();
    };
  }

  if ($('noteEditor')) {
    const ed = $('noteEditor');
    ed.focus();
    ed.onkeydown = e => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 's') {
        e.preventDefault();
        saveComposerNote();
      }
    };
    $('btnCancelNote').onclick = () => { state.composer = null; renderNotebook(); };
    $('btnSaveNote').onclick = saveComposerNote;
  }

  body.querySelectorAll('[data-edit-note]').forEach(el => el.onclick = () => {
    const nid = Number(el.dataset.editNote);
    const n = (ch.notes || []).find(x => x.id === nid);
    if (!n) return;
    state.composer = { ...n };
    renderNotebook();
  });

  body.querySelectorAll('[data-del-note]').forEach(el => el.onclick = async () => {
    const nid = Number(el.dataset.delNote);
    await api('/api/notes/delete?id=' + nid, { method: 'POST' });
    state.allNotes = state.allNotes.filter(n => n.id !== nid);
    syncCachedChapterNotes(ch.id, list => list.filter(n => n.id !== nid));
    if (state.activeNoteId === nid) state.activeNoteId = null;
    toast('Note deleted');
    renderPane(state.chapter, false, $('mainScroll').scrollTop);
    if (state.splitChapter && state.splitOpen && state.splitChapter.id === ch.id) {
      renderPane(state.splitChapter, true, $('splitScroll').scrollTop);
    }
    renderNotebook();
    if (state.activeTab === 'notes') renderRail();
  });
}

async function saveComposerNote() {
  if (!state.composer) return;
  const text = $('noteEditor') ? $('noteEditor').value : state.composer.noteText;
  const payload = {
    id: state.composer.id || null,
    contentId: state.composer.contentId,
    bookTitle: state.composer.bookTitle || '',
    chapterTitle: state.composer.chapterTitle || state.chapter.title,
    anchorsEncoded: state.composer.anchorsEncoded || '',
    quotedText: state.composer.quotedText || '',
    noteText: text,
    scrollPermille: state.composer.scrollPermille || 0,
  };
  const saved = await api('/api/notes', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  state.composer = null;
  state.activeNoteId = saved.id;
  state.allNotes = [saved, ...state.allNotes.filter(n => n.id !== saved.id)];
  syncCachedChapterNotes(saved.contentId, list => [saved, ...list.filter(n => n.id !== saved.id)]);
  toast('Saved to Light Phone');
  renderPane(state.chapter, false, $('mainScroll').scrollTop);
  if (state.splitChapter && state.splitOpen && state.splitChapter.id === saved.contentId) {
    renderPane(state.splitChapter, true, $('splitScroll').scrollTop);
  }
  renderNotebook();
  if (state.activeTab === 'notes') renderRail();
}

async function lookupSelectedWord(sel) {
  if (!sel) return;
  const ch = sel.inSplit ? state.splitChapter : state.chapter;
  if (!ch) return;
  const word = (sel.quotedText || '').trim();
  if (!word) return;
  ensureNotesVisible();
  const key = ch.id + '|' + ch.translationId + '|' + sel.pidx + '|' + sel.startChar + '|' + word.toLowerCase();
  if (defineCache.has(key)) {
    state.dictLookup = { loading: false, word, data: defineCache.get(key), activeHitIdx: 0, selection: sel };
    renderNotebook();
    return;
  }
  state.dictLookup = { loading: true, word, data: null, activeHitIdx: 0, selection: sel };
  renderNotebook();
  try {
    const url = '/api/define?contentId=' + encodeURIComponent(ch.id)
      + '&pidx=' + encodeURIComponent(sel.pidx)
      + '&offset=' + encodeURIComponent(sel.startChar)
      + '&word=' + encodeURIComponent(word)
      + '&translation=' + encodeURIComponent(ch.translationId || 'kjv')
      + (sel.vnum != null ? '&vnum=' + encodeURIComponent(sel.vnum) : '');
    const data = await api(url);
    defineCache.set(key, data);
    state.dictLookup = { loading: false, word, data, activeHitIdx: 0, selection: sel };
    renderNotebook();
  } catch (e) {
    state.dictLookup = null;
    renderNotebook();
    toast('Could not look up definition');
  }
}

// Selection handling for exact word anchoring matching Light Phone WordNoteUtils (supports both Main & Split panes)
function computeSelectionInStage() {
  const sel = window.getSelection();
  if (!sel || sel.isCollapsed || !sel.rangeCount) return null;
  const text = sel.toString().trim();
  if (!text) return null;
  const range = sel.getRangeAt(0);
  const mainEl = $('mainContent');
  const splitEl = $('splitContent');
  const inMain = mainEl.contains(range.commonAncestorContainer);
  const inSplit = !inMain && splitEl && splitEl.contains(range.commonAncestorContainer);
  if (!inMain && !inSplit) return null;
  const container = inSplit ? splitEl : mainEl;

  let node = range.startContainer;
  while (node && node !== container && !(node.classList && node.classList.contains('verse'))) {
    node = node.parentNode;
  }
  if (!node || !node.dataset || node.dataset.pidx == null) return null;
  const pidx = Number(node.dataset.pidx);
  const vnum = node.dataset.vnum ? Number(node.dataset.vnum) : null;
  const vtextEl = node.querySelector('.vtext');
  if (!vtextEl) return null;
  const fullText = vtextEl.textContent || '';

  const preRange = document.createRange();
  preRange.selectNodeContents(vtextEl);
  try {
    preRange.setEnd(range.startContainer, range.startOffset);
  } catch (_) { return null; }
  const startChar = Math.max(0, Math.min(fullText.length, preRange.toString().length));
  const endChar = Math.max(startChar, Math.min(fullText.length, startChar + range.toString().length));

  const rect = range.getBoundingClientRect();
  return {
    inSplit, pidx, vnum, startChar, endChar,
    quotedText: fullText.slice(startChar, endChar).trim() || text,
    anchorsEncoded: endChar > startChar ? (pidx + ':' + startChar + ':' + endChar) : '',
    x: rect.left + rect.width / 2,
    y: rect.top - 10,
  };
}

document.addEventListener('mouseup', () => {
  setTimeout(() => {
    const info = computeSelectionInStage();
    const pop = $('selPop');
    if (info && info.quotedText.length > 0) {
      state.pendingSelection = info;
      $('popNote').style.display = info.inSplit ? 'none' : 'inline-block';
      $('popUnderline').style.display = info.inSplit ? 'none' : 'inline-block';
      $('popSep').style.display = info.inSplit ? 'none' : 'inline-block';
      pop.style.left = Math.max(140, Math.min(window.innerWidth - 140, info.x)) + 'px';
      pop.style.top = Math.max(64, info.y) + 'px';
      pop.style.display = 'flex';
    } else {
      pop.style.display = 'none';
    }
  }, 10);
});

$('popDefine').onclick = () => {
  const s = state.pendingSelection;
  $('selPop').style.display = 'none';
  if (!s) return;
  lookupSelectedWord(s);
};

$('popNote').onclick = () => {
  const s = state.pendingSelection;
  $('selPop').style.display = 'none';
  if (!s || !state.chapter) return;
  window.getSelection().removeAllRanges();
  ensureNotesVisible();
  state.composer = {
    id: null, contentId: state.chapter.id, chapterTitle: state.chapter.title,
    anchorsEncoded: s.anchorsEncoded, quotedText: s.quotedText, noteText: '',
  };
  renderNotebook();
};

$('popUnderline').onclick = async () => {
  const s = state.pendingSelection;
  $('selPop').style.display = 'none';
  if (!s || !state.chapter) return;
  window.getSelection().removeAllRanges();
  const saved = await api('/api/notes', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      contentId: state.chapter.id, chapterTitle: state.chapter.title,
      anchorsEncoded: s.anchorsEncoded, quotedText: s.quotedText, noteText: '',
    }),
  });
  state.allNotes = [saved, ...state.allNotes.filter(n => n.id !== saved.id)];
  syncCachedChapterNotes(saved.contentId, list => [saved, ...list.filter(n => n.id !== saved.id)]);
  toast('Underlined on Light Phone');
  renderPane(state.chapter, false, $('mainScroll').scrollTop);
  if (state.splitChapter && state.splitOpen && state.splitChapter.id === saved.contentId) {
    renderPane(state.splitChapter, true, $('splitScroll').scrollTop);
  }
  renderNotebook();
  if (state.activeTab === 'notes') renderRail();
};

$('popCopy').onclick = () => {
  const s = state.pendingSelection;
  $('selPop').style.display = 'none';
  const ch = s && s.inSplit ? state.splitChapter : state.chapter;
  if (!s || !ch) return;
  const citation = ch.title + (s.vnum ? ':' + s.vnum : '');
  navigator.clipboard.writeText('“' + s.quotedText + '” — ' + citation);
  toast('Copied quote with citation');
};

// Panel collapse, resize & persistence (Library rail, Split panes, Notes column)
const LAYOUT_KEY = 'gl_studio_layout_v1';
const layoutState = (() => {
  try {
    return Object.assign({ railHidden: false, notesHidden: false, railW: 276, notesW: 340, splitRatio: 0.5 }, JSON.parse(localStorage.getItem(LAYOUT_KEY) || '{}'));
  } catch (_) {
    return { railHidden: false, notesHidden: false, railW: 276, notesW: 340, splitRatio: 0.5 };
  }
})();

function saveLayoutState() {
  try { localStorage.setItem(LAYOUT_KEY, JSON.stringify(layoutState)); } catch (_) {}
}

function applyPanelLayout() {
  const rail = $('railPanel');
  const nb = $('notebookPanel');
  const rRail = $('resizerRail');
  const rNb = $('resizerNotebook');
  rail.classList.toggle('hidden', !!layoutState.railHidden);
  rRail.style.display = layoutState.railHidden ? 'none' : 'block';
  if (!layoutState.railHidden) rail.style.width = Math.max(180, Math.min(440, layoutState.railW || 276)) + 'px';
  $('btnToggleRail').classList.toggle('active', !layoutState.railHidden);

  nb.classList.toggle('hidden', !!layoutState.notesHidden);
  rNb.style.display = layoutState.notesHidden ? 'none' : 'block';
  if (!layoutState.notesHidden) nb.style.width = Math.max(200, Math.min(540, layoutState.notesW || 340)) + 'px';
  $('btnToggleNotes').classList.toggle('active', !layoutState.notesHidden);

  if (state.splitOpen) {
    const ratio = Math.max(0.25, Math.min(0.75, layoutState.splitRatio || 0.5));
    $('paneMain').style.flex = String(ratio);
    $('paneSplit').style.flex = String(1 - ratio);
  } else {
    $('paneMain').style.flex = '1';
    $('paneSplit').style.flex = '1';
  }
}

function ensureNotesVisible() {
  if (layoutState.notesHidden) {
    layoutState.notesHidden = false;
    applyPanelLayout();
    saveLayoutState();
  }
}

function closeSplitView() {
  state.splitOpen = false;
  state.activePane = 'main';
  $('paneSplit').style.display = 'none';
  $('resizerSplit').style.display = 'none';
  $('stageArea').classList.remove('split-active');
  $('btnSplit').classList.remove('active');
  updateActivePaneUi();
  applyPanelLayout();
  if (state.activeTab === 'library') renderRail();
}

function wireDragResizer(handleEl, onMove, onReset) {
  handleEl.addEventListener('pointerdown', e => {
    e.preventDefault();
    handleEl.classList.add('dragging');
    document.body.classList.add('resizing');
    const move = ev => onMove(ev);
    const up = () => {
      handleEl.classList.remove('dragging');
      document.body.classList.remove('resizing');
      window.removeEventListener('pointermove', move);
      window.removeEventListener('pointerup', up);
      saveLayoutState();
    };
    window.addEventListener('pointermove', move);
    window.addEventListener('pointerup', up);
  });
  handleEl.addEventListener('dblclick', () => {
    onReset();
    applyPanelLayout();
    saveLayoutState();
  });
}

wireDragResizer(
  $('resizerRail'),
  e => {
    layoutState.railW = Math.max(180, Math.min(440, Math.round(e.clientX)));
    $('railPanel').style.width = layoutState.railW + 'px';
  },
  () => { layoutState.railW = 276; }
);

wireDragResizer(
  $('resizerNotebook'),
  e => {
    layoutState.notesW = Math.max(200, Math.min(540, Math.round(window.innerWidth - e.clientX)));
    $('notebookPanel').style.width = layoutState.notesW + 'px';
  },
  () => { layoutState.notesW = 340; }
);

wireDragResizer(
  $('resizerSplit'),
  e => {
    const rect = $('stageArea').getBoundingClientRect();
    if (rect.width <= 0) return;
    layoutState.splitRatio = Math.max(0.25, Math.min(0.75, (e.clientX - rect.left) / rect.width));
    $('paneMain').style.flex = String(layoutState.splitRatio);
    $('paneSplit').style.flex = String(1 - layoutState.splitRatio);
  },
  () => { layoutState.splitRatio = 0.5; }
);

$('btnToggleRail').onclick = () => {
  layoutState.railHidden = !layoutState.railHidden;
  applyPanelLayout();
  saveLayoutState();
};
$('btnToggleNotes').onclick = () => {
  layoutState.notesHidden = !layoutState.notesHidden;
  applyPanelLayout();
  saveLayoutState();
};
$('btnHideNotes').onclick = () => {
  layoutState.notesHidden = true;
  applyPanelLayout();
  saveLayoutState();
};

applyPanelLayout();

// Topbar & navigation events
document.querySelectorAll('.rail-tab').forEach(btn => btn.onclick = () => {
  document.querySelectorAll('.rail-tab').forEach(b => b.classList.remove('active'));
  btn.classList.add('active');
  state.activeTab = btn.dataset.tab;
  renderRail();
});

$('trSelect').onchange = e => {
  const val = e.target.value;
  if (val.startsWith('dl:')) {
    downloadAndSelectTranslation(val.slice(3), false);
    return;
  }
  state.translationId = val;
  if (state.chapter) openChapter(state.chapter.id, false, { preserveScroll: true, keepComposer: true });
};

$('splitTrSelect').onchange = e => {
  const val = e.target.value;
  if (val.startsWith('dl:')) {
    downloadAndSelectTranslation(val.slice(3), true);
    return;
  }
  state.splitTranslationId = val;
  if (state.splitChapter) openChapter(state.splitChapter.id, true, { preserveScroll: true });
};

$('btnCompareAlt').onclick = () => {
  if (!state.chapter) return;
  const altTr = $('btnCompareAlt').dataset.altTr || preferredCompareTranslation(state.chapter.translationId).id;
  state.splitTranslationId = altTr;
  $('splitTrSelect').value = altTr;
  openChapter(state.chapter.id, true);
  applyPanelLayout();
};

$('btnSplit').onclick = () => {
  if (state.splitOpen) {
    closeSplitView();
  } else if (state.chapter) {
    state.splitTranslationId = state.chapter.isBible
      ? preferredCompareTranslation(state.chapter.translationId).id
      : state.translationId;
    $('splitTrSelect').value = state.splitTranslationId;
    openChapter(state.chapter.id, true);
    applyPanelLayout();
  }
};

$('btnCloseSplit').onclick = () => closeSplitView();

$('btnPara').onclick = () => {
  state.paraMode = !state.paraMode;
  $('btnPara').classList.toggle('active', state.paraMode);
  if (state.chapter) renderPane(state.chapter, false);
  if (state.splitChapter && state.splitOpen) renderPane(state.splitChapter, true);
};

$('btnSerif').onclick = () => {
  state.serifFont = !state.serifFont;
  $('btnSerif').textContent = state.serifFont ? 'Font: Serif' : 'Font: Light';
  if (state.chapter) renderPane(state.chapter, false);
  if (state.splitChapter && state.splitOpen) renderPane(state.splitChapter, true);
};

$('btnFontInc').onclick = () => {
  state.fontSize = Math.min(28, state.fontSize + 2);
  document.documentElement.style.setProperty('--reader-size', state.fontSize + 'px');
};
$('btnFontDec').onclick = () => {
  state.fontSize = Math.max(14, state.fontSize - 2);
  document.documentElement.style.setProperty('--reader-size', state.fontSize + 'px');
};

$('btnTheme').onclick = () => {
  state.theme = state.theme === 'dark' ? 'light' : 'dark';
  document.documentElement.setAttribute('data-theme', state.theme);
  $('btnTheme').textContent = state.theme === 'dark' ? 'Light' : 'Dark';
};

$('btnBookmark').onclick = async () => {
  if (!state.chapter) return;
  const r = await api('/api/bookmark/toggle', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ contentId: state.chapter.id, title: state.chapter.title }),
  });
  if (r.bookmarked && r.bookmark) {
    state.allBookmarks = [r.bookmark, ...state.allBookmarks.filter(b => b.id !== r.bookmark.id)];
  } else if (!r.bookmarked && r.removedId != null) {
    state.allBookmarks = state.allBookmarks.filter(b => b.id !== r.removedId);
  }
  syncCachedChapterBookmark(state.chapter.id, !!r.bookmarked);
  $('btnBookmark').classList.toggle('active', !!r.bookmarked);
  $('btnBookmark').textContent = r.bookmarked ? 'Bookmarked ★' : 'Bookmark';
  toast(r.bookmarked ? 'Bookmarked on Light Phone' : 'Bookmark removed');
  if (state.activeTab === 'bookmarks') renderRail();
};

$('paneMain').addEventListener('pointerdown', () => { if (state.splitOpen) setActivePane('main'); });
$('paneSplit').addEventListener('pointerdown', () => { if (state.splitOpen) setActivePane('split'); });
$('btnTargetMain').onclick = () => setActivePane('main');
$('btnTargetSplit').onclick = () => setActivePane('split');

$('btnPrev').onclick = () => { if (state.chapter && state.chapter.prevId) openChapter(state.chapter.prevId, false, { preserveScroll: false }); };
$('btnNext').onclick = () => { if (state.chapter && state.chapter.nextId) openChapter(state.chapter.nextId, false, { preserveScroll: false }); };
$('btnSplitPrev').onclick = () => { if (state.splitChapter && state.splitChapter.prevId) openChapter(state.splitChapter.prevId, true, { preserveScroll: false }); };
$('btnSplitNext').onclick = () => { if (state.splitChapter && state.splitChapter.nextId) openChapter(state.splitChapter.nextId, true, { preserveScroll: false }); };

$('btnNewNote').onclick = () => {
  if (!state.chapter) return;
  ensureNotesVisible();
  state.composer = {
    id: null, contentId: state.chapter.id, chapterTitle: state.chapter.title,
    anchorsEncoded: '', quotedText: '', noteText: '',
  };
  renderNotebook();
};

document.addEventListener('keydown', e => {
  if (['INPUT','TEXTAREA','SELECT'].includes(document.activeElement.tagName)) return;
  const navSplit = isRightActive();
  const activeCh = navSplit ? state.splitChapter : state.chapter;
  if (e.key === 'ArrowLeft' && activeCh && activeCh.prevId) openChapter(activeCh.prevId, navSplit, { preserveScroll: false });
  if (e.key === 'ArrowRight' && activeCh && activeCh.nextId) openChapter(activeCh.nextId, navSplit, { preserveScroll: false });
  if (e.key === '[' && !e.metaKey && !e.ctrlKey && !e.altKey) {
    layoutState.railHidden = !layoutState.railHidden;
    applyPanelLayout();
    saveLayoutState();
  }
  if (e.key === ']' && !e.metaKey && !e.ctrlKey && !e.altKey) {
    layoutState.notesHidden = !layoutState.notesHidden;
    applyPanelLayout();
    saveLayoutState();
  }
  if ((e.key === 'd' || e.key === 'D') && !e.metaKey && !e.ctrlKey && !e.altKey) {
    const info = computeSelectionInStage();
    if (info && info.quotedText) {
      e.preventDefault();
      $('selPop').style.display = 'none';
      lookupSelectedWord(info);
    }
  }
});

// Keep phone server alive while user is actively reading/scrolling/typing; stay silent when idle so 5-min auto-stop saves battery
let lastInteractionAt = Date.now();
['pointerdown', 'keydown', 'wheel', 'scroll'].forEach(evt => {
  document.addEventListener(evt, () => { lastInteractionAt = Date.now(); }, { passive: true, capture: true });
});
setInterval(() => {
  if (Date.now() - lastInteractionAt < 60000) {
    fetch('/api/ping', { method: 'POST' })
      .then(r => setSyncStatus(r.ok))
      .catch(() => setSyncStatus(false));
  }
}, 45000);

boot();
</script>
</body>
</html>
""".trimIndent()
    }
}
