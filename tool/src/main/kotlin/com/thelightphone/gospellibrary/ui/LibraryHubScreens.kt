package com.thelightphone.gospellibrary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.thelightphone.gospellibrary.data.GeneralConferenceData
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.data.HandbookData
import com.thelightphone.gospellibrary.data.HymnsData
import com.thelightphone.gospellibrary.data.StandardWorksData
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.gospellibrary.model.HymnBook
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

    override val viewModelClass: Class<ScripturesHubViewModel>
        get() = ScripturesHubViewModel::class.java

    override fun createViewModel() = ScripturesHubViewModel()

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()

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

    override val viewModelClass: Class<LibraryMoreViewModel>
        get() = LibraryMoreViewModel::class.java

    override fun createViewModel() = LibraryMoreViewModel(repository)

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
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
