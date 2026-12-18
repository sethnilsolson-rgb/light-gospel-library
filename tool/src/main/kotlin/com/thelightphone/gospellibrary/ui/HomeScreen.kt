package com.thelightphone.gospellibrary.ui

import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.thelightphone.gospellibrary.ToolEntryPoint
import com.thelightphone.gospellibrary.data.ComeFollowMeData
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.data.GospelStudyBackup
import com.thelightphone.gospellibrary.data.StandardWorksData
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.gospellibrary.db.LastReadEntity
import com.thelightphone.gospellibrary.model.ComeFollowMeWeek
import com.thelightphone.gospellibrary.model.HomeShortcut
import com.thelightphone.gospellibrary.model.HomeShortcutKind
import com.thelightphone.gospellibrary.model.HymnBook
import com.thelightphone.gospellibrary.model.StudySessionState
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.buildDatabase
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class HomeScreenViewModel(
    private val repository: GospelRepository,
) : LightViewModel<Unit>() {

    private val _lastRead = MutableStateFlow<LastReadEntity?>(null)
    val lastRead: StateFlow<LastReadEntity?> = _lastRead.asStateFlow()

    private val _bookmarkCount = MutableStateFlow(0)
    val bookmarkCount: StateFlow<Int> = _bookmarkCount.asStateFlow()

    private val _noteCount = MutableStateFlow(0)
    val noteCount: StateFlow<Int> = _noteCount.asStateFlow()

    private val _currentComeFollowMe = MutableStateFlow<ComeFollowMeWeek?>(null)
    val currentComeFollowMe: StateFlow<ComeFollowMeWeek?> = _currentComeFollowMe.asStateFlow()

    val homeShortcut1: StateFlow<HomeShortcut> = repository.homeShortcut1
    val homeShortcut2: StateFlow<HomeShortcut> = repository.homeShortcut2
    val studySession: StateFlow<StudySessionState> = repository.studySession

    private var lastReadJob: Job? = null
    private var bookmarkJob: Job? = null
    private var noteCountJob: Job? = null
    private var comeFollowMeJob: Job? = null
    private var dashboardSyncJob: Job? = null
    private var hasSyncedOnLaunch = false

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        repository.ensureConferenceAssetLoaded()
        repository.ensureHymnsLoaded()
        repository.ensureHandbookLoaded()
        repository.ensureComeFollowMeLoaded()
        _currentComeFollowMe.value = ComeFollowMeData.getWeekForDate()

        lastReadJob?.cancel()
        lastReadJob = viewModelScope.launch {
            repository.lastRead.collect { entity ->
                _lastRead.value = entity
            }
        }

        bookmarkJob?.cancel()
        bookmarkJob = viewModelScope.launch {
            repository.bookmarkCount.collect { count ->
                _bookmarkCount.value = count
            }
        }

        noteCountJob?.cancel()
        noteCountJob = viewModelScope.launch {
            repository.noteCount.collect { count ->
                _noteCount.value = count
            }
        }

        comeFollowMeJob?.cancel()
        comeFollowMeJob = viewModelScope.launch {
            repository.comeFollowMeWeeks.collect { weeks ->
                if (weeks.isNotEmpty()) {
                    _currentComeFollowMe.value = ComeFollowMeData.getWeekForDate(weeks = weeks)
                }
            }
        }

        dashboardSyncJob?.cancel()
        dashboardSyncJob = viewModelScope.launch {
            var lastSeen = ToolEntryPoint.usbUpdateCount.value
            ToolEntryPoint.usbUpdateCount.collect { tick ->
                if (tick != lastSeen && tick > 0L) {
                    lastSeen = tick
                    GospelStudyBackup.syncWithDashboard(repository)
                }
            }
        }

        if (!hasSyncedOnLaunch) {
            hasSyncedOnLaunch = true
            viewModelScope.launch {
                repository.cleanupOctober2024()
                GospelStudyBackup.syncWithDashboard(repository)
                repository.syncConferenceIfOnline()
            }
        } else {
            viewModelScope.launch {
                GospelStudyBackup.syncWithDashboard(repository)
            }
        }
    }
}

@InitialScreen
class HomeScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, HomeScreenViewModel>(sealedActivity) {

    private val repository = GospelRepository.getInstance(
        dbProvider = {
            lightContext.buildDatabase(
                GospelDatabase::class.java,
                GospelRepository.DATABASE_NAME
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
        assetStreamProvider = { path ->
            lightContext.readAsset(path).inputStream()
        },
        filesDir = lightContext.filesDir,
    )

    override val viewModelClass: Class<HomeScreenViewModel>
        get() = HomeScreenViewModel::class.java

    override fun createViewModel() = HomeScreenViewModel(repository)

    private fun openShortcut(shortcut: HomeShortcut) {
        when (shortcut.kind) {
            HomeShortcutKind.NONE -> Unit
            HomeShortcutKind.VOLUME -> {
                val vol = StandardWorksData.findVolume(shortcut.targetId)
                if (vol == null) {
                    navigateTo(screenFactory = { act -> ScripturesHubScreen(act) })
                } else if (vol.id == "dc") {
                    val dcBook = StandardWorksData.getBooksForVolume("dc").first()
                    navigateTo(screenFactory = { act -> ChapterPickerScreen(act, dcBook) })
                } else {
                    navigateTo(screenFactory = { act -> BookListScreen(act, vol) })
                }
            }
            HomeShortcutKind.BOOK -> {
                val parts = shortcut.targetId.split('/')
                val book = if (parts.size >= 2) {
                    StandardWorksData.findBook(parts[0], parts[1])
                } else {
                    StandardWorksData.findBookAnyVolume(shortcut.targetId)
                }
                if (book != null) {
                    if (book.chapterCount <= 1) {
                        navigateTo(screenFactory = { act ->
                            ReaderScreen(act, "scripture/${book.volumeId}/${book.id}/1", 0)
                        })
                    } else {
                        navigateTo(screenFactory = { act -> ChapterPickerScreen(act, book) })
                    }
                } else {
                    navigateTo(screenFactory = { act -> ScripturesHubScreen(act) })
                }
            }
            HomeShortcutKind.CONFERENCE -> {
                navigateTo(screenFactory = { act -> ConferenceListScreen(act) })
            }
            HomeShortcutKind.HANDBOOK -> {
                navigateTo(screenFactory = { act -> HandbookListScreen(act) })
            }
            HomeShortcutKind.HYMN_BOOK -> {
                navigateTo(screenFactory = { act -> HymnListScreen(act, shortcut.targetId) })
            }
            HomeShortcutKind.CONTENT -> {
                navigateTo(screenFactory = { act -> ReaderScreen(act, shortcut.targetId, 0) })
            }
        }
    }

    private val isForegroundFlow = MutableStateFlow(true)
    private val wheelBridge = WheelHardwareBridge()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (wheelBridge.onKeyDown(keyCode, event)) true else super.onKeyDown(keyCode, event)

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean =
        if (wheelBridge.onKeyMultiple(keyCode, repeatCount)) true else super.onKeyMultiple(keyCode, repeatCount, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (wheelBridge.onKeyUp(keyCode)) true else super.onKeyUp(keyCode, event)

    override fun willShow() {
        super.willShow()
        isForegroundFlow.value = true
    }

    override fun willHide() {
        isForegroundFlow.value = false
        super.willHide()
    }

    override fun onAppPause() {
        isForegroundFlow.value = false
        super.onAppPause()
    }

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val lastRead by viewModel.lastRead.collectAsState()
        val bookmarkCount by viewModel.bookmarkCount.collectAsState()
        val noteCount by viewModel.noteCount.collectAsState()
        val currentComeFollowMe by viewModel.currentComeFollowMe.collectAsState()
        val shortcut1 by viewModel.homeShortcut1.collectAsState()
        val shortcut2 by viewModel.homeShortcut2.collectAsState()
        val studySession by viewModel.studySession.collectAsState()
        val wheelSensitivity by repository.wheelSensitivity.collectAsState()
        val haptic = LocalHapticFeedback.current
        val homeScrollState = rememberScrollState()
        val coroutineScope = rememberCoroutineScope()
        val density = LocalDensity.current

        // Dedicated Wheel Mode (2x click wheel on Home -> persistent rotary Scripture & Library launcher)
        val wheelModeOn by WheelModeSession.active.collectAsState()
        var wheelStep by remember { mutableIntStateOf(0) } // 0=Home, 1=Volumes, 2=Books, 3=ChapterDial, 4=SensitivityDial
        var selectedVolumeId by remember { mutableStateOf<String?>(null) }
        var selectedBookId by remember { mutableStateOf<String?>(null) }
        var wheelListIndex by remember { mutableIntStateOf(0) }
        var dialChapter by remember { mutableIntStateOf(1) }
        var dialSensIndex by remember { mutableIntStateOf(wheelSensitivity.ordinal) }

        wheelBridge.captureTurns = wheelModeOn

        val homeWheelItems = remember(lastRead, bookmarkCount, noteCount, currentComeFollowMe, wheelSensitivity) {
            buildList {
                lastRead?.let { recent ->
                    add(WheelDialItem("continue", recent.title, subtitle = "Continue Reading", trailing = "›"))
                }
                add(WheelDialItem("scriptures", "Standard Works", subtitle = "Pick Volume → Book → Chapter", trailing = "›"))
                add(WheelDialItem("cfm", "Come, Follow Me", subtitle = currentComeFollowMe?.reading ?: "Weekly Study", trailing = "›"))
                add(WheelDialItem("bookmarks", "Bookmarks & Notes", trailing = "${bookmarkCount + noteCount}"))
                add(WheelDialItem("conference", "General Conference", trailing = "›"))
                add(WheelDialItem("hymns", "Hymns", trailing = "›"))
                add(WheelDialItem("handbook", "General Handbook", trailing = "›"))
                add(WheelDialItem("sensitivity", "Wheel Sensitivity", trailing = wheelSensitivity.label))
            }
        }
        val volumeWheelItems = remember {
            StandardWorksData.volumes.map { v ->
                WheelDialItem(v.id, v.title, trailing = "›")
            } + WheelDialItem("back", "‹ Back", trailing = "Home")
        }
        val booksInSelectedVolume = remember(selectedVolumeId) {
            selectedVolumeId?.let { StandardWorksData.getBooksForVolume(it) } ?: emptyList()
        }
        val bookWheelItems = remember(booksInSelectedVolume) {
            booksInSelectedVolume.map { b ->
                WheelDialItem(b.id, b.title, trailing = "${b.chapterCount} ch")
            } + WheelDialItem("back", "‹ Back", trailing = "Volumes")
        }
        val activeSelectedBook = remember(selectedVolumeId, selectedBookId) {
            if (selectedVolumeId != null && selectedBookId != null) {
                StandardWorksData.findBook(selectedVolumeId!!, selectedBookId!!)
            } else null
        }

        val currentWheelItems = when (wheelStep) {
            1 -> volumeWheelItems
            2 -> bookWheelItems
            else -> homeWheelItems
        }

        val handleWheelBack: () -> Unit = {
            when (wheelStep) {
                0 -> WheelModeSession.set(false)
                1 -> {
                    wheelStep = 0
                    wheelListIndex = 0
                }
                2 -> {
                    wheelStep = 1
                    wheelListIndex = 0
                }
                3 -> {
                    wheelStep = if (selectedVolumeId == "dc") 1 else 2
                    wheelListIndex = 0
                }
                4 -> {
                    wheelStep = 0
                    wheelListIndex = 0
                }
                else -> WheelModeSession.set(false)
            }
        }

        val handleWheelActivate: (WheelDialItem) -> Unit = { item ->
            if (item.id == "back") {
                handleWheelBack()
            } else when (wheelStep) {
                0 -> when (item.id) {
                    "continue" -> lastRead?.let { recent ->
                        wheelStep = 0
                        navigateTo(screenFactory = { act -> ReaderScreen(act, recent.contentId, recent.scrollPermille) })
                    }
                    "scriptures" -> {
                        wheelStep = 1
                        wheelListIndex = 0
                    }
                    "cfm" -> {
                        WheelModeSession.set(false)
                        navigateTo(screenFactory = { act -> ComeFollowMeScreen(act) })
                    }
                    "bookmarks" -> {
                        WheelModeSession.set(false)
                        navigateTo(screenFactory = { act -> BookmarksScreen(act) })
                    }
                    "conference" -> {
                        WheelModeSession.set(false)
                        navigateTo(screenFactory = { act -> ConferenceListScreen(act) })
                    }
                    "hymns" -> {
                        WheelModeSession.set(false)
                        navigateTo(screenFactory = { act -> HymnListScreen(act, "hymns") })
                    }
                    "handbook" -> {
                        WheelModeSession.set(false)
                        navigateTo(screenFactory = { act -> HandbookListScreen(act) })
                    }
                    "sensitivity" -> {
                        dialSensIndex = wheelSensitivity.ordinal
                        wheelStep = 4
                    }
                }
                1 -> {
                    selectedVolumeId = item.id
                    if (item.id == "dc") {
                        val dcBook = StandardWorksData.getBooksForVolume("dc").firstOrNull()
                        if (dcBook != null) {
                            selectedBookId = dcBook.id
                            dialChapter = 1
                            wheelStep = 3
                        }
                    } else {
                        wheelStep = 2
                        wheelListIndex = 0
                    }
                }
                2 -> {
                    val book = selectedVolumeId?.let { StandardWorksData.findBook(it, item.id) }
                    if (book != null) {
                        selectedBookId = book.id
                        if (book.chapterCount <= 1) {
                            wheelStep = 0
                            navigateTo(screenFactory = { act ->
                                ReaderScreen(act, "scripture/${book.volumeId}/${book.id}/1", 0)
                            })
                        } else {
                            dialChapter = 1
                            wheelStep = 3
                        }
                    }
                }
            }
        }

        WheelGestureEffect(
            bridge = wheelBridge,
            onTurnUp = {
                if (!wheelModeOn) return@WheelGestureEffect
                when (wheelStep) {
                    3 -> dialChapter = (dialChapter - 1).coerceAtLeast(1)
                    4 -> dialSensIndex = (dialSensIndex - 1).coerceAtLeast(0)
                    else -> if (currentWheelItems.isNotEmpty()) {
                        wheelListIndex = (wheelListIndex - 1).coerceIn(0, currentWheelItems.lastIndex)
                    }
                }
            },
            onTurnDown = {
                if (!wheelModeOn) return@WheelGestureEffect
                when (wheelStep) {
                    3 -> {
                        val maxCh = activeSelectedBook?.chapterCount ?: 1
                        dialChapter = (dialChapter + 1).coerceAtMost(maxCh)
                    }
                    4 -> dialSensIndex = (dialSensIndex + 1).coerceAtMost(WheelSensitivity.entries.lastIndex)
                    else -> if (currentWheelItems.isNotEmpty()) {
                        wheelListIndex = (wheelListIndex + 1).coerceIn(0, currentWheelItems.lastIndex)
                    }
                }
            },
            onSingleClick = {
                if (!wheelModeOn) return@WheelGestureEffect
                when (wheelStep) {
                    3 -> {
                        val book = activeSelectedBook
                        if (book != null) {
                            wheelStep = 0
                            navigateTo(screenFactory = { act ->
                                ReaderScreen(act, "scripture/${book.volumeId}/${book.id}/$dialChapter", 0)
                            })
                        }
                    }
                    4 -> {
                        val chosen = WheelSensitivity.entries[dialSensIndex.coerceIn(0, WheelSensitivity.entries.lastIndex)]
                        repository.setWheelSensitivity(chosen)
                        wheelStep = 0
                    }
                    else -> if (currentWheelItems.isNotEmpty()) {
                        handleWheelActivate(currentWheelItems[wheelListIndex.coerceIn(0, currentWheelItems.lastIndex)])
                    }
                }
            },
            onDoubleClick = {
                val next = WheelModeSession.toggle()
                if (next) {
                    wheelStep = 0
                    wheelListIndex = 0
                }
            },
        )

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
            val dividerColor = content.copy(alpha = 0.16f)
            val sidePad = 1.5f.gridUnitsAsDp()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    BatteryTopBar(
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.SEARCH,
                            contentDescription = "Search",
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    SearchScreen(act)
                                })
                            }
                        ),
                        center = LightTopBarCenter.Text("Gospel Library"),
                        rightButton = LightBarButton.LightIcon(
                            icon = LightIcons.SETTINGS,
                            contentDescription = "Settings",
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    SettingsScreen(act)
                                })
                            }
                        ),
                        isForeground = isForeground,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )

                    // Hybrid Home: Pinned quick-launch above the fold + subtle peek/divider revealing full Library below
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        val peekHeight = 40.dp
                        val aboveFoldHeight = (maxHeight - peekHeight).coerceAtLeast(240.dp)
                        val scrollToLibraryPx = with(density) { aboveFoldHeight.roundToPx() }

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(homeScrollState)
                                .padding(horizontal = sidePad),
                        ) {
                            // Top Screen (zero scroll needed for daily study & customizable shortcuts)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(aboveFoldHeight),
                            ) {
                                // 1. Continue Reading (only when present)
                                lastRead?.let { recent ->
                                    val openCount = studySession.screens.size
                                    val pctPart = if (recent.scrollPermille > 15) {
                                        "${((recent.scrollPermille + 5) / 10).coerceIn(1, 100)}%"
                                    } else null
                                    val trailingInfo = buildList {
                                        if (openCount > 1) add("$openCount screens")
                                        if (pctPart != null) add(pctPart)
                                    }.joinToString(" · ").ifBlank { null }

                                    HomeCompactRow(
                                        title = recent.title,
                                        topKicker = "CONTINUE",
                                        subtitle = null,
                                        trailing = trailingInfo,
                                        onClick = {
                                            navigateTo(screenFactory = { act ->
                                                ReaderScreen(act, recent.contentId, recent.scrollPermille)
                                            })
                                        },
                                        modifier = Modifier.weight(1.08f),
                                    )
                                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                                }

                                // 2. Bookmarks & Notes
                                val notesSummary = buildList {
                                    if (noteCount > 0) add("$noteCount ${if (noteCount == 1) "note" else "notes"}")
                                    if (bookmarkCount > 0) add("$bookmarkCount saved")
                                }.joinToString(" · ").ifBlank { null }

                                HomeCompactRow(
                                    title = "Bookmarks & Notes",
                                    topKicker = null,
                                    subtitle = null,
                                    trailing = notesSummary,
                                    onClick = {
                                        navigateTo(screenFactory = { act ->
                                            BookmarksScreen(act)
                                        })
                                    },
                                    modifier = Modifier.weight(0.95f),
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                                // 3. Come, Follow Me
                                val cfmReading = currentComeFollowMe?.reading?.takeIf { it.isNotBlank() }
                                    ?: "Weekly Study"
                                HomeCompactRow(
                                    title = "Come, Follow Me",
                                    topKicker = null,
                                    subtitle = cfmReading,
                                    trailing = null,
                                    onClick = {
                                        navigateTo(screenFactory = { act ->
                                            ComeFollowMeScreen(act)
                                        })
                                    },
                                    modifier = Modifier.weight(1.1f),
                                )

                                // 4. Customizable Shortcut #1 (tap to open, long-press to customize)
                                if (!shortcut1.isEmpty) {
                                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                                    HomeCompactRow(
                                        title = shortcut1.title,
                                        topKicker = null,
                                        subtitle = shortcut1.subtitle,
                                        trailing = null,
                                        onClick = { openShortcut(shortcut1) },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            navigateTo(screenFactory = { act ->
                                                HomeShortcutPickerScreen(act, slot = 1)
                                            })
                                        },
                                        modifier = Modifier.weight(
                                            if (shortcut1.subtitle.isNullOrBlank()) 0.95f else 1.05f
                                        ),
                                    )
                                }

                                // 5. Customizable Shortcut #2 (tap to open, long-press to customize)
                                if (!shortcut2.isEmpty) {
                                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                                    HomeCompactRow(
                                        title = shortcut2.title,
                                        topKicker = null,
                                        subtitle = shortcut2.subtitle,
                                        trailing = null,
                                        onClick = { openShortcut(shortcut2) },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            navigateTo(screenFactory = { act ->
                                                HomeShortcutPickerScreen(act, slot = 2)
                                            })
                                        },
                                        modifier = Modifier.weight(
                                            if (shortcut2.subtitle.isNullOrBlank()) 0.95f else 1.05f
                                        ),
                                    )
                                }
                            }

                            // Subtle Peek Divider & Cue at the bottom edge of screen 1
                            val showScrollCue by remember(scrollToLibraryPx) {
                                derivedStateOf { homeScrollState.value < scrollToLibraryPx / 2 }
                            }
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = content.copy(alpha = 0.32f),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(peekHeight)
                                    .lightClickable {
                                        coroutineScope.launch {
                                            homeScrollState.animateScrollTo(scrollToLibraryPx)
                                        }
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                LightText(
                                    text = "LIBRARY",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                )
                                LightText(
                                    text = if (showScrollCue) "Scroll ↓" else "Standard Works & More",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                )
                            }

                            // Full Library directly below (1 tap to any volume, Conference, Hymns, or Handbook)
                            StandardWorksData.volumes.forEach { volume ->
                                val countLabel = if (volume.id == "dc") "138 sec" else "${volume.bookCount} books"
                                HomeLibraryRow(
                                    title = volume.shortTitle,
                                    subtitle = volume.description,
                                    trailing = countLabel,
                                    onClick = {
                                        if (volume.id == "dc") {
                                            val dcBook = StandardWorksData.getBooksForVolume("dc").first()
                                            navigateTo(screenFactory = { act ->
                                                ChapterPickerScreen(act, dcBook)
                                            })
                                        } else {
                                            navigateTo(screenFactory = { act ->
                                                BookListScreen(act, volume)
                                            })
                                        }
                                    },
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            }

                            HomeLibraryRow(
                                title = "General Conference",
                                subtitle = "Recent talks & addresses",
                                trailing = "›",
                                onClick = {
                                    navigateTo(screenFactory = { act ->
                                        ConferenceListScreen(act)
                                    })
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                            HomeLibraryRow(
                                title = HymnBook.HOME_AND_CHURCH.title,
                                subtitle = "New & expanded hymns",
                                trailing = "›",
                                onClick = {
                                    navigateTo(screenFactory = { act ->
                                        HymnListScreen(act, HymnBook.HOME_AND_CHURCH.id)
                                    })
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                            HomeLibraryRow(
                                title = HymnBook.CLASSIC_1985.title,
                                subtitle = "Classic 341 hymns",
                                trailing = "›",
                                onClick = {
                                    navigateTo(screenFactory = { act ->
                                        HymnListScreen(act, HymnBook.CLASSIC_1985.id)
                                    })
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                            HomeLibraryRow(
                                title = "General Handbook",
                                subtitle = "Serving in the Church of Jesus Christ",
                                trailing = "›",
                                onClick = {
                                    navigateTo(screenFactory = { act ->
                                        HandbookListScreen(act)
                                    })
                                },
                            )

                            Spacer(modifier = Modifier.height(20.dp))
                        }
                    }
                }

                if (wheelModeOn) {
                    when (wheelStep) {
                        3 -> {
                            val book = activeSelectedBook
                            val maxCh = book?.chapterCount ?: 1
                            val unit = if (selectedVolumeId == "dc") "Section" else "Chapter"
                            WheelValueDial(
                                title = book?.title ?: "Scripture",
                                stepHint = "STEP 3 OF 3 · CHOOSE ${unit.uppercase()}",
                                valueText = "$unit $dialChapter",
                                subtitle = "of $maxCh",
                                prevLabel = if (dialChapter > 1) "$unit ${dialChapter - 1}" else null,
                                nextLabel = if (dialChapter < maxCh) "$unit ${dialChapter + 1}" else null,
                                onConfirm = {
                                    if (book != null) {
                                        wheelStep = 0
                                        navigateTo(screenFactory = { act ->
                                            ReaderScreen(act, "scripture/${book.volumeId}/${book.id}/$dialChapter", 0)
                                        })
                                    }
                                },
                                onBack = handleWheelBack,
                                onExit = { WheelModeSession.set(false) },
                            )
                        }
                        4 -> {
                            val entries = WheelSensitivity.entries
                            val cur = entries[dialSensIndex.coerceIn(0, entries.lastIndex)]
                            WheelValueDial(
                                title = "Wheel Sensitivity",
                                stepHint = "WHEEL MODE · SCROLL SPEED",
                                valueText = cur.label,
                                subtitle = "${cur.stepDp.toInt()}dp base step",
                                prevLabel = entries.getOrNull(dialSensIndex - 1)?.label,
                                nextLabel = entries.getOrNull(dialSensIndex + 1)?.label,
                                onConfirm = {
                                    repository.setWheelSensitivity(cur)
                                    wheelStep = 0
                                },
                                onBack = handleWheelBack,
                                onExit = { WheelModeSession.set(false) },
                            )
                        }
                        else -> {
                            val headerTitle = when (wheelStep) {
                                1 -> "Standard Works"
                                2 -> StandardWorksData.findVolume(selectedVolumeId.orEmpty())?.title ?: "Books"
                                else -> "Gospel Library"
                            }
                            val stepHint = when (wheelStep) {
                                1 -> "STEP 1 OF 3 · VOLUME"
                                2 -> "STEP 2 OF 3 · BOOK"
                                else -> "WHEEL MODE · HOME · 2× EXIT"
                            }
                            WheelModeScaffold(
                                title = headerTitle,
                                stepHint = stepHint,
                                items = currentWheelItems,
                                selectedIndex = wheelListIndex,
                                onSelectIndex = { wheelListIndex = it },
                                onActivate = handleWheelActivate,
                                onBack = handleWheelBack,
                                onExit = { WheelModeSession.set(false) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeCompactRow(
    title: String,
    topKicker: String?,
    subtitle: String?,
    trailing: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = null,
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick,
        )
    } else {
        Modifier.lightClickable(onClick = onClick)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(clickModifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            if (!topKicker.isNullOrBlank()) {
                LightText(
                    text = topKicker,
                    variant = LightTextVariant.Superfine,
                    lighten = true,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LightText(
                text = title,
                variant = LightTextVariant.Paragraph,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                LightText(
                    text = subtitle,
                    variant = LightTextVariant.Superfine,
                    lighten = true,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
        if (!trailing.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            LightText(
                text = trailing,
                variant = LightTextVariant.Superfine,
                lighten = true,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HomeLibraryRow(
    title: String,
    subtitle: String?,
    trailing: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .lightClickable(onClick = onClick)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            LightText(
                text = title,
                variant = LightTextVariant.Paragraph,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                LightText(
                    text = subtitle,
                    variant = LightTextVariant.Superfine,
                    lighten = true,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (!trailing.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            LightText(
                text = trailing,
                variant = LightTextVariant.Superfine,
                lighten = true,
                maxLines = 1,
            )
        }
    }
}
