package com.thelightphone.gospellibrary.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.thelightphone.gospellibrary.data.ComeFollowMeData
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.data.GospelStudyBackup
import com.thelightphone.gospellibrary.data.StandardWorksData
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.gospellibrary.db.LastReadEntity
import com.thelightphone.gospellibrary.model.ComeFollowMeWeek
import com.thelightphone.gospellibrary.model.HomeShortcut
import com.thelightphone.gospellibrary.model.HomeShortcutKind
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

    private var lastReadJob: Job? = null
    private var bookmarkJob: Job? = null
    private var noteCountJob: Job? = null
    private var comeFollowMeJob: Job? = null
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

        if (!hasSyncedOnLaunch) {
            hasSyncedOnLaunch = true
            viewModelScope.launch {
                repository.cleanupOctober2024()
                GospelStudyBackup.processUsbImportFolder(repository)
                GospelStudyBackup.syncSharedBackupMirror(repository)
                repository.syncConferenceIfOnline()
            }
        } else {
            viewModelScope.launch {
                GospelStudyBackup.processUsbImportFolder(repository)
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
        val haptic = LocalHapticFeedback.current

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

                    // Single-screen, zero-scroll Home layout
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = sidePad),
                    ) {
                        // 1. Continue Reading (compact, only when present)
                        lastRead?.let { recent ->
                            val pctSuffix = if (recent.scrollPermille > 15) {
                                "${((recent.scrollPermille + 5) / 10).coerceIn(1, 100)}%"
                            } else null

                            HomeCompactRow(
                                title = recent.title,
                                topKicker = "CONTINUE",
                                subtitle = null,
                                trailing = pctSuffix,
                                onClick = {
                                    navigateTo(screenFactory = { act ->
                                        ReaderScreen(act, recent.contentId, recent.scrollPermille)
                                    })
                                },
                                modifier = Modifier.weight(1.05f),
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        }

                        // 2. Bookmarks & Notes (compact single-line)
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

                        // 3. Come, Follow Me (compact: title + reading subheading)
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
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                        // 4. Customizable Shortcut #1 (tap to open, long-press to customize)
                        if (!shortcut1.isEmpty) {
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
                                modifier = Modifier.weight(if (shortcut1.subtitle.isNullOrBlank()) 0.95f else 1.05f),
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        }

                        // 5. Customizable Shortcut #2 (tap to open, long-press to customize)
                        if (!shortcut2.isEmpty) {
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
                                modifier = Modifier.weight(if (shortcut2.subtitle.isNullOrBlank()) 0.95f else 1.05f),
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        }

                        // 6. Scriptures (Standard Works hub)
                        HomeCompactRow(
                            title = "Scriptures",
                            topKicker = null,
                            subtitle = null,
                            trailing = "Standard Works",
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    ScripturesHubScreen(act)
                                })
                            },
                            modifier = Modifier.weight(0.95f),
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

                        // 7. More (General Conference, Hymns, General Handbook)
                        HomeCompactRow(
                            title = "More",
                            topKicker = null,
                            subtitle = null,
                            trailing = "Conference · Hymns · General Handbook",
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    LibraryMoreScreen(act)
                                })
                            },
                            modifier = Modifier.weight(0.95f),
                        )

                        Spacer(modifier = Modifier.height(4.dp))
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
