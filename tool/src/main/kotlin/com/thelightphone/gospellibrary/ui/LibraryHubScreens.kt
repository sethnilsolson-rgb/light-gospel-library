package com.thelightphone.gospellibrary.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.thelightphone.gospellibrary.data.GeneralConferenceData
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.data.HandbookData
import com.thelightphone.gospellibrary.data.HymnsData
import com.thelightphone.gospellibrary.data.StandardWorksData
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.gospellibrary.db.LastReadEntity
import com.thelightphone.gospellibrary.model.ConferencePeriod
import com.thelightphone.gospellibrary.model.HandbookChapterItem
import com.thelightphone.gospellibrary.model.HomeShortcut
import com.thelightphone.gospellibrary.model.HomeShortcutKind
import com.thelightphone.gospellibrary.model.HymnBook
import com.thelightphone.gospellibrary.model.HymnItem
import com.thelightphone.gospellibrary.model.ScriptureBook
import com.thelightphone.gospellibrary.model.ScriptureVolume
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.buildDatabase
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightScrollView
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

class ScripturesHubViewModel : LightViewModel<Unit>()

class ScripturesHubScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, ScripturesHubViewModel>(sealedActivity) {

    private val isForegroundFlow = MutableStateFlow(true)

    override val viewModelClass: Class<ScripturesHubViewModel>
        get() = ScripturesHubViewModel::class.java

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyDown(keyCode, event)

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyMultiple(keyCode, repeatCount, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyUp(keyCode, event)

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

    override fun createViewModel() = ScripturesHubViewModel()

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
            val sidePad = 1.5f.gridUnitsAsDp()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .swipeToBack { goBack() },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    BatteryTopBar(
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            contentDescription = "Back",
                            onClick = { goBack() },
                        ),
                        center = LightTopBarCenter.Text("Scriptures"),
                        isForeground = isForeground,
                        modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp()),
                    )

                    LightScrollView(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(start = sidePad),
                    ) {
                        Spacer(modifier = Modifier.height(6.dp))

                        StandardWorksData.volumes.forEachIndexed { idx, volume ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = sidePad, top = 12.dp, bottom = 12.dp)
                                    .lightClickable {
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
                            ) {
                                LightText(
                                    text = volume.shortTitle,
                                    variant = LightTextVariant.Subheading,
                                )
                                val count = if (volume.id == "dc") "138 sections" else "${volume.bookCount} books"
                                LightText(
                                    text = count,
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            if (idx < StandardWorksData.volumes.lastIndex) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = content.copy(alpha = 0.16f),
                                    modifier = Modifier.padding(end = sidePad),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

class LibraryMoreViewModel(
    private val repository: GospelRepository,
) : LightViewModel<Unit>() {

    private val _latestConferenceTitle = MutableStateFlow("General Conference")
    val latestConferenceTitle: StateFlow<String> = _latestConferenceTitle.asStateFlow()

    private val _latestConferenceSubtitle = MutableStateFlow("Tap to read or update")
    val latestConferenceSubtitle: StateFlow<String> = _latestConferenceSubtitle.asStateFlow()

    private val _homeAndChurchHymnCount = MutableStateFlow(90)
    val homeAndChurchHymnCount: StateFlow<Int> = _homeAndChurchHymnCount.asStateFlow()

    private val _classicHymnCount = MutableStateFlow(338)
    val classicHymnCount: StateFlow<Int> = _classicHymnCount.asStateFlow()

    private val _handbookChapterCount = MutableStateFlow(40)
    val handbookChapterCount: StateFlow<Int> = _handbookChapterCount.asStateFlow()

    private var conferenceJob: Job? = null
    private var hymnsJob: Job? = null
    private var handbookJob: Job? = null

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        repository.ensureConferenceAssetLoaded()
        repository.ensureHymnsLoaded()
        repository.ensureHandbookLoaded()

        conferenceJob?.cancel()
        conferenceJob = viewModelScope.launch {
            repository.conferenceTalks.collect { talks ->
                val topPeriod = GeneralConferenceData.getConferencePeriods(talks).firstOrNull()
                if (topPeriod != null) {
                    _latestConferenceTitle.value = "${topPeriod.name} Conference"
                    val talkCount = topPeriod.sessions.sumOf { it.talks.size }
                    _latestConferenceSubtitle.value = "$talkCount talks"
                }
            }
        }

        hymnsJob?.cancel()
        hymnsJob = viewModelScope.launch {
            repository.syncedHymns.collect { synced ->
                val hc = HymnsData.getHymnsForBook(HymnBook.HOME_AND_CHURCH, synced).size
                val cl = HymnsData.getHymnsForBook(HymnBook.CLASSIC_1985, synced).size
                if (hc > 0) _homeAndChurchHymnCount.value = hc
                if (cl > 0) _classicHymnCount.value = cl
            }
        }

        handbookJob?.cancel()
        handbookJob = viewModelScope.launch {
            repository.syncedHandbookChapters.collect { synced ->
                val count = HandbookData.getChapters(synced).size
                if (count > 0) _handbookChapterCount.value = count
            }
        }
    }
}

class LibraryMoreScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, LibraryMoreViewModel>(sealedActivity) {

    private val repository = GospelRepository.getInstance(
        dbProvider = {
            lightContext.buildDatabase(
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
        assetStreamProvider = { path ->
            lightContext.readAsset(path).inputStream()
        },
        filesDir = lightContext.filesDir,
    )

    private val isForegroundFlow = MutableStateFlow(true)

    override val viewModelClass: Class<LibraryMoreViewModel>
        get() = LibraryMoreViewModel::class.java

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyDown(keyCode, event)

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyMultiple(keyCode, repeatCount, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyUp(keyCode, event)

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

    override fun createViewModel() = LibraryMoreViewModel(repository)

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val latestConferenceTitle by viewModel.latestConferenceTitle.collectAsState()
        val latestConferenceSubtitle by viewModel.latestConferenceSubtitle.collectAsState()
        val homeAndChurchHymnCount by viewModel.homeAndChurchHymnCount.collectAsState()
        val classicHymnCount by viewModel.classicHymnCount.collectAsState()
        val handbookChapterCount by viewModel.handbookChapterCount.collectAsState()

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
            val sidePad = 1.5f.gridUnitsAsDp()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .swipeToBack { goBack() },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    BatteryTopBar(
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            contentDescription = "Back",
                            onClick = { goBack() },
                        ),
                        center = LightTopBarCenter.Text("More"),
                        isForeground = isForeground,
                        modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp()),
                    )

                    LightScrollView(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(start = sidePad),
                    ) {
                        Spacer(modifier = Modifier.height(6.dp))

                        MoreHubRow(
                            title = latestConferenceTitle,
                            subtitle = latestConferenceSubtitle,
                            onClick = {
                                navigateTo(screenFactory = { act -> ConferenceListScreen(act) })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        MoreHubRow(
                            title = HymnBook.HOME_AND_CHURCH.title,
                            subtitle = "$homeAndChurchHymnCount hymns",
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    HymnListScreen(act, HymnBook.HOME_AND_CHURCH.id)
                                })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        MoreHubRow(
                            title = HymnBook.CLASSIC_1985.title,
                            subtitle = "$classicHymnCount hymns",
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    HymnListScreen(act, HymnBook.CLASSIC_1985.id)
                                })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        MoreHubRow(
                            title = "General Handbook",
                            subtitle = "$handbookChapterCount chapters • Serving in the Church",
                            onClick = {
                                navigateTo(screenFactory = { act -> HandbookListScreen(act) })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )

                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreHubRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .lightClickable(onClick = onClick)
            .padding(vertical = 12.dp),
    ) {
        LightText(
            text = title,
            variant = LightTextVariant.Subheading,
        )
        LightText(
            text = subtitle,
            variant = LightTextVariant.Detail,
            lighten = true,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

private sealed interface ShortcutPickerStep {
    data object Root : ShortcutPickerStep
    data class VolumeBooks(val volume: ScriptureVolume) : ShortcutPickerStep
    data class BookChapters(val volume: ScriptureVolume, val book: ScriptureBook) : ShortcutPickerStep
    data object ConferenceTalks : ShortcutPickerStep
    data object HandbookChapters : ShortcutPickerStep
    data class HymnItems(val book: HymnBook) : ShortcutPickerStep
}

class HomeShortcutPickerViewModel(
    private val slot: Int,
    private val repository: GospelRepository,
) : LightViewModel<Unit>() {

    val currentShortcut: StateFlow<HomeShortcut> =
        if (slot == 1) repository.homeShortcut1 else repository.homeShortcut2

    private val _lastRead = MutableStateFlow<LastReadEntity?>(null)
    val lastRead: StateFlow<LastReadEntity?> = _lastRead.asStateFlow()

    private val _conferencePeriods = MutableStateFlow<List<ConferencePeriod>>(emptyList())
    val conferencePeriods: StateFlow<List<ConferencePeriod>> = _conferencePeriods.asStateFlow()

    private val _handbookChapters = MutableStateFlow<List<HandbookChapterItem>>(emptyList())
    val handbookChapters: StateFlow<List<HandbookChapterItem>> = _handbookChapters.asStateFlow()

    private val _homeAndChurchHymns = MutableStateFlow<List<HymnItem>>(emptyList())
    val homeAndChurchHymns: StateFlow<List<HymnItem>> = _homeAndChurchHymns.asStateFlow()

    private val _classicHymns = MutableStateFlow<List<HymnItem>>(emptyList())
    val classicHymns: StateFlow<List<HymnItem>> = _classicHymns.asStateFlow()

    private var lastReadJob: Job? = null
    private var conferenceJob: Job? = null
    private var handbookJob: Job? = null
    private var hymnsJob: Job? = null

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        repository.ensureConferenceAssetLoaded()
        repository.ensureHymnsLoaded()
        repository.ensureHandbookLoaded()

        _conferencePeriods.value = GeneralConferenceData.getConferencePeriods()
        _handbookChapters.value = HandbookData.getChapters()
        _homeAndChurchHymns.value = HymnsData.getHymnsForBook(HymnBook.HOME_AND_CHURCH)
        _classicHymns.value = HymnsData.getHymnsForBook(HymnBook.CLASSIC_1985)

        lastReadJob?.cancel()
        lastReadJob = viewModelScope.launch {
            repository.lastRead.collect { _lastRead.value = it }
        }
        conferenceJob?.cancel()
        conferenceJob = viewModelScope.launch {
            repository.conferenceTalks.collect { talks ->
                _conferencePeriods.value = GeneralConferenceData.getConferencePeriods(talks)
            }
        }
        handbookJob?.cancel()
        handbookJob = viewModelScope.launch {
            repository.syncedHandbookChapters.collect { synced ->
                _handbookChapters.value = HandbookData.getChapters(synced)
            }
        }
        hymnsJob?.cancel()
        hymnsJob = viewModelScope.launch {
            repository.syncedHymns.collect { synced ->
                _homeAndChurchHymns.value = HymnsData.getHymnsForBook(HymnBook.HOME_AND_CHURCH, synced)
                _classicHymns.value = HymnsData.getHymnsForBook(HymnBook.CLASSIC_1985, synced)
            }
        }
    }

    fun selectShortcut(shortcut: HomeShortcut) {
        repository.setHomeShortcut(slot, shortcut)
    }
}

class HomeShortcutPickerScreen(
    sealedActivity: SealedLightActivity,
    private val slot: Int,
) : LightScreen<Unit, HomeShortcutPickerViewModel>(sealedActivity) {

    private val repository = GospelRepository.getInstance(
        dbProvider = {
            lightContext.buildDatabase(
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
        assetStreamProvider = { path ->
            lightContext.readAsset(path).inputStream()
        },
        filesDir = lightContext.filesDir,
    )

    private val isForegroundFlow = MutableStateFlow(true)

    override val viewModelClass: Class<HomeShortcutPickerViewModel>
        get() = HomeShortcutPickerViewModel::class.java

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyDown(keyCode, event)

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyMultiple(keyCode, repeatCount, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyUp(keyCode, event)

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

    override fun createViewModel() = HomeShortcutPickerViewModel(slot, repository)

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val currentShortcut by viewModel.currentShortcut.collectAsState()
        val lastRead by viewModel.lastRead.collectAsState()
        val conferencePeriods by viewModel.conferencePeriods.collectAsState()
        val handbookChapters by viewModel.handbookChapters.collectAsState()
        val homeAndChurchHymns by viewModel.homeAndChurchHymns.collectAsState()
        val classicHymns by viewModel.classicHymns.collectAsState()

        var step by remember { mutableStateOf<ShortcutPickerStep>(ShortcutPickerStep.Root) }
        var selectedConfPeriodIdx by remember { mutableStateOf(0) }

        fun pickAndClose(shortcut: HomeShortcut) {
            viewModel.selectShortcut(shortcut)
            goBack()
        }

        fun stepBack() {
            step = when (val s = step) {
                ShortcutPickerStep.Root -> {
                    goBack()
                    return
                }
                is ShortcutPickerStep.BookChapters -> {
                    if (s.volume.id == "dc") ShortcutPickerStep.Root
                    else ShortcutPickerStep.VolumeBooks(s.volume)
                }
                else -> ShortcutPickerStep.Root
            }
        }

        val headerTitle = when (val s = step) {
            ShortcutPickerStep.Root -> "Shortcut $slot"
            is ShortcutPickerStep.VolumeBooks -> s.volume.shortTitle
            is ShortcutPickerStep.BookChapters -> s.book.shortTitle
            ShortcutPickerStep.ConferenceTalks -> "Conference Talks"
            ShortcutPickerStep.HandbookChapters -> "Handbook Sections"
            is ShortcutPickerStep.HymnItems -> s.book.shortTitle
        }

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
            val sidePad = 1.5f.gridUnitsAsDp()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .swipeToBack { stepBack() },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    BatteryTopBar(
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            contentDescription = "Back",
                            onClick = { stepBack() },
                        ),
                        center = LightTopBarCenter.Text(headerTitle),
                        isForeground = isForeground,
                        modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp()),
                    )

                    LightScrollView(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(start = sidePad),
                    ) {
                        Spacer(modifier = Modifier.height(6.dp))

                        when (val s = step) {
                            ShortcutPickerStep.Root -> {
                                val currentLabel = if (currentShortcut.isEmpty) "Hidden" else currentShortcut.title
                                LightText(
                                    text = "CURRENT: $currentLabel",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                    modifier = Modifier.padding(end = sidePad, bottom = 10.dp),
                                )

                                // Quick options
                                lastRead?.let { recent ->
                                    PickerActionRow(
                                        title = "Pin Current Reading",
                                        subtitle = recent.title,
                                        onClick = {
                                            pickAndClose(
                                                HomeShortcut(
                                                    kind = HomeShortcutKind.CONTENT,
                                                    targetId = recent.contentId,
                                                    title = recent.title,
                                                    subtitle = recent.subtitle?.takeIf { it.isNotBlank() },
                                                )
                                            )
                                        },
                                        modifier = Modifier.padding(end = sidePad),
                                    )
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = content.copy(alpha = 0.16f),
                                        modifier = Modifier.padding(end = sidePad),
                                    )
                                }

                                PickerActionRow(
                                    title = "Hide Shortcut $slot",
                                    subtitle = "Remove this slot from Home",
                                    onClick = { pickAndClose(HomeShortcut.EMPTY) },
                                    modifier = Modifier.padding(end = sidePad),
                                )

                                Spacer(modifier = Modifier.height(14.dp))
                                LightText(
                                    text = "SCRIPTURES",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )

                                StandardWorksData.volumes.forEachIndexed { idx, volume ->
                                    PickerSplitRow(
                                        title = volume.shortTitle,
                                        subtitle = "Tap to pin volume",
                                        drillLabel = if (volume.id == "dc") "Sections" else "Books",
                                        onPin = {
                                            pickAndClose(
                                                HomeShortcut(
                                                    kind = HomeShortcutKind.VOLUME,
                                                    targetId = volume.id,
                                                    title = volume.shortTitle,
                                                    subtitle = null,
                                                )
                                            )
                                        },
                                        onDrill = {
                                            step = if (volume.id == "dc") {
                                                val dcBook = StandardWorksData.getBooksForVolume("dc").first()
                                                ShortcutPickerStep.BookChapters(volume, dcBook)
                                            } else {
                                                ShortcutPickerStep.VolumeBooks(volume)
                                            }
                                        },
                                        modifier = Modifier.padding(end = sidePad),
                                    )
                                    if (idx < StandardWorksData.volumes.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = content.copy(alpha = 0.14f),
                                            modifier = Modifier.padding(end = sidePad),
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))
                                LightText(
                                    text = "LIBRARY",
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )

                                PickerSplitRow(
                                    title = "General Conference",
                                    subtitle = "All talks & sessions",
                                    drillLabel = "Talks",
                                    onPin = {
                                        pickAndClose(
                                            HomeShortcut(
                                                kind = HomeShortcutKind.CONFERENCE,
                                                targetId = "all",
                                                title = "General Conference",
                                                subtitle = null,
                                            )
                                        )
                                    },
                                    onDrill = { step = ShortcutPickerStep.ConferenceTalks },
                                    modifier = Modifier.padding(end = sidePad),
                                )
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = content.copy(alpha = 0.14f),
                                    modifier = Modifier.padding(end = sidePad),
                                )

                                PickerSplitRow(
                                    title = "General Handbook",
                                    subtitle = "Serving in the Church",
                                    drillLabel = "Sections",
                                    onPin = {
                                        pickAndClose(
                                            HomeShortcut(
                                                kind = HomeShortcutKind.HANDBOOK,
                                                targetId = "all",
                                                title = "General Handbook",
                                                subtitle = null,
                                            )
                                        )
                                    },
                                    onDrill = { step = ShortcutPickerStep.HandbookChapters },
                                    modifier = Modifier.padding(end = sidePad),
                                )
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = content.copy(alpha = 0.14f),
                                    modifier = Modifier.padding(end = sidePad),
                                )

                                PickerSplitRow(
                                    title = HymnBook.HOME_AND_CHURCH.shortTitle,
                                    subtitle = HymnBook.HOME_AND_CHURCH.title,
                                    drillLabel = "Hymns",
                                    onPin = {
                                        pickAndClose(
                                            HomeShortcut(
                                                kind = HomeShortcutKind.HYMN_BOOK,
                                                targetId = HymnBook.HOME_AND_CHURCH.id,
                                                title = "Hymns — ${HymnBook.HOME_AND_CHURCH.shortTitle}",
                                                subtitle = null,
                                            )
                                        )
                                    },
                                    onDrill = { step = ShortcutPickerStep.HymnItems(HymnBook.HOME_AND_CHURCH) },
                                    modifier = Modifier.padding(end = sidePad),
                                )
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = content.copy(alpha = 0.14f),
                                    modifier = Modifier.padding(end = sidePad),
                                )

                                PickerSplitRow(
                                    title = HymnBook.CLASSIC_1985.title,
                                    subtitle = "Classic hymnbook",
                                    drillLabel = "Hymns",
                                    onPin = {
                                        pickAndClose(
                                            HomeShortcut(
                                                kind = HomeShortcutKind.HYMN_BOOK,
                                                targetId = HymnBook.CLASSIC_1985.id,
                                                title = HymnBook.CLASSIC_1985.title,
                                                subtitle = null,
                                            )
                                        )
                                    },
                                    onDrill = { step = ShortcutPickerStep.HymnItems(HymnBook.CLASSIC_1985) },
                                    modifier = Modifier.padding(end = sidePad),
                                )
                            }

                            is ShortcutPickerStep.VolumeBooks -> {
                                val books = StandardWorksData.getBooksForVolume(s.volume.id)
                                books.forEachIndexed { idx, book ->
                                    PickerSplitRow(
                                        title = book.shortTitle,
                                        subtitle = if (book.chapterCount == 1) "1 chapter" else "${book.chapterCount} chapters",
                                        drillLabel = if (book.chapterCount > 1) "Chapters" else null,
                                        onPin = {
                                            if (book.chapterCount == 1) {
                                                pickAndClose(
                                                    HomeShortcut(
                                                        kind = HomeShortcutKind.CONTENT,
                                                        targetId = "scripture/${s.volume.id}/${book.id}/1",
                                                        title = book.shortTitle,
                                                        subtitle = s.volume.shortTitle,
                                                    )
                                                )
                                            } else {
                                                pickAndClose(
                                                    HomeShortcut(
                                                        kind = HomeShortcutKind.BOOK,
                                                        targetId = "${s.volume.id}/${book.id}",
                                                        title = book.shortTitle,
                                                        subtitle = s.volume.shortTitle,
                                                    )
                                                )
                                            }
                                        },
                                        onDrill = {
                                            step = ShortcutPickerStep.BookChapters(s.volume, book)
                                        },
                                        modifier = Modifier.padding(end = sidePad),
                                    )
                                    if (idx < books.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = content.copy(alpha = 0.14f),
                                            modifier = Modifier.padding(end = sidePad),
                                        )
                                    }
                                }
                            }

                            is ShortcutPickerStep.BookChapters -> {
                                val isDc = s.volume.id == "dc"
                                for (ch in 1..s.book.chapterCount) {
                                    val label = if (isDc) "D&C $ch" else "${s.book.shortTitle} $ch"
                                    PickerActionRow(
                                        title = label,
                                        subtitle = if (isDc) "Doctrine & Covenants" else s.volume.shortTitle,
                                        onClick = {
                                            pickAndClose(
                                                HomeShortcut(
                                                    kind = HomeShortcutKind.CONTENT,
                                                    targetId = "scripture/${s.volume.id}/${s.book.id}/$ch",
                                                    title = label,
                                                    subtitle = if (isDc) "Doctrine & Covenants" else s.volume.shortTitle,
                                                )
                                            )
                                        },
                                        modifier = Modifier.padding(end = sidePad),
                                    )
                                    if (ch < s.book.chapterCount) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = content.copy(alpha = 0.14f),
                                            modifier = Modifier.padding(end = sidePad),
                                        )
                                    }
                                }
                            }

                            ShortcutPickerStep.ConferenceTalks -> {
                                if (conferencePeriods.size > 1) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(end = sidePad, bottom = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        conferencePeriods.take(3).forEachIndexed { idx, period ->
                                            val selected = idx == selectedConfPeriodIdx.coerceIn(0, conferencePeriods.lastIndex)
                                            Box(
                                                modifier = Modifier
                                                    .border(
                                                        width = if (selected) 1.5.dp else 1.dp,
                                                        color = content.copy(alpha = if (selected) 1f else 0.35f),
                                                        shape = RoundedCornerShape(4.dp),
                                                    )
                                                    .lightClickable { selectedConfPeriodIdx = idx }
                                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                            ) {
                                                LightText(
                                                    text = period.name,
                                                    variant = LightTextVariant.Superfine,
                                                    lighten = !selected,
                                                )
                                            }
                                        }
                                    }
                                }
                                val period = conferencePeriods.getOrNull(selectedConfPeriodIdx)
                                    ?: conferencePeriods.firstOrNull()
                                if (period == null) {
                                    LightText(
                                        text = "No talks available yet.",
                                        variant = LightTextVariant.Detail,
                                        lighten = true,
                                        modifier = Modifier.padding(top = 12.dp, end = sidePad),
                                    )
                                } else {
                                    period.sessions.forEach { session ->
                                        LightText(
                                            text = session.sessionName.uppercase(),
                                            variant = LightTextVariant.Superfine,
                                            lighten = true,
                                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp, end = sidePad),
                                        )
                                        session.talks.forEachIndexed { idx, talk ->
                                            PickerActionRow(
                                                title = talk.title,
                                                subtitle = "${talk.speaker} · ${period.name}",
                                                onClick = {
                                                    pickAndClose(
                                                        HomeShortcut(
                                                            kind = HomeShortcutKind.CONTENT,
                                                            targetId = talk.id,
                                                            title = talk.title,
                                                            subtitle = talk.speaker,
                                                        )
                                                    )
                                                },
                                                modifier = Modifier.padding(end = sidePad),
                                            )
                                            if (idx < session.talks.lastIndex) {
                                                HorizontalDivider(
                                                    thickness = 0.5.dp,
                                                    color = content.copy(alpha = 0.14f),
                                                    modifier = Modifier.padding(end = sidePad),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            ShortcutPickerStep.HandbookChapters -> {
                                handbookChapters.forEachIndexed { idx, chapter ->
                                    PickerActionRow(
                                        title = chapter.title,
                                        subtitle = chapter.label,
                                        onClick = {
                                            pickAndClose(
                                                HomeShortcut(
                                                    kind = HomeShortcutKind.CONTENT,
                                                    targetId = chapter.id,
                                                    title = chapter.title,
                                                    subtitle = "Handbook · ${chapter.label}",
                                                )
                                            )
                                        },
                                        modifier = Modifier.padding(end = sidePad),
                                    )
                                    if (idx < handbookChapters.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = content.copy(alpha = 0.14f),
                                            modifier = Modifier.padding(end = sidePad),
                                        )
                                    }
                                }
                            }

                            is ShortcutPickerStep.HymnItems -> {
                                val list = if (s.book == HymnBook.HOME_AND_CHURCH) {
                                    homeAndChurchHymns
                                } else {
                                    classicHymns
                                }
                                list.forEachIndexed { idx, hymn ->
                                    PickerActionRow(
                                        title = "#${hymn.number} ${hymn.title}",
                                        subtitle = s.book.shortTitle,
                                        onClick = {
                                            pickAndClose(
                                                HomeShortcut(
                                                    kind = HomeShortcutKind.CONTENT,
                                                    targetId = hymn.id,
                                                    title = "#${hymn.number} ${hymn.title}",
                                                    subtitle = s.book.shortTitle,
                                                )
                                            )
                                        },
                                        modifier = Modifier.padding(end = sidePad),
                                    )
                                    if (idx < list.lastIndex) {
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = content.copy(alpha = 0.14f),
                                            modifier = Modifier.padding(end = sidePad),
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerActionRow(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .lightClickable(onClick = onClick)
            .padding(vertical = 10.dp),
    ) {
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
}

@Composable
private fun PickerSplitRow(
    title: String,
    subtitle: String?,
    drillLabel: String?,
    onPin: () -> Unit,
    onDrill: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val content = LightThemeTokens.colors.content
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .lightClickable(onClick = onPin)
                .padding(vertical = 2.dp),
        ) {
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
        if (drillLabel != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .border(
                        width = 1.dp,
                        color = content.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(4.dp),
                    )
                    .lightClickable(onClick = onDrill)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                LightText(
                    text = "$drillLabel ›",
                    variant = LightTextVariant.Superfine,
                )
            }
        }
    }
}
