package com.thelightphone.gospellibrary.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.thelightphone.gospellibrary.data.ComeFollowMeData
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.gospellibrary.model.ComeFollowMeWeek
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

class ComeFollowMeViewModel(
    private val repository: GospelRepository,
) : LightViewModel<Unit>() {

    private val _allWeeks = MutableStateFlow<List<ComeFollowMeWeek>>(emptyList())
    val allWeeks: StateFlow<List<ComeFollowMeWeek>> = _allWeeks.asStateFlow()

    private val _currentWeek = MutableStateFlow<ComeFollowMeWeek?>(null)
    val currentWeek: StateFlow<ComeFollowMeWeek?> = _currentWeek.asStateFlow()

    private val _selectedYear = MutableStateFlow(2026)
    val selectedYear: StateFlow<Int> = _selectedYear.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private var hasInitializedYear = false
    private var collectJob: Job? = null
    private var syncJob: Job? = null

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        repository.ensureComeFollowMeLoaded()
        updateFromWeeks(ComeFollowMeData.getAllWeeks())

        collectJob?.cancel()
        collectJob = viewModelScope.launch {
            repository.comeFollowMeWeeks.collect { weeks ->
                if (weeks.isNotEmpty()) {
                    updateFromWeeks(weeks)
                }
            }
        }
    }

    private fun updateFromWeeks(weeks: List<ComeFollowMeWeek>) {
        _allWeeks.value = weeks
        val current = ComeFollowMeData.getWeekForDate(weeks = weeks)
        _currentWeek.value = current
        if (!hasInitializedYear && current != null) {
            hasInitializedYear = true
            _selectedYear.value = current.year
        } else if (!hasInitializedYear && weeks.isNotEmpty()) {
            hasInitializedYear = true
            _selectedYear.value = weeks.first().year
        }
    }

    fun selectYear(year: Int) {
        _selectedYear.value = year
    }

    fun checkForUpdates() {
        if (_isSyncing.value) return
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            _isSyncing.value = true
            _syncMessage.value = "Checking for Come, Follow Me updates..."
            try {
                val status = repository.syncComeFollowMeUpdates()
                _syncMessage.value = status.message
            } catch (_: Throwable) {
                _syncMessage.value = "Unable to check right now. Try again later."
            } finally {
                _isSyncing.value = false
            }
        }
    }
}

class ComeFollowMeScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, ComeFollowMeViewModel>(sealedActivity) {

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

    override val viewModelClass: Class<ComeFollowMeViewModel>
        get() = ComeFollowMeViewModel::class.java

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyDown(keyCode, event)

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyMultiple(keyCode, repeatCount, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyUp(keyCode, event)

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

    override fun createViewModel() = ComeFollowMeViewModel(repository)

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val allWeeks by viewModel.allWeeks.collectAsState()
        val currentWeek by viewModel.currentWeek.collectAsState()
        val selectedYear by viewModel.selectedYear.collectAsState()
        val isSyncing by viewModel.isSyncing.collectAsState()
        val syncMessage by viewModel.syncMessage.collectAsState()

        val availableYears = remember(allWeeks) { ComeFollowMeData.getAvailableYears(allWeeks) }
        val yearWeeks = remember(allWeeks, selectedYear) {
            ComeFollowMeData.getWeeksForYear(selectedYear, allWeeks)
        }
        val selectedVolume = remember(yearWeeks) { yearWeeks.firstOrNull()?.volume.orEmpty() }
        var expandedWeekId by remember { mutableStateOf<String?>(null) }

        LightTheme(colors = themeColors) {
            val colors = LightThemeTokens.colors
            val sidePad = 1.5f.gridUnitsAsDp()

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.background),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .swipeToBack { goBack() },
                ) {
                    BatteryTopBar(
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = { goBack() },
                        ),
                        center = LightTopBarCenter.Text("Come, Follow Me"),
                        isForeground = isForeground,
                        modifier = Modifier.padding(bottom = 0.25f.gridUnitsAsDp()),
                    )

                    if (allWeeks.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(2f.gridUnitsAsDp()),
                            contentAlignment = Alignment.Center,
                        ) {
                            LightText(
                                text = "Loading Come, Follow Me...",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                            )
                        }
                    } else {
                        LightScrollView(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(start = sidePad),
                        ) {
                            Spacer(modifier = Modifier.height(6.dp))

                            // THIS WEEK spotlight card
                            currentWeek?.let { week ->
                                val chapterLinks = remember(week.id) {
                                    ComeFollowMeData.parseChapterLinks(week.reading)
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = sidePad, top = 4.dp, bottom = 12.dp),
                                ) {
                                    LightText(
                                        text = "THIS WEEK • ${week.dateRange.uppercase()}",
                                        variant = LightTextVariant.Detail,
                                        lighten = true,
                                    )
                                    LightText(
                                        text = week.reading,
                                        variant = LightTextVariant.Subheading,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                    if (week.title.isNotBlank()) {
                                        LightText(
                                            text = week.title,
                                            variant = LightTextVariant.Detail,
                                            lighten = true,
                                            modifier = Modifier.padding(top = 3.dp),
                                        )
                                    }

                                    if (chapterLinks.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            chapterLinks.forEach { link ->
                                                Box(
                                                    modifier = Modifier
                                                        .border(
                                                            width = 1.dp,
                                                            color = colors.content.copy(alpha = 0.7f),
                                                            shape = RoundedCornerShape(4.dp),
                                                        )
                                                        .lightClickable {
                                                            navigateTo(screenFactory = { act ->
                                                                ReaderScreen(act, link.contentId, 0)
                                                            })
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                ) {
                                                    LightText(
                                                        text = link.label,
                                                        variant = LightTextVariant.Detail,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))
                                    Box(
                                        modifier = Modifier
                                            .background(colors.content, RoundedCornerShape(4.dp))
                                            .lightClickable {
                                                navigateTo(screenFactory = { act ->
                                                    ReaderScreen(act, week.id, 0)
                                                })
                                            }
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                    ) {
                                        LightText(
                                            text = "Read Lesson Outline",
                                            variant = LightTextVariant.Detail,
                                            color = colors.background,
                                        )
                                    }
                                }

                                HorizontalDivider(
                                    color = colors.content.copy(alpha = 0.25f),
                                    thickness = 1.dp,
                                    modifier = Modifier.padding(end = sidePad, top = 4.dp, bottom = 10.dp),
                                )
                            }

                            // Year Selector + Refresh row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = sidePad, bottom = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    availableYears.forEach { yr ->
                                        val isSelected = yr == selectedYear
                                        val bg = if (isSelected) colors.content else colors.background
                                        val fg = if (isSelected) colors.background else colors.content
                                        Box(
                                            modifier = Modifier
                                                .background(bg, RoundedCornerShape(4.dp))
                                                .border(
                                                    width = 1.dp,
                                                    color = colors.content.copy(alpha = 0.65f),
                                                    shape = RoundedCornerShape(4.dp),
                                                )
                                                .lightClickable { viewModel.selectYear(yr) }
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            LightText(
                                                text = yr.toString(),
                                                variant = LightTextVariant.Detail,
                                                color = fg,
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .border(
                                            width = 1.dp,
                                            color = colors.content.copy(alpha = if (isSyncing) 0.35f else 0.7f),
                                            shape = RoundedCornerShape(4.dp),
                                        )
                                        .lightClickable {
                                            if (!isSyncing) viewModel.checkForUpdates()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    LightText(
                                        text = if (isSyncing) "Checking..." else "Refresh",
                                        variant = LightTextVariant.Detail,
                                    )
                                }
                            }

                            val statusLine = syncMessage ?: buildString {
                                append("$selectedYear")
                                if (selectedVolume.isNotBlank()) append(" $selectedVolume")
                                append(" • ${yearWeeks.size} weeks")
                            }
                            LightText(
                                text = statusLine,
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(end = sidePad, bottom = 8.dp),
                            )

                            HorizontalDivider(
                                color = colors.content.copy(alpha = 0.16f),
                                thickness = 1.dp,
                                modifier = Modifier.padding(end = sidePad),
                            )

                            // Full year schedule
                            yearWeeks.forEachIndexed { idx, week ->
                                val isCurrent = week.id == currentWeek?.id
                                val isExpanded = expandedWeekId == week.id

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = sidePad, top = 10.dp, bottom = 10.dp),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .lightClickable {
                                                expandedWeekId = if (isExpanded) null else week.id
                                            },
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            LightText(
                                                text = week.dateRange,
                                                variant = LightTextVariant.Detail,
                                                lighten = !isCurrent,
                                            )
                                            if (isCurrent) {
                                                Box(
                                                    modifier = Modifier
                                                        .background(colors.content, RoundedCornerShape(3.dp))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                ) {
                                                    LightText(
                                                        text = "THIS WEEK",
                                                        variant = LightTextVariant.Detail,
                                                        color = colors.background,
                                                    )
                                                }
                                            }
                                        }
                                        LightText(
                                            text = week.reading,
                                            variant = LightTextVariant.Subheading,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                        if (week.title.isNotBlank()) {
                                            LightText(
                                                text = week.title,
                                                variant = LightTextVariant.Detail,
                                                lighten = true,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(top = 2.dp),
                                            )
                                        }
                                    }

                                    if (isExpanded) {
                                        val links = remember(week.id) {
                                            ComeFollowMeData.parseChapterLinks(week.reading)
                                        }
                                        Spacer(modifier = Modifier.height(8.dp))
                                        if (links.isNotEmpty()) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                links.forEach { link ->
                                                    Box(
                                                        modifier = Modifier
                                                            .border(
                                                                width = 1.dp,
                                                                color = colors.content.copy(alpha = 0.65f),
                                                                shape = RoundedCornerShape(4.dp),
                                                            )
                                                            .lightClickable {
                                                                navigateTo(screenFactory = { act ->
                                                                    ReaderScreen(act, link.contentId, 0)
                                                                })
                                                            }
                                                            .padding(horizontal = 9.dp, vertical = 5.dp),
                                                    ) {
                                                        LightText(
                                                            text = link.label,
                                                            variant = LightTextVariant.Detail,
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                        }
                                        Box(
                                            modifier = Modifier
                                                .background(colors.content, RoundedCornerShape(4.dp))
                                                .lightClickable {
                                                    navigateTo(screenFactory = { act ->
                                                        ReaderScreen(act, week.id, 0)
                                                    })
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                        ) {
                                            LightText(
                                                text = "Read Lesson Outline",
                                                variant = LightTextVariant.Detail,
                                                color = colors.background,
                                            )
                                        }
                                    }
                                }

                                if (idx < yearWeeks.lastIndex) {
                                    HorizontalDivider(
                                        color = colors.content.copy(alpha = 0.12f),
                                        thickness = 1.dp,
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
}
