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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.data.HymnsData
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.gospellibrary.db.SyncedHymnEntity
import com.thelightphone.gospellibrary.model.HymnBook
import com.thelightphone.gospellibrary.model.HymnItem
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
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

class HymnListViewModel(
    initialBook: HymnBook,
    private val repository: GospelRepository,
) : LightViewModel<Unit>() {

    private val _selectedBook = MutableStateFlow(initialBook)
    val selectedBook: StateFlow<HymnBook> = _selectedBook.asStateFlow()

    private val _hymns = MutableStateFlow<List<HymnItem>>(emptyList())
    val hymns: StateFlow<List<HymnItem>> = _hymns.asStateFlow()

    private val _filterQuery = MutableStateFlow("")
    val filterQuery: StateFlow<String> = _filterQuery.asStateFlow()

    private val _isFilterEditing = MutableStateFlow(false)
    val isFilterEditing: StateFlow<Boolean> = _isFilterEditing.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private val _cachedSheetCount = MutableStateFlow(0)
    val cachedSheetCount: StateFlow<Int> = _cachedSheetCount.asStateFlow()

    private val _totalBookHymnCount = MutableStateFlow(0)
    val totalBookHymnCount: StateFlow<Int> = _totalBookHymnCount.asStateFlow()

    private val _isDownloadingSheets = MutableStateFlow(false)
    val isDownloadingSheets: StateFlow<Boolean> = _isDownloadingSheets.asStateFlow()

    private val _sheetDownloadMessage = MutableStateFlow<String?>(null)
    val sheetDownloadMessage: StateFlow<String?> = _sheetDownloadMessage.asStateFlow()

    private var syncedCache: List<SyncedHymnEntity> = emptyList()
    private var collectJob: Job? = null
    private var syncJob: Job? = null
    private var sheetDownloadJob: Job? = null

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        repository.ensureHymnsLoaded()
        refreshList()

        collectJob?.cancel()
        collectJob = viewModelScope.launch {
            repository.syncedHymns.collect { synced ->
                syncedCache = synced
                refreshList()
            }
        }
    }

    override fun onCleared() {
        sheetDownloadJob?.cancel()
        super.onCleared()
    }

    fun selectBook(book: HymnBook) {
        if (_selectedBook.value == book) return
        sheetDownloadJob?.cancel()
        _isDownloadingSheets.value = false
        _sheetDownloadMessage.value = null
        _selectedBook.value = book
        _syncMessage.value = null
        refreshList()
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

    fun checkForNewHymns() {
        if (_isSyncing.value) return
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            _isSyncing.value = true
            _syncMessage.value = "Checking for new hymns..."
            try {
                val status = repository.syncHomeAndChurchHymns()
                _syncMessage.value = status.message
            } catch (_: Throwable) {
                _syncMessage.value = "Unable to check right now. Try again later."
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun toggleDownloadAllSheetMusic() {
        if (_isDownloadingSheets.value) {
            sheetDownloadJob?.cancel()
            _isDownloadingSheets.value = false
            _sheetDownloadMessage.value = "Paused — already downloaded hymns are saved."
            refreshList()
            return
        }
        val book = _selectedBook.value
        val full = HymnsData.getHymnsForBook(book, syncedCache)
        if (full.isEmpty()) return
        sheetDownloadJob?.cancel()
        sheetDownloadJob = viewModelScope.launch {
            _isDownloadingSheets.value = true
            _sheetDownloadMessage.value = "Starting download..."
            try {
                val res = repository.downloadAllSheetMusic(full) { done, total ->
                    _cachedSheetCount.value = repository.countCachedSheetMusic(full)
                    _sheetDownloadMessage.value = "Downloading $done/$total..."
                }
                _cachedSheetCount.value = repository.countCachedSheetMusic(full)
                _sheetDownloadMessage.value = when {
                    res.failed == 0 && res.unavailable == 0 ->
                        "All ${res.totalAvailableCached} hymns saved offline."
                    res.failed == 0 ->
                        "${res.totalAvailableCached} saved offline (${res.unavailable} copyright restricted)."
                    res.totalAvailableCached > 0 ->
                        "${res.totalAvailableCached} saved • ${res.failed} failed (tap to retry)."
                    else ->
                        "Unable to connect. Check Wi-Fi and try again."
                }
            } finally {
                _isDownloadingSheets.value = false
            }
        }
    }

    private fun refreshList() {
        val full = HymnsData.getHymnsForBook(_selectedBook.value, syncedCache)
        _totalBookHymnCount.value = full.size
        _cachedSheetCount.value = repository.countCachedSheetMusic(full)
        val q = _filterQuery.value.trim().lowercase(Locale.US)
        if (q.isEmpty()) {
            _hymns.value = full
            return
        }
        val numQuery = q.removePrefix("#").removePrefix("hymn").trim().toIntOrNull()
        _hymns.value = full.filter { h ->
            (numQuery != null && (h.number == numQuery || h.number.toString().startsWith(numQuery.toString()))) ||
                h.title.lowercase(Locale.US).contains(q) ||
                h.topic.lowercase(Locale.US).contains(q) ||
                h.stanzas.any { it.lowercase(Locale.US).contains(q) }
        }
    }
}

class HymnListScreen(
    sealedActivity: SealedLightActivity,
    private val initialBookId: String = HymnBook.HOME_AND_CHURCH.id,
) : LightScreen<Unit, HymnListViewModel>(sealedActivity) {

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

    private val isForegroundFlow = MutableStateFlow(true)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyDown(keyCode, event)

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyMultiple(keyCode, repeatCount, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyUp(keyCode, event)

    override val viewModelClass: Class<HymnListViewModel>
        get() = HymnListViewModel::class.java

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

    override fun createViewModel() = HymnListViewModel(HymnBook.fromId(initialBookId), repository)

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val selectedBook by viewModel.selectedBook.collectAsState()
        val hymns by viewModel.hymns.collectAsState()
        val filterQuery by viewModel.filterQuery.collectAsState()
        val isSyncing by viewModel.isSyncing.collectAsState()
        val syncMessage by viewModel.syncMessage.collectAsState()
        val cachedSheetCount by viewModel.cachedSheetCount.collectAsState()
        val totalBookHymnCount by viewModel.totalBookHymnCount.collectAsState()
        val isDownloadingSheets by viewModel.isDownloadingSheets.collectAsState()
        val sheetDownloadMessage by viewModel.sheetDownloadMessage.collectAsState()

        LightTheme(colors = themeColors) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .swipeToBack { goBack() }
                ) {
                    BatteryTopBar(
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = { goBack() },
                        ),
                        center = LightTopBarCenter.Text("Hymns"),
                        isForeground = isForeground,
                        rightButton = LightBarButton.LightIcon(
                            icon = LightIcons.SEARCH,
                            contentDescription = "Filter Hymns",
                            onClick = {
                                editText(
                                    title = "Jump to Hymn # or Title",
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

                        // Two-book switcher: Home & Church | Classic (1985)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 1.5f.gridUnitsAsDp(), vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HymnBook.entries.forEach { book ->
                                val active = book == selectedBook
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .background(
                                            color = if (active) {
                                                LightThemeTokens.colors.content
                                            } else {
                                                LightThemeTokens.colors.background
                                            },
                                            shape = RoundedCornerShape(4.dp),
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = LightThemeTokens.colors.content.copy(
                                                alpha = if (active) 1f else 0.4f
                                            ),
                                            shape = RoundedCornerShape(4.dp),
                                        )
                                        .lightClickable { viewModel.selectBook(book) }
                                        .padding(vertical = 7.dp, horizontal = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    LightText(
                                        text = book.shortTitle,
                                        variant = LightTextVariant.Detail,
                                        color = if (active) {
                                            LightThemeTokens.colors.background
                                        } else {
                                            LightThemeTokens.colors.content
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        LightScrollView(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(start = 1.5f.gridUnitsAsDp())
                        ) {
                            Spacer(modifier = Modifier.height(6.dp))

                            // Refresh card for the continuously updated "Hymns—For Home and Church"
                            if (selectedBook.supportsSync) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = 1.5f.gridUnitsAsDp(), bottom = 8.dp)
                                        .border(
                                            width = 1.dp,
                                            color = LightThemeTokens.colors.content.copy(alpha = 0.4f),
                                            shape = RoundedCornerShape(4.dp),
                                        )
                                        .lightClickable { viewModel.checkForNewHymns() }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        LightText(
                                            text = if (isSyncing) "Checking for New Hymns..." else "Check for New Hymns",
                                            variant = LightTextVariant.Detail,
                                            modifier = Modifier.weight(1f),
                                        )
                                        LightText(
                                            text = if (isSyncing) "..." else "↻",
                                            variant = LightTextVariant.Detail,
                                        )
                                    }
                                    syncMessage?.let { msg ->
                                        LightText(
                                            text = msg,
                                            variant = LightTextVariant.Detail,
                                            lighten = true,
                                            modifier = Modifier.padding(top = 4.dp),
                                        )
                                    }
                                }
                            }

                            // Offline Sheet Music batch cache card (works for both hymnbooks)
                            if (totalBookHymnCount > 0) {
                                val allSaved = cachedSheetCount >= totalBookHymnCount
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = 1.5f.gridUnitsAsDp(), bottom = 12.dp)
                                        .border(
                                            width = 1.dp,
                                            color = LightThemeTokens.colors.content.copy(alpha = 0.35f),
                                            shape = RoundedCornerShape(4.dp),
                                        )
                                        .lightClickable { viewModel.toggleDownloadAllSheetMusic() }
                                        .padding(horizontal = 12.dp, vertical = 9.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        LightText(
                                            text = "Sheet Music Offline ($cachedSheetCount/$totalBookHymnCount)",
                                            variant = LightTextVariant.Detail,
                                            modifier = Modifier.weight(1f),
                                        )
                                        LightText(
                                            text = when {
                                                isDownloadingSheets -> "Stop"
                                                allSaved -> "Saved ✓"
                                                else -> "Download"
                                            },
                                            variant = LightTextVariant.Detail,
                                            lighten = !isDownloadingSheets && allSaved,
                                        )
                                    }
                                    sheetDownloadMessage?.let { msg ->
                                        LightText(
                                            text = msg,
                                            variant = LightTextVariant.Detail,
                                            lighten = true,
                                            modifier = Modifier.padding(top = 4.dp),
                                        )
                                    }
                                }
                            }

                            // Active Filter Chip
                            if (filterQuery.isNotBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = 1.5f.gridUnitsAsDp(), bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    LightText(
                                        text = "Filter: \"$filterQuery\" (${hymns.size})",
                                        variant = LightTextVariant.Detail,
                                        lighten = true,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .border(
                                                width = 1.dp,
                                                color = LightThemeTokens.colors.content.copy(alpha = 0.5f),
                                                shape = RoundedCornerShape(4.dp),
                                            )
                                            .lightClickable {
                                                viewModel.clearFilter()
                                            }
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        LightText(
                                            text = "Clear",
                                            variant = LightTextVariant.Detail,
                                        )
                                    }
                                }
                            } else {
                                LightText(
                                    text = "${selectedBook.title.uppercase()} (${hymns.size})",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    modifier = Modifier.padding(end = 1.5f.gridUnitsAsDp(), bottom = 8.dp),
                                )
                            }

                            if (hymns.isEmpty()) {
                                LightText(
                                    text = if (filterQuery.isNotBlank()) {
                                        "No hymns match \"$filterQuery\" in ${selectedBook.shortTitle}."
                                    } else {
                                        "No hymns loaded."
                                    },
                                    variant = LightTextVariant.Paragraph,
                                    lighten = true,
                                    modifier = Modifier.padding(end = 1.5f.gridUnitsAsDp(), top = 12.dp),
                                )
                            } else {
                                hymns.forEach { hymn ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(end = 1.5f.gridUnitsAsDp(), top = 7.dp, bottom = 7.dp)
                                            .lightClickable {
                                                navigateTo(screenFactory = { act ->
                                                    ReaderScreen(act, hymn.id)
                                                })
                                            },
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        LightText(
                                            text = hymn.number.toString(),
                                            variant = LightTextVariant.Detail,
                                            lighten = true,
                                            modifier = Modifier
                                                .width(44.dp)
                                                .padding(top = 3.dp),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            LightText(
                                                text = hymn.title,
                                                variant = LightTextVariant.Subheading,
                                            )
                                            if (hymn.topic.isNotBlank()) {
                                                LightText(
                                                    text = hymn.topic,
                                                    variant = LightTextVariant.Detail,
                                                    lighten = true,
                                                    modifier = Modifier.padding(top = 1.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                        }
                }
            }
        }
    }
}
