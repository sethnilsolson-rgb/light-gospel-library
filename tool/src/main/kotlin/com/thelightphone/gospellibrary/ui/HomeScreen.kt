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
import com.thelightphone.gospellibrary.data.ComeFollowMeData
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.data.StandardWorksData
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.gospellibrary.db.LastReadEntity
import com.thelightphone.gospellibrary.model.ComeFollowMeWeek
import com.thelightphone.sdk.InitialScreen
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
                repository.syncConferenceIfOnline()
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

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val lastRead by viewModel.lastRead.collectAsState()
        val bookmarkCount by viewModel.bookmarkCount.collectAsState()
        val noteCount by viewModel.noteCount.collectAsState()
        val currentComeFollowMe by viewModel.currentComeFollowMe.collectAsState()
        val bookOfMormon = StandardWorksData.volumes.first { it.id == "bofm" }

        LightTheme(colors = themeColors) {
            val content = LightThemeTokens.colors.content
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
                        modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp())
                    )

                    LightScrollView(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(start = sidePad)
                    ) {
                        Spacer(modifier = Modifier.height(6.dp))

                        // 1. Continue Reading (when present)
                        lastRead?.let { recent ->
                            val pctSuffix = if (recent.scrollPermille > 15) {
                                "${((recent.scrollPermille + 5) / 10).coerceIn(1, 100)}%"
                            } else null
                            val subtitleLine = listOfNotNull(
                                recent.subtitle?.takeIf { it.isNotBlank() },
                                pctSuffix,
                            ).joinToString(" · ")

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = sidePad, top = 8.dp, bottom = 12.dp)
                                    .lightClickable {
                                        navigateTo(screenFactory = { act ->
                                            ReaderScreen(act, recent.contentId, recent.scrollPermille)
                                        })
                                    }
                            ) {
                                LightText(
                                    text = "CONTINUE READING",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    modifier = Modifier.padding(bottom = 3.dp)
                                )
                                LightText(
                                    text = recent.title,
                                    variant = LightTextVariant.Subheading
                                )
                                if (subtitleLine.isNotBlank()) {
                                    LightText(
                                        text = subtitleLine,
                                        variant = LightTextVariant.Detail,
                                        lighten = true,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = content.copy(alpha = 0.2f),
                                modifier = Modifier.padding(end = sidePad),
                            )
                        }

                        // 2. Come, Follow Me (this week)
                        val cfm = currentComeFollowMe
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = sidePad, top = 12.dp, bottom = 12.dp)
                                .lightClickable {
                                    navigateTo(screenFactory = { act ->
                                        ComeFollowMeScreen(act)
                                    })
                                }
                        ) {
                            LightText(
                                text = if (cfm != null) {
                                    "COME, FOLLOW ME · ${cfm.dateRange.uppercase()}"
                                } else {
                                    "COME, FOLLOW ME"
                                },
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                modifier = Modifier.padding(bottom = 3.dp)
                            )
                            LightText(
                                text = cfm?.reading ?: "Weekly Study Schedule",
                                variant = LightTextVariant.Subheading
                            )
                            val cfmDetail = cfm?.title?.takeIf { it.isNotBlank() }
                            if (cfmDetail != null) {
                                LightText(
                                    text = cfmDetail,
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }

                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        // 3. Book of Mormon (1-tap daily reading)
                        HomeLibraryRow(
                            title = bookOfMormon.shortTitle,
                            subtitle = null,
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    BookListScreen(act, bookOfMormon)
                                })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )

                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        // 4. Scriptures (All Standard Works)
                        HomeLibraryRow(
                            title = "Scriptures",
                            subtitle = "All Standard Works",
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    ScripturesHubScreen(act)
                                })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )

                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        // 5. Bookmarks & Notes
                        val notesSummary = buildList {
                            if (noteCount > 0) add(if (noteCount == 1) "1 note" else "$noteCount notes")
                            if (bookmarkCount > 0) add(if (bookmarkCount == 1) "1 bookmark" else "$bookmarkCount bookmarks")
                        }.joinToString(" · ").ifBlank { null }
                        HomeLibraryRow(
                            title = "Bookmarks & Notes",
                            subtitle = notesSummary,
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    BookmarksScreen(act)
                                })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )

                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = content.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = sidePad),
                        )

                        // 6. More (General Conference, Hymns, General Handbook)
                        HomeLibraryRow(
                            title = "More",
                            subtitle = "Conference · Hymns · Handbook",
                            onClick = {
                                navigateTo(screenFactory = { act ->
                                    LibraryMoreScreen(act)
                                })
                            },
                            modifier = Modifier.padding(end = sidePad),
                        )

                        Spacer(modifier = Modifier.height(14.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeLibraryRow(
    title: String,
    subtitle: String?,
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
        if (!subtitle.isNullOrBlank()) {
            LightText(
                text = subtitle,
                variant = LightTextVariant.Detail,
                lighten = true,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
