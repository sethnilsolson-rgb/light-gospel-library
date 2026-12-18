package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.db.BookmarkEntity
import com.thelightphone.gospellibrary.db.HighlightEntity
import com.thelightphone.gospellibrary.db.LastReadEntity
import com.thelightphone.gospellibrary.db.NoteEntity
import com.thelightphone.toolmanager.LightFileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class GospelBookmarkBackupDto(
    val contentId: String,
    val title: String,
    val snippet: String = "",
    val verseNumber: Int? = null,
    val scrollPermille: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
data class GospelNoteBackupDto(
    val contentId: String,
    val bookTitle: String = "",
    val chapterTitle: String = "",
    val anchorsEncoded: String = "",
    val quotedText: String = "",
    val noteText: String = "",
    val scrollPermille: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class GospelHighlightBackupDto(
    val contentId: String,
    val verseNumber: Int,
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
data class GospelLastReadBackupDto(
    val contentId: String,
    val title: String,
    val subtitle: String? = null,
    val scrollPermille: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class GospelStudyBackupDto(
    val formatVersion: Int = 2,
    val exportedAtEpochMs: Long = System.currentTimeMillis(),
    val bookmarks: List<GospelBookmarkBackupDto> = emptyList(),
    val notes: List<GospelNoteBackupDto> = emptyList(),
    val highlights: List<GospelHighlightBackupDto> = emptyList(),
    val lastRead: GospelLastReadBackupDto? = null,
    val settings: Map<String, String> = emptyMap(),
)

data class GospelBackupMirrorStatus(
    val noteCount: Int = 0,
    val bookmarkCount: Int = 0,
    val highlightCount: Int = 0,
    val lastSyncedEpochMs: Long? = null,
    val hasPendingImport: Boolean = false,
) {
    fun countsSummary(): String {
        val parts = mutableListOf<String>()
        if (noteCount > 0) parts += "$noteCount note${if (noteCount == 1) "" else "s"}"
        if (bookmarkCount > 0) parts += "$bookmarkCount bookmark${if (bookmarkCount == 1) "" else "s"}"
        if (highlightCount > 0) parts += "$highlightCount highlight${if (highlightCount == 1) "" else "s"}"
        return if (parts.isEmpty()) "No notes or bookmarks yet" else parts.joinToString(" · ")
    }
}

data class GospelStudyImportResult(
    val bookmarksAdded: Int = 0,
    val notesAdded: Int = 0,
    val highlightsAdded: Int = 0,
    val settingsRestored: Int = 0,
    val studyFilesAdded: Int = 0,
    val filesProcessed: Int = 0,
) {
    val hasChanges: Boolean
        get() = bookmarksAdded > 0 ||
            notesAdded > 0 ||
            highlightsAdded > 0 ||
            settingsRestored > 0 ||
            studyFilesAdded > 0

    operator fun plus(other: GospelStudyImportResult): GospelStudyImportResult =
        GospelStudyImportResult(
            bookmarksAdded = bookmarksAdded + other.bookmarksAdded,
            notesAdded = notesAdded + other.notesAdded,
            highlightsAdded = highlightsAdded + other.highlightsAdded,
            settingsRestored = settingsRestored + other.settingsRestored,
            studyFilesAdded = studyFilesAdded + other.studyFilesAdded,
            filesProcessed = filesProcessed + other.filesProcessed,
        )

    fun summaryText(): String {
        val parts = mutableListOf<String>()
        if (notesAdded > 0) parts += "$notesAdded note${if (notesAdded == 1) "" else "s"}"
        if (bookmarksAdded > 0) parts += "$bookmarksAdded bookmark${if (bookmarksAdded == 1) "" else "s"}"
        if (highlightsAdded > 0) parts += "$highlightsAdded highlight${if (highlightsAdded == 1) "" else "s"}"
        if (settingsRestored > 0) parts += "$settingsRestored setting${if (settingsRestored == 1) "" else "s"}"
        if (studyFilesAdded > 0) parts += "$studyFilesAdded study file${if (studyFilesAdded == 1) "" else "s"}"
        return if (parts.isEmpty()) {
            "Backup checked — already up to date"
        } else {
            "Restored " + parts.joinToString(", ")
        }
    }
}

/**
 * Handles portable JSON v2 + Markdown + ZIP export, deduplicated restore, and Light Phone Dashboard /
 * LightOS Cloud Backup mirroring (`files/shared/study_backup/`, `files/shared/study_books/`,
 * and `files/shared/import/`) for Gospel Library study notes, underlined passages, bookmarks,
 * highlights, reading progress, home shortcuts, per-volume/per-book dictionary preferences, and
 * custom study files.
 */
object GospelStudyBackup {

    const val BACKUP_JSON_NAME = "gospel_study_backup.json"
    const val BACKUP_MD_NAME = "Gospel_Library_Notes.md"
    internal const val MIRROR_META_NAME = "gospel_backup_mirror.meta"

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val importMutex = Mutex()
    private val mirrorMutex = Mutex()

    fun sharedRoot(filesDir: File): File =
        File(filesDir, LightFileProvider.SHARED_DIR).apply { if (!exists()) mkdirs() }

    fun studyBackupDir(filesDir: File): File =
        File(sharedRoot(filesDir), "study_backup").apply { if (!exists()) mkdirs() }

    fun studyBooksDir(filesDir: File): File =
        File(sharedRoot(filesDir), "study_books").apply { if (!exists()) mkdirs() }

    fun importDir(filesDir: File): File =
        File(sharedRoot(filesDir), "import").apply { if (!exists()) mkdirs() }

    /**
     * Internal-only metadata file (stored outside `files/shared/` so LightOS Cloud Backups do NOT
     * mirror it). Tracks the SHA-256 of the last `study_backup/gospel_study_backup.json` written by
     * this device so we can distinguish local deletions from external restores (LightOS Cloud Backup
     * or Dashboard file replacement).
     */
    fun mirrorMetaFile(filesDir: File): File = File(filesDir, MIRROR_META_NAME)

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /**
     * Returns true when `files/shared/study_backup/gospel_study_backup.json` exists and differs
     * from the last mirror written by this install (for example, after a LightOS Cloud Backup
     * restore on a new device or a manual upload into `study_backup/` via Light Phone Dashboard).
     */
    fun hasExternalMirrorUpdate(filesDir: File): Boolean {
        val mirrorJson = File(studyBackupDir(filesDir), BACKUP_JSON_NAME)
        if (!mirrorJson.isFile || mirrorJson.length() == 0L) return false
        val expectedHash = runCatching {
            mirrorMetaFile(filesDir).takeIf { it.isFile }?.readText(Charsets.UTF_8)?.trim()
        }.getOrNull()
        val actualHash = runCatching { sha256Hex(mirrorJson.readBytes()) }.getOrNull() ?: return false
        return expectedHash == null || expectedHash != actualHash
    }

    fun cleanOldExportZips(filesDir: File, exportSubdir: String) {
        val dir = File(sharedRoot(filesDir), exportSubdir)
        if (!dir.isDirectory) return
        dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".zip", ignoreCase = true) }
            ?.forEach { runCatching { it.delete() } }
    }

    fun encodeBackupJson(
        bookmarks: List<BookmarkEntity>,
        notes: List<NoteEntity>,
        highlights: List<HighlightEntity> = emptyList(),
        lastRead: LastReadEntity? = null,
        settings: Map<String, String> = emptyMap(),
        exportedAtEpochMs: Long = System.currentTimeMillis(),
    ): String {
        val dto = GospelStudyBackupDto(
            formatVersion = 2,
            exportedAtEpochMs = exportedAtEpochMs,
            bookmarks = bookmarks.map { b ->
                GospelBookmarkBackupDto(
                    contentId = b.contentId,
                    title = b.title,
                    snippet = b.snippet,
                    verseNumber = b.verseNumber,
                    scrollPermille = b.scrollPermille,
                    createdAt = b.createdAt,
                )
            },
            notes = notes.map { n ->
                GospelNoteBackupDto(
                    contentId = n.contentId,
                    bookTitle = n.bookTitle,
                    chapterTitle = n.chapterTitle,
                    anchorsEncoded = n.anchorsEncoded,
                    quotedText = n.quotedText,
                    noteText = n.noteText,
                    scrollPermille = n.scrollPermille,
                    createdAt = n.createdAt,
                    updatedAt = n.updatedAt,
                )
            },
            highlights = highlights.map { h ->
                GospelHighlightBackupDto(
                    contentId = h.contentId,
                    verseNumber = h.verseNumber,
                    createdAt = h.createdAt,
                )
            },
            lastRead = lastRead?.let { lr ->
                GospelLastReadBackupDto(
                    contentId = lr.contentId,
                    title = lr.title,
                    subtitle = lr.subtitle,
                    scrollPermille = lr.scrollPermille,
                    updatedAt = lr.updatedAt,
                )
            },
            settings = settings,
        )
        return json.encodeToString(dto)
    }

    fun decodeBackupJson(rawJson: String): GospelStudyBackupDto =
        json.decodeFromString(rawJson)

    fun renderStudyMarkdown(
        bookmarks: List<BookmarkEntity>,
        notes: List<NoteEntity>,
    ): String = buildString {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        appendLine("# Gospel Library Study Notes & Bookmarks")
        appendLine()
        appendLine("Exported: ${fmt.format(Date())}")
        appendLine()

        appendLine("## Notes & Underlines (${notes.size})")
        appendLine()
        if (notes.isEmpty()) {
            appendLine("*No study notes yet.*")
            appendLine()
        } else {
            notes.forEach { n ->
                val header = listOf(n.bookTitle, n.chapterTitle)
                    .filter { it.isNotBlank() }
                    .joinToString(" — ")
                    .ifBlank { n.contentId }
                appendLine("### $header")
                if (n.quotedText.isNotBlank()) {
                    appendLine("> ${n.quotedText.replace("\n", "\n> ")}")
                    appendLine()
                }
                if (n.noteText.isNotBlank()) {
                    appendLine(n.noteText)
                    appendLine()
                }
                appendLine("*Updated ${fmt.format(Date(n.updatedAt))}*")
                appendLine()
                appendLine("---")
                appendLine()
            }
        }

        appendLine("## Bookmarks (${bookmarks.size})")
        appendLine()
        if (bookmarks.isEmpty()) {
            appendLine("*No bookmarks yet.*")
        } else {
            bookmarks.forEach { b ->
                append("- **${b.title}**")
                if (b.snippet.isNotBlank()) {
                    append(" — ${b.snippet}")
                }
                appendLine()
            }
        }
    }

    fun exportStudyZipBytes(
        bookmarks: List<BookmarkEntity>,
        notes: List<NoteEntity>,
        highlights: List<HighlightEntity> = emptyList(),
        lastRead: LastReadEntity? = null,
        settings: Map<String, String> = emptyMap(),
        studyBooksDir: File? = null,
    ): ByteArray {
        val backupJson = encodeBackupJson(
            bookmarks = bookmarks,
            notes = notes,
            highlights = highlights,
            lastRead = lastRead,
            settings = settings,
        )
        val markdown = renderStudyMarkdown(bookmarks, notes)
        val studyFiles = studyBooksDir?.takeIf { it.isDirectory }
            ?.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") }
            ?.sortedBy { it.name.lowercase(Locale.US) }
            .orEmpty()

        val readme = buildString {
            appendLine("Gospel Library — Full Study Backup (v2)")
            appendLine("=======================================")
            appendLine("Notes:        ${notes.size}")
            appendLine("Bookmarks:    ${bookmarks.size}")
            appendLine("Highlights:   ${highlights.size}")
            appendLine("Settings:     ${settings.size} (Paragraph Mode, Home shortcuts, wheel & dictionaries)")
            if (studyFiles.isNotEmpty()) {
                appendLine("Study Files:  ${studyFiles.size}")
            }
            appendLine()
            appendLine("To restore on any Light Phone via the Light Phone Dashboard:")
            appendLine("  1. Connect your phone to the Light Phone Dashboard (Tool Manager) and select Gospel Library.")
            appendLine("  2. Open \"Restore / Import Backup\" and upload this .zip (or $BACKUP_JSON_NAME).")
            appendLine("  3. Open Gospel Library (or tap \"Sync Now\" in Settings -> Backup & Restore).")
        }

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun addText(name: String, text: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            addText("README.txt", readme)
            addText(BACKUP_JSON_NAME, backupJson)
            addText(BACKUP_MD_NAME, markdown)
            for (file in studyFiles) {
                runCatching {
                    zos.putNextEntry(ZipEntry("study_books/${file.name}"))
                    zos.write(file.readBytes())
                    zos.closeEntry()
                }
            }
        }
        return baos.toByteArray()
    }

    /**
     * Filters [incoming] against [existing] so repeated restores never create duplicate
     * bookmarks, notes, or highlights.
     */
    fun filterNewBookmarks(
        existing: List<BookmarkEntity>,
        incoming: List<GospelBookmarkBackupDto>,
    ): List<BookmarkEntity> {
        val seen = existing.map { Triple(it.contentId, it.verseNumber, it.scrollPermille) }.toMutableSet()
        return incoming.mapNotNull { dto ->
            val key = Triple(dto.contentId, dto.verseNumber, dto.scrollPermille)
            if (!seen.add(key)) return@mapNotNull null
            BookmarkEntity(
                contentId = dto.contentId,
                title = dto.title,
                snippet = dto.snippet,
                verseNumber = dto.verseNumber,
                scrollPermille = dto.scrollPermille.coerceIn(0, 1000),
                createdAt = dto.createdAt,
            )
        }
    }

    fun filterNewNotes(
        existing: List<NoteEntity>,
        incoming: List<GospelNoteBackupDto>,
    ): List<NoteEntity> {
        val seen = existing.map {
            listOf(it.contentId, it.anchorsEncoded, it.quotedText.trim(), it.noteText.trim())
        }.toMutableSet()
        return incoming.mapNotNull { dto ->
            val key = listOf(dto.contentId, dto.anchorsEncoded, dto.quotedText.trim(), dto.noteText.trim())
            if (!seen.add(key)) return@mapNotNull null
            NoteEntity(
                contentId = dto.contentId,
                bookTitle = dto.bookTitle,
                chapterTitle = dto.chapterTitle,
                anchorsEncoded = dto.anchorsEncoded,
                quotedText = dto.quotedText,
                noteText = dto.noteText,
                scrollPermille = dto.scrollPermille.coerceIn(0, 1000),
                createdAt = dto.createdAt,
                updatedAt = dto.updatedAt,
            )
        }
    }

    fun filterNewHighlights(
        existing: List<HighlightEntity>,
        incoming: List<GospelHighlightBackupDto>,
    ): List<HighlightEntity> {
        val seen = existing.map { it.contentId to it.verseNumber }.toMutableSet()
        return incoming.mapNotNull { dto ->
            if (!seen.add(dto.contentId to dto.verseNumber)) return@mapNotNull null
            HighlightEntity(
                contentId = dto.contentId,
                verseNumber = dto.verseNumber,
                createdAt = dto.createdAt,
            )
        }
    }

    /**
     * Restores an uploaded `.zip` or `.json` backup (or saves a custom `.txt`/`.md` study file)
     * directly into [repository]. Used by Light Phone Dashboard Import.
     */
    suspend fun restoreUploadedBytes(
        fileName: String,
        bytes: ByteArray,
        repository: GospelRepository,
    ): GospelStudyImportResult = withContext(Dispatchers.IO) {
        val safeName = sanitizeFileName(fileName)
        val ext = safeName.substringAfterLast('.', "").lowercase(Locale.US)
        val filesDir = repository.filesDirOrNull()

        var bookmarksAdded = 0
        var notesAdded = 0
        var highlightsAdded = 0
        var settingsRestored = 0
        var studyFilesAdded = 0
        var processed = 0

        when (ext) {
            "json" -> {
                val dto = decodeBackupJson(bytes.toString(Charsets.UTF_8))
                val res = repository.importStudyBackup(dto, includeSettings = true)
                bookmarksAdded += res.bookmarksAdded
                notesAdded += res.notesAdded
                highlightsAdded += res.highlightsAdded
                settingsRestored += res.settingsRestored
                processed = 1
            }
            "zip" -> {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        if (!entry.isDirectory && !name.contains("__MACOSX") && !name.contains("..")) {
                            val entryBytes = zis.readBytes()
                            when {
                                name.endsWith(".json", ignoreCase = true) -> {
                                    runCatching {
                                        val dto = decodeBackupJson(entryBytes.toString(Charsets.UTF_8))
                                        val res = repository.importStudyBackup(dto, includeSettings = true)
                                        bookmarksAdded += res.bookmarksAdded
                                        notesAdded += res.notesAdded
                                        highlightsAdded += res.highlightsAdded
                                        settingsRestored += res.settingsRestored
                                        processed = 1
                                    }
                                }
                                name.startsWith("study_books/", ignoreCase = true) && filesDir != null -> {
                                    val baseName = sanitizeFileName(name.substringAfterLast('/'))
                                    if (baseName.isNotBlank()) {
                                        writeAtomically(File(studyBooksDir(filesDir), baseName), entryBytes)
                                        studyFilesAdded++
                                        processed = 1
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            "txt", "md" -> {
                if (filesDir != null) {
                    writeAtomically(File(studyBooksDir(filesDir), safeName), bytes)
                    studyFilesAdded++
                    processed = 1
                }
            }
        }

        if (processed > 0) {
            writeMirrorFilesInternal(repository)
        }

        GospelStudyImportResult(
            bookmarksAdded = bookmarksAdded,
            notesAdded = notesAdded,
            highlightsAdded = highlightsAdded,
            settingsRestored = settingsRestored,
            studyFilesAdded = studyFilesAdded,
            filesProcessed = processed,
        )
    }

    /**
     * Checks `files/shared/study_backup/gospel_study_backup.json` for external updates (such as a
     * LightOS Cloud Backup restore on a fresh install or a file uploaded directly into `study_backup/`
     * from the Light Phone Dashboard) and imports them deduplicated before the mirror can ever be
     * overwritten.
     */
    suspend fun restoreFromStudyBackupMirrorIfNeeded(
        repository: GospelRepository,
    ): GospelStudyImportResult = withContext(Dispatchers.IO) {
        val filesDir = repository.filesDirOrNull() ?: return@withContext GospelStudyImportResult()
        importMutex.withLock {
            restoreExternalMirrorLocked(filesDir, repository)
        }
    }

    private suspend fun restoreExternalMirrorLocked(
        filesDir: File,
        repository: GospelRepository,
    ): GospelStudyImportResult {
        if (!hasExternalMirrorUpdate(filesDir)) return GospelStudyImportResult()
        val mirrorJson = File(studyBackupDir(filesDir), BACKUP_JSON_NAME)
        val raw = runCatching { mirrorJson.readText(Charsets.UTF_8) }.getOrNull()
            ?: return GospelStudyImportResult()
        val dto = runCatching { decodeBackupJson(raw) }.getOrNull()
            ?: return GospelStudyImportResult()
        // Restore portable settings automatically on fresh installs (no reader_prefs.txt yet)
        // or when the user replaced the mirror after we had already established a baseline hash.
        val hasMetaBaseline = mirrorMetaFile(filesDir).isFile
        val shouldApplySettings = hasMetaBaseline || !repository.hasSavedPrefsOnDisk()
        return repository.importStudyBackup(dto, includeSettings = shouldApplySettings)
    }

    suspend fun syncSharedBackupMirror(repository: GospelRepository) = withContext(Dispatchers.IO) {
        val filesDir = repository.filesDirOrNull() ?: return@withContext
        // Safety guard: never overwrite an externally restored mirror (e.g., LightOS Cloud Backup)
        // with an empty local DB before importing its contents first.
        if (hasExternalMirrorUpdate(filesDir)) {
            restoreFromStudyBackupMirrorIfNeeded(repository)
        }
        writeMirrorFilesInternal(repository)
    }

    private suspend fun writeMirrorFilesInternal(repository: GospelRepository) {
        val filesDir = repository.filesDirOrNull() ?: return
        mirrorMutex.withLock {
            runCatching {
                val dir = studyBackupDir(filesDir)
                val bookmarks = repository.getAllBookmarksSync()
                val notes = repository.getAllNotesSync()
                val highlights = repository.getAllHighlightsSync()
                val lastRead = repository.getLastReadSync()
                val settings = repository.getPortableSettingsSync()
                val jsonBytes = encodeBackupJson(
                    bookmarks = bookmarks,
                    notes = notes,
                    highlights = highlights,
                    lastRead = lastRead,
                    settings = settings,
                ).toByteArray(Charsets.UTF_8)
                writeAtomically(File(dir, BACKUP_JSON_NAME), jsonBytes)
                writeAtomically(
                    File(dir, BACKUP_MD_NAME),
                    renderStudyMarkdown(bookmarks, notes).toByteArray(Charsets.UTF_8),
                )
                writeAtomically(
                    mirrorMetaFile(filesDir),
                    sha256Hex(jsonBytes).toByteArray(Charsets.UTF_8),
                )
            }
        }
    }

    suspend fun processUsbImportFolder(repository: GospelRepository): GospelStudyImportResult =
        withContext(Dispatchers.IO) {
            val filesDir = repository.filesDirOrNull() ?: return@withContext GospelStudyImportResult()
            importMutex.withLock {
                val dropDir = importDir(filesDir)
                val files = dropDir.walkTopDown()
                    .filter { it.isFile && !it.name.startsWith(".") }
                    .sortedBy { it.lastModified() }
                    .toList()
                if (files.isEmpty()) return@withLock GospelStudyImportResult()

                var bookmarksAdded = 0
                var notesAdded = 0
                var highlightsAdded = 0
                var settingsRestored = 0
                var studyFilesAdded = 0
                var filesProcessed = 0

                for (file in files) {
                    val res = runCatching {
                        restoreUploadedBytes(file.name, file.readBytes(), repository)
                    }.getOrNull()
                    if (res != null && res.filesProcessed > 0) {
                        bookmarksAdded += res.bookmarksAdded
                        notesAdded += res.notesAdded
                        highlightsAdded += res.highlightsAdded
                        settingsRestored += res.settingsRestored
                        studyFilesAdded += res.studyFilesAdded
                        filesProcessed++
                        runCatching { file.delete() }
                    }
                }

                GospelStudyImportResult(
                    bookmarksAdded = bookmarksAdded,
                    notesAdded = notesAdded,
                    highlightsAdded = highlightsAdded,
                    settingsRestored = settingsRestored,
                    studyFilesAdded = studyFilesAdded,
                    filesProcessed = filesProcessed,
                )
            }
        }

    /**
     * Full bidirectional sync with the Light Phone Dashboard & LightOS Cloud Backup folders:
     * 1. Restores any externally restored `study_backup/gospel_study_backup.json` (Cloud Backup / Dashboard).
     * 2. Processes any `.zip` / `.json` / `.txt` / `.md` dropped into `import/` via Dashboard.
     * 3. Refreshes `study_backup/gospel_study_backup.json` and `Gospel_Library_Notes.md`.
     */
    suspend fun syncWithDashboard(repository: GospelRepository): GospelStudyImportResult =
        withContext(Dispatchers.IO) {
            val mirrorRestored = restoreFromStudyBackupMirrorIfNeeded(repository)
            val importRestored = processUsbImportFolder(repository)
            writeMirrorFilesInternal(repository)
            mirrorRestored + importRestored
        }

    suspend fun getMirrorStatus(repository: GospelRepository): GospelBackupMirrorStatus =
        withContext(Dispatchers.IO) {
            val filesDir = repository.filesDirOrNull()
            val notes = repository.getAllNotesSync().size
            val bookmarks = repository.getAllBookmarksSync().size
            val highlights = repository.getAllHighlightsSync().size
            val mirrorFile = filesDir?.let { File(studyBackupDir(it), BACKUP_JSON_NAME) }
            val lastSynced = mirrorFile?.takeIf { it.isFile && it.length() > 0L }?.lastModified()
            val pendingImport = filesDir?.let { dir ->
                val hasDropFiles = importDir(dir).walkTopDown()
                    .any { it.isFile && !it.name.startsWith(".") }
                hasDropFiles || hasExternalMirrorUpdate(dir)
            } ?: false
            GospelBackupMirrorStatus(
                noteCount = notes,
                bookmarkCount = bookmarks,
                highlightCount = highlights,
                lastSyncedEpochMs = lastSynced,
                hasPendingImport = pendingImport,
            )
        }

    private fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val cleaned = base.replace(Regex("""[^\w.\- ()]"""), "_").take(120)
        return cleaned.ifBlank { "backup.zip" }
    }

    private fun writeAtomically(dest: File, bytes: ByteArray) {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, ".${dest.name}.tmp")
        try {
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}
