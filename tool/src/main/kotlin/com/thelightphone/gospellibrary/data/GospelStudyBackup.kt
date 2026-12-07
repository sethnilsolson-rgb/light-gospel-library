package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.db.BookmarkEntity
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
data class GospelStudyBackupDto(
    val formatVersion: Int = 1,
    val exportedAtEpochMs: Long = System.currentTimeMillis(),
    val bookmarks: List<GospelBookmarkBackupDto> = emptyList(),
    val notes: List<GospelNoteBackupDto> = emptyList(),
)

data class GospelStudyImportResult(
    val bookmarksAdded: Int = 0,
    val notesAdded: Int = 0,
    val filesProcessed: Int = 0,
)

/**
 * Handles portable JSON + Markdown export, deduplicated restore, and LightOS USB Dashboard /
 * Cloud Backup mirroring (`files/shared/study_backup/` and `files/shared/import/`) for
 * Gospel Library study notes, underlined passages, and bookmarks.
 */
object GospelStudyBackup {

    const val BACKUP_JSON_NAME = "gospel_study_backup.json"
    const val BACKUP_MD_NAME = "Gospel_Library_Notes.md"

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

    fun importDir(filesDir: File): File =
        File(sharedRoot(filesDir), "import").apply { if (!exists()) mkdirs() }

    fun encodeBackupJson(
        bookmarks: List<BookmarkEntity>,
        notes: List<NoteEntity>,
        exportedAtEpochMs: Long = System.currentTimeMillis(),
    ): String {
        val dto = GospelStudyBackupDto(
            formatVersion = 1,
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
    ): ByteArray {
        val backupJson = encodeBackupJson(bookmarks, notes)
        val markdown = renderStudyMarkdown(bookmarks, notes)
        val readme = buildString {
            appendLine("Gospel Library — Study Notes & Bookmarks Backup")
            appendLine("===============================================")
            appendLine("Notes:     ${notes.size}")
            appendLine("Bookmarks: ${bookmarks.size}")
            appendLine()
            appendLine("- $BACKUP_JSON_NAME  Lossless backup (drop into Gospel Library's Import folder on Light Dashboard to restore).")
            appendLine("- $BACKUP_MD_NAME    Human-readable Markdown copy of all your notes, underlines, and bookmarks.")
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
        }
        return baos.toByteArray()
    }

    /**
     * Filters [incoming] against [existing] so repeated restores never create duplicate
     * bookmarks or notes.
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

    suspend fun syncSharedBackupMirror(repository: GospelRepository) = withContext(Dispatchers.IO) {
        val filesDir = repository.filesDirOrNull() ?: return@withContext
        mirrorMutex.withLock {
            runCatching {
                val dir = studyBackupDir(filesDir)
                val bookmarks = repository.getAllBookmarksSync()
                val notes = repository.getAllNotesSync()
                writeAtomically(
                    File(dir, BACKUP_JSON_NAME),
                    encodeBackupJson(bookmarks, notes).toByteArray(Charsets.UTF_8),
                )
                writeAtomically(
                    File(dir, BACKUP_MD_NAME),
                    renderStudyMarkdown(bookmarks, notes).toByteArray(Charsets.UTF_8),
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
                var filesProcessed = 0

                for (file in files) {
                    val ext = file.extension.lowercase(Locale.US)
                    val payloads = mutableListOf<String>()
                    runCatching {
                        when (ext) {
                            "json" -> payloads += file.readText(Charsets.UTF_8)
                            "zip" -> {
                                ZipInputStream(ByteArrayInputStream(file.readBytes())).use { zis ->
                                    var entry = zis.nextEntry
                                    while (entry != null) {
                                        if (!entry.isDirectory && entry.name.endsWith(".json", ignoreCase = true) && !entry.name.contains("__MACOSX")) {
                                            payloads += zis.readBytes().toString(Charsets.UTF_8)
                                        }
                                        zis.closeEntry()
                                        entry = zis.nextEntry
                                    }
                                }
                            }
                        }
                    }

                    var fileImported = false
                    for (raw in payloads) {
                        runCatching {
                            val dto = decodeBackupJson(raw)
                            val (bAdded, nAdded) = repository.importStudyBackup(dto)
                            bookmarksAdded += bAdded
                            notesAdded += nAdded
                            fileImported = true
                        }
                    }
                    if (fileImported) {
                        filesProcessed++
                        runCatching { file.delete() }
                    }
                }

                if (filesProcessed > 0) {
                    syncSharedBackupMirror(repository)
                }

                GospelStudyImportResult(
                    bookmarksAdded = bookmarksAdded,
                    notesAdded = notesAdded,
                    filesProcessed = filesProcessed,
                )
            }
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
