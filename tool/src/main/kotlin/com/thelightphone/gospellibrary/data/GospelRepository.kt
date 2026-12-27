package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.db.BookmarkEntity
import com.thelightphone.gospellibrary.db.ConferenceTalkEntity
import com.thelightphone.gospellibrary.db.DownloadedLanguageEntity
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.gospellibrary.db.HighlightEntity
import com.thelightphone.gospellibrary.db.LastReadEntity
import com.thelightphone.gospellibrary.db.NoteEntity
import com.thelightphone.gospellibrary.db.SyncedHandbookChapterEntity
import com.thelightphone.gospellibrary.db.SyncedHymnEntity
import com.thelightphone.gospellibrary.model.BibleTranslation
import com.thelightphone.gospellibrary.model.ComeFollowMeWeek
import com.thelightphone.gospellibrary.model.ConferencePeriod
import com.thelightphone.gospellibrary.model.ConferenceSessionGroup
import com.thelightphone.gospellibrary.model.ConferenceTalk
import com.thelightphone.gospellibrary.model.ContentChapter
import com.thelightphone.gospellibrary.model.ContentType
import com.thelightphone.gospellibrary.model.DictionaryScopeHelper
import com.thelightphone.gospellibrary.model.EnglishDictionaryPack
import com.thelightphone.gospellibrary.model.GospelLanguage
import com.thelightphone.gospellibrary.model.HandbookChapterItem
import com.thelightphone.gospellibrary.model.HomeShortcut
import com.thelightphone.gospellibrary.model.HymnBook
import com.thelightphone.gospellibrary.model.HymnItem
import com.thelightphone.gospellibrary.model.ReaderFontSize
import com.thelightphone.gospellibrary.model.ReaderPageMode
import com.thelightphone.gospellibrary.model.ReadingTrailEntry
import com.thelightphone.gospellibrary.model.StudyScreenEntry
import com.thelightphone.gospellibrary.model.StudySessionReducer
import com.thelightphone.gospellibrary.model.StudySessionState
import com.thelightphone.gospellibrary.model.WordLookupResult
import com.thelightphone.gospellibrary.ui.WheelSensitivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class ConferenceSyncStatus(
    val message: String,
    val downloadedNew: Boolean,
)

data class HymnSyncStatus(
    val message: String,
    val downloadedCount: Int,
)

data class HandbookSyncStatus(
    val message: String,
    val updatedCount: Int,
)

data class ComeFollowMeSyncStatus(
    val message: String,
    val updatedCount: Int,
)

class GospelRepository(
    private val database: GospelDatabase,
    var assetStreamProvider: ((String) -> InputStream?)? = null,
    private var appFilesDir: File? = null,
) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefsLock = Any()
    private val studySessionLock = Any()
    private val userModifiedStudySession = AtomicBoolean(false)
    private val userModifiedPageMode = AtomicBoolean(false)
    private val userModifiedFontSize = AtomicBoolean(false)
    private val userModifiedShortcut1 = AtomicBoolean(false)
    private val userModifiedShortcut2 = AtomicBoolean(false)
    private val userModifiedBibleTranslation = AtomicBoolean(false)
    private val userModifiedWheelControls = AtomicBoolean(false)
    private val userModifiedWheelSensitivity = AtomicBoolean(false)
    private val userModifiedWheelAcceleration = AtomicBoolean(false)
    private val userModifiedWheelInverted = AtomicBoolean(false)
    private val userModifiedBookmarkOnLeft = AtomicBoolean(false)
    private val userModifiedParagraphMode = AtomicBoolean(false)
    private val userModifiedGlobalEnglishDict = AtomicBoolean(false)
    private val userModifiedOnlineEnglishDict = AtomicBoolean(false)
    private val userModifiedDictOverrides = AtomicBoolean(false)

    private val _pageMode = MutableStateFlow(ReaderPageMode.SCROLL)
    val pageMode: StateFlow<ReaderPageMode> = _pageMode.asStateFlow()

    private val _paragraphMode = MutableStateFlow(false)
    val paragraphMode: StateFlow<Boolean> = _paragraphMode.asStateFlow()

    private val _fontSize = MutableStateFlow(ReaderFontSize.REGULAR)
    val fontSize: StateFlow<ReaderFontSize> = _fontSize.asStateFlow()

    private val _wheelControlsEnabled = MutableStateFlow(true)
    val wheelControlsEnabled: StateFlow<Boolean> = _wheelControlsEnabled.asStateFlow()

    private val _wheelSensitivity = MutableStateFlow(WheelSensitivity.BALANCED)
    val wheelSensitivity: StateFlow<WheelSensitivity> = _wheelSensitivity.asStateFlow()

    private val _wheelSpinAcceleration = MutableStateFlow(true)
    val wheelSpinAcceleration: StateFlow<Boolean> = _wheelSpinAcceleration.asStateFlow()

    private val _wheelInverted = MutableStateFlow(false)
    val wheelInverted: StateFlow<Boolean> = _wheelInverted.asStateFlow()

    private val _bookmarkOnLeft = MutableStateFlow(true)
    val bookmarkOnLeft: StateFlow<Boolean> = _bookmarkOnLeft.asStateFlow()

    private val _globalEnglishDict = MutableStateFlow(EnglishDictionaryPack.WEBSTER_1828)
    val globalEnglishDict: StateFlow<EnglishDictionaryPack> = _globalEnglishDict.asStateFlow()

    private val _onlineEnglishDictEnabled = MutableStateFlow(false)
    val onlineEnglishDictEnabled: StateFlow<Boolean> = _onlineEnglishDictEnabled.asStateFlow()

    private val _dictOverrides = MutableStateFlow<Map<String, String>>(emptyMap())
    val dictOverrides: StateFlow<Map<String, String>> = _dictOverrides.asStateFlow()

    private val _englishDictCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val englishDictCounts: StateFlow<Map<String, Int>> = _englishDictCounts.asStateFlow()

    private val _homeShortcut1 = MutableStateFlow(HomeShortcut.DEFAULT_PRIMARY)
    val homeShortcut1: StateFlow<HomeShortcut> = _homeShortcut1.asStateFlow()

    private val _homeShortcut2 = MutableStateFlow(HomeShortcut.DEFAULT_SECONDARY)
    val homeShortcut2: StateFlow<HomeShortcut> = _homeShortcut2.asStateFlow()

    private val _downloadedBibleTranslations =
        MutableStateFlow<List<BibleTranslation>>(BibleTranslationService.getDownloadedTranslations(null))
    val downloadedBibleTranslations: StateFlow<List<BibleTranslation>> =
        _downloadedBibleTranslations.asStateFlow()

    private val _activeBibleTranslation = MutableStateFlow(BibleTranslation.KJV)
    val activeBibleTranslation: StateFlow<BibleTranslation> = _activeBibleTranslation.asStateFlow()

    private val _comeFollowMeWeeks = MutableStateFlow<List<ComeFollowMeWeek>>(emptyList())
    val comeFollowMeWeeks: StateFlow<List<ComeFollowMeWeek>> = _comeFollowMeWeeks.asStateFlow()

    private val _studySession = MutableStateFlow(StudySessionState())
    val studySession: StateFlow<StudySessionState> = _studySession.asStateFlow()

    internal fun filesDirOrNull(): File? = appFilesDir

    init {
        refreshDownloadedBibleTranslations()
        ioScope.launch {
            Bom1830ParagraphBreaks.ensureLoaded(assetStreamProvider)
            BibleParagraphBreaks.ensureLoaded(assetStreamProvider)
            GeneralConferenceData.ensureBundledLoaded(assetStreamProvider)
            HymnsData.ensureBundledLoaded(assetStreamProvider)
            HandbookData.ensureBundledLoaded(assetStreamProvider)
            ComeFollowMeData.ensureLoaded(assetStreamProvider, appFilesDir)
            _comeFollowMeWeeks.value = ComeFollowMeData.getAllWeeks()
            refreshDownloadedBibleTranslations()
            loadReaderPrefsFromDisk()
            loadStudySessionFromDisk()
            refreshEnglishDictCounts()
        }
    }

    internal fun attachFilesDir(dir: File?) {
        if (dir != null && appFilesDir == null) {
            appFilesDir = dir
            refreshDownloadedBibleTranslations()
            ioScope.launch {
                Bom1830ParagraphBreaks.ensureLoaded(assetStreamProvider)
                BibleParagraphBreaks.ensureLoaded(assetStreamProvider)
                ComeFollowMeData.ensureLoaded(assetStreamProvider, dir)
                _comeFollowMeWeeks.value = ComeFollowMeData.getAllWeeks()
                refreshDownloadedBibleTranslations()
                loadReaderPrefsFromDisk()
                loadStudySessionFromDisk()
                refreshEnglishDictCounts()
            }
        }
    }

    private fun studySessionFile(): File? = appFilesDir?.let { File(it, "study_screens.txt") }

    private fun loadStudySessionFromDisk() {
        val file = studySessionFile() ?: return
        synchronized(studySessionLock) {
            if (userModifiedStudySession.get() || !file.isFile) return
            runCatching {
                val decoded = StudySessionReducer.decodeState(file.readText(Charsets.UTF_8))
                if (decoded.screens.isNotEmpty() && !userModifiedStudySession.get()) {
                    _studySession.value = decoded
                }
            }
        }
    }

    private fun persistStudySessionAsync(snapshot: StudySessionState) {
        ioScope.launch {
            val file = studySessionFile() ?: return@launch
            synchronized(studySessionLock) {
                runCatching {
                    val tmp = File(file.parentFile, "${file.name}.tmp")
                    tmp.writeText(StudySessionReducer.encodeState(snapshot), Charsets.UTF_8)
                    if (!tmp.renameTo(file)) {
                        file.writeText(StudySessionReducer.encodeState(snapshot), Charsets.UTF_8)
                        tmp.delete()
                    }
                }
            }
        }
    }

    private fun mutateStudySession(transform: (StudySessionState) -> StudySessionState): StudySessionState {
        val updated = synchronized(studySessionLock) {
            userModifiedStudySession.set(true)
            val next = transform(_studySession.value)
            _studySession.value = next
            next
        }
        persistStudySessionAsync(updated)
        return updated
    }

    fun syncActiveStudyScreen(
        chapter: ContentChapter,
        scrollPermille: Int,
        bibleTranslation: BibleTranslation,
        departingScrollPermille: Int? = null,
        departingTranslation: BibleTranslation? = null,
        recordInTrail: Boolean = true,
    ) {
        val subtitle = chapter.subtitle?.takeIf { it.isNotBlank() } ?: defaultSubtitleForContentId(chapter.id)
        mutateStudySession { state ->
            StudySessionReducer.openExternalOrSyncActive(
                state = state,
                contentId = chapter.id,
                title = chapter.title,
                subtitle = subtitle,
                scrollPermille = scrollPermille,
                bibleTranslationId = bibleTranslation.id,
                departingScrollPermille = departingScrollPermille,
                departingTranslationId = departingTranslation?.id,
                recordInTrail = recordInTrail,
            )
        }
    }

    fun openChapterInNewStudyScreen(
        chapter: ContentChapter,
        scrollPermille: Int = 0,
        bibleTranslation: BibleTranslation = _activeBibleTranslation.value,
        departingScrollPermille: Int? = null,
        departingTranslation: BibleTranslation? = null,
    ) {
        val subtitle = chapter.subtitle?.takeIf { it.isNotBlank() } ?: defaultSubtitleForContentId(chapter.id)
        mutateStudySession { state ->
            StudySessionReducer.openInNewScreen(
                state = state,
                contentId = chapter.id,
                title = chapter.title,
                subtitle = subtitle,
                scrollPermille = scrollPermille,
                bibleTranslationId = bibleTranslation.id,
                departingScrollPermille = departingScrollPermille,
                departingTranslationId = departingTranslation?.id,
            )
        }
    }

    fun switchStudyScreen(
        targetScreenId: String,
        departingScrollPermille: Int?,
        departingTranslation: BibleTranslation?,
    ): StudyScreenEntry? {
        val next = mutateStudySession { state ->
            StudySessionReducer.switchToScreen(
                state = state,
                targetScreenId = targetScreenId,
                departingScrollPermille = departingScrollPermille,
                departingTranslationId = departingTranslation?.id,
            )
        }
        return next.activeScreen
    }

    fun closeStudyScreen(screenId: String): StudyScreenEntry? {
        val previousActiveId = _studySession.value.activeScreenId
        val next = mutateStudySession { state ->
            StudySessionReducer.closeScreen(state, screenId)
        }
        return if (previousActiveId == screenId) next.activeScreen else null
    }

    fun closeOtherStudyScreens() {
        mutateStudySession { state ->
            StudySessionReducer.closeOtherScreens(state)
        }
    }

    fun updateActiveStudyScreenScroll(
        contentId: String,
        scrollPermille: Int,
        bibleTranslation: BibleTranslation? = null,
    ) {
        val current = _studySession.value
        val active = current.activeScreen ?: return
        val clamped = scrollPermille.coerceIn(0, 1000)
        val transId = bibleTranslation?.id ?: active.bibleTranslationId
        if (active.contentId != contentId || (active.scrollPermille == clamped && active.bibleTranslationId == transId)) {
            return
        }
        mutateStudySession { state ->
            StudySessionReducer.updateActiveScroll(
                state = state,
                contentId = contentId,
                scrollPermille = clamped,
                bibleTranslationId = transId,
            )
        }
    }

    fun stepBackInReadingTrail(
        currentScrollPermille: Int,
        currentTranslation: BibleTranslation,
    ): ReadingTrailEntry? {
        var dest: ReadingTrailEntry? = null
        mutateStudySession { state ->
            val (next, entry) = StudySessionReducer.goBackInTrail(
                state = state,
                currentScrollPermille = currentScrollPermille,
                currentTranslationId = currentTranslation.id,
            )
            dest = entry
            next
        }
        return dest
    }

    fun stepForwardInReadingTrail(
        currentScrollPermille: Int,
        currentTranslation: BibleTranslation,
    ): ReadingTrailEntry? {
        var dest: ReadingTrailEntry? = null
        mutateStudySession { state ->
            val (next, entry) = StudySessionReducer.goForwardInTrail(
                state = state,
                currentScrollPermille = currentScrollPermille,
                currentTranslationId = currentTranslation.id,
            )
            dest = entry
            next
        }
        return dest
    }

    private fun defaultSubtitleForContentId(contentId: String): String {
        val parts = contentId.split('/')
        return when {
            contentId.startsWith("scripture/") && parts.size >= 3 ->
                StandardWorksData.findVolume(parts[1])?.shortTitle ?: "Scriptures"
            contentId.startsWith("bofm/") -> "Book of Mormon"
            contentId.startsWith("cfm/") -> "Come, Follow Me"
            contentId.startsWith("gc/") -> "General Conference"
            contentId.startsWith("hymn/") -> "Hymns"
            contentId.startsWith("handbook/") -> "General Handbook"
            else -> ""
        }
    }

    private fun prefsFile(): File? = appFilesDir?.let { File(it, "reader_prefs.txt") }

    private fun loadReaderPrefsFromDisk() {
        val file = prefsFile() ?: return
        synchronized(prefsLock) {
            if (!file.isFile) return
            runCatching {
                val loadedOverrides = LinkedHashMap<String, String>()
                file.readLines(Charsets.UTF_8).forEach { line ->
                    val idx = line.indexOf('=')
                    if (idx > 0) {
                        val key = line.substring(0, idx).trim()
                        val value = line.substring(idx + 1)
                        when {
                            key == "pageMode" -> if (!userModifiedPageMode.get()) {
                                _pageMode.value = ReaderPageMode.fromName(value.trim())
                            }
                            key == "paragraphMode" -> if (!userModifiedParagraphMode.get()) {
                                _paragraphMode.value = value.trim().lowercase() == "true"
                            }
                            key == "fontSize" -> if (!userModifiedFontSize.get()) {
                                _fontSize.value = ReaderFontSize.fromName(value.trim())
                            }
                            key == "homeShortcut1" -> if (!userModifiedShortcut1.get()) {
                                _homeShortcut1.value = HomeShortcut.deserialize(value, HomeShortcut.DEFAULT_PRIMARY)
                            }
                            key == "homeShortcut2" -> if (!userModifiedShortcut2.get()) {
                                _homeShortcut2.value = HomeShortcut.deserialize(value, HomeShortcut.DEFAULT_SECONDARY)
                            }
                            key == "bibleTranslation" -> if (!userModifiedBibleTranslation.get()) {
                                val parsed = BibleTranslation.fromId(value)
                                _activeBibleTranslation.value =
                                    if (BibleTranslationService.isDownloaded(appFilesDir, parsed)) {
                                        parsed
                                    } else {
                                        BibleTranslation.KJV
                                    }
                            }
                            key == "wheelControlsEnabled" -> if (!userModifiedWheelControls.get()) {
                                _wheelControlsEnabled.value = value.trim().lowercase() != "false"
                            }
                            key == "wheelSensitivity" -> if (!userModifiedWheelSensitivity.get()) {
                                _wheelSensitivity.value = WheelSensitivity.fromName(value)
                            }
                            key == "wheelSpinAcceleration" -> if (!userModifiedWheelAcceleration.get()) {
                                _wheelSpinAcceleration.value = value.trim().lowercase() != "false"
                            }
                            key == "wheelInverted" -> if (!userModifiedWheelInverted.get()) {
                                val inverted = value.trim().lowercase() == "true"
                                _wheelInverted.value = inverted
                                com.thelightphone.gospellibrary.ui.WheelModeSession.inverted = inverted
                            }
                            key == "bookmarkOnLeft" -> if (!userModifiedBookmarkOnLeft.get()) {
                                _bookmarkOnLeft.value = value.trim().lowercase() != "false"
                            }
                            key == "globalEnglishDict" -> if (!userModifiedGlobalEnglishDict.get()) {
                                EnglishDictionaryPack.fromId(value)?.let { _globalEnglishDict.value = it }
                            }
                            key == "onlineEnglishDictEnabled" -> if (!userModifiedOnlineEnglishDict.get()) {
                                _onlineEnglishDictEnabled.value = value.trim().lowercase() == "true"
                            }
                            key.startsWith("dictOverride.") -> {
                                val scopeKey = key.removePrefix("dictOverride.").trim()
                                val dictId = value.trim()
                                if (scopeKey.isNotBlank() && dictId.isNotBlank()) {
                                    loadedOverrides[scopeKey] = dictId
                                }
                            }
                        }
                    }
                }
                if (!userModifiedDictOverrides.get() && loadedOverrides.isNotEmpty()) {
                    _dictOverrides.value = loadedOverrides
                }
            }
        }
    }

    private fun saveReaderPrefsToDisk(
        mode: ReaderPageMode,
        paragraphMode: Boolean,
        size: ReaderFontSize,
        shortcut1: HomeShortcut,
        shortcut2: HomeShortcut,
        bibleTranslation: BibleTranslation,
        wheelControls: Boolean,
        wheelSens: WheelSensitivity,
        wheelAccel: Boolean,
        wheelInverted: Boolean,
        bookmarkLeft: Boolean,
        globalDict: EnglishDictionaryPack,
        onlineDictEnabled: Boolean,
        dictOverrides: Map<String, String>,
    ) {
        val file = prefsFile() ?: return
        synchronized(prefsLock) {
            runCatching {
                file.parentFile?.mkdirs()
                file.writeText(
                    buildString {
                        append("pageMode=").append(mode.name).append('\n')
                        append("paragraphMode=").append(paragraphMode).append('\n')
                        append("fontSize=").append(size.name).append('\n')
                        append("homeShortcut1=").append(shortcut1.serialize()).append('\n')
                        append("homeShortcut2=").append(shortcut2.serialize()).append('\n')
                        append("bibleTranslation=").append(bibleTranslation.id).append('\n')
                        append("wheelControlsEnabled=").append(wheelControls).append('\n')
                        append("wheelSensitivity=").append(wheelSens.name).append('\n')
                        append("wheelSpinAcceleration=").append(wheelAccel).append('\n')
                        append("wheelInverted=").append(wheelInverted).append('\n')
                        append("bookmarkOnLeft=").append(bookmarkLeft).append('\n')
                        append("globalEnglishDict=").append(globalDict.id).append('\n')
                        append("onlineEnglishDictEnabled=").append(onlineDictEnabled).append('\n')
                        dictOverrides.forEach { (scopeKey, dictId) ->
                            if (scopeKey.isNotBlank() && dictId.isNotBlank()) {
                                append("dictOverride.").append(scopeKey).append('=').append(dictId).append('\n')
                            }
                        }
                    },
                    Charsets.UTF_8,
                )
            }
        }
    }

    private fun persistCurrentPrefsAsync() {
        val modeSnapshot = _pageMode.value
        val paragraphSnapshot = _paragraphMode.value
        val sizeSnapshot = _fontSize.value
        val s1Snapshot = _homeShortcut1.value
        val s2Snapshot = _homeShortcut2.value
        val bibleSnapshot = _activeBibleTranslation.value
        val wheelSnapshot = _wheelControlsEnabled.value
        val sensSnapshot = _wheelSensitivity.value
        val accelSnapshot = _wheelSpinAcceleration.value
        val invertedSnapshot = _wheelInverted.value
        val bookmarkLeftSnapshot = _bookmarkOnLeft.value
        val globalDictSnapshot = _globalEnglishDict.value
        val onlineDictSnapshot = _onlineEnglishDictEnabled.value
        val overridesSnapshot = _dictOverrides.value
        ioScope.launch {
            saveReaderPrefsToDisk(
                mode = modeSnapshot,
                paragraphMode = paragraphSnapshot,
                size = sizeSnapshot,
                shortcut1 = s1Snapshot,
                shortcut2 = s2Snapshot,
                bibleTranslation = bibleSnapshot,
                wheelControls = wheelSnapshot,
                wheelSens = sensSnapshot,
                wheelAccel = accelSnapshot,
                wheelInverted = invertedSnapshot,
                bookmarkLeft = bookmarkLeftSnapshot,
                globalDict = globalDictSnapshot,
                onlineDictEnabled = onlineDictSnapshot,
                dictOverrides = overridesSnapshot,
            )
            GospelStudyBackup.syncSharedBackupMirror(this@GospelRepository)
        }
    }

    fun setParagraphMode(enabled: Boolean) {
        userModifiedParagraphMode.set(true)
        _paragraphMode.value = enabled
        persistCurrentPrefsAsync()
    }

    fun toggleParagraphMode() {
        setParagraphMode(!_paragraphMode.value)
    }

    fun setGlobalEnglishDict(pack: EnglishDictionaryPack) {
        userModifiedGlobalEnglishDict.set(true)
        _globalEnglishDict.value = pack
        if (pack == EnglishDictionaryPack.ONLINE_MODERN) {
            userModifiedOnlineEnglishDict.set(true)
            _onlineEnglishDictEnabled.value = true
        }
        persistCurrentPrefsAsync()
    }

    fun setOnlineEnglishDictEnabled(enabled: Boolean) {
        userModifiedOnlineEnglishDict.set(true)
        _onlineEnglishDictEnabled.value = enabled
        persistCurrentPrefsAsync()
    }

    fun setDictOverride(scopeKey: String, dictId: String?) {
        userModifiedDictOverrides.set(true)
        val updated = _dictOverrides.value.toMutableMap()
        if (dictId.isNullOrBlank()) {
            updated.remove(scopeKey)
        } else {
            updated[scopeKey] = dictId
            if (dictId == EnglishDictionaryPack.ONLINE_MODERN.id) {
                userModifiedOnlineEnglishDict.set(true)
                _onlineEnglishDictEnabled.value = true
            }
        }
        _dictOverrides.value = updated
        persistCurrentPrefsAsync()
    }

    fun resolvePreferredEnglishDictId(contentId: String): String =
        DictionaryScopeHelper.resolvePreferredDictId(
            contentId = contentId,
            overrides = _dictOverrides.value,
            globalDictId = _globalEnglishDict.value.id,
        )

    fun hasSavedPrefsOnDisk(): Boolean = prefsFile()?.isFile == true

    fun getPortableSettingsSync(): Map<String, String> = buildMap {
        put("pageMode", _pageMode.value.name)
        put("paragraphMode", _paragraphMode.value.toString())
        put("fontSize", _fontSize.value.name)
        put("homeShortcut1", _homeShortcut1.value.serialize())
        put("homeShortcut2", _homeShortcut2.value.serialize())
        put("bibleTranslation", _activeBibleTranslation.value.id)
        put("bookmarkOnLeft", _bookmarkOnLeft.value.toString())
        put("wheelControlsEnabled", _wheelControlsEnabled.value.toString())
        put("wheelSensitivity", _wheelSensitivity.value.name)
        put("wheelSpinAcceleration", _wheelSpinAcceleration.value.toString())
        put("wheelInverted", _wheelInverted.value.toString())
        put("globalEnglishDict", _globalEnglishDict.value.id)
        put("onlineEnglishDictEnabled", _onlineEnglishDictEnabled.value.toString())
        _dictOverrides.value.forEach { (scopeKey, dictId) ->
            put("dictOverride.$scopeKey", dictId)
        }
    }

    fun applyPortableSettings(settings: Map<String, String>): Int {
        if (settings.isEmpty()) return 0
        var applied = 0
        val updatedOverrides = _dictOverrides.value.toMutableMap()
        var overridesChanged = false
        settings.forEach { (key, value) ->
            when {
                key == "pageMode" -> {
                    userModifiedPageMode.set(true)
                    _pageMode.value = ReaderPageMode.fromName(value)
                    applied++
                }
                key == "paragraphMode" -> {
                    userModifiedParagraphMode.set(true)
                    _paragraphMode.value = value.trim().lowercase() == "true"
                    applied++
                }
                key == "fontSize" -> {
                    userModifiedFontSize.set(true)
                    _fontSize.value = ReaderFontSize.fromName(value)
                    applied++
                }
                key == "homeShortcut1" -> {
                    userModifiedShortcut1.set(true)
                    _homeShortcut1.value = HomeShortcut.deserialize(value, HomeShortcut.DEFAULT_PRIMARY)
                    applied++
                }
                key == "homeShortcut2" -> {
                    userModifiedShortcut2.set(true)
                    _homeShortcut2.value = HomeShortcut.deserialize(value, HomeShortcut.DEFAULT_SECONDARY)
                    applied++
                }
                key == "bibleTranslation" -> {
                    val parsed = BibleTranslation.fromId(value)
                    if (BibleTranslationService.isDownloaded(appFilesDir, parsed)) {
                        userModifiedBibleTranslation.set(true)
                        _activeBibleTranslation.value = parsed
                        applied++
                    }
                }
                key == "bookmarkOnLeft" -> {
                    userModifiedBookmarkOnLeft.set(true)
                    _bookmarkOnLeft.value = value.trim().lowercase() != "false"
                    applied++
                }
                key == "wheelControlsEnabled" -> {
                    userModifiedWheelControls.set(true)
                    _wheelControlsEnabled.value = value.trim().lowercase() != "false"
                    applied++
                }
                key == "wheelSensitivity" -> {
                    userModifiedWheelSensitivity.set(true)
                    _wheelSensitivity.value = WheelSensitivity.fromName(value)
                    applied++
                }
                key == "wheelSpinAcceleration" -> {
                    userModifiedWheelAcceleration.set(true)
                    _wheelSpinAcceleration.value = value.trim().lowercase() != "false"
                    applied++
                }
                key == "wheelInverted" -> {
                    userModifiedWheelInverted.set(true)
                    val inverted = value.trim().lowercase() == "true"
                    _wheelInverted.value = inverted
                    com.thelightphone.gospellibrary.ui.WheelModeSession.inverted = inverted
                    applied++
                }
                key == "globalEnglishDict" -> {
                    EnglishDictionaryPack.fromId(value)?.let {
                        userModifiedGlobalEnglishDict.set(true)
                        _globalEnglishDict.value = it
                        applied++
                    }
                }
                key == "onlineEnglishDictEnabled" -> {
                    userModifiedOnlineEnglishDict.set(true)
                    _onlineEnglishDictEnabled.value = value.trim().lowercase() == "true"
                    applied++
                }
                key.startsWith("dictOverride.") -> {
                    val scopeKey = key.removePrefix("dictOverride.").trim()
                    val dictId = value.trim()
                    if (scopeKey.isNotBlank() && dictId.isNotBlank()) {
                        updatedOverrides[scopeKey] = dictId
                        overridesChanged = true
                        applied++
                    }
                }
            }
        }
        if (overridesChanged) {
            userModifiedDictOverrides.set(true)
            _dictOverrides.value = updatedOverrides
        }
        if (applied > 0) {
            persistCurrentPrefsAsync()
        }
        return applied
    }

    fun setBookmarkOnLeft(onLeft: Boolean) {
        userModifiedBookmarkOnLeft.set(true)
        _bookmarkOnLeft.value = onLeft
        persistCurrentPrefsAsync()
    }

    fun toggleBookmarkSide() {
        setBookmarkOnLeft(!_bookmarkOnLeft.value)
    }

    fun setWheelControlsEnabled(enabled: Boolean) {
        userModifiedWheelControls.set(true)
        _wheelControlsEnabled.value = enabled
        persistCurrentPrefsAsync()
    }

    fun toggleWheelControls() {
        setWheelControlsEnabled(!_wheelControlsEnabled.value)
    }

    fun setWheelSensitivity(sensitivity: WheelSensitivity) {
        userModifiedWheelSensitivity.set(true)
        _wheelSensitivity.value = sensitivity
        persistCurrentPrefsAsync()
    }

    fun cycleWheelSensitivity() {
        setWheelSensitivity(_wheelSensitivity.value.next())
    }

    fun setWheelSpinAcceleration(enabled: Boolean) {
        userModifiedWheelAcceleration.set(true)
        _wheelSpinAcceleration.value = enabled
        persistCurrentPrefsAsync()
    }

    fun toggleWheelSpinAcceleration() {
        setWheelSpinAcceleration(!_wheelSpinAcceleration.value)
    }

    fun setWheelInverted(inverted: Boolean) {
        userModifiedWheelInverted.set(true)
        _wheelInverted.value = inverted
        com.thelightphone.gospellibrary.ui.WheelModeSession.inverted = inverted
        persistCurrentPrefsAsync()
    }

    fun toggleWheelInverted() {
        setWheelInverted(!_wheelInverted.value)
    }

    fun refreshDownloadedBibleTranslations() {
        val downloaded = BibleTranslationService.getDownloadedTranslations(appFilesDir)
        _downloadedBibleTranslations.value = downloaded
        if (_activeBibleTranslation.value !in downloaded) {
            _activeBibleTranslation.value = BibleTranslation.KJV
        }
    }

    fun setActiveBibleTranslation(translation: BibleTranslation) {
        val resolved = if (BibleTranslationService.isDownloaded(appFilesDir, translation)) {
            translation
        } else {
            BibleTranslation.KJV
        }
        userModifiedBibleTranslation.set(true)
        _activeBibleTranslation.value = resolved
        persistCurrentPrefsAsync()
    }

    suspend fun downloadBibleTranslation(
        translation: BibleTranslation,
        onProgress: (String) -> Unit,
    ): Result<Int> = withContext(Dispatchers.IO) {
        val dir = appFilesDir ?: return@withContext Result.failure(IOException("Storage unavailable"))
        val result = BibleTranslationService.downloadTranslation(dir, translation, onProgress)
        refreshDownloadedBibleTranslations()
        result
    }

    suspend fun removeBibleTranslation(translation: BibleTranslation) = withContext(Dispatchers.IO) {
        if (translation.isBuiltIn) return@withContext
        val wasActive = _activeBibleTranslation.value == translation
        BibleTranslationService.removeTranslation(appFilesDir, translation)
        refreshDownloadedBibleTranslations()
        if (wasActive) {
            setActiveBibleTranslation(BibleTranslation.KJV)
        }
    }

    fun setPageMode(mode: ReaderPageMode) {
        userModifiedPageMode.set(true)
        _pageMode.value = mode
        persistCurrentPrefsAsync()
    }

    fun setFontSize(size: ReaderFontSize) {
        userModifiedFontSize.set(true)
        _fontSize.value = size
        persistCurrentPrefsAsync()
    }

    fun setHomeShortcut(slot: Int, shortcut: HomeShortcut) {
        when (slot) {
            1 -> {
                userModifiedShortcut1.set(true)
                _homeShortcut1.value = shortcut
            }
            2 -> {
                userModifiedShortcut2.set(true)
                _homeShortcut2.value = shortcut
            }
        }
        persistCurrentPrefsAsync()
    }

    val bookmarks: Flow<List<BookmarkEntity>> = database.bookmarkDao().getAllBookmarks()
    val bookmarkCount: Flow<Int> = database.bookmarkDao().getBookmarkCount()
    val allNotes: Flow<List<NoteEntity>> = database.noteDao().getAllNotes()
    val noteCount: Flow<Int> = database.noteDao().getNoteCount()
    val lastRead: Flow<LastReadEntity?> = database.lastReadDao().getLastRead()
    val conferenceTalks: Flow<List<ConferenceTalkEntity>> = database.conferenceTalkDao().getAllTalks()
    val syncedHymns: Flow<List<SyncedHymnEntity>> = database.hymnDao().getAllSyncedHymns()
    val syncedHandbookChapters: Flow<List<SyncedHandbookChapterEntity>> =
        database.handbookDao().getAllSyncedChapters()
    val downloadedLanguages: Flow<List<DownloadedLanguageEntity>> =
        database.languageDao().getDownloadedLanguages()

    val activeLanguageCode: Flow<String> = downloadedLanguages.map { list ->
        list.firstOrNull { it.isActive }?.langCode ?: GospelLanguage.ENG.code
    }

    fun ensureConferenceAssetLoaded() {
        GeneralConferenceData.ensureBundledLoaded(assetStreamProvider)
    }

    fun ensureHymnsLoaded() {
        HymnsData.ensureBundledLoaded(assetStreamProvider)
    }

    fun ensureHandbookLoaded() {
        HandbookData.ensureBundledLoaded(assetStreamProvider)
    }

    fun ensureComeFollowMeLoaded() {
        ComeFollowMeData.ensureLoaded(assetStreamProvider, appFilesDir)
        val loaded = ComeFollowMeData.getAllWeeks()
        if (loaded.isNotEmpty() && _comeFollowMeWeeks.value != loaded) {
            _comeFollowMeWeeks.value = loaded
        }
    }

    suspend fun getQuickJumpConferencePeriods(): List<ConferencePeriod> = withContext(Dispatchers.IO) {
        ensureConferenceAssetLoaded()
        val dbTalks = database.conferenceTalkDao().getAllTalksSync()
        GeneralConferenceData.getConferencePeriods(dbTalks)
    }

    suspend fun getQuickJumpHymns(book: HymnBook): List<HymnItem> = withContext(Dispatchers.IO) {
        ensureHymnsLoaded()
        val synced = database.hymnDao().getAllSyncedHymnsSync()
        HymnsData.getHymnsForBook(book, synced)
    }

    suspend fun getQuickJumpHandbookChapters(): List<HandbookChapterItem> = withContext(Dispatchers.IO) {
        ensureHandbookLoaded()
        val synced = database.handbookDao().getAllSyncedChaptersSync()
        HandbookData.getChapters(synced)
    }

    fun isChapterBookmarked(contentId: String): Flow<Boolean> =
        database.bookmarkDao().isChapterBookmarked(contentId)

    fun getBookmarksForContent(contentId: String): Flow<List<BookmarkEntity>> =
        database.bookmarkDao().getBookmarksForContent(contentId)

    suspend fun toggleChapterBookmark(chapter: ContentChapter, isCurrentlyBookmarked: Boolean) {
        if (isCurrentlyBookmarked) {
            database.bookmarkDao().deleteChapterBookmark(chapter.id)
        } else {
            val preview = chapter.verses.firstOrNull()?.text?.take(80) ?: ""
            database.bookmarkDao().insertBookmark(
                BookmarkEntity(
                    contentId = chapter.id,
                    title = chapter.title,
                    snippet = preview,
                    verseNumber = null,
                    scrollPermille = 0,
                )
            )
        }
        syncStudyMirrorAsync()
    }

    suspend fun toggleScrollBookmark(
        chapter: ContentChapter,
        scrollPermille: Int,
        visibleVerseNumber: Int?,
        visibleSnippet: String?,
        matchingBookmark: BookmarkEntity?,
    ) {
        if (matchingBookmark != null) {
            database.bookmarkDao().deleteBookmark(matchingBookmark)
        } else {
            val clamped = scrollPermille.coerceIn(0, 1000)
            val pct = ((clamped + 5) / 10).coerceIn(0, 100)
            val title = when {
                clamped > 15 && visibleVerseNumber != null && chapter.type == ContentType.GENERAL_CONFERENCE ->
                    "${chapter.title} • ¶$visibleVerseNumber"
                clamped > 15 && visibleVerseNumber != null -> "${chapter.title}:$visibleVerseNumber"
                clamped > 15 -> "${chapter.title} • $pct% in"
                else -> chapter.title
            }
            val snippet = visibleSnippet?.trim()?.take(90)?.ifBlank { null }
                ?: chapter.verses.firstOrNull()?.text?.trim()?.take(90)
                ?: ""
            database.bookmarkDao().insertBookmark(
                BookmarkEntity(
                    contentId = chapter.id,
                    title = title,
                    snippet = snippet,
                    verseNumber = if (clamped > 15) visibleVerseNumber else null,
                    scrollPermille = clamped,
                )
            )
        }
        syncStudyMirrorAsync()
    }

    suspend fun deleteBookmark(bookmark: BookmarkEntity) {
        database.bookmarkDao().deleteBookmark(bookmark)
        syncStudyMirrorAsync()
    }

    suspend fun deleteBookmarkById(id: Long): Boolean = withContext(Dispatchers.IO) {
        val target = database.bookmarkDao().getAllBookmarksSync().firstOrNull { it.id == id }
            ?: return@withContext false
        database.bookmarkDao().deleteBookmark(target)
        syncStudyMirrorAsync()
        true
    }

    suspend fun toggleHighlight(contentId: String, verseNumber: Int): Boolean = withContext(Dispatchers.IO) {
        val existing = database.highlightDao().getAllHighlightsSync()
            .any { it.contentId == contentId && it.verseNumber == verseNumber }
        if (existing) {
            database.highlightDao().removeHighlight(contentId, verseNumber)
        } else {
            database.highlightDao().insertHighlight(
                HighlightEntity(
                    contentId = contentId,
                    verseNumber = verseNumber,
                )
            )
        }
        syncStudyMirrorAsync()
        !existing
    }

    fun getNotesForContent(contentId: String): Flow<List<NoteEntity>> =
        database.noteDao().getNotesForContent(contentId)

    suspend fun getAllBookmarksSync(): List<BookmarkEntity> = withContext(Dispatchers.IO) {
        database.bookmarkDao().getAllBookmarksSync()
    }

    suspend fun getBookmarksForContentSync(contentId: String): List<BookmarkEntity> = withContext(Dispatchers.IO) {
        database.bookmarkDao().getBookmarksForContentSync(contentId)
    }

    suspend fun getAllNotesSync(): List<NoteEntity> = withContext(Dispatchers.IO) {
        database.noteDao().getAllNotesSync()
    }

    suspend fun getNotesForContentSync(contentId: String): List<NoteEntity> = withContext(Dispatchers.IO) {
        database.noteDao().getNotesForContentSync(contentId)
    }

    suspend fun getAllHighlightsSync(): List<HighlightEntity> = withContext(Dispatchers.IO) {
        database.highlightDao().getAllHighlightsSync()
    }

    suspend fun getHighlightedVerseNumbersSync(contentId: String): Set<Int> = withContext(Dispatchers.IO) {
        database.highlightDao().getHighlightedVerseNumbersSync(contentId).toSet()
    }

    suspend fun getLastReadSync(): LastReadEntity? = withContext(Dispatchers.IO) {
        database.lastReadDao().getLastReadSync()
    }

    suspend fun importStudyBackup(
        dto: GospelStudyBackupDto,
        includeSettings: Boolean = true,
    ): GospelStudyImportResult = withContext(Dispatchers.IO) {
        val newBookmarks = GospelStudyBackup.filterNewBookmarks(
            existing = database.bookmarkDao().getAllBookmarksSync(),
            incoming = dto.bookmarks,
        )
        newBookmarks.forEach { database.bookmarkDao().insertBookmark(it) }

        val newNotes = GospelStudyBackup.filterNewNotes(
            existing = database.noteDao().getAllNotesSync(),
            incoming = dto.notes,
        )
        newNotes.forEach { database.noteDao().insertNote(it) }

        val newHighlights = GospelStudyBackup.filterNewHighlights(
            existing = database.highlightDao().getAllHighlightsSync(),
            incoming = dto.highlights,
        )
        newHighlights.forEach { database.highlightDao().insertHighlight(it) }

        dto.lastRead?.let { incomingLr ->
            val currentLr = database.lastReadDao().getLastReadSync()
            if (currentLr == null || incomingLr.updatedAt > currentLr.updatedAt) {
                database.lastReadDao().saveLastRead(
                    LastReadEntity(
                        contentId = incomingLr.contentId,
                        title = incomingLr.title,
                        subtitle = incomingLr.subtitle,
                        scrollPermille = incomingLr.scrollPermille.coerceIn(0, 1000),
                        updatedAt = incomingLr.updatedAt,
                    )
                )
            }
        }

        val settingsRestored = if (includeSettings) applyPortableSettings(dto.settings) else 0

        GospelStudyImportResult(
            bookmarksAdded = newBookmarks.size,
            notesAdded = newNotes.size,
            highlightsAdded = newHighlights.size,
            settingsRestored = settingsRestored,
            filesProcessed = 1,
        )
    }

    private fun syncStudyMirrorAsync() {
        ioScope.launch {
            GospelStudyBackup.syncSharedBackupMirror(this@GospelRepository)
        }
    }

    suspend fun saveNote(note: NoteEntity): Long = withContext(Dispatchers.IO) {
        val id = database.noteDao().insertNote(note)
        syncStudyMirrorAsync()
        id
    }

    suspend fun deleteNote(note: NoteEntity) = withContext(Dispatchers.IO) {
        database.noteDao().deleteNote(note)
        syncStudyMirrorAsync()
    }

    suspend fun deleteNoteById(id: Long) = withContext(Dispatchers.IO) {
        database.noteDao().deleteNoteById(id)
        syncStudyMirrorAsync()
    }

    suspend fun cleanupOctober2024() {
        database.bookmarkDao().deleteOctober2024Bookmarks()
        database.highlightDao().deleteOctober2024Highlights()
        database.conferenceTalkDao().deleteOctober2024Talks()
    }

    suspend fun recordLastRead(chapter: ContentChapter, scrollPermille: Int = 0) {
        database.lastReadDao().saveLastRead(
            LastReadEntity(
                contentId = chapter.id,
                title = chapter.title,
                subtitle = chapter.subtitle,
                scrollPermille = scrollPermille.coerceIn(0, 1000),
            )
        )
    }

    suspend fun updateLastReadScroll(contentId: String, scrollPermille: Int) {
        database.lastReadDao().updateScrollPermille(
            contentId = contentId,
            scrollPermille = scrollPermille.coerceIn(0, 1000),
        )
    }

    // region Language & Offline Dictionary Management

    suspend fun getDownloadedLanguagesSync(): List<DownloadedLanguageEntity> = withContext(Dispatchers.IO) {
        database.languageDao().getDownloadedLanguagesSync()
    }

    suspend fun getActiveLanguageCodeSync(): String = withContext(Dispatchers.IO) {
        database.languageDao().getDownloadedLanguagesSync()
            .firstOrNull { it.isActive }?.langCode ?: GospelLanguage.ENG.code
    }

    suspend fun setActiveLanguage(langCode: String) = withContext(Dispatchers.IO) {
        val dao = database.languageDao()
        if (langCode == GospelLanguage.ENG.code && dao.getLanguageSync("eng") == null) {
            dao.upsertLanguage(DownloadedLanguageEntity(langCode = "eng", isActive = true))
        }
        dao.setActiveLanguage(langCode)
    }

    suspend fun refreshEnglishDictCounts(): Map<String, Int> = withContext(Dispatchers.IO) {
        val dao = database.languageDictionaryDao()
        val counts = LinkedHashMap<String, Int>()
        for (pack in EnglishDictionaryPack.entries) {
            val raw = dao.countEntries(pack.id)
            val effective = if (pack.isOnline) {
                raw
            } else {
                val complete = LanguageDictionaryService.isDictionaryComplete(pack.id, dao)
                if (complete) (raw - 1).coerceAtLeast(0) else 0
            }
            counts[pack.id] = effective
        }
        _englishDictCounts.value = counts
        counts
    }

    suspend fun isDictionaryReadyForLanguage(language: GospelLanguage): Boolean = withContext(Dispatchers.IO) {
        val langEntity = database.languageDao().getLanguageSync(language.code)
        if (language == GospelLanguage.ENG) {
            if (_onlineEnglishDictEnabled.value) return@withContext true
            val counts = refreshEnglishDictCounts()
            langEntity?.dictionaryDownloaded == true ||
                counts.values.any { it > 0 }
        } else {
            langEntity?.dictionaryDownloaded == true
        }
    }

    suspend fun downloadEnglishDictionaryPack(
        pack: EnglishDictionaryPack,
        onProgress: (String) -> Unit,
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (pack == EnglishDictionaryPack.ONLINE_MODERN) {
            setOnlineEnglishDictEnabled(true)
            refreshEnglishDictCounts()
            onProgress("Live Modern Dictionary enabled")
            return@withContext Result.success(database.languageDictionaryDao().countEntries(pack.id))
        }
        val result = LanguageDictionaryService.downloadEnglishPack(
            pack = pack,
            dao = database.languageDictionaryDao(),
            onProgress = onProgress,
        )
        result.onSuccess { count ->
            if (pack == EnglishDictionaryPack.WEBSTER_1828) {
                val existing = database.languageDao().getLanguageSync("eng")
                database.languageDao().upsertLanguage(
                    (existing ?: DownloadedLanguageEntity(langCode = "eng", isActive = true)).copy(
                        dictionaryDownloaded = true,
                        dictionaryEntryCount = count,
                    )
                )
            }
            val counts = refreshEnglishDictCounts()
            // If no other offline English dictionary is installed yet, default global to this newly downloaded pack
            val otherInstalled = counts.filterKeys { it != pack.id && it != EnglishDictionaryPack.ONLINE_MODERN.id }.values.any { it > 0 }
            if (!otherInstalled && !userModifiedGlobalEnglishDict.get()) {
                setGlobalEnglishDict(pack)
            }
        }
        result
    }

    suspend fun removeEnglishDictionaryPack(pack: EnglishDictionaryPack) = withContext(Dispatchers.IO) {
        if (pack == EnglishDictionaryPack.ONLINE_MODERN) {
            setOnlineEnglishDictEnabled(false)
        }
        database.languageDictionaryDao().deleteDictionary(pack.id)
        if (pack == EnglishDictionaryPack.WEBSTER_1828) {
            val existing = database.languageDao().getLanguageSync("eng")
            if (existing != null) {
                database.languageDao().upsertLanguage(
                    existing.copy(dictionaryDownloaded = false, dictionaryEntryCount = 0)
                )
            }
        }
        refreshEnglishDictCounts()
    }

    suspend fun downloadEnglish1828Dictionary(
        onProgress: (String) -> Unit,
    ): Result<Int> = downloadEnglishDictionaryPack(EnglishDictionaryPack.WEBSTER_1828, onProgress)

    suspend fun removeEnglish1828Dictionary() =
        removeEnglishDictionaryPack(EnglishDictionaryPack.WEBSTER_1828)

    /**
     * Downloads a language pack:
     * 1. Downloads and indexes the language's offline word-lookup dictionary (e.g. CC-CEDICT for Chinese, EDICT2 for Japanese, FreeDict for Spanish/Portuguese/French).
     * 2. Downloads the complete October 2026 General Conference in that language.
     * 3. Registers the language so the Reader header shows the seamless language toggle button.
     */
    suspend fun downloadLanguagePack(
        language: GospelLanguage,
        onProgress: (String) -> Unit,
    ): Result<DownloadedLanguageEntity> = withContext(Dispatchers.IO) {
        try {
            // Ensure English base row exists
            val langDao = database.languageDao()
            if (langDao.getLanguageSync("eng") == null) {
                langDao.upsertLanguage(DownloadedLanguageEntity(langCode = "eng", isActive = true))
            }

            // 1. Offline Dictionary
            val dictCount = LanguageDictionaryService.downloadOfflineDictionary(
                language = language,
                dao = database.languageDictionaryDao(),
                onProgress = onProgress,
            ).getOrThrow()

            // 2. General Conference (Oct 2026) in target language
            onProgress("Downloading October 2026 Conference (${language.nativeName})...")
            val confTalks = LanguageContentService.fetchFullConferenceInLanguage(
                langCode = language.code,
                year = 2026,
                monthNum = 10,
                onProgress = onProgress,
            ).getOrThrow()

            if (confTalks.isEmpty()) {
                throw IOException("No conference talks downloaded for ${language.englishName}")
            }
            langDao.insertTranslatedConferenceTalks(confTalks)

            val cachedChapters = langDao.countTranslatedChapters(language.code)
            val entity = DownloadedLanguageEntity(
                langCode = language.code,
                dictionaryDownloaded = true,
                dictionaryEntryCount = dictCount,
                conferenceDownloaded = true,
                scriptureChaptersCached = cachedChapters,
                isActive = false,
            )
            langDao.upsertLanguage(entity)
            onProgress("${language.englishName} ready!")
            Result.success(entity)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Downloads an entire Standard Works volume offline for [language] (e.g., Book of Mormon = 239 chapters).
     */
    suspend fun downloadVolumeOffline(
        language: GospelLanguage,
        volumeId: String,
        onProgress: (String) -> Unit,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val books = StandardWorksData.getBooksForVolume(volumeId)
            val allTargets = books.flatMap { book ->
                (1..book.chapterCount).map { ch -> book.id to ch }
            }
            val total = allTargets.size
            val completed = AtomicInteger(0)
            val failed = AtomicInteger(0)
            val semaphore = Semaphore(6)
            val langDao = database.languageDao()

            coroutineScope {
                allTargets.map { (bookId, ch) ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val cacheKey = "${language.code}|scripture/$volumeId/$bookId/$ch"
                            if (langDao.getTranslatedChapter(cacheKey) == null) {
                                LanguageContentService.fetchScriptureChapter(
                                    langCode = language.code,
                                    volumeId = volumeId,
                                    bookId = bookId,
                                    chapterNum = ch,
                                ).onSuccess { entity ->
                                    langDao.upsertTranslatedChapter(entity)
                                }.onFailure {
                                    failed.incrementAndGet()
                                }
                            }
                            val done = completed.incrementAndGet()
                            if (done % 5 == 0 || done == total) {
                                onProgress("Downloading: $done / $total chapters")
                            }
                        }
                    }
                }.awaitAll()
            }

            val totalCached = langDao.countTranslatedChapters(language.code)
            langDao.getLanguageSync(language.code)?.let { existing ->
                langDao.upsertLanguage(existing.copy(scriptureChaptersCached = totalCached))
            }

            val failedCount = failed.get()
            if (failedCount > 0) {
                return@withContext Result.failure(
                    IOException("Failed to download $failedCount of $total chapters")
                )
            }

            onProgress("Offline download complete ($total chapters)")
            Result.success(totalCached)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun removeLanguagePack(language: GospelLanguage) = withContext(Dispatchers.IO) {
        if (language == GospelLanguage.ENG) return@withContext
        val langDao = database.languageDao()
        val wasActive = langDao.getLanguageSync(language.code)?.isActive == true
        langDao.deleteLanguage(language.code)
        langDao.deleteTranslatedChaptersForLanguage(language.code)
        langDao.deleteTranslatedConferenceTalksForLanguage(language.code)

        // Only delete shared Chinese dictionary if NEITHER Traditional nor Simplified remains installed
        val remainingSharingDict = langDao.getDownloadedLanguagesSync().any {
            GospelLanguage.fromCode(it.langCode).dictKey == language.dictKey
        }
        if (!remainingSharingDict) {
            database.languageDictionaryDao().deleteDictionary(language.dictKey)
        }

        if (wasActive) {
            setActiveLanguage(GospelLanguage.ENG.code)
        }
    }

    suspend fun lookupWordInLanguage(
        text: String,
        charIndex: Int,
        langCode: String,
        contentId: String,
        verseNumber: Int?,
    ): WordLookupResult? = withContext(Dispatchers.IO) {
        val language = GospelLanguage.fromCode(langCode)
        val englishPreview = if (
            language != GospelLanguage.ENG &&
            verseNumber != null &&
            (contentId.startsWith("scripture/") || contentId.startsWith("gc/"))
        ) {
            runCatching {
                getEnglishContent(contentId)?.verses?.firstOrNull { it.number == verseNumber }?.text
            }.getOrNull()
        } else null

        LanguageDictionaryService.lookupAtOffset(
            text = text,
            charIndex = charIndex,
            language = language,
            dao = database.languageDictionaryDao(),
            englishVersePreview = englishPreview,
            preferredEnglishDictId = resolvePreferredEnglishDictId(contentId),
            onlineEnglishEnabled = _onlineEnglishDictEnabled.value,
        )
    }

    // endregion

    // region Conference & Content Loading

    suspend fun syncConferenceIfOnline(): ConferenceSyncStatus {
        ensureConferenceAssetLoaded()
        val dbTalks = database.conferenceTalkDao().getAllTalksSync()
        val existingPeriodIds = buildSet {
            if (GeneralConferenceData.getBundledTalkEntities().isNotEmpty()) {
                add("2026-10")
            }
            dbTalks
                .groupBy { it.periodId }
                .filterValues { it.size >= 30 }
                .keys
                .forEach { add(it) }
        }

        val syncResult = ConferenceSyncService.fetchMissingConferences(existingPeriodIds)
        if (syncResult.downloadedTalks.isNotEmpty()) {
            database.conferenceTalkDao().insertTalks(syncResult.downloadedTalks)
            val names = syncResult.downloadedPeriods.joinToString(", ")
            return ConferenceSyncStatus(
                message = "Downloaded $names (${syncResult.downloadedTalks.size} talks)",
                downloadedNew = true,
            )
        }

        if (syncResult.hadNetworkError) {
            return ConferenceSyncStatus(
                message = "Unable to connect. Check internet and try again.",
                downloadedNew = false,
            )
        }

        val latestName = GeneralConferenceData.getConferencePeriods(dbTalks).firstOrNull()?.name ?: "October 2026"
        return ConferenceSyncStatus(
            message = "Up to date ($latestName)",
            downloadedNew = false,
        )
    }

    suspend fun getHymnsForBook(book: HymnBook): List<HymnItem> = withContext(Dispatchers.IO) {
        ensureHymnsLoaded()
        val synced = database.hymnDao().getAllSyncedHymnsSync()
        HymnsData.getHymnsForBook(book, synced)
    }

    suspend fun syncHomeAndChurchHymns(): HymnSyncStatus = withContext(Dispatchers.IO) {
        ensureHymnsLoaded()
        val currentSynced = database.hymnDao().getAllSyncedHymnsSync()
        val existingHymns = HymnsData.getHymnsForBook(HymnBook.HOME_AND_CHURCH, currentSynced)
        val existingSlugs = existingHymns.mapNotNull { it.slug.takeIf(String::isNotBlank) }.toSet()
        val existingNumbers = existingHymns.map { it.number }.toSet()

        val result = HymnSyncService.fetchNewHomeAndChurchHymns(
            existingSlugs = existingSlugs,
            existingNumbers = existingNumbers,
        )
        if (result.downloadedHymns.isNotEmpty()) {
            database.hymnDao().insertHymns(result.downloadedHymns)
            val total = existingHymns.size + result.downloadedHymns.size
            val n = result.downloadedHymns.size
            return@withContext HymnSyncStatus(
                message = "Downloaded $n new ${if (n == 1) "hymn" else "hymns"} ($total total)",
                downloadedCount = n,
            )
        }
        if (result.hadNetworkError) {
            return@withContext HymnSyncStatus(
                message = "Unable to connect. Check internet and try again.",
                downloadedCount = 0,
            )
        }
        HymnSyncStatus(
            message = "Up to date (${existingHymns.size} hymns)",
            downloadedCount = 0,
        )
    }

    suspend fun loadHymnSheetMusic(contentId: String): SheetMusicLoadResult = withContext(Dispatchers.IO) {
        val dir = appFilesDir
            ?: return@withContext SheetMusicLoadResult.Error("Storage unavailable for sheet music.")
        ensureHymnsLoaded()
        val synced = database.hymnDao().getAllSyncedHymnsSync()
        val hymn = HymnsData.findHymnByContentId(contentId, synced)
            ?: return@withContext SheetMusicLoadResult.Unavailable("Hymn not found.")
        HymnSheetMusicService.loadAndRenderSheetMusic(dir, hymn)
    }

    fun countCachedSheetMusic(hymns: List<HymnItem>): Int =
        HymnSheetMusicService.countCached(appFilesDir, hymns)

    suspend fun downloadAllSheetMusic(
        hymns: List<HymnItem>,
        onProgress: (done: Int, total: Int) -> Unit,
    ): BatchSheetMusicResult = withContext(Dispatchers.IO) {
        val dir = appFilesDir ?: return@withContext BatchSheetMusicResult(0, 0, 0, hymns.size)
        HymnSheetMusicService.downloadAllForBook(dir, hymns, onProgress)
    }

    suspend fun getHandbookChapters(): List<HandbookChapterItem> = withContext(Dispatchers.IO) {
        ensureHandbookLoaded()
        val synced = database.handbookDao().getAllSyncedChaptersSync()
        HandbookData.getChapters(synced)
    }

    suspend fun syncHandbookUpdates(): HandbookSyncStatus = withContext(Dispatchers.IO) {
        ensureHandbookLoaded()
        val currentSynced = database.handbookDao().getAllSyncedChaptersSync()
        val existing = HandbookData.getChapters(currentSynced)
        val result = HandbookSyncService.fetchHandbookUpdates(existing)
        if (result.updatedChapters.isNotEmpty()) {
            database.handbookDao().insertChapters(result.updatedChapters)
            val n = result.updatedChapters.size
            val total = HandbookData.getChapters(database.handbookDao().getAllSyncedChaptersSync()).size
            return@withContext HandbookSyncStatus(
                message = "Updated $n ${if (n == 1) "chapter" else "chapters"} ($total total)",
                updatedCount = n,
            )
        }
        if (result.hadNetworkError) {
            return@withContext HandbookSyncStatus(
                message = "Unable to connect. Check internet and try again.",
                updatedCount = 0,
            )
        }
        HandbookSyncStatus(
            message = "Up to date (${existing.size} chapters)",
            updatedCount = 0,
        )
    }

    suspend fun syncComeFollowMeUpdates(): ComeFollowMeSyncStatus = withContext(Dispatchers.IO) {
        ensureComeFollowMeLoaded()
        val existing = ComeFollowMeData.getAllWeeks()
        val result = ComeFollowMeSyncService.fetchUpdates(existing)
        if (result.updatedWeeks.isNotEmpty()) {
            ComeFollowMeData.saveSyncedWeeks(appFilesDir, result.updatedWeeks)
            val all = ComeFollowMeData.getAllWeeks()
            _comeFollowMeWeeks.value = all
            val yearsStr = result.syncedYears.sorted().joinToString(", ")
            return@withContext ComeFollowMeSyncStatus(
                message = "Updated ${result.updatedWeeks.size} lessons ($yearsStr)",
                updatedCount = result.updatedWeeks.size,
            )
        }
        if (result.hadNetworkError) {
            return@withContext ComeFollowMeSyncStatus(
                message = "Unable to connect. Check internet and try again.",
                updatedCount = 0,
            )
        }
        val years = ComeFollowMeData.getAvailableYears(existing).joinToString("–")
        ComeFollowMeSyncStatus(
            message = if (years.isNotBlank()) "Up to date ($years)" else "Up to date",
            updatedCount = 0,
        )
    }

    suspend fun getConferencePeriods(langCode: String = GospelLanguage.ENG.code): List<ConferencePeriod> =
        withContext(Dispatchers.IO) {
            ensureConferenceAssetLoaded()
            val dbTalks = database.conferenceTalkDao().getAllTalksSync()
            if (langCode != GospelLanguage.ENG.code) {
                val translated = database.languageDao().getTranslatedConferenceTalksSync(langCode)
                if (translated.isNotEmpty()) {
                    val englishAudioById = buildMap<String, String> {
                        dbTalks.forEach { if (it.audioUrl.isNotBlank()) put(it.talkId, it.audioUrl) }
                        GeneralConferenceData.getBundledTalkEntities().forEach {
                            if (it.audioUrl.isNotBlank()) put(it.talkId, it.audioUrl)
                        }
                    }
                    return@withContext translated
                        .groupBy { it.periodId }
                        .entries
                        .sortedByDescending { it.key }
                        .map { (periodId, list) ->
                            val first = list.first()
                            val sessions = list
                                .groupBy { it.sessionOrder to it.sessionName }
                                .entries
                                .sortedBy { it.key.first }
                                .map { (_, sTalks) ->
                                    val sorted = sTalks.sortedBy { it.talkOrder }
                                    ConferenceSessionGroup(
                                        sessionName = sorted.first().sessionName,
                                        talks = sorted.map { t ->
                                            ConferenceTalk(
                                                id = t.talkId,
                                                title = t.title,
                                                speaker = t.speaker,
                                                speakerTitle = t.speakerTitle,
                                                session = t.sessionName,
                                                period = t.periodName,
                                                summary = t.summary,
                                                audioUrl = englishAudioById[t.talkId],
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
            }
            GeneralConferenceData.getConferencePeriods(dbTalks)
        }

    /**
     * Returns the full ordered conference talk queue for the period containing [talkId].
     * Preserves localized titles/speakers when [langCode] is downloaded, while keeping
     * verified English audio URLs as fallback.
     */
    suspend fun getConferenceTalkQueue(
        talkId: String,
        langCode: String = GospelLanguage.ENG.code,
    ): List<ConferenceTalk> = withContext(Dispatchers.IO) {
        ensureConferenceAssetLoaded()
        val dbTalks = database.conferenceTalkDao().getAllTalksSync()
        val englishQueue = GeneralConferenceData.getTalkQueueForTalk(talkId, dbTalks)
        if (langCode == GospelLanguage.ENG.code || englishQueue.isEmpty()) {
            return@withContext englishQueue
        }
        val translatedById = database.languageDao()
            .getTranslatedConferenceTalksSync(langCode)
            .associateBy { it.talkId }
        if (translatedById.isEmpty()) return@withContext englishQueue
        englishQueue.map { engTalk ->
            val tr = translatedById[engTalk.id]
            if (tr != null) {
                engTalk.copy(
                    title = tr.title.ifBlank { engTalk.title },
                    speaker = tr.speaker.ifBlank { engTalk.speaker },
                    speakerTitle = tr.speakerTitle.ifBlank { engTalk.speakerTitle },
                    session = tr.sessionName.ifBlank { engTalk.session },
                    period = tr.periodName.ifBlank { engTalk.period },
                )
            } else {
                engTalk
            }
        }
    }

    suspend fun getContent(contentId: String): ContentChapter? = getEnglishContent(contentId)

    /**
     * Loads a scripture chapter or conference talk in [langCode].
     * English loads immediately from bundled assets/Room; other languages load from local
     * Room cache if available, or fetch & cache permanently from churchofjesuschrist.org.
     */
    suspend fun getContentInLanguage(
        contentId: String,
        langCode: String,
        bibleTranslation: BibleTranslation = _activeBibleTranslation.value,
    ): ContentChapter? =
        withContext(Dispatchers.IO) {
            // Fast path: non-KJV English Bible translations (ESV, JST, NRSV, etc.) load directly
            // without decompressing the KJV Old/New Testament asset first.
            if (langCode == GospelLanguage.ENG.code &&
                bibleTranslation != BibleTranslation.KJV &&
                BibleTranslationService.isBibleContentId(contentId)
            ) {
                BibleParagraphBreaks.ensureLoaded(assetStreamProvider)
                val parts = contentId.split("/")
                if (parts.size == 4) {
                    val volumeId = parts[1]
                    val bookId = parts[2]
                    val chapterNum = parts[3].toIntOrNull() ?: 1
                    val altVerses = BibleTranslationService.loadChapterVerses(
                        filesDir = appFilesDir,
                        translation = bibleTranslation,
                        volumeId = volumeId,
                        bookId = bookId,
                        chapterNum = chapterNum,
                        assetStreamProvider = assetStreamProvider,
                    )
                    if (!altVerses.isNullOrEmpty()) {
                        val chapter = StandardWorksData.getChapter(volumeId, bookId, chapterNum, altVerses)
                        val baseSub = chapter.subtitle?.takeIf { it.isNotBlank() }
                        val sub = if (baseSub != null) {
                            "${bibleTranslation.shortBadge} • $baseSub"
                        } else {
                            bibleTranslation.shortBadge
                        }
                        return@withContext chapter.copy(
                            subtitle = sub,
                            langCode = GospelLanguage.ENG.code,
                        )
                    }
                }
            }

            val baseEnglish = getEnglishContent(contentId) ?: return@withContext null
            if (langCode == GospelLanguage.ENG.code) {
                return@withContext baseEnglish.copy(langCode = GospelLanguage.ENG.code)
            }

            val canonicalId = if (contentId.startsWith("bofm/")) {
                "scripture/$contentId"
            } else {
                contentId
            }
            val langDao = database.languageDao()

            // 1. Check translated conference talks table first for GC talks
            if (canonicalId.startsWith("gc/")) {
                val translatedTalk = langDao.getTranslatedConferenceTalk("$langCode|$canonicalId")
                if (translatedTalk != null) {
                    val verses = ConferenceParagraphFormatter.toNumberedVerses(translatedTalk.paragraphs)
                    val subtitle = buildString {
                        if (translatedTalk.speaker.isNotBlank()) append(translatedTalk.speaker)
                        if (translatedTalk.periodName.isNotBlank()) {
                            if (isNotEmpty()) append(" • ")
                            append(translatedTalk.periodName)
                        }
                    }
                    return@withContext baseEnglish.copy(
                        title = translatedTalk.title,
                        subtitle = subtitle,
                        verses = verses,
                        langCode = langCode,
                    )
                }
            }

            // 2. Check cached translated chapters table
            val cacheKey = "$langCode|$canonicalId"
            val cached = langDao.getTranslatedChapter(cacheKey)
            if (cached != null) {
                val decodedVerses = LanguageContentService.decodeVerses(cached.versesEncoded)
                val verses = if (canonicalId.startsWith("gc/")) {
                    ConferenceParagraphFormatter.applyParagraphNumbersIfMissing(decodedVerses)
                } else {
                    decodedVerses
                }
                if (verses.isNotEmpty()) {
                    return@withContext baseEnglish.copy(
                        title = cached.title,
                        subtitle = cached.subtitle.ifBlank { baseEnglish.subtitle },
                        verses = verses,
                        langCode = langCode,
                    )
                }
            }

            // 3. Fetch on demand from churchofjesuschrist.org and cache permanently for offline use
            val fetched = when {
                canonicalId.startsWith("scripture/") -> {
                    val parts = canonicalId.split("/")
                    if (parts.size == 4) {
                        LanguageContentService.fetchScriptureChapter(
                            langCode = langCode,
                            volumeId = parts[1],
                            bookId = parts[2],
                            chapterNum = parts[3].toIntOrNull() ?: 1,
                        ).getOrNull()
                    } else null
                }
                canonicalId.startsWith("gc/") -> {
                    LanguageContentService.fetchConferenceTalk(langCode, canonicalId).getOrNull()
                }
                else -> null
            }

            if (fetched != null) {
                langDao.upsertTranslatedChapter(fetched)
                val count = langDao.countTranslatedChapters(langCode)
                langDao.getLanguageSync(langCode)?.let { existing ->
                    langDao.upsertLanguage(existing.copy(scriptureChaptersCached = count))
                }
                val verses = LanguageContentService.decodeVerses(fetched.versesEncoded)
                if (verses.isNotEmpty()) {
                    return@withContext baseEnglish.copy(
                        title = fetched.title,
                        subtitle = fetched.subtitle.ifBlank { baseEnglish.subtitle },
                        verses = verses,
                        langCode = langCode,
                    )
                }
            }

            null
        }

    private suspend fun getEnglishContent(contentId: String): ContentChapter? = withContext(Dispatchers.IO) {
        when {
            contentId.startsWith("scripture/") -> {
                val parts = contentId.split("/")
                if (parts.size == 4) {
                    val volumeId = parts[1]
                    val bookId = parts[2]
                    val chapter = parts[3].toIntOrNull() ?: 1
                    if (volumeId == "bofm") {
                        Bom1830ParagraphBreaks.ensureLoaded(assetStreamProvider)
                    } else if (volumeId == "ot" || volumeId == "nt") {
                        BibleParagraphBreaks.ensureLoaded(assetStreamProvider)
                    }
                    val book = StandardWorksData.findBook(volumeId, bookId)
                    val loaded = if (book != null && assetStreamProvider != null) {
                        ScriptureAssetLoader.loadVerses(assetStreamProvider, volumeId, book.shortTitle, chapter).ifEmpty { null }
                    } else null
                    StandardWorksData.getChapter(volumeId, bookId, chapter, loaded)
                } else null
            }
            contentId.startsWith("bofm/") -> {
                val parts = contentId.split("/")
                if (parts.size == 3) {
                    val bookId = parts[1]
                    val chapter = parts[2].toIntOrNull() ?: 1
                    Bom1830ParagraphBreaks.ensureLoaded(assetStreamProvider)
                    val book = StandardWorksData.findBook("bofm", bookId)
                    val loaded = if (book != null && assetStreamProvider != null) {
                        ScriptureAssetLoader.loadVerses(assetStreamProvider, "bofm", book.shortTitle, chapter).ifEmpty { null }
                    } else null
                    StandardWorksData.getChapter("bofm", bookId, chapter, loaded)
                } else null
            }
            contentId.startsWith("gc/") -> {
                ensureConferenceAssetLoaded()
                val dbTalks = database.conferenceTalkDao().getAllTalksSync()
                GeneralConferenceData.getTalkContent(contentId, dbTalks)
            }
            contentId.startsWith("hymn/") -> {
                ensureHymnsLoaded()
                val synced = database.hymnDao().getAllSyncedHymnsSync()
                HymnsData.getHymnContent(contentId, synced)
            }
            contentId.startsWith("handbook/") -> {
                ensureHandbookLoaded()
                val synced = database.handbookDao().getAllSyncedChaptersSync()
                HandbookData.getChapterContent(contentId, synced)
            }
            contentId.startsWith("cfm/") -> {
                ensureComeFollowMeLoaded()
                ComeFollowMeData.getWeekContent(contentId)
            }
            else -> null
        }
    }

    suspend fun searchGospel(
        query: String,
        scope: SearchScope = SearchScope.ALL,
        isCancelled: () -> Boolean = { false },
    ): GospelSearchResponse = withContext(Dispatchers.IO) {
        ensureConferenceAssetLoaded()
        ensureHymnsLoaded()
        ensureHandbookLoaded()
        val dbTalks = database.conferenceTalkDao().getAllTalksSync()
        val mergedById = LinkedHashMap<String, ConferenceTalkEntity>()
        dbTalks
            .filter { it.periodId >= "2026-10" && !it.talkId.contains("2024-10") }
            .forEach { mergedById[it.talkId] = it }
        GeneralConferenceData.getBundledTalkEntities().forEach { mergedById[it.talkId] = it }

        val syncedHymns = database.hymnDao().getAllSyncedHymnsSync()
        val allHymns = HymnsData.getAllMergedHymns(syncedHymns)

        val syncedHandbook = database.handbookDao().getAllSyncedChaptersSync()
        val allHandbook = HandbookData.getChapters(syncedHandbook)

        GospelSearchEngine.search(
            rawQuery = query,
            scope = scope,
            assetStreamProvider = assetStreamProvider,
            conferenceTalks = mergedById.values.toList(),
            hymns = allHymns,
            handbookChapters = allHandbook,
            isCancelled = isCancelled,
        )
    }

    // endregion

    companion object {
        const val DATABASE_NAME = "gospel_library.db"

        @Volatile
        private var instance: GospelRepository? = null

        fun peekInstance(): GospelRepository? = instance

        fun getInstance(
            dbProvider: () -> GospelDatabase,
            assetStreamProvider: ((String) -> InputStream?)? = null,
            filesDir: File? = null,
        ): GospelRepository {
            return instance ?: synchronized(this) {
                instance ?: GospelRepository(dbProvider(), assetStreamProvider, filesDir).also { instance = it }
            }.apply {
                if (assetStreamProvider != null && this.assetStreamProvider == null) {
                    this.assetStreamProvider = assetStreamProvider
                    ioScope.launch {
                        Bom1830ParagraphBreaks.ensureLoaded(assetStreamProvider)
                        BibleParagraphBreaks.ensureLoaded(assetStreamProvider)
                        ensureConferenceAssetLoaded()
                        ensureHymnsLoaded()
                        ensureHandbookLoaded()
                        ensureComeFollowMeLoaded()
                    }
                }
                if (filesDir != null) {
                    attachFilesDir(filesDir)
                }
            }
        }
    }
}
