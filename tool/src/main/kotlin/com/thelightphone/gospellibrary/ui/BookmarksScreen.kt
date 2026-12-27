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
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.db.BookmarkEntity
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.gospellibrary.db.NoteEntity
import com.thelightphone.gospellibrary.model.WordNoteUtils
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.buildDatabase
import com.thelightphone.sdk.rememberKeyboardOptions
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed class BookmarksHubPage {
    data object Root : BookmarksHubPage()
    data object NotesVolumes : BookmarksHubPage()
    data class NotesBooks(
        val volumeKey: String,
        val volumeTitle: String,
    ) : BookmarksHubPage()
    data class NotesList(
        val volumeKey: String,
        val volumeTitle: String,
        val bookKey: String?,
        val title: String,
    ) : BookmarksHubPage()
}

class BookmarksViewModel(
    private val repository: GospelRepository,
) : LightViewModel<Unit>() {

    private val _bookmarks = MutableStateFlow<List<BookmarkEntity>>(emptyList())
    val bookmarks: StateFlow<List<BookmarkEntity>> = _bookmarks.asStateFlow()

    private val _notes = MutableStateFlow<List<NoteEntity>>(emptyList())
    val notes: StateFlow<List<NoteEntity>> = _notes.asStateFlow()

    private var bookmarksJob: Job? = null
    private var notesJob: Job? = null

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        bookmarksJob?.cancel()
        bookmarksJob = viewModelScope.launch {
            repository.bookmarks.collect { list ->
                _bookmarks.value = list
            }
        }
        notesJob?.cancel()
        notesJob = viewModelScope.launch {
            repository.allNotes.collect { list ->
                _notes.value = list
            }
        }
    }

    fun deleteBookmark(bookmark: BookmarkEntity) {
        viewModelScope.launch {
            repository.deleteBookmark(bookmark)
        }
    }

    fun updateNoteText(note: NoteEntity, newText: String) {
        val trimmed = newText.trim()
        viewModelScope.launch {
            repository.saveNote(
                note.copy(
                    noteText = trimmed,
                    updatedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    fun deleteNote(note: NoteEntity) {
        viewModelScope.launch {
            repository.deleteNote(note)
        }
    }
}

class BookmarksScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, BookmarksViewModel>(sealedActivity) {

    private val vibrator = sealedActivity.vibrator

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

    override val viewModelClass: Class<BookmarksViewModel>
        get() = BookmarksViewModel::class.java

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

    override fun createViewModel() = BookmarksViewModel(repository)

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val bookmarks by viewModel.bookmarks.collectAsState()
        val notes by viewModel.notes.collectAsState()
        val keyboardOptionsFlow = rememberKeyboardOptions()

        var page by remember { mutableStateOf<BookmarksHubPage>(BookmarksHubPage.Root) }
        var editingNote by remember { mutableStateOf<NoteEntity?>(null) }

        val volumeGroups = remember(notes) {
            WordNoteUtils.groupNotesByVolumeAndBook(notes)
        }

        fun navigateUp() {
            page = when (val cur = page) {
                is BookmarksHubPage.Root -> {
                    goBack()
                    cur
                }
                is BookmarksHubPage.NotesVolumes -> BookmarksHubPage.Root
                is BookmarksHubPage.NotesBooks -> BookmarksHubPage.NotesVolumes
                is BookmarksHubPage.NotesList -> {
                    if (cur.bookKey == null) {
                        BookmarksHubPage.NotesVolumes
                    } else {
                        BookmarksHubPage.NotesBooks(cur.volumeKey, cur.volumeTitle)
                    }
                }
            }
        }

        val dateFormatter = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }

        LightTheme(colors = themeColors) {

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .then(if (editingNote == null) Modifier.swipeToBack { navigateUp() } else Modifier)
            ) {
                val sidePad = 1.5f.gridUnitsAsDp()
                val colors = LightThemeTokens.colors

                Column(modifier = Modifier.fillMaxSize()) {
                    val topTitle = when (val cur = page) {
                        is BookmarksHubPage.Root -> "Bookmarks & Notes"
                        is BookmarksHubPage.NotesVolumes -> "Notes"
                        is BookmarksHubPage.NotesBooks -> cur.volumeTitle
                        is BookmarksHubPage.NotesList -> cur.title
                    }

                    BatteryTopBar(
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = { navigateUp() }
                        ),
                        center = LightTopBarCenter.Text(topTitle),
                        isForeground = isForeground,
                        modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp())
                    )

                    when (val cur = page) {
                        is BookmarksHubPage.Root -> {
                            LightScrollView(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(start = sidePad)
                            ) {
                                Spacer(modifier = Modifier.height(8.dp))

                                // Top dedicated Notes section entry
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = sidePad, top = 4.dp, bottom = 10.dp)
                                        .border(
                                            width = 1.dp,
                                            color = colors.content.copy(alpha = 0.45f),
                                            shape = RoundedCornerShape(4.dp),
                                        )
                                        .lightClickable { page = BookmarksHubPage.NotesVolumes }
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        LightText(
                                            text = if (notes.isEmpty()) "Notes" else "Notes (${notes.size})",
                                            variant = LightTextVariant.Subheading,
                                        )
                                        val noteSub = when {
                                            notes.isEmpty() -> "Hold any word while reading to underline or add a note"
                                            volumeGroups.size == 1 -> "${volumeGroups.first().volumeTitle} • Tap to browse"
                                            else -> "${volumeGroups.size} volumes • Tap to browse"
                                        }
                                        LightText(
                                            text = noteSub,
                                            variant = LightTextVariant.Detail,
                                            lighten = true,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                                    LightText(
                                        text = "→",
                                        variant = LightTextVariant.Subheading,
                                        lighten = true,
                                        modifier = Modifier.padding(start = 8.dp),
                                    )
                                }

                                HorizontalDivider(
                                    color = colors.content.copy(alpha = 0.2f),
                                    thickness = 1.dp,
                                    modifier = Modifier.padding(end = sidePad, top = 4.dp, bottom = 12.dp),
                                )

                                LightText(
                                    text = "BOOKMARKS",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )

                                if (bookmarks.isEmpty()) {
                                    LightText(
                                        text = "No bookmarks yet. Tap the bookmark icon while reading any chapter, talk, or hymn.",
                                        variant = LightTextVariant.Detail,
                                        lighten = true,
                                        modifier = Modifier.padding(end = sidePad, top = 8.dp, bottom = 16.dp),
                                    )
                                } else {
                                    bookmarks.forEach { bookmark ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(end = sidePad, top = 10.dp, bottom = 10.dp)
                                                .lightClickable {
                                                    navigateTo(screenFactory = { act ->
                                                        ReaderScreen(act, bookmark.contentId, bookmark.scrollPermille)
                                                    })
                                                },
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                LightText(
                                                    text = bookmark.title,
                                                    variant = LightTextVariant.Subheading
                                                )
                                                if (bookmark.snippet.isNotBlank()) {
                                                    LightText(
                                                        text = bookmark.snippet,
                                                        variant = LightTextVariant.Detail,
                                                        lighten = true,
                                                        maxLines = 2,
                                                        modifier = Modifier.padding(top = 2.dp)
                                                    )
                                                }
                                            }

                                            LightText(
                                                text = "Delete",
                                                variant = LightTextVariant.Detail,
                                                lighten = true,
                                                modifier = Modifier
                                                    .padding(start = 12.dp)
                                                    .lightClickable {
                                                        viewModel.deleteBookmark(bookmark)
                                                    }
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }

                        is BookmarksHubPage.NotesVolumes -> {
                            if (volumeGroups.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(2f.gridUnitsAsDp()),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        LightText(
                                            text = "No Notes Yet",
                                            variant = LightTextVariant.Subheading,
                                            modifier = Modifier.padding(bottom = 8.dp)
                                        )
                                        LightText(
                                            text = "Hold on any word while reading, tap Add Note, select words to underline, and write a thought (or tap Done to keep just the underline).",
                                            variant = LightTextVariant.Detail,
                                            lighten = true
                                        )
                                    }
                                }
                            } else {
                                LightScrollView(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(start = sidePad)
                                ) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    volumeGroups.forEach { volume ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(end = sidePad, top = 12.dp, bottom = 12.dp)
                                                .lightClickable {
                                                    page = if (volume.isSingleBook) {
                                                        BookmarksHubPage.NotesList(
                                                            volumeKey = volume.volumeKey,
                                                            volumeTitle = volume.volumeTitle,
                                                            bookKey = null,
                                                            title = volume.volumeTitle,
                                                        )
                                                    } else {
                                                        BookmarksHubPage.NotesBooks(
                                                            volumeKey = volume.volumeKey,
                                                            volumeTitle = volume.volumeTitle,
                                                        )
                                                    }
                                                },
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                LightText(
                                                    text = volume.volumeTitle,
                                                    variant = LightTextVariant.Subheading,
                                                )
                                                val nLabel = if (volume.totalNoteCount == 1) "1 note" else "${volume.totalNoteCount} notes"
                                                val detail = if (volume.isSingleBook) {
                                                    nLabel
                                                } else {
                                                    val bLabel = if (volume.books.size == 1) "1 book" else "${volume.books.size} books"
                                                    "$nLabel • $bLabel"
                                                }
                                                LightText(
                                                    text = detail,
                                                    variant = LightTextVariant.Detail,
                                                    lighten = true,
                                                    modifier = Modifier.padding(top = 2.dp),
                                                )
                                            }
                                            LightText(
                                                text = "→",
                                                variant = LightTextVariant.Detail,
                                                lighten = true,
                                                modifier = Modifier.padding(start = 8.dp),
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(16.dp))
                                }
                            }
                        }

                        is BookmarksHubPage.NotesBooks -> {
                            val selectedVolume = volumeGroups.firstOrNull { it.volumeKey == cur.volumeKey }
                            if (selectedVolume == null) {
                                page = BookmarksHubPage.NotesVolumes
                            } else {
                                LightScrollView(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(start = sidePad)
                                ) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    selectedVolume.books.forEach { book ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(end = sidePad, top = 12.dp, bottom = 12.dp)
                                                .lightClickable {
                                                    page = BookmarksHubPage.NotesList(
                                                        volumeKey = selectedVolume.volumeKey,
                                                        volumeTitle = selectedVolume.volumeTitle,
                                                        bookKey = book.bookKey,
                                                        title = book.bookTitle,
                                                    )
                                                },
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                LightText(
                                                    text = book.bookTitle,
                                                    variant = LightTextVariant.Subheading,
                                                )
                                                val nLabel = if (book.notes.size == 1) "1 note" else "${book.notes.size} notes"
                                                LightText(
                                                    text = nLabel,
                                                    variant = LightTextVariant.Detail,
                                                    lighten = true,
                                                    modifier = Modifier.padding(top = 2.dp),
                                                )
                                            }
                                            LightText(
                                                text = "→",
                                                variant = LightTextVariant.Detail,
                                                lighten = true,
                                                modifier = Modifier.padding(start = 8.dp),
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(16.dp))
                                }
                            }
                        }

                        is BookmarksHubPage.NotesList -> {
                            val selectedVolume = volumeGroups.firstOrNull { it.volumeKey == cur.volumeKey }
                            val displayNotes = when {
                                selectedVolume == null -> emptyList()
                                cur.bookKey == null -> selectedVolume.allNotes
                                else -> selectedVolume.books.firstOrNull { it.bookKey == cur.bookKey }?.notes.orEmpty()
                            }

                            if (displayNotes.isEmpty()) {
                                page = if (cur.bookKey == null) {
                                    BookmarksHubPage.NotesVolumes
                                } else {
                                    BookmarksHubPage.NotesBooks(cur.volumeKey, cur.volumeTitle)
                                }
                            } else {
                                LightScrollView(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(start = sidePad)
                                ) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    displayNotes.forEachIndexed { idx, note ->
                                        val hasNoteText = note.noteText.isNotBlank()
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(end = sidePad, top = 10.dp, bottom = 10.dp),
                                        ) {
                                            if (note.chapterTitle.isNotBlank()) {
                                                LightText(
                                                    text = note.chapterTitle,
                                                    variant = LightTextVariant.Detail,
                                                    lighten = true,
                                                    modifier = Modifier.padding(bottom = 3.dp),
                                                )
                                            }
                                            if (note.quotedText.isNotBlank()) {
                                                val quoteStyle = noteScaledTextStyle(
                                                    LightThemeTokens.typography.detail,
                                                    colors.contentSecondary,
                                                ).copy(textDecoration = TextDecoration.Underline)
                                                BasicText(
                                                    text = "\u201C${note.quotedText}\u201D",
                                                    style = quoteStyle,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (hasNoteText) {
                                                LightText(
                                                    text = note.noteText,
                                                    variant = LightTextVariant.Paragraph,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(top = 5.dp)
                                                        .lightClickable { editingNote = note },
                                                )
                                            } else {
                                                LightText(
                                                    text = "Underlined (tap to add note)",
                                                    variant = LightTextVariant.Detail,
                                                    lighten = true,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(top = 5.dp)
                                                        .lightClickable { editingNote = note },
                                                )
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 8.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                LightText(
                                                    text = dateFormatter.format(Date(note.updatedAt)),
                                                    variant = LightTextVariant.Detail,
                                                    lighten = true,
                                                )
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    LightText(
                                                        text = "Open",
                                                        variant = LightTextVariant.Detail,
                                                        modifier = Modifier.lightClickable {
                                                            navigateTo(screenFactory = { act ->
                                                                ReaderScreen(act, note.contentId, note.scrollPermille)
                                                            })
                                                        },
                                                    )
                                                    LightText(
                                                        text = if (hasNoteText) "Edit" else "Add Note",
                                                        variant = LightTextVariant.Detail,
                                                        modifier = Modifier.lightClickable {
                                                            editingNote = note
                                                        },
                                                    )
                                                    LightText(
                                                        text = "Delete",
                                                        variant = LightTextVariant.Detail,
                                                        lighten = true,
                                                        modifier = Modifier.lightClickable {
                                                            viewModel.deleteNote(note)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                        if (idx < displayNotes.lastIndex) {
                                            HorizontalDivider(
                                                color = colors.content.copy(alpha = 0.16f),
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

                // Full-box compact note composer (matches Light Journal)
                editingNote?.let { activeEdit ->
                    ReaderNoteComposer(
                        title = activeEdit.chapterTitle.ifBlank { "Edit Note" },
                        quotedExcerpt = activeEdit.quotedText,
                        initialText = activeEdit.noteText,
                        keyboardOptionsFlow = keyboardOptionsFlow,
                        vibrator = vibrator,
                        onSave = { updated ->
                            viewModel.updateNoteText(activeEdit, updated)
                            editingNote = null
                        },
                        onBack = { editingNote = null },
                        onDelete = {
                            viewModel.deleteNote(activeEdit)
                            editingNote = null
                        },
                        editorKey = activeEdit.id,
                        isForeground = isForeground,
                    )
                }
            }
        }
    }
}
