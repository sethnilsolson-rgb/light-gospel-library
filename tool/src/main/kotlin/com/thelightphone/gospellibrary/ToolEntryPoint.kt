package com.thelightphone.gospellibrary

import android.util.Log
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.data.GospelStudyBackup
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.sdk.EntryPoint
import com.thelightphone.sdk.LightEntryPoint
import com.thelightphone.sdk.LightJob
import com.thelightphone.sdk.LightJobHandler
import com.thelightphone.sdk.LightJobResult
import com.thelightphone.sdk.buildDatabase
import com.thelightphone.sdk.shared.LightServerData
import com.thelightphone.toolmanager.ClientLeafNode
import com.thelightphone.toolmanager.ClientToolManifest
import com.thelightphone.toolmanager.FileBrowserSpec
import com.thelightphone.toolmanager.JobSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val GOSPEL_EXPORT_JOB_KEY = "export-study"

@LightJob(GOSPEL_EXPORT_JOB_KEY)
val gospelExportStudyJob: LightJobHandler = { ctx, _ ->
    val repo = GospelRepository.getInstance(
        dbProvider = {
            ctx.buildDatabase(
                GospelDatabase::class.java,
                GospelRepository.DATABASE_NAME,
            ) {
                addMigrations(
                    GospelDatabase.MIGRATION_2_3,
                    GospelDatabase.MIGRATION_3_4,
                    GospelDatabase.MIGRATION_4_5,
                    GospelDatabase.MIGRATION_5_6,
                    GospelDatabase.MIGRATION_6_7,
                )
                fallbackToDestructiveMigration()
            }
        },
        assetStreamProvider = { path -> ctx.readAsset(path).inputStream() },
        filesDir = ctx.filesDir,
    )
    GospelStudyBackup.syncWithDashboard(repo)
    val bookmarks = repo.getAllBookmarksSync()
    val notes = repo.getAllNotesSync()
    val highlights = repo.getAllHighlightsSync()
    val lastRead = repo.getLastReadSync()
    val settings = repo.getPortableSettingsSync()
    val studyBooksDir = GospelStudyBackup.studyBooksDir(ctx.filesDir)
    val zipBytes = GospelStudyBackup.exportStudyZipBytes(
        bookmarks = bookmarks,
        notes = notes,
        highlights = highlights,
        lastRead = lastRead,
        settings = settings,
        studyBooksDir = studyBooksDir,
    )
    GospelStudyBackup.cleanOldExportZips(ctx.filesDir, GOSPEL_EXPORT_JOB_KEY)
    val dateStamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val fileName = "GospelLibrary-FullBackup-$dateStamp.zip"
    ctx.fileShare.writeBytes("$GOSPEL_EXPORT_JOB_KEY/$fileName", zipBytes)
    LightJobResult.Success(
        outputFilePath = fileName,
        message = "Exported ${notes.size} notes, ${bookmarks.size} bookmarks, ${highlights.size} highlights, and ${settings.size} settings.",
    )
}

@EntryPoint
object ToolEntryPoint : LightEntryPoint {
    private val _usbUpdateCount = MutableStateFlow(0L)
    val usbUpdateCount: StateFlow<Long> = _usbUpdateCount.asStateFlow()

    override suspend fun onToolCreate(
        serverData: StateFlow<LightServerData?>,
    ) {
        Log.d("GospelLibrary", "Gospel Library tool initialized")
    }

    override suspend fun onPushNotification(
        data: ByteArray,
    ) {
        // Gospel library is an offline reader tool
    }

    override fun getToolManagerManifest(): ClientToolManifest = ClientToolManifest(
        title = "Gospel Library",
        roots = listOf(
            ClientLeafNode(
                FileBrowserSpec(
                    label = "Study Backup (Auto-Synced)",
                    path = "study_backup",
                    headerText = "Automatically updated whenever you save notes, bookmarks, highlights, or change settings. Included in LightOS Cloud Backups — download gospel_study_backup.json or readable Gospel_Library_Notes.md anytime.",
                ),
                canBeBackedUp = true,
            ),
            ClientLeafNode(
                FileBrowserSpec(
                    label = "Restore / Import Backup",
                    path = "import",
                    headerText = "Upload a GospelLibrary-FullBackup .zip or gospel_study_backup.json here from the Light Phone Dashboard to restore notes, underlines, bookmarks, highlights, reading progress, and settings (duplicates are skipped automatically).",
                ),
                canBeBackedUp = false,
            ),
            ClientLeafNode(
                JobSpec(
                    label = "Export Full Backup (.zip)",
                    path = GOSPEL_EXPORT_JOB_KEY,
                    headerText = "Packages all study notes, underlined passages, bookmarks, highlights, reading progress, and preferences (Paragraph Mode, Home shortcuts, wheel & dictionaries) into a portable .zip (JSON + Markdown) ready to download from the Light Phone Dashboard.",
                    buttonText = "Export Backup ZIP",
                ),
            ),
        ),
    )

    override suspend fun onToolManagerDataUpdate() {
        super.onToolManagerDataUpdate()
        GospelRepository.peekInstance()?.let { repo ->
            GospelStudyBackup.syncWithDashboard(repo)
        }
        _usbUpdateCount.value = System.currentTimeMillis()
    }
}
