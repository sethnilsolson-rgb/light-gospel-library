package com.thelightphone.gospellibrary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.thelightphone.gospellibrary.data.BibleTranslationService
import com.thelightphone.gospellibrary.data.ComeFollowMeData
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.data.StandardWorksData
import com.thelightphone.gospellibrary.model.BibleTranslation
import com.thelightphone.gospellibrary.model.ConferencePeriod
import com.thelightphone.gospellibrary.model.HandbookChapterItem
import com.thelightphone.gospellibrary.model.HymnBook
import com.thelightphone.gospellibrary.model.HymnItem
import com.thelightphone.gospellibrary.model.ScriptureBook
import com.thelightphone.gospellibrary.model.StudyScreenEntry
import com.thelightphone.gospellibrary.model.StudySessionReducer
import com.thelightphone.gospellibrary.model.StudySessionState
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

private sealed interface QuickJumpLevel {
    data object Library : QuickJumpLevel
    data class VolumeBooks(val volumeId: String) : QuickJumpLevel
    data class BookChapters(val volumeId: String, val book: ScriptureBook) : QuickJumpLevel
    data object ComeFollowMeWeeks : QuickJumpLevel
    data object ConferencePeriods : QuickJumpLevel
    data class ConferenceTalks(val periodId: String, val periodTitle: String) : QuickJumpLevel
    data object HymnBooks : QuickJumpLevel
    data class HymnBookList(val book: HymnBook) : QuickJumpLevel
    data object HandbookChapters : QuickJumpLevel
}

private fun initialQuickJumpLevel(contentId: String?): QuickJumpLevel {
    val id = contentId.orEmpty()
    val parts = id.split('/')
    return when {
        id.startsWith("scripture/") && parts.size >= 3 -> {
            val volId = parts[1]
            val bookId = parts[2]
            val book = StandardWorksData.findBook(volId, bookId)
            when {
                book != null && book.chapterCount > 1 -> QuickJumpLevel.BookChapters(volId, book)
                StandardWorksData.findVolume(volId) != null -> QuickJumpLevel.VolumeBooks(volId)
                else -> QuickJumpLevel.Library
            }
        }
        id.startsWith("bofm/") && parts.size >= 2 -> {
            val book = StandardWorksData.findBook("bofm", parts[1])
            if (book != null && book.chapterCount > 1) {
                QuickJumpLevel.BookChapters("bofm", book)
            } else {
                QuickJumpLevel.VolumeBooks("bofm")
            }
        }
        id.startsWith("cfm/") -> QuickJumpLevel.ComeFollowMeWeeks
        id.startsWith("gc/") && parts.size >= 2 -> {
            QuickJumpLevel.ConferenceTalks(periodId = parts[1], periodTitle = parts[1])
        }
        id.startsWith("hymn/") && parts.size >= 2 -> {
            val book = HymnBook.fromId(parts[1])
            QuickJumpLevel.HymnBookList(book)
        }
        id.startsWith("handbook/") -> QuickJumpLevel.HandbookChapters
        else -> QuickJumpLevel.Library
    }
}

private fun currentChapterNumberFor(contentId: String?, volumeId: String, bookId: String): Int? {
    val id = contentId ?: return null
    val parts = id.split('/')
    return when {
        parts.size == 4 && parts[0] == "scripture" && parts[1] == volumeId && parts[2] == bookId ->
            parts[3].toIntOrNull()
        parts.size == 3 && parts[0] == "bofm" && volumeId == "bofm" && parts[1] == bookId ->
            parts[2].toIntOrNull()
        else -> null
    }
}

/**
 * Instant, zero-lag in-reader Breadcrumb Quick-Jump overlay triggered by tapping the chapter
 * title (`Genesis 1 ▾`). Starts on the current book's chapters with 1-tap breadcrumb jumps up
 * to the current volume's books or the full Library—never requiring backing out to Home.
 */
@Composable
internal fun ReaderQuickJumpOverlay(
    currentContentId: String?,
    repository: GospelRepository,
    startForNewScreen: Boolean,
    canOpenInNewScreen: Boolean,
    onSelectDestination: (contentId: String, openInNewScreen: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val bg = LightThemeTokens.colors.background
    val fg = LightThemeTokens.colors.content
    val dividerColor = fg.copy(alpha = 0.2f)
    val sidePad = 1.5f.gridUnitsAsDp()

    var level by remember(currentContentId, startForNewScreen) {
        mutableStateOf(
            if (startForNewScreen) QuickJumpLevel.Library else initialQuickJumpLevel(currentContentId)
        )
    }
    var openInNewScreen by remember(startForNewScreen, canOpenInNewScreen) {
        mutableStateOf(startForNewScreen && canOpenInNewScreen)
    }
    var conferencePeriods by remember { mutableStateOf<List<ConferencePeriod>>(emptyList()) }
    var handbookChapters by remember { mutableStateOf<List<HandbookChapterItem>>(emptyList()) }
    var hymnItems by remember { mutableStateOf<List<HymnItem>>(emptyList()) }
    var loadedHymnBook by remember { mutableStateOf<HymnBook?>(null) }

    LaunchedEffect(level) {
        when (val lv = level) {
            QuickJumpLevel.ConferencePeriods,
            is QuickJumpLevel.ConferenceTalks -> {
                if (conferencePeriods.isEmpty()) {
                    conferencePeriods = repository.getQuickJumpConferencePeriods()
                }
            }
            QuickJumpLevel.HandbookChapters -> {
                if (handbookChapters.isEmpty()) {
                    handbookChapters = repository.getQuickJumpHandbookChapters()
                }
            }
            is QuickJumpLevel.HymnBookList -> {
                if (loadedHymnBook != lv.book || hymnItems.isEmpty()) {
                    hymnItems = repository.getQuickJumpHymns(lv.book)
                    loadedHymnBook = lv.book
                }
            }
            else -> Unit
        }
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(level) {
        scrollState.scrollTo(0)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .pointerInput(Unit) { detectTapGestures {} }
            .swipeToBack { onDismiss() },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = sidePad, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    LightText(
                        text = if (openInNewScreen) "New Study Screen" else "Quick Jump",
                        variant = LightTextVariant.Subheading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    LightText(
                        text = if (openInNewScreen) {
                            "Choose a passage to open alongside your current screen"
                        } else {
                            "Jump anywhere without losing your reading trail"
                        },
                        variant = LightTextVariant.Superfine,
                        lighten = true,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!startForNewScreen && canOpenInNewScreen) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .background(
                                if (openInNewScreen) fg else bg,
                                RoundedCornerShape(4.dp),
                            )
                            .border(
                                1.dp,
                                fg.copy(alpha = if (openInNewScreen) 1f else 0.5f),
                                RoundedCornerShape(4.dp),
                            )
                            .lightClickable { openInNewScreen = !openInNewScreen }
                            .padding(horizontal = 7.dp, vertical = 5.dp),
                    ) {
                        LightText(
                            text = if (openInNewScreen) "+ New ✓" else "+ New",
                            variant = LightTextVariant.Detail,
                            color = if (openInNewScreen) bg else fg,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .border(1.dp, fg.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                        .lightClickable { onDismiss() }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    LightText(text = "Close", variant = LightTextVariant.Detail)
                }
            }

            // Interactive Breadcrumb Bar
            BreadcrumbStrip(
                level = level,
                conferencePeriods = conferencePeriods,
                onNavigate = { level = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = sidePad, vertical = 4.dp),
            )

            HorizontalDivider(thickness = 1.dp, color = dividerColor)

            // Body list / chapter grid
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = sidePad, vertical = 8.dp),
            ) {
                when (val lv = level) {
                    QuickJumpLevel.Library -> {
                        LightText(
                            text = "SCRIPTURES",
                            variant = LightTextVariant.Superfine,
                            lighten = true,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        StandardWorksData.volumes.forEach { vol ->
                            QuickJumpRow(
                                title = vol.shortTitle,
                                trailing = if (vol.id == "dc") "138 sec" else "${vol.bookCount} books",
                                onClick = {
                                    if (vol.id == "dc") {
                                        val dcBook = StandardWorksData.getBooksForVolume("dc").first()
                                        level = QuickJumpLevel.BookChapters("dc", dcBook)
                                    } else {
                                        level = QuickJumpLevel.VolumeBooks(vol.id)
                                    }
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        LightText(
                            text = "STUDY & WORSHIP",
                            variant = LightTextVariant.Superfine,
                            lighten = true,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        QuickJumpRow(
                            title = "Come, Follow Me",
                            trailing = "Weekly ›",
                            onClick = { level = QuickJumpLevel.ComeFollowMeWeeks },
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        QuickJumpRow(
                            title = "General Conference",
                            trailing = "Talks ›",
                            onClick = { level = QuickJumpLevel.ConferencePeriods },
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        QuickJumpRow(
                            title = "Hymns",
                            trailing = "Books ›",
                            onClick = { level = QuickJumpLevel.HymnBooks },
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        QuickJumpRow(
                            title = "General Handbook",
                            trailing = "Chapters ›",
                            onClick = { level = QuickJumpLevel.HandbookChapters },
                        )
                    }

                    is QuickJumpLevel.VolumeBooks -> {
                        val books = StandardWorksData.getBooksForVolume(lv.volumeId)
                        books.forEach { book ->
                            QuickJumpRow(
                                title = book.shortTitle,
                                trailing = if (book.chapterCount == 1) "1 ch" else "${book.chapterCount} ch",
                                onClick = {
                                    if (book.chapterCount <= 1) {
                                        onSelectDestination(
                                            "scripture/${book.volumeId}/${book.id}/1",
                                            openInNewScreen,
                                        )
                                    } else {
                                        level = QuickJumpLevel.BookChapters(lv.volumeId, book)
                                    }
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        }
                    }

                    is QuickJumpLevel.BookChapters -> {
                        val activeChapterNum = currentChapterNumberFor(
                            currentContentId,
                            lv.volumeId,
                            lv.book.id,
                        )
                        val unitLabel = if (lv.volumeId == "dc") "SECTION" else "CHAPTER"
                        LightText(
                            text = "${lv.book.shortTitle.uppercase()} · CHOOSE $unitLabel",
                            variant = LightTextVariant.Superfine,
                            lighten = true,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        val cols = 5
                        val total = lv.book.chapterCount
                        val rows = (total + cols - 1) / cols
                        for (r in 0 until rows) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                for (c in 0 until cols) {
                                    val chNum = r * cols + c + 1
                                    if (chNum <= total) {
                                        val isCurrent = chNum == activeChapterNum && !openInNewScreen
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(40.dp)
                                                .background(
                                                    if (isCurrent) fg else bg,
                                                    RoundedCornerShape(4.dp),
                                                )
                                                .border(
                                                    1.dp,
                                                    fg.copy(alpha = if (isCurrent) 1f else 0.4f),
                                                    RoundedCornerShape(4.dp),
                                                )
                                                .lightClickable {
                                                    onSelectDestination(
                                                        "scripture/${lv.volumeId}/${lv.book.id}/$chNum",
                                                        openInNewScreen,
                                                    )
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            LightText(
                                                text = chNum.toString(),
                                                variant = LightTextVariant.Detail,
                                                color = if (isCurrent) bg else fg,
                                            )
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    QuickJumpLevel.ComeFollowMeWeeks -> {
                        val weeks = remember { ComeFollowMeData.getAllWeeks() }
                        val thisWeekId = remember(weeks) {
                            ComeFollowMeData.getWeekForDate(weeks = weeks)?.id
                        }
                        if (weeks.isEmpty()) {
                            LightText(
                                text = "Loading Come, Follow Me...",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        } else {
                            weeks.forEach { week ->
                                val isThisWeek = week.id == thisWeekId
                                QuickJumpRow(
                                    title = week.reading.ifBlank { week.title },
                                    subtitle = if (isThisWeek) "THIS WEEK · ${week.dateRange}" else week.dateRange,
                                    trailing = if (week.id == currentContentId) "●" else null,
                                    onClick = { onSelectDestination(week.id, openInNewScreen) },
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            }
                        }
                    }

                    QuickJumpLevel.ConferencePeriods -> {
                        if (conferencePeriods.isEmpty()) {
                            LightText(
                                text = "Loading General Conference...",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        } else {
                            conferencePeriods.forEach { period ->
                                val talkCount = period.sessions.sumOf { it.talks.size }
                                QuickJumpRow(
                                    title = period.name,
                                    trailing = "$talkCount talks",
                                    onClick = {
                                        level = QuickJumpLevel.ConferenceTalks(period.id, period.name)
                                    },
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            }
                        }
                    }

                    is QuickJumpLevel.ConferenceTalks -> {
                        val period = conferencePeriods.firstOrNull { it.id == lv.periodId }
                        if (period == null) {
                            LightText(
                                text = "Loading talks...",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        } else {
                            period.sessions.forEach { session ->
                                LightText(
                                    text = session.sessionName.uppercase(),
                                    variant = LightTextVariant.Superfine,
                                    lighten = true,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                                )
                                session.talks.forEach { talk ->
                                    QuickJumpRow(
                                        title = talk.title,
                                        subtitle = talk.speaker,
                                        trailing = if (talk.id == currentContentId) "●" else null,
                                        onClick = { onSelectDestination(talk.id, openInNewScreen) },
                                    )
                                    HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                                }
                            }
                        }
                    }

                    QuickJumpLevel.HymnBooks -> {
                        HymnBook.entries.forEach { book ->
                            QuickJumpRow(
                                title = book.title,
                                subtitle = book.shortTitle,
                                trailing = "›",
                                onClick = { level = QuickJumpLevel.HymnBookList(book) },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                        }
                    }

                    is QuickJumpLevel.HymnBookList -> {
                        if (hymnItems.isEmpty()) {
                            LightText(
                                text = "Loading hymns...",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        } else {
                            hymnItems.forEach { hymn ->
                                QuickJumpRow(
                                    title = "${hymn.number}. ${hymn.title}",
                                    trailing = if (hymn.id == currentContentId) "●" else null,
                                    onClick = { onSelectDestination(hymn.id, openInNewScreen) },
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            }
                        }
                    }

                    QuickJumpLevel.HandbookChapters -> {
                        if (handbookChapters.isEmpty()) {
                            LightText(
                                text = "Loading General Handbook...",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        } else {
                            handbookChapters.forEach { ch ->
                                QuickJumpRow(
                                    title = if (ch.number > 0) "${ch.number}. ${ch.title}" else ch.title,
                                    trailing = if (ch.id == currentContentId) "●" else null,
                                    onClick = { onSelectDestination(ch.id, openInNewScreen) },
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun BreadcrumbStrip(
    level: QuickJumpLevel,
    conferencePeriods: List<ConferencePeriod>,
    onNavigate: (QuickJumpLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fg = LightThemeTokens.colors.content
    val bg = LightThemeTokens.colors.background

    val crumbs: List<Pair<String, QuickJumpLevel>> = buildList {
        add("Library" to QuickJumpLevel.Library)
        when (level) {
            QuickJumpLevel.Library -> Unit
            is QuickJumpLevel.VolumeBooks -> {
                val volName = StandardWorksData.findVolume(level.volumeId)?.shortTitle ?: level.volumeId
                add(volName to level)
            }
            is QuickJumpLevel.BookChapters -> {
                val volName = StandardWorksData.findVolume(level.volumeId)?.shortTitle ?: level.volumeId
                if (level.volumeId != "dc") {
                    add(volName to QuickJumpLevel.VolumeBooks(level.volumeId))
                }
                add(level.book.shortTitle to level)
            }
            QuickJumpLevel.ComeFollowMeWeeks -> add("Come, Follow Me" to level)
            QuickJumpLevel.ConferencePeriods -> add("Conference" to level)
            is QuickJumpLevel.ConferenceTalks -> {
                add("Conference" to QuickJumpLevel.ConferencePeriods)
                val title = conferencePeriods.firstOrNull { it.id == level.periodId }?.name ?: level.periodTitle
                add(title to level)
            }
            QuickJumpLevel.HymnBooks -> add("Hymns" to level)
            is QuickJumpLevel.HymnBookList -> {
                add("Hymns" to QuickJumpLevel.HymnBooks)
                add(level.book.shortTitle to level)
            }
            QuickJumpLevel.HandbookChapters -> add("Handbook" to level)
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        crumbs.forEachIndexed { idx, (label, target) ->
            val isLast = idx == crumbs.lastIndex
            if (idx > 0) {
                LightText(
                    text = "›",
                    variant = LightTextVariant.Detail,
                    lighten = true,
                )
            }
            Box(
                modifier = Modifier
                    .background(if (isLast) fg else bg, RoundedCornerShape(4.dp))
                    .border(
                        1.dp,
                        fg.copy(alpha = if (isLast) 1f else 0.45f),
                        RoundedCornerShape(4.dp),
                    )
                    .then(
                        if (isLast) Modifier else Modifier.lightClickable { onNavigate(target) }
                    )
                    .padding(horizontal = 7.dp, vertical = 4.dp),
            ) {
                LightText(
                    text = label,
                    variant = LightTextVariant.Superfine,
                    color = if (isLast) bg else fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QuickJumpRow(
    title: String,
    subtitle: String? = null,
    trailing: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .lightClickable(onClick = onClick)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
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
            )
        }
    }
}

/**
 * Curated, strictly capped (max 5) Study Screens + Cross-Reference Trail overlay.
 * Switching screens happens in-place inside a single ReaderScreen instance—zero lag,
 * zero duplicate clutter, and exact scroll-position & translation preservation.
 */
@Composable
internal fun StudyScreensOverlay(
    session: StudySessionState,
    currentScrollPermille: Int,
    onSwitchScreen: (StudyScreenEntry) -> Unit,
    onCloseScreen: (String) -> Unit,
    onCloseOthers: () -> Unit,
    onAddNewScreen: () -> Unit,
    onGoBackInTrail: () -> Unit,
    onGoForwardInTrail: () -> Unit,
    onDismiss: () -> Unit,
) {
    val bg = LightThemeTokens.colors.background
    val fg = LightThemeTokens.colors.content
    val dividerColor = fg.copy(alpha = 0.2f)
    val sidePad = 1.5f.gridUnitsAsDp()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .pointerInput(Unit) { detectTapGestures {} }
            .swipeToBack { onDismiss() },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = sidePad, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    LightText(
                        text = "Study Screens (${session.screens.size}/${StudySessionReducer.MAX_STUDY_SCREENS})",
                        variant = LightTextVariant.Subheading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    LightText(
                        text = "Switch cleanly between passages · capped at ${StudySessionReducer.MAX_STUDY_SCREENS}",
                        variant = LightTextVariant.Superfine,
                        lighten = true,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .border(1.dp, fg.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                        .lightClickable { onDismiss() }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    LightText(text = "Close", variant = LightTextVariant.Detail)
                }
            }

            // Cross-Reference Trail Strip (Back / Forward ping-pong)
            val prevTrail = session.previousTrailEntry
            val nextTrail = session.nextTrailEntry
            if (prevTrail != null || nextTrail != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = sidePad, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (prevTrail != null) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .border(1.dp, fg.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                                .lightClickable { onGoBackInTrail() }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            LightText(
                                text = "↩ ${prevTrail.title}",
                                variant = LightTextVariant.Detail,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (nextTrail != null) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .border(1.dp, fg.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                .lightClickable { onGoForwardInTrail() }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            LightText(
                                text = "${nextTrail.title} ↪",
                                variant = LightTextVariant.Detail,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }

            HorizontalDivider(thickness = 1.dp, color = dividerColor)

            // Screens List (always fits on 1 clean screen, max 5 items)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = sidePad, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                session.screens.forEachIndexed { idx, screen ->
                    val isActive = screen.id == session.activeScreen?.id
                    val displayPermille = if (isActive) currentScrollPermille else screen.scrollPermille
                    val pct = if (displayPermille > 15) {
                        "${((displayPermille + 5) / 10).coerceIn(1, 100)}%"
                    } else {
                        "Top"
                    }
                    val transBadge = if (BibleTranslationService.isBibleContentId(screen.contentId)) {
                        BibleTranslation.fromId(screen.bibleTranslationId).shortBadge
                    } else null

                    val metaLine = buildList {
                        if (screen.subtitle.isNotBlank()) add(screen.subtitle)
                        if (transBadge != null) add(transBadge)
                        add(pct)
                    }.joinToString(" · ")

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isActive) fg.copy(alpha = 0.08f) else bg,
                                RoundedCornerShape(5.dp),
                            )
                            .border(
                                width = if (isActive) 1.5.dp else 1.dp,
                                color = fg.copy(alpha = if (isActive) 0.95f else 0.35f),
                                shape = RoundedCornerShape(5.dp),
                            )
                            .lightClickable { onSwitchScreen(screen) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height(22.dp)
                                .background(
                                    if (isActive) fg else bg,
                                    RoundedCornerShape(3.dp),
                                )
                                .border(
                                    1.dp,
                                    fg.copy(alpha = if (isActive) 1f else 0.45f),
                                    RoundedCornerShape(3.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            LightText(
                                text = "${idx + 1}",
                                variant = LightTextVariant.Superfine,
                                color = if (isActive) bg else fg,
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            LightText(
                                text = screen.title,
                                variant = LightTextVariant.Paragraph,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            LightText(
                                text = metaLine,
                                variant = LightTextVariant.Superfine,
                                lighten = true,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 1.dp),
                            )
                        }

                        if (session.screens.size > 1) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .border(1.dp, fg.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                                    .lightClickable { onCloseScreen(screen.id) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                LightText(
                                    text = "×",
                                    variant = LightTextVariant.Detail,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = dividerColor)

            // Bottom action bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = sidePad, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val canAdd = session.canAddScreen
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(if (canAdd) fg else bg, RoundedCornerShape(4.dp))
                        .border(
                            1.dp,
                            fg.copy(alpha = if (canAdd) 1f else 0.3f),
                            RoundedCornerShape(4.dp),
                        )
                        .then(if (canAdd) Modifier.lightClickable { onAddNewScreen() } else Modifier)
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LightText(
                        text = if (canAdd) "+ New Screen" else "Max ${StudySessionReducer.MAX_STUDY_SCREENS} Open",
                        variant = LightTextVariant.Detail,
                        color = if (canAdd) bg else fg.copy(alpha = 0.5f),
                    )
                }

                if (session.screens.size >= 2) {
                    Box(
                        modifier = Modifier
                            .border(1.dp, fg.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                            .lightClickable { onCloseOthers() }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        LightText(
                            text = "Close Others",
                            variant = LightTextVariant.Detail,
                        )
                    }
                }
            }
        }
    }
}
