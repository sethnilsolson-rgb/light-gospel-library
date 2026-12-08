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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.data.HandbookData
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.gospellibrary.db.SyncedHandbookChapterEntity
import com.thelightphone.gospellibrary.model.HandbookChapterItem
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.buildDatabase
import com.thelightphone.sdk.textentry.LightTextEditResult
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
import java.util.Locale

class HandbookListViewModel(
    private val repository: GospelRepository,
) : LightViewModel<Unit>() {

    private val _chapters = MutableStateFlow<List<HandbookChapterItem>>(emptyList())
    val chapters: StateFlow<List<HandbookChapterItem>> = _chapters.asStateFlow()

    private val _filterQuery = MutableStateFlow("")
    val filterQuery: StateFlow<String> = _filterQuery.asStateFlow()

    private val _isFilterEditing = MutableStateFlow(false)
    val isFilterEditing: StateFlow<Boolean> = _isFilterEditing.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private var syncedCache: List<SyncedHandbookChapterEntity> = emptyList()
    private var collectJob: Job? = null
    private var syncJob: Job? = null

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        repository.ensureHandbookLoaded()
        refreshList()

        collectJob?.cancel()
        collectJob = viewModelScope.launch {
            repository.syncedHandbookChapters.collect { synced ->
                syncedCache = synced
                refreshList()
            }
        }
    }

    fun openFilter() {
        _isFilterEditing.value = true
    }

    fun closeFilter() {
        _isFilterEditing.value = false
    }

    fun applyFilter(raw: String) {
        _filterQuery.value = raw.trim()
        _isFilterEditing.value = false
        refreshList()
    }

    fun clearFilter() {
        _filterQuery.value = ""
        refreshList()
    }

    fun checkForUpdates() {
        if (_isSyncing.value) return
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            _isSyncing.value = true
            _syncMessage.value = "Checking for handbook updates..."
            try {
                val status = repository.syncHandbookUpdates()
                _syncMessage.value = status.message
            } catch (_: Throwable) {
                _syncMessage.value = "Unable to check right now. Try again later."
            } finally {
                _isSyncing.value = false
            }
        }
    }

    private fun refreshList() {
        val full = HandbookData.getChapters(syncedCache)
        val q = _filterQuery.value.trim().lowercase(Locale.US)
        if (q.isEmpty()) {
            _chapters.value = full
            return
        }
        val numQuery = q.removePrefix("chapter").removePrefix("ch").trim().substringBefore('.').toIntOrNull()
        _chapters.value = full.filter { ch ->
            (numQuery != null && ch.number == numQuery) ||
                ch.label.lowercase(Locale.US).contains(q) ||
                ch.paragraphs.any { it.lowercase(Locale.US).contains(q) }
        }
    }
}

class HandbookListScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, HandbookListViewModel>(sealedActivity) {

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

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyDown(keyCode, event)

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyMultiple(keyCode, repeatCount, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyUp(keyCode, event)

    override val viewModelClass: Class<HandbookListViewModel>
        get() = HandbookListViewModel::class.java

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

    override fun createViewModel() = HandbookListViewModel(repository)

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val chapters by viewModel.chapters.collectAsState()
        val filterQuery by viewModel.filterQuery.collectAsState()
        val isSyncing by viewModel.isSyncing.collectAsState()
        val syncMessage by viewModel.syncMessage.collectAsState()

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
                        center = LightTopBarCenter.Text("General Handbook"),
                        isForeground = isForeground,
                        rightButton = LightBarButton.LightIcon(
                            icon = LightIcons.SEARCH,
                            contentDescription = "Filter Handbook",
                            onClick = {
                                editText(
                                    title = "Filter Handbook",
                                    text = filterQuery,
                                    singleLine = true,
                                    submitIcon = LightIcons.SEARCH,
                                ) { result ->
                                    if (result is LightTextEditResult.Submitted) {
                                        viewModel.applyFilter(result.text)
                                    }
                                }
                            },
                        ),
                        modifier = Modifier.padding(bottom = 0.25f.gridUnitsAsDp()),
                    )

                        // Refresh / Check for Updates row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = sidePad, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LightText(
                                text = syncMessage ?: "${chapters.size} chapters • Offline ready",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                            )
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

                        if (filterQuery.isNotBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = sidePad, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LightText(
                                    text = "Filter: \"$filterQuery\" (${chapters.size})",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                )
                                LightText(
                                    text = "Clear",
                                    variant = LightTextVariant.Detail,
                                    modifier = Modifier.lightClickable { viewModel.clearFilter() },
                                )
                            }
                        }

                        HorizontalDivider(
                            color = colors.content.copy(alpha = 0.2f),
                            thickness = 1.dp,
                            modifier = Modifier.padding(horizontal = sidePad, vertical = 4.dp),
                        )

                        if (chapters.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(2f.gridUnitsAsDp()),
                                contentAlignment = Alignment.Center,
                            ) {
                                LightText(
                                    text = if (filterQuery.isNotBlank()) {
                                        "No handbook chapters match \"$filterQuery\""
                                    } else {
                                        "Loading General Handbook..."
                                    },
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
                                Spacer(modifier = Modifier.height(4.dp))
                                chapters.forEachIndexed { idx, ch ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(end = sidePad, top = 10.dp, bottom = 10.dp)
                                            .lightClickable {
                                                navigateTo(screenFactory = { act ->
                                                    ReaderScreen(act, ch.id, 0)
                                                })
                                            },
                                    ) {
                                        LightText(
                                            text = ch.label,
                                            variant = LightTextVariant.Subheading,
                                        )
                                        val firstHeading = ch.paragraphs.firstOrNull().orEmpty()
                                        if (firstHeading.isNotBlank()) {
                                            LightText(
                                                text = firstHeading,
                                                variant = LightTextVariant.Detail,
                                                lighten = true,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(top = 2.dp),
                                            )
                                        }
                                    }
                                    if (idx < chapters.lastIndex) {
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
