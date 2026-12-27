package com.thelightphone.gospellibrary.ui

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.foundation.MutatePriority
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.thelightphone.gospellibrary.data.BibleTranslationService
import com.thelightphone.gospellibrary.data.BibleParagraphBreaks
import com.thelightphone.gospellibrary.data.Bom1830ParagraphBreaks
import com.thelightphone.gospellibrary.data.ConferenceAudioController
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.data.SheetMusicLoadResult
import com.thelightphone.gospellibrary.data.SheetMusicViewMode
import com.thelightphone.gospellibrary.db.BookmarkEntity
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.gospellibrary.db.NoteEntity
import com.thelightphone.gospellibrary.model.BibleTranslation
import com.thelightphone.gospellibrary.model.ConferenceTalk
import com.thelightphone.gospellibrary.model.ContentChapter
import com.thelightphone.gospellibrary.model.ContentType
import com.thelightphone.gospellibrary.model.DictionaryScopeHelper
import com.thelightphone.gospellibrary.model.DictionaryScopeInfo
import com.thelightphone.gospellibrary.model.EnglishDictionaryPack
import com.thelightphone.gospellibrary.model.FlowingParagraph
import com.thelightphone.gospellibrary.model.GospelLanguage
import com.thelightphone.gospellibrary.model.ParagraphModeFormatter
import com.thelightphone.gospellibrary.model.ReaderFontSize
import com.thelightphone.gospellibrary.model.ReaderPageMode
import com.thelightphone.gospellibrary.model.StudyScreenEntry
import com.thelightphone.gospellibrary.model.StudySessionState
import com.thelightphone.gospellibrary.model.WordAnchor
import com.thelightphone.gospellibrary.model.WordLookupResult
import com.thelightphone.gospellibrary.model.WordNoteUtils
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.audio.DefaultLightAudio
import com.thelightphone.sdk.audio.LightAudio
import com.thelightphone.sdk.buildDatabase
import java.io.File
import com.thelightphone.sdk.rememberKeyboardOptions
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
import com.thelightphone.sdk.ui.designVerticalPxToDp
import com.thelightphone.sdk.ui.designVerticalPxToSp
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

// Light Phone III hardware wheel key codes (matching LightDeviceKeys in LightOS)
internal const val LIGHT_KEYCODE_ROTARY_TURN_UP = 317
internal const val LIGHT_KEYCODE_ROTARY_TURN_DOWN = 318
internal const val LIGHT_KEYCODE_ROTARY_BUTTON_PRESS = 319
internal const val WHEEL_DOUBLE_CLICK_WINDOW_MS = 320L

internal enum class WheelReaderAction {
    NONE,
    NEXT_PAGE,
    BUTTON_UP,
    SCROLL_UP,
    SCROLL_DOWN,
}

internal enum class WheelClickDecision {
    SCHEDULE_NEXT_PAGE,
    TRIGGER_PREV_PAGE,
}

/**
 * Classifies rapid Light Phone III wheel button clicks in Pages mode:
 * - First click schedules a forward page turn after [WHEEL_DOUBLE_CLICK_WINDOW_MS].
 * - A second click within [WHEEL_DOUBLE_CLICK_WINDOW_MS] cancels the pending forward turn
 *   and immediately turns back to the previous page.
 */
internal class WheelPageClickTracker(
    private val doubleClickWindowMs: Long = WHEEL_DOUBLE_CLICK_WINDOW_MS,
) {
    private var pendingFirstClickAtMs: Long? = null

    fun onPress(nowMs: Long): WheelClickDecision {
        val first = pendingFirstClickAtMs
        return if (first != null && (nowMs - first) in 0L..doubleClickWindowMs) {
            pendingFirstClickAtMs = null
            WheelClickDecision.TRIGGER_PREV_PAGE
        } else {
            pendingFirstClickAtMs = nowMs
            WheelClickDecision.SCHEDULE_NEXT_PAGE
        }
    }

    fun onSingleClickCommitted(scheduledAtMs: Long): Boolean {
        if (pendingFirstClickAtMs == scheduledAtMs) {
            pendingFirstClickAtMs = null
            return true
        }
        return false
    }

    fun reset() {
        pendingFirstClickAtMs = null
    }
}

/**
 * Mutable callback holder updated directly on each composition so hardware wheel clicks
 * always invoke the latest paginated state (avoiding Kotlin local function-reference equality
 * pitfalls with `rememberUpdatedState(::localFun)`).
 */
internal class WheelPageCallbacks {
    var goNext: () -> Unit = {}
    var goPrev: () -> Unit = {}
}

/**
 * Critically-damped 2nd-order spring scroll engine for the Light Phone III brightness wheel.
 *
 * Unlike a 1st-order exponential filter (which spikes velocity instantaneously on every rotary
 * tick and feels "bumpy"), a closed-form critically-damped spring (zeta = 1.0) guarantees C1
 * continuous velocity with zero overshoot:
 * - Slow, deliberate clicks advance a fine sub-line step (~14dp) for pinpoint alignment right
 *   above any line of text.
 * - Continuous spinning smoothly accelerates via a quadratic cadence ramp with zero bumping.
 * - Reversing direction cancels residual momentum immediately.
 */
internal class SmoothWheelScrollEngine(
    private val springFrequency: Float = 24f,
    private val settleEpsilonPx: Float = 0.4f,
    private val settleVelocityPxPerSec: Float = 8f,
) {
    var currentPx: Float = 0f
        private set
    var targetPx: Float = 0f
        private set
    var velocityPxPerSec: Float = 0f
        private set
    private var lastPulseAtMs: Long = 0L
    private var lastDirection: Int = 0
    private var spinStreak: Int = 0

    val isSettled: Boolean
        get() = abs(targetPx - currentPx) < settleEpsilonPx &&
            abs(velocityPxPerSec) < settleVelocityPxPerSec

    fun onPulse(
        direction: Int,
        nowMs: Long,
        actualScrollPx: Float,
        maxScrollPx: Float,
        baseStepPx: Float,
        isGliding: Boolean,
        maxLookaheadPx: Float = baseStepPx * 28f,
        accelerationEnabled: Boolean = true,
    ): Boolean {
        if (direction == 0 || maxScrollPx <= 0f || baseStepPx <= 0f) return false
        val clampedActual = actualScrollPx.coerceIn(0f, maxScrollPx)
        if (!isGliding) {
            currentPx = clampedActual
            targetPx = clampedActual
            velocityPxPerSec = 0f
        } else {
            targetPx = targetPx.coerceIn(0f, maxScrollPx)
            currentPx = currentPx.coerceIn(0f, maxScrollPx)
        }

        val pendingDelta = targetPx - currentPx
        val reversed = (direction > 0 && (pendingDelta < -settleEpsilonPx || velocityPxPerSec < -settleVelocityPxPerSec)) ||
            (direction < 0 && (pendingDelta > settleEpsilonPx || velocityPxPerSec > settleVelocityPxPerSec))
        if (reversed) {
            targetPx = currentPx
            velocityPxPerSec = 0f
            spinStreak = 0
        }

        val dtMs = if (lastPulseAtMs > 0L && lastDirection == direction && !reversed) {
            (nowMs - lastPulseAtMs).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }

        if (dtMs < 240L && !reversed) {
            spinStreak = (spinStreak + 1).coerceAtMost(32)
        } else {
            spinStreak = 0
        }

        val speedMultiplier = if (!accelerationEnabled) {
            1.0f
        } else {
            val cadenceBoost = if (dtMs >= 160L) {
                1.0f
            } else {
                val t = ((160f - dtMs.toFloat()) / 140f).coerceIn(0f, 1f)
                1.0f + (t * t) * 2.0f
            }
            val cruiseBoost = if (spinStreak <= 3) {
                1.0f
            } else {
                val s = ((spinStreak - 3).toFloat() / 14f).coerceIn(0f, 1f)
                1.0f + (s * s) * 4.5f
            }
            (cadenceBoost * cruiseBoost).coerceAtMost(10.0f)
        }

        val effectiveLookahead = if (accelerationEnabled && spinStreak > 3) {
            val s = ((spinStreak - 3).toFloat() / 14f).coerceIn(0f, 1f)
            maxOf(maxLookaheadPx, baseStepPx * (28f + s * 96f))
        } else {
            maxLookaheadPx
        }

        val step = baseStepPx * speedMultiplier
        val rawTarget = targetPx + if (direction > 0) step else -step
        val lookaheadMin = (currentPx - effectiveLookahead).coerceAtLeast(0f)
        val lookaheadMax = (currentPx + effectiveLookahead).coerceAtMost(maxScrollPx)
        targetPx = rawTarget.coerceIn(lookaheadMin, lookaheadMax)

        lastPulseAtMs = nowMs
        lastDirection = direction
        return !isSettled
    }

    fun stepFrame(dtSec: Float, maxScrollPx: Float): Float {
        val clampedMax = maxScrollPx.coerceAtLeast(0f)
        targetPx = targetPx.coerceIn(0f, clampedMax)
        currentPx = currentPx.coerceIn(0f, clampedMax)
        val remaining = targetPx - currentPx
        if (abs(remaining) < settleEpsilonPx && abs(velocityPxPerSec) < settleVelocityPxPerSec) {
            currentPx = targetPx
            velocityPxPerSec = 0f
            return remaining
        }
        val safeDt = dtSec.coerceIn(0.001f, 0.05f)
        val displacement = currentPx - targetPx
        val decay = exp(-springFrequency * safeDt)
        val coeff = velocityPxPerSec + springFrequency * displacement
        val nextDisplacement = (displacement + coeff * safeDt) * decay
        val nextVelocity = (velocityPxPerSec - coeff * springFrequency * safeDt) * decay
        val next = (targetPx + nextDisplacement).coerceIn(0f, clampedMax)
        val delta = next - currentPx
        currentPx = next
        velocityPxPerSec = if (next <= 0f || next >= clampedMax) 0f else nextVelocity
        return delta
    }

    fun syncTo(actualScrollPx: Float) {
        currentPx = actualScrollPx
        targetPx = actualScrollPx
        velocityPxPerSec = 0f
        lastDirection = 0
        spinStreak = 0
    }

    fun reset() {
        currentPx = 0f
        targetPx = 0f
        velocityPxPerSec = 0f
        lastPulseAtMs = 0L
        lastDirection = 0
        spinStreak = 0
    }
}

/**
 * Matches a saved bookmark against the live reader viewport in a way that stays 100% synced
 * across Normal <-> Full-Screen toggles (where chrome height changes `scrollState.maxValue`
 * and repaginates Paged mode) as well as short chapters that fit on one screen.
 */
internal fun findMatchingGospelBookmark(
    bookmarks: List<BookmarkEntity>,
    isPagedMode: Boolean,
    pagePermilleStart: Int,
    pagePermilleEnd: Int,
    isLastPage: Boolean,
    pageVerseNumbers: Set<Int>,
    scrollPx: Int,
    maxScrollPx: Int,
    isFullScreen: Boolean,
    chromeDeltaPx: Int,
    topVisibleVerseNumbers: Set<Int>,
    proximityPermille: Int = BOOKMARK_PROXIMITY_PERMILLE,
): BookmarkEntity? {
    if (bookmarks.isEmpty()) return null
    if (isPagedMode) {
        val byRange = bookmarks.firstOrNull { bm ->
            if (isLastPage) {
                bm.scrollPermille in pagePermilleStart..1000
            } else {
                bm.scrollPermille in pagePermilleStart until pagePermilleEnd.coerceAtLeast(pagePermilleStart + 1)
            }
        }
        if (byRange != null) return byRange
        if (pageVerseNumbers.isNotEmpty()) {
            val byVerse = bookmarks.firstOrNull { bm -> bm.verseNumber != null && bm.verseNumber in pageVerseNumbers }
            if (byVerse != null) return byVerse
        }
        return bookmarks
            .filter { abs(it.scrollPermille - pagePermilleStart) <= proximityPermille }
            .minByOrNull { abs(it.scrollPermille - pagePermilleStart) }
    }

    // Scroll mode
    if (maxScrollPx <= 0) {
        // Entire chapter fits on one screen — any bookmark in this chapter is right in view
        return bookmarks.firstOrNull()
    }
    val currentPermille = ((scrollPx.toLong() * 1000L) / maxScrollPx.toLong()).toInt().coerceIn(0, 1000)
    val direct = bookmarks
        .filter { abs(it.scrollPermille - currentPermille) <= proximityPermille }
        .minByOrNull { abs(it.scrollPermille - currentPermille) }
    if (direct != null) return direct

    val safeDelta = chromeDeltaPx.coerceAtLeast(0)
    if (safeDelta > 0) {
        if (isFullScreen) {
            val normalMax = maxScrollPx + safeDelta
            val normalEquiv = ((scrollPx.toLong() * 1000L) / normalMax.toLong()).toInt().coerceIn(0, 1000)
            val byNormal = bookmarks
                .filter { abs(it.scrollPermille - normalEquiv) <= proximityPermille }
                .minByOrNull { abs(it.scrollPermille - normalEquiv) }
            if (byNormal != null) return byNormal
            if (scrollPx >= maxScrollPx - 4) {
                val byBottomClamp = bookmarks
                    .filter { it.scrollPermille >= (normalEquiv - proximityPermille).coerceAtLeast(0) }
                    .minByOrNull { abs(it.scrollPermille - currentPermille) }
                if (byBottomClamp != null) return byBottomClamp
            }
        } else {
            val fullMax = maxScrollPx - safeDelta
            if (fullMax <= 0) {
                val bySingleScreen = bookmarks.firstOrNull { it.scrollPermille <= proximityPermille }
                if (bySingleScreen != null) return bySingleScreen
            } else {
                val fullEquiv = ((scrollPx.toLong() * 1000L) / fullMax.toLong()).toInt().coerceIn(0, 1000)
                val byFull = bookmarks
                    .filter { abs(it.scrollPermille - fullEquiv) <= proximityPermille }
                    .minByOrNull { abs(it.scrollPermille - fullEquiv) }
                if (byFull != null) return byFull
            }
        }
    }

    if (topVisibleVerseNumbers.isNotEmpty()) {
        val byVerse = bookmarks.firstOrNull { bm -> bm.verseNumber != null && bm.verseNumber in topVisibleVerseNumbers }
        if (byVerse != null) return byVerse
    }
    return null
}

/**
 * Pure routing for Light Phone III's side brightness wheel:
 * - Single-clicking the wheel (`RotaryButtonPress`, 319) advances to the next page/chapter and
 *   double-clicking goes back to the previous page/chapter in BOTH Pages mode and Scroll/Sheet
 *   Music mode (with no haptic feedback).
 * - In Scroll mode (or Sheet Music reflow/scroll): turning the wheel (`RotaryTurnUp` 317 /
 *   `RotaryTurnDown` 318) smoothly scrolls up/down.
 * - In Pages mode (non-sheet-music): turning the wheel stays free for screen brightness.
 */
internal fun resolveWheelReaderAction(
    keyCode: Int,
    wheelControlsEnabled: Boolean,
    isPagedMode: Boolean,
    isSheetMusic: Boolean,
    isOverlayBlocked: Boolean,
    wheelInverted: Boolean = false,
): WheelReaderAction {
    if (!wheelControlsEnabled || isOverlayBlocked) return WheelReaderAction.NONE
    if (keyCode == LIGHT_KEYCODE_ROTARY_BUTTON_PRESS) {
        return WheelReaderAction.NEXT_PAGE
    }
    val useScrollTurns = !isPagedMode || isSheetMusic
    return if (useScrollTurns) {
        when (keyCode) {
            LIGHT_KEYCODE_ROTARY_TURN_UP ->
                if (wheelInverted) WheelReaderAction.SCROLL_DOWN else WheelReaderAction.SCROLL_UP
            LIGHT_KEYCODE_ROTARY_TURN_DOWN ->
                if (wheelInverted) WheelReaderAction.SCROLL_UP else WheelReaderAction.SCROLL_DOWN
            else -> WheelReaderAction.NONE
        }
    } else {
        WheelReaderAction.NONE
    }
}

private const val RECENT_SCROLL_TTL_MS = 180_000L // 3 minutes brief flip-back memory
private const val BOOKMARK_PROXIMITY_PERMILLE = 55 // ~5.5% of page height

private fun createBookmarkFilledVector(color: Color): ImageVector =
    ImageVector.Builder(
        name = "BookmarkFilled",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(
        pathData = listOf(
            PathNode.MoveTo(17f, 3f),
            PathNode.LineTo(7f, 3f),
            PathNode.CurveTo(5.9f, 3f, 5f, 3.9f, 5f, 5f),
            PathNode.VerticalTo(21f),
            PathNode.LineTo(12f, 18f),
            PathNode.LineTo(19f, 21f),
            PathNode.VerticalTo(5f),
            PathNode.CurveTo(19f, 3.9f, 18.1f, 3f, 17f, 3f),
            PathNode.Close,
        ),
        fill = SolidColor(color),
    ).build()

private fun createBookmarkOutlineVector(color: Color): ImageVector =
    ImageVector.Builder(
        name = "BookmarkOutline",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(
        pathData = listOf(
            PathNode.MoveTo(17f, 3f),
            PathNode.LineTo(7f, 3f),
            PathNode.CurveTo(5.9f, 3f, 5f, 3.9f, 5f, 5f),
            PathNode.VerticalTo(21f),
            PathNode.LineTo(12f, 18f),
            PathNode.LineTo(19f, 21f),
            PathNode.VerticalTo(5f),
            PathNode.CurveTo(19f, 3.9f, 18.1f, 3f, 17f, 3f),
            PathNode.Close,
            PathNode.MoveTo(17f, 18f),
            PathNode.LineTo(12f, 15.82f),
            PathNode.LineTo(7f, 18f),
            PathNode.VerticalTo(5f),
            PathNode.HorizontalTo(17f),
            PathNode.VerticalTo(18f),
            PathNode.Close,
        ),
        fill = SolidColor(color),
    ).build()

class ReaderViewModel(
    private val initialContentId: String,
    private val initialScrollPermille: Int?,
    private val repository: GospelRepository,
) : LightViewModel<Unit>() {

    private data class RecentScrollEntry(
        val permille: Int,
        val savedAtMs: Long,
    )

    private val _contentId = MutableStateFlow(initialContentId)
    val contentId: StateFlow<String> = _contentId.asStateFlow()

    private val _chapter = MutableStateFlow<ContentChapter?>(null)
    val chapter: StateFlow<ContentChapter?> = _chapter.asStateFlow()

    private val _chapterBookmarks = MutableStateFlow<List<BookmarkEntity>>(emptyList())
    val chapterBookmarks: StateFlow<List<BookmarkEntity>> = _chapterBookmarks.asStateFlow()

    data class ScrollRestoreRequest(
        val token: Int,
        val permille: Int,
        val exactPx: Int? = null,
    )

    private val _pendingScrollRestore = MutableStateFlow<ScrollRestoreRequest?>(null)
    val pendingScrollRestore: StateFlow<ScrollRestoreRequest?> = _pendingScrollRestore.asStateFlow()

    val fontSize: StateFlow<ReaderFontSize> = repository.fontSize
    val pageMode: StateFlow<ReaderPageMode> = repository.pageMode
    val paragraphMode: StateFlow<Boolean> = repository.paragraphMode
    val wheelControlsEnabled: StateFlow<Boolean> = repository.wheelControlsEnabled
    val wheelSensitivity: StateFlow<WheelSensitivity> = repository.wheelSensitivity
    val wheelSpinAcceleration: StateFlow<Boolean> = repository.wheelSpinAcceleration
    val wheelInverted: StateFlow<Boolean> = repository.wheelInverted
    val bookmarkOnLeft: StateFlow<Boolean> = repository.bookmarkOnLeft
    val dictOverrides: StateFlow<Map<String, String>> = repository.dictOverrides
    val globalEnglishDict: StateFlow<EnglishDictionaryPack> = repository.globalEnglishDict

    fun cycleWheelSensitivity() = repository.cycleWheelSensitivity()
    fun toggleWheelSpinAcceleration() = repository.toggleWheelSpinAcceleration()
    fun toggleWheelInverted() = repository.toggleWheelInverted()
    fun setDictOverride(scopeKey: String, dictId: String?) = repository.setDictOverride(scopeKey, dictId)

    private val _isFullScreen = MutableStateFlow(false)
    val isFullScreen: StateFlow<Boolean> = _isFullScreen.asStateFlow()

    private val _availableLanguages = MutableStateFlow<List<GospelLanguage>>(listOf(GospelLanguage.ENG))
    val availableLanguages: StateFlow<List<GospelLanguage>> = _availableLanguages.asStateFlow()

    private val _currentLanguage = MutableStateFlow(GospelLanguage.ENG)
    val currentLanguage: StateFlow<GospelLanguage> = _currentLanguage.asStateFlow()

    val availableBibleTranslations: StateFlow<List<BibleTranslation>> =
        repository.downloadedBibleTranslations
    val activeBibleTranslation: StateFlow<BibleTranslation> =
        repository.activeBibleTranslation
    val studySession: StateFlow<StudySessionState> = repository.studySession

    private val _isLoadingLanguage = MutableStateFlow(false)
    val isLoadingLanguage: StateFlow<Boolean> = _isLoadingLanguage.asStateFlow()

    private val _languageNotice = MutableStateFlow<String?>(null)
    val languageNotice: StateFlow<String?> = _languageNotice.asStateFlow()

    data class HeldWordContext(
        val anchor: WordAnchor,
        val wordText: String,
        val scrollPermille: Int,
        val existingNotes: List<NoteEntity>,
    )

    data class ComposingNoteState(
        val existingNote: NoteEntity?,
        val anchors: List<WordAnchor>,
        val quotedExcerpt: String,
        val scrollPermille: Int,
    )

    private val _chapterNotes = MutableStateFlow<List<NoteEntity>>(emptyList())
    val chapterNotes: StateFlow<List<NoteEntity>> = _chapterNotes.asStateFlow()

    private val _heldWord = MutableStateFlow<HeldWordContext?>(null)
    val heldWord: StateFlow<HeldWordContext?> = _heldWord.asStateFlow()

    private val _isSelectingNoteWords = MutableStateFlow(false)
    val isSelectingNoteWords: StateFlow<Boolean> = _isSelectingNoteWords.asStateFlow()

    private val _selectedWordAnchors = MutableStateFlow<List<WordAnchor>>(emptyList())
    val selectedWordAnchors: StateFlow<List<WordAnchor>> = _selectedWordAnchors.asStateFlow()

    private var noteSelectionScrollPermille: Int = 0

    private val _composingNote = MutableStateFlow<ComposingNoteState?>(null)
    val composingNote: StateFlow<ComposingNoteState?> = _composingNote.asStateFlow()

    private val _lookupEnabled = MutableStateFlow(false)
    val lookupEnabled: StateFlow<Boolean> = _lookupEnabled.asStateFlow()

    private val _isLookingUp = MutableStateFlow(false)
    val isLookingUp: StateFlow<Boolean> = _isLookingUp.asStateFlow()

    private val _lookupResult = MutableStateFlow<WordLookupResult?>(null)
    val lookupResult: StateFlow<WordLookupResult?> = _lookupResult.asStateFlow()

    // Hymn Sheet Music state
    private val _isSheetMusicMode = MutableStateFlow(false)
    val isSheetMusicMode: StateFlow<Boolean> = _isSheetMusicMode.asStateFlow()

    private val _sheetMusicPages = MutableStateFlow<List<Bitmap>>(emptyList())
    val sheetMusicPages: StateFlow<List<Bitmap>> = _sheetMusicPages.asStateFlow()

    private val _isLoadingSheetMusic = MutableStateFlow(false)
    val isLoadingSheetMusic: StateFlow<Boolean> = _isLoadingSheetMusic.asStateFlow()

    private val _sheetMusicError = MutableStateFlow<String?>(null)
    val sheetMusicError: StateFlow<String?> = _sheetMusicError.asStateFlow()

    private val _sheetMusicPaperMode = MutableStateFlow(false)
    val sheetMusicPaperMode: StateFlow<Boolean> = _sheetMusicPaperMode.asStateFlow()

    private val recentScrollPositions = mutableMapOf<String, RecentScrollEntry>()
    private var currentScrollPermille: Int = 0
    private var currentScrollPx: Int? = null
    private var restoreToken: Int = 0
    private var hasInitialized = false

    private var bookmarkJob: Job? = null
    private var notesJob: Job? = null
    private var loadJob: Job? = null
    private var languagesJob: Job? = null
    private var lookupJob: Job? = null
    private var scrollSaveJob: Job? = null
    private var sheetMusicJob: Job? = null
    private var loadedSheetMusicContentId: String? = null

    override fun onCleared() {
        sheetMusicJob?.cancel()
        _sheetMusicPages.value = emptyList()
        super.onCleared()
    }

    private fun armReturnScrollRestore() {
        if (_chapter.value == null) return
        val targetPermille = currentScrollPermille.coerceIn(0, 1000)
        val targetPx = currentScrollPx?.takeIf { it > 0 }
        if (targetPermille > 0 || targetPx != null) {
            _pendingScrollRestore.value = ScrollRestoreRequest(
                token = ++restoreToken,
                permille = targetPermille,
                exactPx = targetPx,
            )
        }
    }

    private suspend fun refreshLookupEnabled(
        langCode: String = _chapter.value?.langCode ?: _currentLanguage.value.code,
    ) {
        _lookupEnabled.value = repository.isDictionaryReadyForLanguage(GospelLanguage.fromCode(langCode))
    }

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        repository.refreshDownloadedBibleTranslations()

        languagesJob?.cancel()
        languagesJob = viewModelScope.launch {
            repository.downloadedLanguages.collect { entities ->
                val others = entities
                    .filter { it.langCode != GospelLanguage.ENG.code }
                    .map { GospelLanguage.fromCode(it.langCode) }
                    .distinct()
                    .sortedBy { GospelLanguage.entries.indexOf(it) }
                _availableLanguages.value = listOf(GospelLanguage.ENG) + others

                // Refresh whether press-and-hold dictionary is active for the rendered chapter language
                refreshLookupEnabled()
            }
        }

        if (!hasInitialized) {
            hasInitialized = true
            viewModelScope.launch {
                val activeCode = repository.getActiveLanguageCodeSync()
                val activeLang = GospelLanguage.fromCode(activeCode)
                _currentLanguage.value = activeLang
                refreshLookupEnabled(activeLang.code)
                loadContent(
                    id = _contentId.value,
                    language = activeLang,
                    explicitScrollPermille = initialScrollPermille ?: 0,
                    saveCurrentScroll = false,
                )
            }
        } else {
            // Returning from a pushed LightOS screen (such as editText() for word notes)
            // recreates rememberScrollState() at 0, so restore our exact reading position.
            armReturnScrollRestore()
        }
    }

    fun loadContent(
        id: String,
        language: GospelLanguage = _currentLanguage.value,
        bibleTranslation: BibleTranslation = activeBibleTranslation.value,
        explicitScrollPermille: Int? = null,
        saveCurrentScroll: Boolean = true,
        openInNewScreen: Boolean = false,
        recordInTrail: Boolean = true,
    ) {
        val previousId = _contentId.value
        val departingScroll = currentScrollPermille.coerceIn(0, 1000)
        val departingTranslation = activeBibleTranslation.value
        val now = System.currentTimeMillis()

        // Briefly remember where we were on the chapter we're leaving (for flip-back comparisons)
        if (saveCurrentScroll && previousId != id && _chapter.value?.id == previousId) {
            recentScrollPositions[previousId] = RecentScrollEntry(
                permille = departingScroll,
                savedAtMs = now,
            )
            recentScrollPositions.entries.removeAll { (_, entry) ->
                now - entry.savedAtMs > RECENT_SCROLL_TTL_MS
            }
        }

        val targetPermille = when {
            explicitScrollPermille != null -> explicitScrollPermille.coerceIn(0, 1000)
            previousId != id -> {
                val recent = recentScrollPositions[id]
                if (recent != null && now - recent.savedAtMs <= RECENT_SCROLL_TTL_MS) {
                    recent.permille
                } else {
                    0 // New chapter always starts cleanly at the top
                }
            }
            else -> departingScroll
        }

        _contentId.value = id
        _languageNotice.value = null
        dismissLookup()
        cancelNoteWordSelection()
        scrollSaveJob?.cancel()

        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val isNonEnglish = language != GospelLanguage.ENG
            if (isNonEnglish) {
                _isLoadingLanguage.value = true
            }
            val loaded = repository.getContentInLanguage(id, language.code, bibleTranslation)
            _isLoadingLanguage.value = false

            val resolvedChapter = if (loaded != null) {
                loaded
            } else if (isNonEnglish) {
                // Gracefully fall back to built-in English while offline if chapter isn't cached yet
                _languageNotice.value =
                    "${language.nativeName} chapter isn't cached offline yet. Connect to internet once or pre-download in Settings."
                repository.getContentInLanguage(id, GospelLanguage.ENG.code, bibleTranslation)
            } else {
                null
            }

            currentScrollPermille = targetPermille
            currentScrollPx = null
            _pendingScrollRestore.value = ScrollRestoreRequest(
                token = ++restoreToken,
                permille = targetPermille,
                exactPx = null,
            )
            _chapter.value = resolvedChapter
            refreshLookupEnabled(resolvedChapter?.langCode ?: language.code)

            if (resolvedChapter?.type != ContentType.HYMN) {
                sheetMusicJob?.cancel()
                _isSheetMusicMode.value = false
                _isLoadingSheetMusic.value = false
                _sheetMusicError.value = null
                _sheetMusicPages.value = emptyList()
                loadedSheetMusicContentId = null
            } else if (_isSheetMusicMode.value) {
                loadSheetMusicForCurrentHymn(forceReload = false)
            }

            if (resolvedChapter != null) {
                repository.recordLastRead(resolvedChapter, targetPermille)
                if (openInNewScreen) {
                    repository.openChapterInNewStudyScreen(
                        chapter = resolvedChapter,
                        scrollPermille = targetPermille,
                        bibleTranslation = bibleTranslation,
                        departingScrollPermille = if (saveCurrentScroll) departingScroll else null,
                        departingTranslation = if (saveCurrentScroll) departingTranslation else null,
                    )
                } else {
                    repository.syncActiveStudyScreen(
                        chapter = resolvedChapter,
                        scrollPermille = targetPermille,
                        bibleTranslation = bibleTranslation,
                        departingScrollPermille = if (saveCurrentScroll) departingScroll else null,
                        departingTranslation = if (saveCurrentScroll) departingTranslation else null,
                        recordInTrail = recordInTrail,
                    )
                }
            }

            bookmarkJob?.cancel()
            bookmarkJob = viewModelScope.launch {
                repository.getBookmarksForContent(id).collect { list ->
                    _chapterBookmarks.value = list
                }
            }

            notesJob?.cancel()
            notesJob = viewModelScope.launch {
                repository.getNotesForContent(id).collect { list ->
                    _chapterNotes.value = list
                }
            }
        }
    }

    fun jumpToDestination(
        targetContentId: String,
        openInNewScreen: Boolean,
        currentScroll: Int,
    ) {
        currentScrollPermille = currentScroll.coerceIn(0, 1000)
        loadContent(
            id = targetContentId,
            explicitScrollPermille = 0,
            saveCurrentScroll = true,
            openInNewScreen = openInNewScreen,
            recordInTrail = true,
        )
    }

    fun switchToStudyScreen(
        target: StudyScreenEntry,
        currentScroll: Int,
    ) {
        val clamped = currentScroll.coerceIn(0, 1000)
        currentScrollPermille = clamped
        val activated = repository.switchStudyScreen(
            targetScreenId = target.id,
            departingScrollPermille = clamped,
            departingTranslation = activeBibleTranslation.value,
        ) ?: return

        val resolvedTranslation = if (BibleTranslationService.isBibleContentId(activated.contentId)) {
            val parsed = BibleTranslation.fromId(activated.bibleTranslationId)
            if (parsed in availableBibleTranslations.value) {
                repository.setActiveBibleTranslation(parsed)
                parsed
            } else {
                activeBibleTranslation.value
            }
        } else {
            activeBibleTranslation.value
        }

        if (activated.contentId == _contentId.value && _chapter.value?.id == activated.contentId) {
            return
        }

        loadContent(
            id = activated.contentId,
            bibleTranslation = resolvedTranslation,
            explicitScrollPermille = activated.scrollPermille,
            saveCurrentScroll = false,
            openInNewScreen = false,
            recordInTrail = false,
        )
    }

    fun closeStudyScreen(screenId: String, currentScroll: Int) {
        val clamped = currentScroll.coerceIn(0, 1000)
        currentScrollPermille = clamped
        val replacement = repository.closeStudyScreen(screenId) ?: return
        val resolvedTranslation = if (BibleTranslationService.isBibleContentId(replacement.contentId)) {
            val parsed = BibleTranslation.fromId(replacement.bibleTranslationId)
            if (parsed in availableBibleTranslations.value) {
                repository.setActiveBibleTranslation(parsed)
                parsed
            } else {
                activeBibleTranslation.value
            }
        } else {
            activeBibleTranslation.value
        }
        loadContent(
            id = replacement.contentId,
            bibleTranslation = resolvedTranslation,
            explicitScrollPermille = replacement.scrollPermille,
            saveCurrentScroll = false,
            openInNewScreen = false,
            recordInTrail = false,
        )
    }

    fun closeOtherStudyScreens() {
        repository.closeOtherStudyScreens()
    }

    fun stepBackInTrail(currentScroll: Int) {
        val clamped = currentScroll.coerceIn(0, 1000)
        currentScrollPermille = clamped
        val dest = repository.stepBackInReadingTrail(clamped, activeBibleTranslation.value) ?: return
        val resolvedTranslation = if (BibleTranslationService.isBibleContentId(dest.contentId)) {
            val parsed = BibleTranslation.fromId(dest.bibleTranslationId)
            if (parsed in availableBibleTranslations.value) {
                repository.setActiveBibleTranslation(parsed)
                parsed
            } else {
                activeBibleTranslation.value
            }
        } else {
            activeBibleTranslation.value
        }
        loadContent(
            id = dest.contentId,
            bibleTranslation = resolvedTranslation,
            explicitScrollPermille = dest.scrollPermille,
            saveCurrentScroll = false,
            openInNewScreen = false,
            recordInTrail = false,
        )
    }

    fun stepForwardInTrail(currentScroll: Int) {
        val clamped = currentScroll.coerceIn(0, 1000)
        currentScrollPermille = clamped
        val dest = repository.stepForwardInReadingTrail(clamped, activeBibleTranslation.value) ?: return
        val resolvedTranslation = if (BibleTranslationService.isBibleContentId(dest.contentId)) {
            val parsed = BibleTranslation.fromId(dest.bibleTranslationId)
            if (parsed in availableBibleTranslations.value) {
                repository.setActiveBibleTranslation(parsed)
                parsed
            } else {
                activeBibleTranslation.value
            }
        } else {
            activeBibleTranslation.value
        }
        loadContent(
            id = dest.contentId,
            bibleTranslation = resolvedTranslation,
            explicitScrollPermille = dest.scrollPermille,
            saveCurrentScroll = false,
            openInNewScreen = false,
            recordInTrail = false,
        )
    }

    fun consumePendingScrollRestore() {
        _pendingScrollRestore.value = null
    }

    fun onScrollPositionChanged(
        renderedChapterId: String,
        scrollPermille: Int,
        scrollPx: Int? = null,
    ) {
        if (_pendingScrollRestore.value != null) return
        if (_chapter.value?.id != renderedChapterId) return

        val clamped = scrollPermille.coerceIn(0, 1000)
        currentScrollPermille = clamped
        if (scrollPx != null) {
            currentScrollPx = scrollPx.coerceAtLeast(0)
        }

        scrollSaveJob?.cancel()
        scrollSaveJob = viewModelScope.launch {
            delay(800L)
            repository.updateLastReadScroll(renderedChapterId, clamped)
            repository.updateActiveStudyScreenScroll(renderedChapterId, clamped, activeBibleTranslation.value)
        }
    }

    fun cycleLanguage() {
        val list = _availableLanguages.value
        if (list.size <= 1) return
        val currentIdx = list.indexOf(_currentLanguage.value).coerceAtLeast(0)
        val nextLang = list[(currentIdx + 1) % list.size]
        _currentLanguage.value = nextLang
        val keepPermille = currentScrollPermille
        viewModelScope.launch {
            repository.setActiveLanguage(nextLang.code)
        }
        loadContent(
            id = _contentId.value,
            language = nextLang,
            explicitScrollPermille = keepPermille,
            saveCurrentScroll = false,
        )
    }

    fun cycleBibleTranslation() {
        val list = availableBibleTranslations.value
        if (list.size <= 1) return
        val currentId = _contentId.value
        if (!BibleTranslationService.isBibleContentId(currentId)) return

        val keepPermille = currentScrollPermille
        val nextTranslation = if (_currentLanguage.value != GospelLanguage.ENG) {
            // Returning from a non-English language shows the currently active English Bible translation first
            _currentLanguage.value = GospelLanguage.ENG
            viewModelScope.launch { repository.setActiveLanguage(GospelLanguage.ENG.code) }
            activeBibleTranslation.value
        } else {
            val currentIdx = list.indexOf(activeBibleTranslation.value).coerceAtLeast(0)
            list[(currentIdx + 1) % list.size]
        }
        repository.setActiveBibleTranslation(nextTranslation)
        loadContent(
            id = currentId,
            language = GospelLanguage.ENG,
            bibleTranslation = nextTranslation,
            explicitScrollPermille = keepPermille,
            saveCurrentScroll = false,
        )
    }

    fun onWordLongPressed(
        paragraphIndex: Int,
        fullParagraphText: String,
        charIndexInParagraph: Int,
        verseNumber: Int?,
        scrollPermille: Int,
    ) {
        val anchor = WordNoteUtils.extractWordAnchor(fullParagraphText, paragraphIndex, charIndexInParagraph)
            ?: return
        val wordText = WordNoteUtils.extractWordText(fullParagraphText, anchor)
        if (wordText.isBlank()) return

        val existing = WordNoteUtils.findNotesForAnchor(_chapterNotes.value, anchor)
        _heldWord.value = HeldWordContext(
            anchor = anchor,
            wordText = wordText,
            scrollPermille = scrollPermille.coerceIn(0, 1000),
            existingNotes = existing,
        )

        lookupJob?.cancel()
        if (_lookupEnabled.value) {
            val activeLangCode = _chapter.value?.langCode ?: _currentLanguage.value.code
            val contentId = _contentId.value
            lookupJob = viewModelScope.launch {
                _isLookingUp.value = true
                _lookupResult.value = null
                val result = repository.lookupWordInLanguage(
                    text = fullParagraphText,
                    charIndex = charIndexInParagraph,
                    langCode = activeLangCode,
                    contentId = contentId,
                    verseNumber = verseNumber,
                )
                _isLookingUp.value = false
                _lookupResult.value = result
            }
        } else {
            _isLookingUp.value = false
            _lookupResult.value = null
        }
    }

    fun dismissLookup() {
        lookupJob?.cancel()
        _isLookingUp.value = false
        _lookupResult.value = null
        _heldWord.value = null
    }

    fun startNoteWordSelection() {
        val held = _heldWord.value ?: return
        dismissLookup()
        noteSelectionScrollPermille = held.scrollPermille
        _selectedWordAnchors.value = listOf(held.anchor)
        _isSelectingNoteWords.value = true
    }

    fun toggleNoteWordAt(paragraphIndex: Int, fullParagraphText: String, charIndexInParagraph: Int): Boolean {
        val anchor = WordNoteUtils.extractWordAnchor(fullParagraphText, paragraphIndex, charIndexInParagraph)
            ?: return false
        _selectedWordAnchors.value = WordNoteUtils.toggleWordAnchor(_selectedWordAnchors.value, anchor)
        return true
    }

    fun cancelNoteWordSelection() {
        _isSelectingNoteWords.value = false
        _selectedWordAnchors.value = emptyList()
    }

    fun finishNoteWordSelection() {
        val anchors = _selectedWordAnchors.value
        val ch = _chapter.value ?: return
        if (anchors.isEmpty()) return
        val quoted = WordNoteUtils.buildQuotedExcerpt(
            anchors = anchors,
            paragraphLookup = { idx -> ch.verses.getOrNull(idx)?.text },
        )
        _isSelectingNoteWords.value = false
        _selectedWordAnchors.value = emptyList()
        _composingNote.value = ComposingNoteState(
            existingNote = null,
            anchors = anchors,
            quotedExcerpt = quoted,
            scrollPermille = noteSelectionScrollPermille,
        )
    }

    fun openExistingNoteEditor(note: NoteEntity) {
        dismissLookup()
        _composingNote.value = ComposingNoteState(
            existingNote = note,
            anchors = WordNoteUtils.decodeAnchors(note.anchorsEncoded),
            quotedExcerpt = note.quotedText,
            scrollPermille = note.scrollPermille,
        )
    }

    fun saveComposingNote(rawText: String) {
        val composing = _composingNote.value ?: return
        val ch = _chapter.value ?: return
        val trimmed = rawText.trim()
        val now = System.currentTimeMillis()
        armReturnScrollRestore()
        _composingNote.value = null

        viewModelScope.launch {
            val existing = composing.existingNote
            if (existing != null) {
                repository.saveNote(
                    existing.copy(
                        noteText = trimmed,
                        updatedAt = now,
                    )
                )
            } else {
                val (bookTitle, chapterTitle) = WordNoteUtils.deriveGospelBookAndChapter(ch)
                repository.saveNote(
                    NoteEntity(
                        contentId = ch.id,
                        bookTitle = bookTitle,
                        chapterTitle = chapterTitle,
                        anchorsEncoded = WordNoteUtils.encodeAnchors(composing.anchors),
                        quotedText = composing.quotedExcerpt,
                        noteText = trimmed,
                        scrollPermille = composing.scrollPermille.coerceIn(0, 1000),
                        createdAt = now,
                        updatedAt = now,
                    )
                )
            }
        }
    }

    fun deleteComposingNote() {
        val existing = _composingNote.value?.existingNote
        armReturnScrollRestore()
        _composingNote.value = null
        if (existing != null) {
            viewModelScope.launch {
                repository.deleteNote(existing)
            }
        }
    }

    fun dismissNoteComposer() {
        armReturnScrollRestore()
        _composingNote.value = null
    }

    fun toggleBookmark(
        scrollPermille: Int,
        visibleVerseNumber: Int?,
        visibleSnippet: String?,
        existingMatch: BookmarkEntity? = null,
    ) {
        val current = _chapter.value ?: return
        val clamped = scrollPermille.coerceIn(0, 1000)
        val matching = existingMatch ?: _chapterBookmarks.value
            .filter { abs(it.scrollPermille - clamped) <= BOOKMARK_PROXIMITY_PERMILLE }
            .minByOrNull { abs(it.scrollPermille - clamped) }

        viewModelScope.launch {
            repository.toggleScrollBookmark(
                chapter = current,
                scrollPermille = clamped,
                visibleVerseNumber = visibleVerseNumber,
                visibleSnippet = visibleSnippet,
                matchingBookmark = matching,
            )
        }
    }

    fun cycleFontSize(preservePermille: Int) {
        if (pageMode.value == ReaderPageMode.SCROLL) {
            currentScrollPermille = preservePermille.coerceIn(0, 1000)
            currentScrollPx = null
            _pendingScrollRestore.value = ScrollRestoreRequest(
                token = ++restoreToken,
                permille = currentScrollPermille,
                exactPx = null,
            )
        }
        val next = when (fontSize.value) {
            ReaderFontSize.COMPACT -> ReaderFontSize.REGULAR
            ReaderFontSize.REGULAR -> ReaderFontSize.LARGE
            ReaderFontSize.LARGE -> ReaderFontSize.COMPACT
        }
        repository.setFontSize(next)
    }

    fun togglePageMode(preservePermille: Int) {
        currentScrollPermille = preservePermille.coerceIn(0, 1000)
        currentScrollPx = null
        _pendingScrollRestore.value = ScrollRestoreRequest(
            token = ++restoreToken,
            permille = currentScrollPermille,
            exactPx = null,
        )
        repository.setPageMode(pageMode.value.toggle())
    }

    fun toggleParagraphMode(preservePermille: Int) {
        currentScrollPermille = preservePermille.coerceIn(0, 1000)
        currentScrollPx = null
        _pendingScrollRestore.value = ScrollRestoreRequest(
            token = ++restoreToken,
            permille = currentScrollPermille,
            exactPx = null,
        )
        repository.toggleParagraphMode()
    }

    fun toggleFullScreen() {
        _isFullScreen.value = !_isFullScreen.value
    }

    fun toggleWheelControls() {
        repository.toggleWheelControls()
    }

    fun toggleSheetMusicMode() {
        if (_chapter.value?.type != ContentType.HYMN) return
        val entering = !_isSheetMusicMode.value
        _isSheetMusicMode.value = entering
        if (entering) {
            dismissLookup()
            cancelNoteWordSelection()
            loadSheetMusicForCurrentHymn(forceReload = false)
        } else {
            sheetMusicJob?.cancel()
            _isLoadingSheetMusic.value = false
        }
    }

    fun retrySheetMusic() {
        if (_chapter.value?.type != ContentType.HYMN) return
        _isSheetMusicMode.value = true
        loadSheetMusicForCurrentHymn(forceReload = true)
    }

    fun toggleSheetMusicPaperMode() {
        _sheetMusicPaperMode.value = !_sheetMusicPaperMode.value
    }

    private fun loadSheetMusicForCurrentHymn(forceReload: Boolean) {
        val targetId = _contentId.value
        if (!forceReload && loadedSheetMusicContentId == targetId && _sheetMusicPages.value.isNotEmpty()) {
            _sheetMusicError.value = null
            _isLoadingSheetMusic.value = false
            return
        }
        sheetMusicJob?.cancel()
        if (loadedSheetMusicContentId != targetId || forceReload) {
            _sheetMusicPages.value = emptyList()
        }
        _sheetMusicError.value = null
        _isLoadingSheetMusic.value = true
        sheetMusicJob = viewModelScope.launch {
            when (val res = repository.loadHymnSheetMusic(targetId)) {
                is SheetMusicLoadResult.Ready -> {
                    if (_contentId.value == targetId) {
                        loadedSheetMusicContentId = targetId
                        _sheetMusicPages.value = res.pages
                        _sheetMusicError.value = null
                    }
                }
                is SheetMusicLoadResult.Unavailable -> {
                    if (_contentId.value == targetId) {
                        loadedSheetMusicContentId = null
                        _sheetMusicPages.value = emptyList()
                        _sheetMusicError.value = res.message
                    }
                }
                is SheetMusicLoadResult.Error -> {
                    if (_contentId.value == targetId) {
                        loadedSheetMusicContentId = null
                        _sheetMusicPages.value = emptyList()
                        _sheetMusicError.value = res.message
                    }
                }
            }
            if (_contentId.value == targetId) {
                _isLoadingSheetMusic.value = false
            }
        }
    }

    fun playOrToggleConferenceAudio(audio: LightAudio, filesDir: File?) {
        val ch = _chapter.value ?: return
        if (ch.type != ContentType.GENERAL_CONFERENCE) return
        val langCode = _currentLanguage.value.code
        viewModelScope.launch {
            val loadedQueue = repository.getConferenceTalkQueue(ch.id, langCode)
            val queue = if (loadedQueue.any { it.id == ch.id }) {
                loadedQueue
            } else {
                val speaker = ch.subtitle?.substringBefore(" • ")?.trim().orEmpty()
                val period = ch.subtitle?.substringAfter(" • ", "")?.trim().orEmpty()
                listOf(
                    ConferenceTalk(
                        id = ch.id,
                        title = ch.title,
                        speaker = speaker,
                        speakerTitle = "",
                        session = "",
                        period = period,
                        summary = "",
                        audioUrl = ch.audioUrl,
                    )
                )
            }
            ConferenceAudioController.playOrToggleTalk(
                queue = queue,
                startTalkId = ch.id,
                langCode = langCode,
                audio = audio,
                filesDir = filesDir,
            )
        }
    }
}

class ReaderScreen(
    sealedActivity: SealedLightActivity,
    private val contentId: String,
    private val initialScrollPermille: Int? = null,
) : LightScreen<Unit, ReaderViewModel>(sealedActivity) {

    private val vibrator = sealedActivity.vibrator
    private val lightAudio = DefaultLightAudio(sealedActivity)
    private val isForegroundFlow = MutableStateFlow(true)
    private val wheelActions = MutableSharedFlow<WheelReaderAction>(extraBufferCapacity = 64)

    @Volatile
    private var wheelControlsActive: Boolean = true

    @Volatile
    private var wheelPagedMode: Boolean = false

    @Volatile
    private var wheelSheetMusic: Boolean = false

    @Volatile
    private var wheelOverlayBlocked: Boolean = false

    @Volatile
    private var wheelModeActive: Boolean = false

    @Volatile
    private var wheelInvertedActive: Boolean = false

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (wheelModeActive &&
            (keyCode == LIGHT_KEYCODE_ROTARY_TURN_UP ||
                keyCode == LIGHT_KEYCODE_ROTARY_TURN_DOWN ||
                keyCode == LIGHT_KEYCODE_ROTARY_BUTTON_PRESS)
        ) {
            val mapped = when (keyCode) {
                LIGHT_KEYCODE_ROTARY_TURN_UP ->
                    if (wheelInvertedActive) WheelReaderAction.SCROLL_DOWN else WheelReaderAction.SCROLL_UP
                LIGHT_KEYCODE_ROTARY_TURN_DOWN ->
                    if (wheelInvertedActive) WheelReaderAction.SCROLL_UP else WheelReaderAction.SCROLL_DOWN
                else -> WheelReaderAction.NEXT_PAGE
            }
            if (mapped != WheelReaderAction.NEXT_PAGE || event.repeatCount == 0) {
                wheelActions.tryEmit(mapped)
            }
            return true
        }
        if (keyCode == LIGHT_KEYCODE_ROTARY_BUTTON_PRESS) {
            if (!wheelOverlayBlocked && event.repeatCount == 0) {
                wheelActions.tryEmit(WheelReaderAction.NEXT_PAGE)
            }
            return true
        }
        val action = resolveWheelReaderAction(
            keyCode = keyCode,
            wheelControlsEnabled = wheelControlsActive,
            isPagedMode = wheelPagedMode,
            isSheetMusic = wheelSheetMusic,
            isOverlayBlocked = wheelOverlayBlocked,
            wheelInverted = wheelInvertedActive,
        )
        if (action == WheelReaderAction.NONE) return super.onKeyDown(keyCode, event)
        // Only trigger page click on initial press (not key-hold repeats)
        if (action != WheelReaderAction.NEXT_PAGE || event.repeatCount == 0) {
            wheelActions.tryEmit(action)
        }
        return true
    }

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean {
        if (keyCode == LIGHT_KEYCODE_ROTARY_BUTTON_PRESS) return true
        if (wheelModeActive &&
            (keyCode == LIGHT_KEYCODE_ROTARY_TURN_UP || keyCode == LIGHT_KEYCODE_ROTARY_TURN_DOWN)
        ) {
            val mapped = if (keyCode == LIGHT_KEYCODE_ROTARY_TURN_UP) {
                if (wheelInvertedActive) WheelReaderAction.SCROLL_DOWN else WheelReaderAction.SCROLL_UP
            } else {
                if (wheelInvertedActive) WheelReaderAction.SCROLL_UP else WheelReaderAction.SCROLL_DOWN
            }
            repeat(repeatCount.coerceIn(1, 4)) { wheelActions.tryEmit(mapped) }
            return true
        }
        val action = resolveWheelReaderAction(
            keyCode = keyCode,
            wheelControlsEnabled = wheelControlsActive,
            isPagedMode = wheelPagedMode,
            isSheetMusic = wheelSheetMusic,
            isOverlayBlocked = wheelOverlayBlocked,
            wheelInverted = wheelInvertedActive,
        )
        if (action == WheelReaderAction.NONE) return super.onKeyMultiple(keyCode, repeatCount, event)
        if (action == WheelReaderAction.SCROLL_UP || action == WheelReaderAction.SCROLL_DOWN) {
            val steps = repeatCount.coerceIn(1, 4)
            repeat(steps) { wheelActions.tryEmit(action) }
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == LIGHT_KEYCODE_ROTARY_BUTTON_PRESS) {
            if (!wheelOverlayBlocked) {
                wheelActions.tryEmit(WheelReaderAction.BUTTON_UP)
            }
            return true
        }
        if (wheelModeActive &&
            (keyCode == LIGHT_KEYCODE_ROTARY_TURN_UP ||
                keyCode == LIGHT_KEYCODE_ROTARY_TURN_DOWN)
        ) {
            return true
        }
        val action = resolveWheelReaderAction(
            keyCode = keyCode,
            wheelControlsEnabled = wheelControlsActive,
            isPagedMode = wheelPagedMode,
            isSheetMusic = wheelSheetMusic,
            isOverlayBlocked = wheelOverlayBlocked,
            wheelInverted = wheelInvertedActive,
        )
        if (action == WheelReaderAction.NONE) return super.onKeyUp(keyCode, event)
        // Consume key-up so LightOS does not also trigger flashlight or brightness overlay
        return true
    }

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

    private val repository = GospelRepository.getInstance(
        dbProvider = {
            lightContext.buildDatabase(
                GospelDatabase::class.java,
                GospelRepository.DATABASE_NAME
            ) {
                addMigrations(*GospelDatabase.ALL_MIGRATIONS)
                fallbackToDestructiveMigration()
            }
        },
        assetStreamProvider = { path ->
            lightContext.readAsset(path).inputStream()
        },
        filesDir = lightContext.filesDir,
    )

    override val viewModelClass: Class<ReaderViewModel>
        get() = ReaderViewModel::class.java

    override fun createViewModel() = ReaderViewModel(contentId, initialScrollPermille, repository)

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val isForeground by isForegroundFlow.collectAsState()
        val chapter by viewModel.chapter.collectAsState()
        val chapterBookmarks by viewModel.chapterBookmarks.collectAsState()
        val chapterNotes by viewModel.chapterNotes.collectAsState()
        val heldWord by viewModel.heldWord.collectAsState()
        val isSelectingNoteWords by viewModel.isSelectingNoteWords.collectAsState()
        val selectedWordAnchors by viewModel.selectedWordAnchors.collectAsState()
        val composingNote by viewModel.composingNote.collectAsState()
        val pendingScrollRestore by viewModel.pendingScrollRestore.collectAsState()
        val fontSize by viewModel.fontSize.collectAsState()
        val pageMode by viewModel.pageMode.collectAsState()
        val paragraphMode by viewModel.paragraphMode.collectAsState()
        val wheelControlsEnabled by viewModel.wheelControlsEnabled.collectAsState()
        val wheelSensitivity by viewModel.wheelSensitivity.collectAsState()
        val wheelSpinAcceleration by viewModel.wheelSpinAcceleration.collectAsState()
        val wheelInverted by viewModel.wheelInverted.collectAsState()
        val bookmarkOnLeft by viewModel.bookmarkOnLeft.collectAsState()
        val dictOverrides by viewModel.dictOverrides.collectAsState()
        val globalEnglishDict by viewModel.globalEnglishDict.collectAsState()
        val isFullScreen by viewModel.isFullScreen.collectAsState()
        var showWheelMode by remember { mutableStateOf(false) }
        var wheelMenuIndex by remember { mutableIntStateOf(0) }
        var showFullScreenHud by remember { mutableStateOf(false) }
        var hudBattery by remember { mutableStateOf<BatteryStatus?>(null) }
        val availableLanguages by viewModel.availableLanguages.collectAsState()
        val currentLanguage by viewModel.currentLanguage.collectAsState()
        val availableBibleTranslations by viewModel.availableBibleTranslations.collectAsState()
        val activeBibleTranslation by viewModel.activeBibleTranslation.collectAsState()
        val studySession by viewModel.studySession.collectAsState()
        var showQuickJump by remember { mutableStateOf(false) }
        var quickJumpForNewScreen by remember { mutableStateOf(false) }
        var showStudyScreens by remember { mutableStateOf(false) }
        val isLoadingLanguage by viewModel.isLoadingLanguage.collectAsState()
        val languageNotice by viewModel.languageNotice.collectAsState()
        val lookupEnabled by viewModel.lookupEnabled.collectAsState()
        val isLookingUp by viewModel.isLookingUp.collectAsState()
        val lookupResult by viewModel.lookupResult.collectAsState()
        val isSheetMusicMode by viewModel.isSheetMusicMode.collectAsState()
        val sheetMusicPages by viewModel.sheetMusicPages.collectAsState()
        val isLoadingSheetMusic by viewModel.isLoadingSheetMusic.collectAsState()
        val sheetMusicError by viewModel.sheetMusicError.collectAsState()
        val sheetMusicPaperMode by viewModel.sheetMusicPaperMode.collectAsState()
        val isHymn = chapter?.type == ContentType.HYMN
        val isConferenceTalk = chapter?.type == ContentType.GENERAL_CONFERENCE
        val activeSheetMusic = isHymn && isSheetMusicMode
        val audioState by ConferenceAudioController.state.collectAsState()
        val isCurrentTalkAudioActive = isConferenceTalk && audioState.isVisible && audioState.activeTalkId == chapter?.id

        LaunchedEffect(isConferenceTalk, currentLanguage.code) {
            if (isConferenceTalk) {
                ConferenceAudioController.refreshSavedOfflineTalks(
                    filesDir = lightContext.filesDir,
                    langCode = currentLanguage.code,
                )
            }
        }
        val supportsParagraphMode = chapter?.let { ParagraphModeFormatter.supportsParagraphMode(it.type) } == true
        val useParagraphMode = paragraphMode && supportsParagraphMode
        val flowingParagraphs = remember(chapter?.id, chapter?.langCode, chapter?.verses, useParagraphMode) {
            val ch = chapter
            if (!useParagraphMode || ch == null) emptyList()
            else ParagraphModeFormatter.groupVerses(
                verses = ch.verses,
                type = ch.type,
                paragraphStartVerses = Bom1830ParagraphBreaks.getParagraphStartVerses(ch.id)
                    ?: BibleParagraphBreaks.getParagraphStartVerses(ch.id),
            )
        }
        val dictScope = remember(chapter?.id, chapter?.title) {
            val ch = chapter
            if (ch == null) {
                DictionaryScopeInfo(volumeScopeKey = "vol:general", volumeLabel = "Gospel Library")
            } else {
                val (bookName, _) = WordNoteUtils.deriveGospelBookAndChapter(ch)
                DictionaryScopeHelper.resolveScope(ch.id, bookDisplayName = bookName)
            }
        }
        var sheetViewMode by remember { mutableStateOf(SheetMusicViewMode.FIT) }
        var sheetZoomScale by remember(chapter?.id, activeSheetMusic) { mutableFloatStateOf(1.6f) }
        val sheetScrollState = rememberScrollState()
        val keyboardOptionsFlow = rememberKeyboardOptions()

        val savedNoteAnchors = remember(chapterNotes) {
            chapterNotes.flatMap { WordNoteUtils.decodeAnchors(it.anchorsEncoded) }
        }

        val textVariant = when (fontSize) {
            ReaderFontSize.COMPACT -> LightTextVariant.Detail
            ReaderFontSize.REGULAR -> LightTextVariant.Paragraph
            ReaderFontSize.LARGE -> LightTextVariant.Copy
        }

        val density = LocalDensity.current
        val textMeasurer = rememberTextMeasurer()
        val bodyStyle = readerScaledTextStyle(textVariant)
        val scrollState = rememberScrollState()
        val verseOffsets = remember(chapter?.id, chapter?.langCode, fontSize, useParagraphMode) { mutableMapOf<Int, Int>() }

        // Paged mode viewport measurement & pagination
        var pagedViewportSize by remember { mutableStateOf(IntSize.Zero) }
        var currentPageIdx by remember(chapter?.id, chapter?.langCode) { mutableIntStateOf(0) }
        var pinnedAnchor by remember(chapter?.id, chapter?.langCode) { mutableStateOf<GospelTextAnchor?>(null) }
        var pagedAnchorPermille by remember(chapter?.id, chapter?.langCode) { mutableIntStateOf(0) }

        val sidePadDp = 1.5f.gridUnitsAsDp()
        val sidePadPx = with(density) { sidePadDp.roundToPx() }
        val pagedVerticalPadPx = with(density) { (if (isFullScreen) 32.dp else 16.dp).roundToPx() }

        val pages = remember(
            pageMode,
            useParagraphMode,
            flowingParagraphs,
            chapter?.id,
            chapter?.langCode,
            chapter?.verses,
            bodyStyle,
            pagedViewportSize,
            isFullScreen,
        ) {
            val ch = chapter
            if (pageMode != ReaderPageMode.PAGED || ch == null || pagedViewportSize.width <= 0 || pagedViewportSize.height <= 0) {
                emptyList()
            } else if (useParagraphMode) {
                GospelReaderPaginator.paginateFlowingParagraphs(
                    paragraphs = flowingParagraphs,
                    textMeasurer = textMeasurer,
                    bodyStyle = bodyStyle,
                    viewportWidthPx = (pagedViewportSize.width - sidePadPx * 2).coerceAtLeast(100),
                    viewportHeightPx = (pagedViewportSize.height - pagedVerticalPadPx).coerceAtLeast(100),
                    density = density,
                )
            } else {
                GospelReaderPaginator.paginateVerses(
                    verses = ch.verses,
                    textMeasurer = textMeasurer,
                    bodyStyle = bodyStyle,
                    viewportWidthPx = (pagedViewportSize.width - sidePadPx * 2).coerceAtLeast(100),
                    viewportHeightPx = (pagedViewportSize.height - pagedVerticalPadPx).coerceAtLeast(100),
                    density = density,
                )
            }
        }

        // Keep paged reading position anchored to the exact (verse, charOffset) when pages recalculate
        // (e.g. Full Screen viewport resize or font size toggle) WITHOUT overwriting pinnedAnchor!
        LaunchedEffect(pages, pageMode, chapter?.id, pendingScrollRestore?.token) {
            if (pageMode != ReaderPageMode.PAGED) return@LaunchedEffect
            val pending = pendingScrollRestore
            if (pages.isEmpty()) {
                if (pending != null) {
                    pagedAnchorPermille = pending.permille
                }
                return@LaunchedEffect
            }
            val resolved = if (pending != null) {
                val mapped = GospelReaderPaginator.pageIndexForPermille(pages, pending.permille)
                pinnedAnchor = pages[mapped].startAnchor()
                pagedAnchorPermille = pages[mapped].permilleStart
                viewModel.consumePendingScrollRestore()
                mapped
            } else {
                val anchor = pinnedAnchor
                if (anchor != null) {
                    GospelReaderPaginator.pageIndexForAnchor(pages, anchor)
                } else {
                    val mapped = GospelReaderPaginator.pageIndexForPermille(pages, pagedAnchorPermille)
                    pinnedAnchor = pages[mapped].startAnchor()
                    mapped
                }
            }
            val clampedIdx = resolved.coerceIn(0, pages.lastIndex)
            currentPageIdx = clampedIdx
            chapter?.id?.let { id ->
                viewModel.onScrollPositionChanged(id, pages[clampedIdx].permilleStart)
            }
        }

        fun readCurrentPermille(): Int {
            return if (pageMode == ReaderPageMode.PAGED) {
                pages.getOrNull(currentPageIdx)?.permilleStart ?: pagedAnchorPermille
            } else {
                val maxVal = scrollState.maxValue
                if (maxVal > 0) {
                    ((scrollState.value.toLong() * 1000L) / maxVal.toLong()).toInt().coerceIn(0, 1000)
                } else {
                    0
                }
            }
        }

        var normalViewportHeightPx by remember { mutableIntStateOf(0) }
        var fullViewportHeightPx by remember { mutableIntStateOf(0) }
        LaunchedEffect(pagedViewportSize.height, isFullScreen) {
            if (pagedViewportSize.height > 0) {
                if (isFullScreen) fullViewportHeightPx = pagedViewportSize.height
                else normalViewportHeightPx = pagedViewportSize.height
            }
        }
        val defaultChromeDeltaPx = with(density) { 128.dp.roundToPx() }
        val chromeDeltaPx = if (fullViewportHeightPx > normalViewportHeightPx && normalViewportHeightPx > 0) {
            fullViewportHeightPx - normalViewportHeightPx
        } else {
            defaultChromeDeltaPx
        }

        val matchedBookmark by remember(
            scrollState,
            chapterBookmarks,
            pageMode,
            currentPageIdx,
            pages,
            isFullScreen,
            chromeDeltaPx,
            chapter?.verses,
        ) {
            derivedStateOf {
                val curPage = pages.getOrNull(currentPageIdx)
                val pageStart = curPage?.permilleStart ?: pagedAnchorPermille
                val pageEnd = pages.getOrNull(currentPageIdx + 1)?.permilleStart ?: 1000
                val isLastPage = pages.isEmpty() || currentPageIdx >= pages.lastIndex
                val pageVerses = curPage?.slices?.flatMap { slice ->
                    val flowNums = slice.flowingParagraph?.verseNumbers.orEmpty()
                    if (flowNums.isNotEmpty()) flowNums else listOfNotNull(slice.verseNumber)
                }?.toSet().orEmpty()
                val topVerses = if (pageMode == ReaderPageMode.SCROLL && chapter != null) {
                    val scrollY = scrollState.value
                    verseOffsets.entries
                        .filter { it.value in (scrollY - 60)..(scrollY + 140) }
                        .mapNotNull { chapter?.verses?.getOrNull(it.key)?.number }
                        .toSet()
                } else {
                    emptySet()
                }
                findMatchingGospelBookmark(
                    bookmarks = chapterBookmarks,
                    isPagedMode = pageMode == ReaderPageMode.PAGED,
                    pagePermilleStart = pageStart,
                    pagePermilleEnd = pageEnd,
                    isLastPage = isLastPage,
                    pageVerseNumbers = pageVerses,
                    scrollPx = scrollState.value,
                    maxScrollPx = scrollState.maxValue,
                    isFullScreen = isFullScreen,
                    chromeDeltaPx = chromeDeltaPx,
                    topVisibleVerseNumbers = topVerses,
                )
            }
        }
        val isBookmarked = matchedBookmark != null

        // Restore target scroll position in Scroll mode (Paged mode restores via the dedicated
        // paginated LaunchedEffect above so pendingScrollRestore is only consumed once).
        LaunchedEffect(pendingScrollRestore, chapter?.id, chapter?.langCode, fontSize, pageMode) {
            if (pageMode == ReaderPageMode.PAGED) return@LaunchedEffect
            val pending = pendingScrollRestore ?: return@LaunchedEffect
            if (chapter == null) return@LaunchedEffect
            val targetPermille = pending.permille
            val exactPx = pending.exactPx
            run {
                if (exactPx != null && exactPx > 0) {
                    withFrameNanos { }
                    val maxVal = withTimeoutOrNull(1200L) {
                        snapshotFlow { scrollState.maxValue }.first { it >= exactPx }
                    } ?: withTimeoutOrNull(400L) {
                        snapshotFlow { scrollState.maxValue }.first { it > 0 }
                    } ?: scrollState.maxValue
                    val targetPx = exactPx.coerceIn(0, maxVal)
                    scrollState.scrollTo(targetPx)
                    withFrameNanos { }
                    if (scrollState.value != targetPx && scrollState.maxValue > 0) {
                        scrollState.scrollTo(exactPx.coerceIn(0, scrollState.maxValue))
                    }
                } else if (targetPermille <= 0) {
                    scrollState.scrollTo(0)
                    withFrameNanos { }
                    if (scrollState.value != 0) {
                        scrollState.scrollTo(0)
                    }
                } else {
                    withFrameNanos { }
                    val maxVal = withTimeoutOrNull(1200L) {
                        snapshotFlow { scrollState.maxValue }.first { it > 0 }
                    } ?: scrollState.maxValue
                    val targetPx = if (maxVal > 0) {
                        ((targetPermille.toLong() * maxVal.toLong()) / 1000L).toInt().coerceIn(0, maxVal)
                    } else {
                        0
                    }
                    scrollState.scrollTo(targetPx)
                    withFrameNanos { }
                    if (scrollState.value != targetPx && scrollState.maxValue > 0) {
                        val settledPx = ((targetPermille.toLong() * scrollState.maxValue.toLong()) / 1000L)
                            .toInt()
                            .coerceIn(0, scrollState.maxValue)
                        scrollState.scrollTo(settledPx)
                    }
                }
                viewModel.consumePendingScrollRestore()
            }
        }

        // Track scroll position for Continue Reading, note return, and flip-back memory (Scroll mode)
        LaunchedEffect(scrollState, chapter?.id, pageMode) {
            if (pageMode != ReaderPageMode.SCROLL) return@LaunchedEffect
            val renderedChapterId = chapter?.id ?: return@LaunchedEffect
            snapshotFlow {
                val maxVal = scrollState.maxValue
                if (maxVal > 0) {
                    val permille = ((scrollState.value.toLong() * 1000L) / maxVal.toLong()).toInt().coerceIn(0, 1000)
                    permille to scrollState.value
                } else {
                    null
                }
            }
                .filterNotNull()
                .distinctUntilChanged()
                .collect { (permille, scrollPx) ->
                    viewModel.onScrollPositionChanged(renderedChapterId, permille, scrollPx)
                }
        }

        fun goNextPageOrChapter() {
            val ch = chapter ?: return
            if (pageMode == ReaderPageMode.PAGED && pages.isNotEmpty() && currentPageIdx < pages.lastIndex) {
                val nextIdx = currentPageIdx + 1
                currentPageIdx = nextIdx
                pinnedAnchor = pages[nextIdx].startAnchor()
                pagedAnchorPermille = pages[nextIdx].permilleStart
                viewModel.onScrollPositionChanged(ch.id, pages[nextIdx].permilleStart)
            } else {
                ch.nextId?.let { viewModel.loadContent(it, explicitScrollPermille = 0) }
            }
        }

        fun goPrevPageOrChapter() {
            val ch = chapter ?: return
            if (pageMode == ReaderPageMode.PAGED && pages.isNotEmpty() && currentPageIdx > 0) {
                val prevIdx = currentPageIdx - 1
                currentPageIdx = prevIdx
                pinnedAnchor = pages[prevIdx].startAnchor()
                pagedAnchorPermille = pages[prevIdx].permilleStart
                viewModel.onScrollPositionChanged(ch.id, pages[prevIdx].permilleStart)
            } else if (ch.prevId != null) {
                val target = if (pageMode == ReaderPageMode.PAGED) 1000 else null
                viewModel.loadContent(ch.prevId, explicitScrollPermille = target)
            } else {
                goBack()
            }
        }

        val contentColor = LightThemeTokens.colors.content
        val bookmarkPainter = rememberVectorPainter(
            remember(isBookmarked, contentColor) {
                if (isBookmarked) {
                    createBookmarkFilledVector(contentColor)
                } else {
                    createBookmarkOutlineVector(contentColor)
                }
            }
        )

        val haptics = LocalHapticFeedback.current
        val isBibleChapter = chapter?.id?.let { BibleTranslationService.isBibleContentId(it) } == true
        val showBibleTranslationToggle = isBibleChapter && availableBibleTranslations.size > 1
        val showLanguageToggle = availableLanguages.size > 1
        val showCustomTitleRow = showBibleTranslationToggle || showLanguageToggle
        val isNavOverlayOpen = showQuickJump || showStudyScreens
        val isOverlayOpen = heldWord != null || isLookingUp || lookupResult != null

        val sessionWheelMode by WheelModeSession.active.collectAsState()

        fun goNextPageInChapterOnly() {
            val ch = chapter ?: return
            if (pageMode == ReaderPageMode.PAGED && pages.isNotEmpty() && currentPageIdx < pages.lastIndex) {
                val nextIdx = currentPageIdx + 1
                currentPageIdx = nextIdx
                pinnedAnchor = pages[nextIdx].startAnchor()
                pagedAnchorPermille = pages[nextIdx].permilleStart
                viewModel.onScrollPositionChanged(ch.id, pages[nextIdx].permilleStart)
            }
        }

        fun goPrevPageInChapterOnly() {
            val ch = chapter ?: return
            if (pageMode == ReaderPageMode.PAGED && pages.isNotEmpty() && currentPageIdx > 0) {
                val prevIdx = currentPageIdx - 1
                currentPageIdx = prevIdx
                pinnedAnchor = pages[prevIdx].startAnchor()
                pagedAnchorPermille = pages[prevIdx].permilleStart
                viewModel.onScrollPositionChanged(ch.id, pages[prevIdx].permilleStart)
            }
        }

        // Sync live reader mode flags for synchronous hardware wheel routing.
        // Keep wheel enabled during isSelectingNoteWords so users can scroll or turn pages while underlining.
        wheelControlsActive = wheelControlsEnabled || sessionWheelMode
        wheelPagedMode = pageMode == ReaderPageMode.PAGED
        wheelSheetMusic = activeSheetMusic
        wheelOverlayBlocked = isOverlayOpen || isNavOverlayOpen || composingNote != null
        wheelModeActive = showWheelMode
        wheelInvertedActive = wheelInverted

        LaunchedEffect(isFullScreen, isOverlayOpen, isNavOverlayOpen, isSelectingNoteWords) {
            if (!isFullScreen || isOverlayOpen || isNavOverlayOpen || isSelectingNoteWords) {
                showFullScreenHud = false
            }
        }

        LaunchedEffect(showFullScreenHud) {
            if (showFullScreenHud) {
                hudBattery = withContext(Dispatchers.IO) { BatteryStatusReader.readNow() }
            }
        }

        val wheelScrollStepPx = with(density) { wheelSensitivity.stepDp.dp.toPx() }
        val latestWheelScrollStepPx by rememberUpdatedState(wheelScrollStepPx)
        val latestWheelSpinAccel by rememberUpdatedState(wheelSpinAcceleration)
        val wheelPageCallbacks = remember { WheelPageCallbacks() }
        wheelPageCallbacks.goNext = {
            if (isSelectingNoteWords) {
                goNextPageInChapterOnly()
            } else if (activeSheetMusic) {
                chapter?.nextId?.let { viewModel.loadContent(it, explicitScrollPermille = 0) }
            } else {
                goNextPageOrChapter()
            }
        }
        wheelPageCallbacks.goPrev = {
            if (isSelectingNoteWords) {
                goPrevPageInChapterOnly()
            } else if (activeSheetMusic) {
                chapter?.prevId?.let { viewModel.loadContent(it, explicitScrollPermille = 0) }
            } else {
                goPrevPageOrChapter()
            }
        }

        val wheelMenuItems = remember(
            chapter?.id,
            chapter?.nextId,
            chapter?.prevId,
            isConferenceTalk,
            isCurrentTalkAudioActive,
            audioState.isPlaying,
            matchedBookmark,
            pageMode,
            paragraphMode,
            supportsParagraphMode,
            currentPageIdx,
            isFullScreen,
            fontSize,
            wheelSensitivity,
            wheelSpinAcceleration,
            wheelInverted,
            studySession.screens.size,
        ) {
            buildList {
                add(WheelDialItem("quick_jump", "Quick Jump", trailing = "▾"))
                add(
                    WheelDialItem(
                        id = "study_screens",
                        title = "Study Screens",
                        trailing = "${studySession.screens.size.coerceAtLeast(1)}/5",
                    )
                )
                if (isConferenceTalk) {
                    val playingThis = isCurrentTalkAudioActive && audioState.isPlaying
                    add(
                        WheelDialItem(
                            id = "listen",
                            title = if (playingThis) "Pause Talk Audio" else "Listen to Talk",
                            trailing = if (playingThis) "Pause" else "Play",
                        )
                    )
                }
                if (pageMode == ReaderPageMode.PAGED && currentPageIdx > 0) {
                    add(WheelDialItem("prev_page", "Previous Page", trailing = "‹"))
                }
                if (chapter?.nextId != null) {
                    add(WheelDialItem("next_ch", "Next Chapter", trailing = "›"))
                }
                if (chapter?.prevId != null) {
                    add(WheelDialItem("prev_ch", "Previous Chapter", trailing = "‹"))
                }
                add(
                    WheelDialItem(
                        id = "bookmark",
                        title = if (matchedBookmark != null) "Remove Bookmark" else "Add Bookmark",
                        trailing = if (matchedBookmark != null) "Saved" else "Save",
                    )
                )
                add(
                    WheelDialItem(
                        id = "mode",
                        title = "Reading Mode",
                        trailing = pageMode.chipLabel,
                    )
                )
                if (supportsParagraphMode) {
                    add(
                        WheelDialItem(
                            id = "paragraph",
                            title = "Paragraph Mode",
                            trailing = if (paragraphMode) "ON" else "OFF",
                        )
                    )
                }
                add(
                    WheelDialItem(
                        id = "fullscreen",
                        title = if (isFullScreen) "Exit Full-Screen" else "Full-Screen",
                        trailing = if (isFullScreen) "ON" else "OFF",
                    )
                )
                add(
                    WheelDialItem(
                        id = "sensitivity",
                        title = "Wheel Sensitivity",
                        trailing = wheelSensitivity.label,
                    )
                )
                add(
                    WheelDialItem(
                        id = "accel",
                        title = "Spin-to-Fly Speedup",
                        trailing = if (wheelSpinAcceleration) "ON" else "OFF",
                    )
                )
                add(
                    WheelDialItem(
                        id = "invert_wheel",
                        title = "Invert Wheel",
                        trailing = if (wheelInverted) "ON" else "OFF",
                    )
                )
                add(
                    WheelDialItem(
                        id = "font",
                        title = "Text Size",
                        trailing = fontSize.displayLabel,
                    )
                )
                add(WheelDialItem("library", "Back to Library", trailing = "‹"))
            }
        }

        val activateReaderWheelItem: (WheelDialItem) -> Unit = { item ->
            when (item.id) {
                "quick_jump" -> {
                    showWheelMode = false
                    quickJumpForNewScreen = false
                    showQuickJump = true
                }
                "study_screens" -> {
                    showWheelMode = false
                    showStudyScreens = true
                }
                "prev_page" -> {
                    showWheelMode = false
                    goPrevPageOrChapter()
                }
                "next_ch" -> {
                    showWheelMode = false
                    chapter?.nextId?.let { viewModel.loadContent(it, explicitScrollPermille = 0) }
                }
                "prev_ch" -> {
                    showWheelMode = false
                    chapter?.prevId?.let { viewModel.loadContent(it, explicitScrollPermille = 0) }
                }
                "bookmark" -> {
                    val cur = chapter
                    if (cur != null) {
                        val existing = matchedBookmark
                        if (pageMode == ReaderPageMode.PAGED) {
                            val curPage = pages.getOrNull(currentPageIdx)
                            viewModel.toggleBookmark(
                                scrollPermille = readCurrentPermille(),
                                visibleVerseNumber = curPage?.firstVerseNumber,
                                visibleSnippet = curPage?.previewSnippet,
                                existingMatch = existing,
                            )
                        } else {
                            val visibleIdx = verseOffsets.entries
                                .filter { it.value <= scrollState.value + 60 }
                                .maxByOrNull { it.value }
                                ?.key
                                ?: 0
                            val visibleVerse = cur.verses.getOrNull(visibleIdx)
                            viewModel.toggleBookmark(
                                scrollPermille = readCurrentPermille(),
                                visibleVerseNumber = visibleVerse?.number,
                                visibleSnippet = visibleVerse?.text,
                                existingMatch = existing,
                            )
                        }
                    }
                }
                "mode" -> viewModel.togglePageMode(readCurrentPermille())
                "paragraph" -> viewModel.toggleParagraphMode(readCurrentPermille())
                "fullscreen" -> viewModel.toggleFullScreen()
                "sensitivity" -> viewModel.cycleWheelSensitivity()
                "accel" -> viewModel.toggleWheelSpinAcceleration()
                "invert_wheel" -> viewModel.toggleWheelInverted()
                "font" -> viewModel.cycleFontSize(readCurrentPermille())
                "listen" -> {
                    showWheelMode = false
                    viewModel.playOrToggleConferenceAudio(lightAudio, lightContext.filesDir)
                }
                "library" -> {
                    showWheelMode = false
                    goBack()
                }
            }
        }

        val latestShowWheelMode by rememberUpdatedState(showWheelMode)
        val latestWheelMenuItems by rememberUpdatedState(wheelMenuItems)
        val latestActivateWheelItem by rememberUpdatedState(activateReaderWheelItem)
        val latestWheelControlsEnabled by rememberUpdatedState(wheelControlsEnabled || sessionWheelMode)
        val latestActiveSheetMusic by rememberUpdatedState(activeSheetMusic)
        val multiClickClassifier = remember { WheelMultiClickClassifier() }
        val smoothWheelScroller = remember { SmoothWheelScrollEngine() }
        var pendingWheelClickJob by remember { mutableStateOf<Job?>(null) }
        var wheelHoldJob by remember { mutableStateOf<Job?>(null) }
        var wheelHoldConsumed by remember { mutableStateOf(false) }
        var smoothScrollJob by remember { mutableStateOf<Job?>(null) }

        LaunchedEffect(pageMode, activeSheetMusic, wheelControlsEnabled, chapter?.id) {
            pendingWheelClickJob?.cancel()
            pendingWheelClickJob = null
            wheelHoldJob?.cancel()
            wheelHoldJob = null
            wheelHoldConsumed = false
            multiClickClassifier.reset()
            smoothScrollJob?.cancel()
            smoothScrollJob = null
            smoothWheelScroller.reset()
        }

        LaunchedEffect(Unit) {
            val wheelScope = this
            wheelActions.collect { action ->
                when (action) {
                    WheelReaderAction.NEXT_PAGE -> {
                        wheelHoldJob?.cancel()
                        wheelHoldConsumed = false
                        wheelHoldJob = wheelScope.launch {
                            delay(550L)
                            wheelHoldConsumed = true
                            pendingWheelClickJob?.cancel()
                            pendingWheelClickJob = null
                            multiClickClassifier.reset()
                            smoothScrollJob?.cancel()
                            smoothScrollJob = null
                            smoothWheelScroller.reset()
                            wheelMenuIndex = 0
                            showWheelMode = !latestShowWheelMode
                        }
                    }
                    WheelReaderAction.BUTTON_UP -> {
                        wheelHoldJob?.cancel()
                        wheelHoldJob = null
                        if (wheelHoldConsumed) {
                            wheelHoldConsumed = false
                        } else {
                            val nowMs = android.os.SystemClock.uptimeMillis()
                            when (val decision = multiClickClassifier.onPress(nowMs)) {
                                is WheelPressDecision.ScheduleSingle -> {
                                    pendingWheelClickJob?.cancel()
                                    pendingWheelClickJob = wheelScope.launch {
                                        delay(WHEEL_CLICK_WINDOW_MS)
                                        if (multiClickClassifier.commitPending(decision.pressedAtMs, 1)) {
                                            if (latestShowWheelMode) {
                                                val items = latestWheelMenuItems
                                                if (items.isNotEmpty()) {
                                                    latestActivateWheelItem(items[wheelMenuIndex.coerceIn(0, items.lastIndex)])
                                                }
                                            } else if (latestWheelControlsEnabled) {
                                                smoothScrollJob?.cancel()
                                                smoothScrollJob = null
                                                smoothWheelScroller.reset()
                                                wheelPageCallbacks.goNext()
                                            }
                                        }
                                    }
                                }
                                is WheelPressDecision.ScheduleDouble,
                                WheelPressDecision.TriggerDoubleNow,
                                WheelPressDecision.TriggerTripleNow -> {
                                    pendingWheelClickJob?.cancel()
                                    pendingWheelClickJob = null
                                    multiClickClassifier.reset()
                                    smoothScrollJob?.cancel()
                                    smoothScrollJob = null
                                    smoothWheelScroller.reset()
                                    if (latestShowWheelMode) {
                                        showWheelMode = false
                                    } else if (latestWheelControlsEnabled) {
                                        wheelPageCallbacks.goPrev()
                                    }
                                }
                            }
                        }
                    }
                    WheelReaderAction.SCROLL_UP,
                    WheelReaderAction.SCROLL_DOWN -> {
                        val direction = if (action == WheelReaderAction.SCROLL_DOWN) 1 else -1
                        if (latestShowWheelMode) {
                            val size = latestWheelMenuItems.size
                            if (size > 0) {
                                wheelMenuIndex = (wheelMenuIndex + direction).coerceIn(0, size - 1)
                            }
                        } else {
                            val target = if (latestActiveSheetMusic) sheetScrollState else scrollState
                            val needsGlide = smoothWheelScroller.onPulse(
                                direction = direction,
                                nowMs = android.os.SystemClock.uptimeMillis(),
                                actualScrollPx = target.value.toFloat(),
                                maxScrollPx = target.maxValue.toFloat(),
                                baseStepPx = latestWheelScrollStepPx,
                                isGliding = smoothScrollJob?.isActive == true,
                                accelerationEnabled = latestWheelSpinAccel,
                            )
                            if (needsGlide && smoothScrollJob?.isActive != true) {
                                smoothScrollJob = wheelScope.launch {
                                    target.scroll(MutatePriority.Default) {
                                        var lastFrameNanos = 0L
                                        while (true) {
                                            val frameNanos = withFrameNanos { it }
                                            val dtSec = if (lastFrameNanos == 0L) {
                                                1f / 60f
                                            } else {
                                                ((frameNanos - lastFrameNanos) / 1_000_000_000f)
                                                    .coerceIn(0.001f, 0.05f)
                                            }
                                            lastFrameNanos = frameNanos
                                            val step = smoothWheelScroller.stepFrame(
                                                dtSec = dtSec,
                                                maxScrollPx = target.maxValue.toFloat(),
                                            )
                                            val desiredInt = smoothWheelScroller.currentPx.roundToInt()
                                                .coerceIn(0, target.maxValue)
                                            val intDelta = desiredInt - target.value
                                            if (intDelta != 0) {
                                                val atTop = intDelta < 0 && target.value <= 0
                                                val atBottom = intDelta > 0 && target.value >= target.maxValue
                                                if (atTop || atBottom) {
                                                    smoothWheelScroller.syncTo(target.value.toFloat())
                                                    break
                                                }
                                                scrollBy(intDelta.toFloat())
                                            } else if (abs(step) > 0.01f &&
                                                ((step < 0f && target.value <= 0) || (step > 0f && target.value >= target.maxValue))
                                            ) {
                                                smoothWheelScroller.syncTo(target.value.toFloat())
                                                break
                                            }
                                            if (smoothWheelScroller.isSettled) break
                                        }
                                    }
                                }
                            }
                        }
                    }
                    WheelReaderAction.NONE -> Unit
                }
            }
        }

        val toggleCurrentBookmark: () -> Unit = {
            val currentChapter = chapter
            if (currentChapter != null) {
                val existing = matchedBookmark
                if (pageMode == ReaderPageMode.PAGED) {
                    val curPage = pages.getOrNull(currentPageIdx)
                    viewModel.toggleBookmark(
                        scrollPermille = readCurrentPermille(),
                        visibleVerseNumber = curPage?.firstVerseNumber,
                        visibleSnippet = curPage?.previewSnippet,
                        existingMatch = existing,
                    )
                } else {
                    val visibleIdx = verseOffsets.entries
                        .filter { it.value <= scrollState.value + 60 }
                        .maxByOrNull { it.value }
                        ?.key
                        ?: verseOffsets.entries
                            .minByOrNull { abs(it.value - scrollState.value) }
                            ?.key
                        ?: 0
                    val visibleVerse = currentChapter.verses.getOrNull(visibleIdx)
                    viewModel.toggleBookmark(
                        scrollPermille = readCurrentPermille(),
                        visibleVerseNumber = visibleVerse?.number,
                        visibleSnippet = visibleVerse?.text,
                        existingMatch = existing,
                    )
                }
            }
        }

        val onFullScreenSingleTap: () -> Unit = {
            if (isFullScreen && !isOverlayOpen && !isSelectingNoteWords) {
                showFullScreenHud = !showFullScreenHud
            }
        }

        LightTheme(colors = themeColors) {

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .readerHorizontalSwipes(
                        enabled = !isOverlayOpen && !isNavOverlayOpen && composingNote == null &&
                            (!activeSheetMusic || sheetViewMode != SheetMusicViewMode.PAN || sheetZoomScale <= 1.02f),
                        onEdgeSwipeBack = {
                            if (isSelectingNoteWords) {
                                if (pageMode == ReaderPageMode.PAGED && currentPageIdx > 0) {
                                    goPrevPageInChapterOnly()
                                } else {
                                    viewModel.cancelNoteWordSelection()
                                }
                            } else {
                                goBack()
                            }
                        },
                        onSwipeRight = {
                            if (isSelectingNoteWords) {
                                goPrevPageInChapterOnly()
                            } else if (activeSheetMusic) {
                                chapter?.prevId?.let { viewModel.loadContent(it, explicitScrollPermille = 0) }
                            } else {
                                goPrevPageOrChapter()
                            }
                        },
                        onSwipeLeft = {
                            if (isSelectingNoteWords) {
                                goNextPageInChapterOnly()
                            } else if (activeSheetMusic) {
                                chapter?.nextId?.let { viewModel.loadContent(it, explicitScrollPermille = 0) }
                            } else {
                                goNextPageOrChapter()
                            }
                        },
                    )
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (isSelectingNoteWords) {
                        val selectedCount = selectedWordAnchors.size
                        LightTopBar(
                            leftButton = LightBarButton.Text(
                                text = "Cancel",
                                onClick = { viewModel.cancelNoteWordSelection() },
                            ),
                            center = LightTopBarCenter.Text(
                                text = if (selectedCount > 0) "Where? ($selectedCount)" else "Where?",
                            ),
                            rightButton = LightBarButton.Text(
                                text = "Done",
                                onClick = {
                                    if (selectedWordAnchors.isNotEmpty()) {
                                        viewModel.finishNoteWordSelection()
                                    }
                                },
                            ),
                            modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp()),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = sidePadDp, end = sidePadDp, top = 2.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LightText(
                                text = when {
                                    pageMode == ReaderPageMode.PAGED && pages.size > 1 && selectedCount > 0 ->
                                        "Tap words or turn pages, then tap Done"
                                    pageMode == ReaderPageMode.PAGED && pages.size > 1 ->
                                        "Tap words to underline · swipe or Prev/Next to turn pages"
                                    selectedCount > 0 ->
                                        "Tap words to underline or remove, then tap Done"
                                    else ->
                                        "Tap at least one word to underline"
                                },
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HorizontalDivider(
                            color = LightThemeTokens.colors.content.copy(alpha = 0.2f),
                            thickness = 1.dp,
                        )
                    } else if (!isFullScreen) {
                        // Top Bar with Left/Right Bookmark placement & optional Bible Translation / Language badges
                        GospelReaderTopBar(
                            bookmarkPainter = bookmarkPainter,
                            isBookmarked = isBookmarked,
                            onToggleBookmark = toggleCurrentBookmark,
                            onLeftAction = { goBack() },
                            isForeground = isForeground,
                            bookmarkOnLeft = bookmarkOnLeft,
                            modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp()),
                        ) {
                            if (showCustomTitleRow) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    if (showBibleTranslationToggle) {
                                        val isEnglishActive = currentLanguage == GospelLanguage.ENG
                                        Box(
                                            modifier = Modifier
                                                .border(
                                                    width = 1.dp,
                                                    color = LightThemeTokens.colors.content.copy(
                                                        alpha = if (isEnglishActive) 0.85f else 0.45f
                                                    ),
                                                    shape = RoundedCornerShape(4.dp)
                                                )
                                                .lightClickable { viewModel.cycleBibleTranslation() }
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            LightText(
                                                text = activeBibleTranslation.shortBadge,
                                                variant = LightTextVariant.Detail,
                                                lighten = !isEnglishActive,
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    LightText(
                                        text = "${chapter?.title ?: "Reader"} ▾",
                                        variant = LightTextVariant.Fine,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .lightClickable {
                                                quickJumpForNewScreen = false
                                                showQuickJump = true
                                            }
                                    )
                                    if (showLanguageToggle) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .border(
                                                    width = 1.dp,
                                                    color = LightThemeTokens.colors.content.copy(alpha = 0.85f),
                                                    shape = RoundedCornerShape(4.dp)
                                                )
                                                .lightClickable { viewModel.cycleLanguage() }
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            LightText(
                                                text = currentLanguage.shortBadge,
                                                variant = LightTextVariant.Detail
                                            )
                                        }
                                    }
                                }
                            } else {
                                LightText(
                                    text = "${chapter?.title ?: "Reader"} ▾",
                                    variant = LightTextVariant.Fine,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.lightClickable {
                                        quickJumpForNewScreen = false
                                        showQuickJump = true
                                    }
                                )
                            }
                        }

                        // Secondary Sub-header: fixed single-line height so paged viewport never oscillates
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36f.designVerticalPxToDp())
                                .padding(horizontal = sidePadDp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val subText = when {
                                activeSheetMusic -> when (sheetViewMode) {
                                    SheetMusicViewMode.PAN -> "Pinch & drag • 2× full"
                                    SheetMusicViewMode.FIT -> "Pinch/tap zoom • 2× full"
                                    SheetMusicViewMode.REFLOW_2X,
                                    SheetMusicViewMode.REFLOW_3X -> "Reflow scroll • 2× full"
                                }
                                isLoadingLanguage -> "Loading ${currentLanguage.nativeName}..."
                                pageMode == ReaderPageMode.PAGED && pages.isNotEmpty() -> {
                                    val baseSub = chapter?.subtitle?.takeIf { it.isNotBlank() }
                                    val pageTag = "P. ${currentPageIdx + 1}/${pages.size}"
                                    if (baseSub != null) "$pageTag • $baseSub" else pageTag
                                }
                                !chapter?.subtitle.isNullOrBlank() -> chapter?.subtitle
                                lookupEnabled -> "Hold word to define or note • 2× full"
                                else -> "Hold word to add note • 2× tap full"
                            }
                            LightText(
                                text = subText.orEmpty(),
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )

                            if (activeSheetMusic) {
                                Box(
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .border(
                                            width = 1.dp,
                                            color = LightThemeTokens.colors.content.copy(alpha = 0.65f),
                                            shape = RoundedCornerShape(4.dp)
                                        )
                                        .lightClickable { viewModel.toggleSheetMusicMode() }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    LightText(
                                        text = "Lyrics",
                                        variant = LightTextVariant.Detail
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .border(
                                            width = 1.dp,
                                            color = LightThemeTokens.colors.content.copy(alpha = 0.45f),
                                            shape = RoundedCornerShape(4.dp)
                                        )
                                        .lightClickable { viewModel.toggleSheetMusicPaperMode() }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    LightText(
                                        text = if (sheetMusicPaperMode) "Dark" else "Paper",
                                        variant = LightTextVariant.Detail
                                    )
                                }

                                val isPanActive = sheetViewMode == SheetMusicViewMode.PAN
                                val zoomLabel = if (isPanActive) {
                                    if (sheetZoomScale > 1.05f) {
                                        String.format(java.util.Locale.US, "%.1f×", sheetZoomScale)
                                    } else {
                                        "1×"
                                    }
                                } else {
                                    sheetViewMode.label
                                }
                                val isReflowActive = sheetViewMode.isReflow
                                Box(
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .background(
                                            color = if (isReflowActive) {
                                                LightThemeTokens.colors.content
                                            } else {
                                                Color.Transparent
                                            },
                                            shape = RoundedCornerShape(4.dp),
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = LightThemeTokens.colors.content.copy(
                                                alpha = if (isReflowActive) 0.9f else 0.45f
                                            ),
                                            shape = RoundedCornerShape(4.dp)
                                        )
                                        .lightClickable {
                                            if (isPanActive) {
                                                sheetZoomScale = when {
                                                    sheetZoomScale < 1.35f -> 1.6f
                                                    sheetZoomScale < 2.15f -> 2.4f
                                                    else -> 1.0f
                                                }
                                            } else {
                                                sheetViewMode = when (sheetViewMode) {
                                                    SheetMusicViewMode.FIT -> SheetMusicViewMode.REFLOW_2X
                                                    SheetMusicViewMode.REFLOW_2X -> SheetMusicViewMode.REFLOW_3X
                                                    SheetMusicViewMode.REFLOW_3X -> SheetMusicViewMode.FIT
                                                    SheetMusicViewMode.PAN -> SheetMusicViewMode.FIT
                                                }
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    LightText(
                                        text = zoomLabel,
                                        variant = LightTextVariant.Detail,
                                        color = if (isReflowActive) {
                                            LightThemeTokens.colors.background
                                        } else {
                                            LightThemeTokens.colors.content
                                        },
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .background(
                                            color = if (isPanActive) {
                                                LightThemeTokens.colors.content
                                            } else {
                                                Color.Transparent
                                            },
                                            shape = RoundedCornerShape(4.dp),
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = LightThemeTokens.colors.content.copy(
                                                alpha = if (isPanActive) 0.9f else 0.45f
                                            ),
                                            shape = RoundedCornerShape(4.dp)
                                        )
                                        .lightClickable {
                                            if (isPanActive) {
                                                sheetViewMode = SheetMusicViewMode.REFLOW_2X
                                            } else {
                                                if (sheetZoomScale < 1.15f) {
                                                    sheetZoomScale = 1.6f
                                                }
                                                sheetViewMode = SheetMusicViewMode.PAN
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    LightText(
                                        text = "Pan",
                                        variant = LightTextVariant.Detail,
                                        color = if (isPanActive) {
                                            LightThemeTokens.colors.background
                                        } else {
                                            LightThemeTokens.colors.content
                                        },
                                    )
                                }
                            } else {
                                if (isHymn) {
                                    Box(
                                        modifier = Modifier
                                            .padding(start = 8.dp)
                                            .border(
                                                width = 1.dp,
                                                color = LightThemeTokens.colors.content.copy(alpha = 0.7f),
                                                shape = RoundedCornerShape(4.dp)
                                            )
                                            .lightClickable { viewModel.toggleSheetMusicMode() }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        LightText(
                                            text = "Music",
                                            variant = LightTextVariant.Detail
                                        )
                                    }
                                }

                                if (isConferenceTalk) {
                                    val listenLabel = when {
                                        isCurrentTalkAudioActive && audioState.isPlaying -> "Playing"
                                        isCurrentTalkAudioActive && audioState.isBuffering -> "Loading"
                                        isCurrentTalkAudioActive -> "Paused"
                                        else -> "Listen"
                                    }
                                    Box(
                                        modifier = Modifier
                                            .padding(start = 6.dp)
                                            .background(
                                                color = if (isCurrentTalkAudioActive) {
                                                    LightThemeTokens.colors.content
                                                } else {
                                                    Color.Transparent
                                                },
                                                shape = RoundedCornerShape(4.dp),
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = LightThemeTokens.colors.content.copy(
                                                    alpha = if (isCurrentTalkAudioActive) 0.95f else 0.7f
                                                ),
                                                shape = RoundedCornerShape(4.dp)
                                            )
                                            .lightClickable {
                                                viewModel.playOrToggleConferenceAudio(lightAudio, lightContext.filesDir)
                                            }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        LightText(
                                            text = listenLabel,
                                            variant = LightTextVariant.Detail,
                                            color = if (isCurrentTalkAudioActive) {
                                                LightThemeTokens.colors.background
                                            } else {
                                                LightThemeTokens.colors.content
                                            },
                                        )
                                    }
                                }

                                if (supportsParagraphMode) {
                                    Box(
                                        modifier = Modifier
                                            .padding(start = 6.dp)
                                            .background(
                                                color = if (useParagraphMode) {
                                                    LightThemeTokens.colors.content
                                                } else {
                                                    Color.Transparent
                                                },
                                                shape = RoundedCornerShape(4.dp),
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = LightThemeTokens.colors.content.copy(
                                                    alpha = if (useParagraphMode) 0.9f else 0.45f
                                                ),
                                                shape = RoundedCornerShape(4.dp)
                                            )
                                            .lightClickable { viewModel.toggleParagraphMode(readCurrentPermille()) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        LightText(
                                            text = "Para",
                                            variant = LightTextVariant.Detail,
                                            color = if (useParagraphMode) {
                                                LightThemeTokens.colors.background
                                            } else {
                                                LightThemeTokens.colors.content
                                            },
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .border(
                                            width = 1.dp,
                                            color = LightThemeTokens.colors.content.copy(alpha = 0.45f),
                                            shape = RoundedCornerShape(4.dp)
                                        )
                                        .lightClickable { viewModel.togglePageMode(readCurrentPermille()) }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    LightText(
                                        text = pageMode.chipLabel,
                                        variant = LightTextVariant.Detail
                                    )
                                }

                                if (studySession.previousTrailEntry != null) {
                                    Box(
                                        modifier = Modifier
                                            .padding(start = 6.dp)
                                            .border(
                                                width = 1.dp,
                                                color = LightThemeTokens.colors.content.copy(alpha = 0.6f),
                                                shape = RoundedCornerShape(4.dp)
                                            )
                                            .lightClickable { viewModel.stepBackInTrail(readCurrentPermille()) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        LightText(
                                            text = "↩",
                                            variant = LightTextVariant.Detail,
                                        )
                                    }
                                }

                                val screenCount = studySession.screens.size.coerceAtLeast(1)
                                Box(
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .background(
                                            color = if (screenCount > 1) {
                                                LightThemeTokens.colors.content
                                            } else {
                                                Color.Transparent
                                            },
                                            shape = RoundedCornerShape(4.dp),
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = LightThemeTokens.colors.content.copy(
                                                alpha = if (screenCount > 1) 0.9f else 0.45f
                                            ),
                                            shape = RoundedCornerShape(4.dp)
                                        )
                                        .lightClickable { showStudyScreens = true }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    LightText(
                                        text = "$screenCount",
                                        variant = LightTextVariant.Detail,
                                        color = if (screenCount > 1) {
                                            LightThemeTokens.colors.background
                                        } else {
                                            LightThemeTokens.colors.content
                                        },
                                    )
                                }

                                LightText(
                                    text = fontSize.displayLabel,
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    modifier = Modifier
                                        .padding(start = 8.dp)
                                        .lightClickable { viewModel.cycleFontSize(readCurrentPermille()) }
                                )
                            }
                        }

                        languageNotice?.let { notice ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = sidePadDp,
                                        end = sidePadDp,
                                        top = 4.dp,
                                        bottom = 6.dp
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = LightThemeTokens.colors.content.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(4.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                LightText(
                                    text = notice,
                                    variant = LightTextVariant.Detail,
                                    lighten = true
                                )
                            }
                        }
                    }

                    // Reading Content Surface (Hymn Sheet Music OR Continuous Scroll OR Book-Style Pages)
                    if (activeSheetMusic) {
                        val currentChapter = chapter
                        HymnSheetMusicViewer(
                            pages = sheetMusicPages,
                            isLoading = isLoadingSheetMusic,
                            errorMessage = sheetMusicError,
                            paperMode = sheetMusicPaperMode,
                            isFullScreen = isFullScreen,
                            viewMode = sheetViewMode,
                            onViewModeChange = { sheetViewMode = it },
                            zoomScale = sheetZoomScale,
                            onZoomScaleChange = { sheetZoomScale = it },
                            scrollState = sheetScrollState,
                            prevLabel = currentChapter?.prevLabel,
                            nextLabel = currentChapter?.nextLabel,
                            onPrevHymn = currentChapter?.prevId?.let { prevId ->
                                { viewModel.loadContent(prevId, explicitScrollPermille = 0) }
                            },
                            onNextHymn = currentChapter?.nextId?.let { nextId ->
                                { viewModel.loadContent(nextId, explicitScrollPermille = 0) }
                            },
                            onSingleTap = onFullScreenSingleTap,
                            onDoubleTap = { viewModel.toggleFullScreen() },
                            onRetry = { viewModel.retrySheetMusic() },
                            onSwitchToLyrics = { viewModel.toggleSheetMusicMode() },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                    } else Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .onSizeChanged { pagedViewportSize = it }
                            .pointerInput(isOverlayOpen, isSelectingNoteWords, isFullScreen) {
                                if (isOverlayOpen || isSelectingNoteWords) return@pointerInput
                                detectTapGestures(
                                    onTap = { onFullScreenSingleTap() },
                                    onDoubleTap = { viewModel.toggleFullScreen() },
                                )
                            }
                    ) {
                        val currentChapter = chapter
                        if (currentChapter == null) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                LightText(
                                    text = if (isLoadingLanguage) "Loading ${currentLanguage.nativeName}..." else "Content not found",
                                    variant = LightTextVariant.Subheading
                                )
                            }
                        } else if (pageMode == ReaderPageMode.PAGED) {
                            val activePage = pages.getOrNull(currentPageIdx)
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(
                                        horizontal = sidePadDp,
                                        vertical = if (isFullScreen) 16.dp else 8.dp,
                                    )
                            ) {
                                activePage?.slices?.forEach { slice ->
                                    val flowPara = slice.flowingParagraph
                                    if (flowPara != null) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(
                                                    top = if (slice.charOffsetInVerse == 0) 4.dp else 2.dp,
                                                    bottom = if (slice.isLastSlice) 12.dp else 0.dp,
                                                ),
                                        ) {
                                            LookupableFlowingParagraphText(
                                                paragraph = flowPara,
                                                sliceStart = slice.charOffsetInVerse,
                                                sliceEnd = slice.sliceEndInFlowing.takeIf { it > slice.charOffsetInVerse }
                                                    ?: (slice.charOffsetInVerse + slice.text.length),
                                                savedAnchors = savedNoteAnchors,
                                                selectedAnchors = selectedWordAnchors,
                                                isSelectingWords = isSelectingNoteWords,
                                                variant = textVariant,
                                                onSingleTap = onFullScreenSingleTap,
                                                onDoubleTap = { viewModel.toggleFullScreen() },
                                                onTapChar = { localChar ->
                                                    val mapped = flowPara.mapCombinedOffsetToSource(slice.charOffsetInVerse + localChar)
                                                    if (mapped != null) {
                                                        val fullText = currentChapter.verses.getOrNull(mapped.sourceIndex)?.text
                                                        if (fullText != null && viewModel.toggleNoteWordAt(
                                                                paragraphIndex = mapped.sourceIndex,
                                                                fullParagraphText = fullText,
                                                                charIndexInParagraph = mapped.charIndexInSource,
                                                            )
                                                        ) {
                                                            runCatching { vibrator.click() }
                                                        }
                                                    }
                                                },
                                                onLongPressChar = { localChar ->
                                                    val mapped = flowPara.mapCombinedOffsetToSource(slice.charOffsetInVerse + localChar)
                                                    if (mapped != null) {
                                                        val fullText = currentChapter.verses.getOrNull(mapped.sourceIndex)?.text
                                                        if (fullText != null) {
                                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            viewModel.onWordLongPressed(
                                                                paragraphIndex = mapped.sourceIndex,
                                                                fullParagraphText = fullText,
                                                                charIndexInParagraph = mapped.charIndexInSource,
                                                                verseNumber = mapped.verseNumber,
                                                                scrollPermille = readCurrentPermille(),
                                                            )
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(
                                                    top = if (slice.showVerseNumber) 6.dp else 2.dp,
                                                    bottom = if (slice.isLastSlice) 8.dp else 0.dp,
                                                ),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            if (slice.verseNumber != null) {
                                                LightText(
                                                    text = if (slice.showVerseNumber) "${slice.verseNumber} " else "",
                                                    variant = LightTextVariant.Detail,
                                                    lighten = true,
                                                    modifier = Modifier.width(32.dp),
                                                )
                                            }
                                            val fullVerseText = currentChapter.verses.getOrNull(slice.sourceIndex)?.text ?: slice.text
                                            LookupableVerseText(
                                                text = slice.text,
                                                paragraphIndex = slice.sourceIndex,
                                                sliceOffsetInParagraph = slice.charOffsetInVerse,
                                                savedAnchors = savedNoteAnchors,
                                                selectedAnchors = selectedWordAnchors,
                                                isSelectingWords = isSelectingNoteWords,
                                                variant = textVariant,
                                                onSingleTap = onFullScreenSingleTap,
                                                onDoubleTap = { viewModel.toggleFullScreen() },
                                                onTapChar = { localChar ->
                                                    if (viewModel.toggleNoteWordAt(
                                                            paragraphIndex = slice.sourceIndex,
                                                            fullParagraphText = fullVerseText,
                                                            charIndexInParagraph = slice.charOffsetInVerse + localChar,
                                                        )
                                                    ) {
                                                        runCatching { vibrator.click() }
                                                    }
                                                },
                                                onLongPressChar = { localChar ->
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    viewModel.onWordLongPressed(
                                                        paragraphIndex = slice.sourceIndex,
                                                        fullParagraphText = fullVerseText,
                                                        charIndexInParagraph = slice.charOffsetInVerse + localChar,
                                                        verseNumber = slice.verseNumber,
                                                        scrollPermille = readCurrentPermille(),
                                                    )
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            LightScrollView(
                                scrollState = scrollState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(
                                        start = sidePadDp,
                                        top = if (isFullScreen && !isSelectingNoteWords) 6.dp else 0.dp,
                                    )
                            ) {
                                Spacer(modifier = Modifier.height(12.dp))

                                if (useParagraphMode) {
                                    flowingParagraphs.forEach { para ->
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onGloballyPositioned { coords ->
                                                    val y = coords.positionInParent().y.toInt()
                                                    para.segments.forEach { seg ->
                                                        verseOffsets[seg.sourceIndex] = y
                                                    }
                                                }
                                                .padding(end = sidePadDp, top = 4.dp, bottom = 12.dp),
                                        ) {
                                            LookupableFlowingParagraphText(
                                                paragraph = para,
                                                sliceStart = 0,
                                                sliceEnd = para.combinedText.length,
                                                savedAnchors = savedNoteAnchors,
                                                selectedAnchors = selectedWordAnchors,
                                                isSelectingWords = isSelectingNoteWords,
                                                variant = textVariant,
                                                onSingleTap = onFullScreenSingleTap,
                                                onDoubleTap = { viewModel.toggleFullScreen() },
                                                onTapChar = { combinedChar ->
                                                    val mapped = para.mapCombinedOffsetToSource(combinedChar)
                                                    if (mapped != null) {
                                                        val fullText = currentChapter.verses.getOrNull(mapped.sourceIndex)?.text
                                                        if (fullText != null && viewModel.toggleNoteWordAt(
                                                                paragraphIndex = mapped.sourceIndex,
                                                                fullParagraphText = fullText,
                                                                charIndexInParagraph = mapped.charIndexInSource,
                                                            )
                                                        ) {
                                                            runCatching { vibrator.click() }
                                                        }
                                                    }
                                                },
                                                onLongPressChar = { combinedChar ->
                                                    val mapped = para.mapCombinedOffsetToSource(combinedChar)
                                                    if (mapped != null) {
                                                        val fullText = currentChapter.verses.getOrNull(mapped.sourceIndex)?.text
                                                        if (fullText != null) {
                                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            viewModel.onWordLongPressed(
                                                                paragraphIndex = mapped.sourceIndex,
                                                                fullParagraphText = fullText,
                                                                charIndexInParagraph = mapped.charIndexInSource,
                                                                verseNumber = mapped.verseNumber,
                                                                scrollPermille = readCurrentPermille(),
                                                            )
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                } else {
                                    currentChapter.verses.forEachIndexed { idx, verse ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onGloballyPositioned { coords ->
                                                    verseOffsets[idx] = coords.positionInParent().y.toInt()
                                                }
                                                .padding(end = sidePadDp, top = 6.dp, bottom = 8.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            verse.number?.let { num ->
                                                LightText(
                                                    text = "$num ",
                                                    variant = LightTextVariant.Detail,
                                                    lighten = true,
                                                    modifier = Modifier.width(32.dp)
                                                )
                                            }
                                            LookupableVerseText(
                                                text = verse.text,
                                                paragraphIndex = idx,
                                                sliceOffsetInParagraph = 0,
                                                savedAnchors = savedNoteAnchors,
                                                selectedAnchors = selectedWordAnchors,
                                                isSelectingWords = isSelectingNoteWords,
                                                variant = textVariant,
                                                onSingleTap = onFullScreenSingleTap,
                                                onDoubleTap = { viewModel.toggleFullScreen() },
                                                onTapChar = { charIndex ->
                                                    if (viewModel.toggleNoteWordAt(
                                                            paragraphIndex = idx,
                                                            fullParagraphText = verse.text,
                                                            charIndexInParagraph = charIndex,
                                                        )
                                                    ) {
                                                        runCatching { vibrator.click() }
                                                    }
                                                },
                                                onLongPressChar = { charIndex ->
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    viewModel.onWordLongPressed(
                                                        paragraphIndex = idx,
                                                        fullParagraphText = verse.text,
                                                        charIndexInParagraph = charIndex,
                                                        verseNumber = verse.number,
                                                        scrollPermille = readCurrentPermille(),
                                                    )
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }

                                if (!isFullScreen) {
                                    // Quiet Footer & Swipe Affordance
                                    Spacer(modifier = Modifier.height(20.dp))

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(end = sidePadDp, top = 8.dp, bottom = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (currentChapter.prevId != null) {
                                            LightText(
                                                text = "← ${currentChapter.prevLabel ?: "Previous"}",
                                                variant = LightTextVariant.Detail,
                                                lighten = true,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .lightClickable {
                                                        viewModel.loadContent(currentChapter.prevId)
                                                    }
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }

                                        Box(
                                            modifier = Modifier.weight(1f),
                                            contentAlignment = Alignment.CenterEnd,
                                        ) {
                                            if (currentChapter.nextId != null) {
                                                LightText(
                                                    text = "${currentChapter.nextLabel ?: "Next"} →",
                                                    variant = LightTextVariant.Detail,
                                                    lighten = true,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.lightClickable {
                                                        viewModel.loadContent(currentChapter.nextId)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Spacer(modifier = Modifier.height(20.dp))
                                }
                            }
                        }
                    }

                    // Inline General Conference Audio Player Bar (follow along while reading)
                    if (!isFullScreen && !isSelectingNoteWords && composingNote == null && isConferenceTalk && audioState.isVisible) {
                        val playingDifferentTalk = audioState.activeTalkId != null && audioState.activeTalkId != chapter?.id
                        ConferenceAudioBar(
                            state = audioState,
                            showTitleRow = playingDifferentTalk,
                            showOpenTalkHint = playingDifferentTalk,
                            onOpenActiveTalk = if (playingDifferentTalk) {
                                audioState.activeTalkId?.let { activeId ->
                                    { viewModel.loadContent(activeId, explicitScrollPermille = 0) }
                                }
                            } else {
                                null
                            },
                            onTogglePlayPause = ConferenceAudioController::togglePlayPause,
                            onSkipBack15 = { ConferenceAudioController.seekBy(-ConferenceAudioController.SKIP_INTERVAL_MS) },
                            onSkipForward15 = { ConferenceAudioController.seekBy(ConferenceAudioController.SKIP_INTERVAL_MS) },
                            onPreviousTalk = ConferenceAudioController::skipToPrevious,
                            onNextTalk = ConferenceAudioController::skipToNext,
                            onSeekToFraction = ConferenceAudioController::seekToFraction,
                            onCycleSpeed = ConferenceAudioController::cycleSpeed,
                            onToggleSaveOffline = {
                                ConferenceAudioController.toggleSaveCurrentOffline(lightContext.filesDir)
                            },
                            onClose = ConferenceAudioController::dismissAndStop,
                        )
                    }

                    // Quiet Bottom Page Bar in Paged Mode (strictly fixed single-line height & always
                    // reserved in Paged mode so long hymn/talk prev/next labels NEVER resize the
                    // viewport or trigger a repagination oscillation loop!)
                    if ((!isFullScreen || isSelectingNoteWords) && !activeSheetMusic && pageMode == ReaderPageMode.PAGED) {
                        val currentChapter = chapter
                        val canGoBack = if (currentChapter == null) {
                            false
                        } else if (isSelectingNoteWords) {
                            currentPageIdx > 0
                        } else {
                            currentPageIdx > 0 || currentChapter.prevId != null
                        }
                        val canGoForward = if (currentChapter == null) {
                            false
                        } else if (isSelectingNoteWords) {
                            pages.isNotEmpty() && currentPageIdx < pages.lastIndex
                        } else {
                            (pages.isNotEmpty() && currentPageIdx < pages.lastIndex) || currentChapter.nextId != null
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42f.designVerticalPxToDp())
                                .padding(horizontal = sidePadDp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (canGoBack) {
                                LightText(
                                    text = if (currentPageIdx > 0) "← Prev" else "← ${currentChapter?.prevLabel ?: "Prev"}",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 4.dp)
                                        .lightClickable {
                                            if (isSelectingNoteWords) {
                                                goPrevPageInChapterOnly()
                                            } else {
                                                goPrevPageOrChapter()
                                            }
                                        },
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }

                            if (pages.isNotEmpty()) {
                                LightText(
                                    text = "${currentPageIdx + 1} / ${pages.size}",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                )
                            }

                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                if (canGoForward) {
                                    LightText(
                                        text = if (pages.isNotEmpty() && currentPageIdx < pages.lastIndex) {
                                            "Next →"
                                        } else {
                                            "${currentChapter?.nextLabel ?: "Next"} →"
                                        },
                                        variant = LightTextVariant.Detail,
                                        lighten = true,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .padding(start = 4.dp)
                                            .lightClickable {
                                                if (isSelectingNoteWords) {
                                                    goNextPageInChapterOnly()
                                                } else {
                                                    goNextPageOrChapter()
                                                }
                                            },
                                    )
                                }
                            }
                        }
                    }
                }

                // Full-Screen 1-Tap Quick Info & Controls HUD (layered over text with zero reflow)
                if (isFullScreen && showFullScreenHud && !isOverlayOpen && !isSelectingNoteWords) {
                    val progressFraction = when {
                        activeSheetMusic -> {
                            val maxV = sheetScrollState.maxValue
                            if (maxV > 0) (sheetScrollState.value.toFloat() / maxV.toFloat()).coerceIn(0f, 1f) else 1f
                        }
                        pageMode == ReaderPageMode.PAGED && pages.isNotEmpty() -> {
                            ((currentPageIdx + 1).toFloat() / pages.size.toFloat()).coerceIn(0f, 1f)
                        }
                        else -> (readCurrentPermille() / 1000f).coerceIn(0f, 1f)
                    }
                    val progressPct = (progressFraction * 100f).toInt().coerceIn(0, 100)
                    val progressText = when {
                        !activeSheetMusic && pageMode == ReaderPageMode.PAGED && pages.isNotEmpty() ->
                            "P. ${currentPageIdx + 1}/${pages.size} • $progressPct%"
                        else -> "$progressPct% read"
                    }
                    val hudBg = LightThemeTokens.colors.background
                    val hudFg = LightThemeTokens.colors.content

                    // Floating Top Bar — respects Left/Right bookmark setting & keeps title cleanly bounded
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(hudBg.copy(alpha = 0.97f))
                            .pointerInput(Unit) { detectTapGestures {} },
                    ) {
                        GospelReaderTopBar(
                            leftActionText = "Exit",
                            onLeftAction = {
                                showFullScreenHud = false
                                viewModel.toggleFullScreen()
                            },
                            bookmarkPainter = bookmarkPainter,
                            isBookmarked = isBookmarked,
                            onToggleBookmark = toggleCurrentBookmark,
                            isForeground = isForeground,
                            bookmarkOnLeft = bookmarkOnLeft,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .lightClickable {
                                        showFullScreenHud = false
                                        quickJumpForNewScreen = false
                                        showQuickJump = true
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                LightText(
                                    text = "${chapter?.title ?: "Reader"} ▾",
                                    variant = LightTextVariant.Detail,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                LightText(
                                    text = progressText,
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        HorizontalDivider(
                            color = hudFg.copy(alpha = 0.28f),
                            thickness = 1.dp,
                        )
                    }

                    // Floating Bottom Quick Controls Strip
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                            .background(hudBg, RoundedCornerShape(6.dp))
                            .border(1.dp, hudFg.copy(alpha = 0.75f), RoundedCornerShape(6.dp))
                            .pointerInput(Unit) { detectTapGestures {} }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        // Subtle progress bar
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(hudFg.copy(alpha = 0.2f), RoundedCornerShape(2.dp)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progressFraction.coerceAtLeast(0.02f))
                                    .height(3.dp)
                                    .background(hudFg, RoundedCornerShape(2.dp)),
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))

                        @Composable
                        fun HudChip(
                            label: String,
                            active: Boolean = false,
                            modifier: Modifier = Modifier,
                            onClick: () -> Unit,
                        ) {
                            Box(
                                modifier = modifier
                                    .background(if (active) hudFg else hudBg, RoundedCornerShape(4.dp))
                                    .border(1.dp, hudFg.copy(alpha = if (active) 1f else 0.55f), RoundedCornerShape(4.dp))
                                    .lightClickable(onClick = onClick)
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                LightText(
                                    text = label,
                                    variant = LightTextVariant.Detail,
                                    color = if (active) hudBg else hudFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (activeSheetMusic) {
                                HudChip(
                                    label = "Lyrics",
                                    modifier = Modifier.weight(1f),
                                ) { viewModel.toggleSheetMusicMode() }
                                HudChip(
                                    label = if (sheetMusicPaperMode) "Dark" else "Paper",
                                    modifier = Modifier.weight(1f),
                                ) { viewModel.toggleSheetMusicPaperMode() }
                            } else {
                                HudChip(
                                    label = pageMode.chipLabel,
                                    active = pageMode == ReaderPageMode.PAGED,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    viewModel.togglePageMode(readCurrentPermille())
                                }
                                if (isConferenceTalk) {
                                    val playingThis = isCurrentTalkAudioActive && audioState.isPlaying
                                    HudChip(
                                        label = if (playingThis) "Pause" else "Listen",
                                        active = playingThis,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        viewModel.playOrToggleConferenceAudio(lightAudio, lightContext.filesDir)
                                    }
                                }
                                if (supportsParagraphMode) {
                                    HudChip(
                                        label = if (useParagraphMode) "Para ON" else "Para",
                                        active = useParagraphMode,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        viewModel.toggleParagraphMode(readCurrentPermille())
                                    }
                                }
                                HudChip(
                                    label = "Font ${fontSize.displayLabel}",
                                    modifier = Modifier.weight(1f),
                                ) {
                                    viewModel.cycleFontSize(readCurrentPermille())
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val hudPrevTrail = studySession.previousTrailEntry
                            if (hudPrevTrail != null) {
                                HudChip(
                                    label = "↩ ${hudPrevTrail.title}",
                                    modifier = Modifier.weight(1.25f),
                                ) {
                                    showFullScreenHud = false
                                    viewModel.stepBackInTrail(readCurrentPermille())
                                }
                            } else {
                                HudChip(
                                    label = "Jump ▾",
                                    modifier = Modifier.weight(1f),
                                ) {
                                    showFullScreenHud = false
                                    quickJumpForNewScreen = false
                                    showQuickJump = true
                                }
                            }
                            HudChip(
                                label = "Screens (${studySession.screens.size.coerceAtLeast(1)})",
                                active = studySession.screens.size > 1,
                                modifier = Modifier.weight(1f),
                            ) {
                                showFullScreenHud = false
                                showStudyScreens = true
                            }
                            HudChip(
                                label = if (wheelControlsEnabled) "Wheel" else "Wheel Off",
                                active = wheelControlsEnabled,
                                modifier = Modifier.weight(0.95f),
                            ) {
                                viewModel.toggleWheelControls()
                            }
                            HudChip(
                                label = "Set",
                                modifier = Modifier.weight(0.65f),
                            ) {
                                showFullScreenHud = false
                                navigateTo(screenFactory = { act -> SettingsScreen(act) })
                            }
                        }
                    }
                }

                // In-Reader Breadcrumb Quick-Jump Overlay
                if (showQuickJump) {
                    ReaderQuickJumpOverlay(
                        currentContentId = chapter?.id,
                        repository = repository,
                        startForNewScreen = quickJumpForNewScreen,
                        canOpenInNewScreen = studySession.canAddScreen,
                        onSelectDestination = { targetId, openNew ->
                            showQuickJump = false
                            quickJumpForNewScreen = false
                            viewModel.jumpToDestination(
                                targetContentId = targetId,
                                openInNewScreen = openNew,
                                currentScroll = readCurrentPermille(),
                            )
                        },
                        onDismiss = {
                            showQuickJump = false
                            quickJumpForNewScreen = false
                        },
                    )
                }

                // Curated Study Screens + Cross-Reference Trail Overlay
                if (showStudyScreens) {
                    StudyScreensOverlay(
                        session = studySession,
                        currentScrollPermille = readCurrentPermille(),
                        onSwitchScreen = { target ->
                            showStudyScreens = false
                            viewModel.switchToStudyScreen(target, readCurrentPermille())
                        },
                        onCloseScreen = { screenId ->
                            viewModel.closeStudyScreen(screenId, readCurrentPermille())
                        },
                        onCloseOthers = {
                            viewModel.closeOtherStudyScreens()
                        },
                        onAddNewScreen = {
                            showStudyScreens = false
                            quickJumpForNewScreen = true
                            showQuickJump = true
                        },
                        onGoBackInTrail = {
                            showStudyScreens = false
                            viewModel.stepBackInTrail(readCurrentPermille())
                        },
                        onGoForwardInTrail = {
                            showStudyScreens = false
                            viewModel.stepForwardInTrail(readCurrentPermille())
                        },
                        onDismiss = { showStudyScreens = false },
                    )
                }

                // Clean Wheel Mode Quick Menu (hold wheel to toggle)
                if (showWheelMode) {
                    WheelModeScaffold(
                        title = chapter?.title ?: "Reader",
                        stepHint = "WHEEL MODE · READER · HOLD/2× EXIT",
                        items = wheelMenuItems,
                        selectedIndex = wheelMenuIndex,
                        onSelectIndex = { wheelMenuIndex = it },
                        onActivate = activateReaderWheelItem,
                        onBack = { showWheelMode = false },
                        onExit = { showWheelMode = false },
                    )
                }

                // Press-and-Hold Word Dictionary + Add Note Overlay Card
                if (isOverlayOpen) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(LightThemeTokens.colors.background.copy(alpha = 0.6f))
                            .pointerInput(Unit) {
                                detectTapGestures { viewModel.dismissLookup() }
                            }
                    ) {
                        DictionaryLookupCard(
                            heldWord = heldWord,
                            lookupEnabled = lookupEnabled,
                            isLookingUp = isLookingUp,
                            result = lookupResult,
                            isConferenceTalk = chapter?.type == ContentType.GENERAL_CONFERENCE,
                            dictScope = dictScope,
                            dictOverrides = dictOverrides,
                            globalEnglishDictId = globalEnglishDict.id,
                            onSetDictOverride = { scopeKey, dictId ->
                                viewModel.setDictOverride(scopeKey, dictId)
                            },
                            onAddNote = { viewModel.startNoteWordSelection() },
                            onEditNote = { note -> viewModel.openExistingNoteEditor(note) },
                            onDismiss = { viewModel.dismissLookup() },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 14.dp)
                                .pointerInput(Unit) {
                                    // Consume taps inside the card so they don't dismiss the scrim
                                    detectTapGestures {}
                                }
                        )
                    }
                }

                // Full-box compact note composer (matches Light Journal; preserves reader scroll)
                composingNote?.let { activeComposing ->
                    ReaderNoteComposer(
                        title = chapter?.title ?: "Note",
                        quotedExcerpt = activeComposing.quotedExcerpt,
                        initialText = activeComposing.existingNote?.noteText.orEmpty(),
                        keyboardOptionsFlow = keyboardOptionsFlow,
                        vibrator = vibrator,
                        onSave = { viewModel.saveComposingNote(it) },
                        onBack = { viewModel.dismissNoteComposer() },
                        onDelete = if (activeComposing.existingNote != null) {
                            { viewModel.deleteComposingNote() }
                        } else {
                            null
                        },
                        editorKey = activeComposing,
                        isForeground = isForeground,
                    )
                }
            }
        }
    }
}

@Composable
private fun LookupableVerseText(
    text: String,
    paragraphIndex: Int,
    sliceOffsetInParagraph: Int,
    savedAnchors: List<WordAnchor>,
    selectedAnchors: List<WordAnchor>,
    isSelectingWords: Boolean,
    variant: LightTextVariant,
    onSingleTap: () -> Unit = {},
    onDoubleTap: () -> Unit,
    onTapChar: (Int) -> Unit,
    onLongPressChar: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = readerScaledTextStyle(variant)
    val color = LightThemeTokens.colors.content
    val layoutResultState = remember { mutableStateOf<TextLayoutResult?>(null) }
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnTapChar by rememberUpdatedState(onTapChar)
    val currentOnLongPressChar by rememberUpdatedState(onLongPressChar)

    val annotatedText = remember(text, paragraphIndex, sliceOffsetInParagraph, savedAnchors, selectedAnchors) {
        WordNoteUtils.buildUnderlinedText(
            text = text,
            paragraphIndex = paragraphIndex,
            sliceOffsetInParagraph = sliceOffsetInParagraph,
            savedAnchors = savedAnchors,
            selectedAnchors = selectedAnchors,
        )
    }

    val gestureModifier = modifier.pointerInput(text, variant, isSelectingWords) {
        if (isSelectingWords) {
            detectTapGestures(
                onTap = { position ->
                    layoutResultState.value?.let { layout ->
                        val offset = layout.getOffsetForPosition(position)
                        currentOnTapChar(offset)
                    }
                },
            )
        } else {
            detectTapGestures(
                onTap = { currentOnSingleTap() },
                onDoubleTap = { currentOnDoubleTap() },
                onLongPress = { position ->
                    layoutResultState.value?.let { layout ->
                        val offset = layout.getOffsetForPosition(position)
                        currentOnLongPressChar(offset)
                    }
                },
            )
        }
    }

    Text(
        text = annotatedText,
        color = color,
        style = style,
        onTextLayout = { layoutResultState.value = it },
        modifier = gestureModifier,
    )
}

@Composable
private fun readerScaledTextStyle(variant: LightTextVariant): TextStyle {
    val t = LightThemeTokens.typography
    val base = when (variant) {
        LightTextVariant.Detail -> t.detail
        LightTextVariant.Copy -> t.copy
        else -> t.paragraph
    }
    return base.copy(
        fontSize = base.fontSize.scaledTextUnit(),
        lineHeight = base.lineHeight.scaledTextUnit(),
        letterSpacing = base.letterSpacing.scaledTextUnit(),
    )
}

@Composable
private fun TextUnit.scaledTextUnit(): TextUnit {
    if (this == TextUnit.Unspecified) return this
    return value.designVerticalPxToSp()
}

@Composable
private fun LookupableFlowingParagraphText(
    paragraph: FlowingParagraph,
    sliceStart: Int,
    sliceEnd: Int,
    savedAnchors: List<WordAnchor>,
    selectedAnchors: List<WordAnchor>,
    isSelectingWords: Boolean,
    variant: LightTextVariant,
    onSingleTap: () -> Unit = {},
    onDoubleTap: () -> Unit,
    onTapChar: (Int) -> Unit,
    onLongPressChar: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = readerScaledTextStyle(variant)
    val color = LightThemeTokens.colors.content
    val verseNumberColor = color.copy(alpha = 0.62f)
    val verseNumberSize = remember(style.fontSize) {
        if (style.fontSize != TextUnit.Unspecified) style.fontSize * 0.78f else TextUnit.Unspecified
    }
    val layoutResultState = remember { mutableStateOf<TextLayoutResult?>(null) }
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnTapChar by rememberUpdatedState(onTapChar)
    val currentOnLongPressChar by rememberUpdatedState(onLongPressChar)

    val annotatedText = remember(
        paragraph,
        sliceStart,
        sliceEnd,
        savedAnchors,
        selectedAnchors,
        verseNumberColor,
        verseNumberSize,
    ) {
        paragraph.buildAnnotatedText(
            sliceStart = sliceStart,
            sliceEnd = sliceEnd,
            savedAnchors = savedAnchors,
            selectedAnchors = selectedAnchors,
            verseNumberColor = verseNumberColor,
            verseNumberFontSize = verseNumberSize,
        )
    }

    val gestureModifier = modifier.pointerInput(paragraph.combinedText, sliceStart, sliceEnd, variant, isSelectingWords) {
        if (isSelectingWords) {
            detectTapGestures(
                onTap = { position ->
                    layoutResultState.value?.let { layout ->
                        currentOnTapChar(layout.getOffsetForPosition(position))
                    }
                },
            )
        } else {
            detectTapGestures(
                onTap = { currentOnSingleTap() },
                onDoubleTap = { currentOnDoubleTap() },
                onLongPress = { position ->
                    layoutResultState.value?.let { layout ->
                        currentOnLongPressChar(layout.getOffsetForPosition(position))
                    }
                },
            )
        }
    }

    Text(
        text = annotatedText,
        color = color,
        style = style,
        onTextLayout = { layoutResultState.value = it },
        modifier = gestureModifier,
    )
}

@Composable
private fun DictionaryLookupCard(
    heldWord: ReaderViewModel.HeldWordContext?,
    lookupEnabled: Boolean,
    isLookingUp: Boolean,
    result: WordLookupResult?,
    isConferenceTalk: Boolean,
    dictScope: DictionaryScopeInfo,
    dictOverrides: Map<String, String>,
    globalEnglishDictId: String,
    onSetDictOverride: (scopeKey: String, dictId: String?) -> Unit,
    onAddNote: () -> Unit,
    onEditNote: (NoteEntity) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LightThemeTokens.colors
    var showEnglishVerse by remember(result) { mutableStateOf(false) }
    var selectedHitIndex by remember(result) { mutableIntStateOf(0) }
    val hits = result?.hits.orEmpty()
    val activeHit = hits.getOrNull(selectedHitIndex.coerceIn(0, (hits.size - 1).coerceAtLeast(0)))

    Column(
        modifier = modifier
            .background(colors.background, RoundedCornerShape(6.dp))
            .border(width = 1.5.dp, color = colors.content, shape = RoundedCornerShape(6.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .heightIn(max = 380.dp)
    ) {
        val headerTitle = when {
            activeHit != null -> activeHit.headword
            result != null -> result.headword
            heldWord != null -> heldWord.wordText
            else -> "Looking up..."
        }
        val activeReading = activeHit?.reading ?: result?.reading.orEmpty()

        // Header: Word + Reading/Pinyin + Close button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LightText(
                        text = headerTitle,
                        variant = LightTextVariant.Subheading
                    )
                    if (activeReading.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        LightText(
                            text = activeReading,
                            variant = LightTextVariant.Paragraph,
                            lighten = true
                        )
                    }
                }
                val sourceLine = when {
                    activeHit != null -> activeHit.sourceLabel
                    result != null -> result.sourceLabel
                    isLookingUp -> "Looking up definition..."
                    !lookupEnabled -> "Offline dictionary not downloaded"
                    else -> ""
                }
                if (sourceLine.isNotBlank()) {
                    LightText(
                        text = sourceLine,
                        variant = LightTextVariant.Detail,
                        lighten = true,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            LightText(
                text = "✕",
                variant = LightTextVariant.Subheading,
                modifier = Modifier
                    .padding(start = 12.dp)
                    .lightClickable { onDismiss() }
            )
        }

        // Dictionary switcher tabs + 1-tap Book/Volume favorite pinning when English hits exist
        if (hits.isNotEmpty() && activeHit != null) {
            if (hits.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    hits.forEachIndexed { idx, hit ->
                        val selected = idx == selectedHitIndex
                        Box(
                            modifier = Modifier
                                .background(
                                    color = if (selected) colors.content else colors.background,
                                    shape = RoundedCornerShape(4.dp),
                                )
                                .border(
                                    width = 1.dp,
                                    color = colors.content.copy(alpha = if (selected) 1f else 0.45f),
                                    shape = RoundedCornerShape(4.dp),
                                )
                                .lightClickable { selectedHitIndex = idx }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            LightText(
                                text = hit.shortLabel,
                                variant = LightTextVariant.Detail,
                                color = if (selected) colors.background else colors.content,
                            )
                        }
                    }
                }
            }

            // 1-tap Book / Volume favorite dictionary pinning
            val viewedDictId = activeHit.dictId
            val isPinnedForVol = dictOverrides[dictScope.volumeScopeKey] == viewedDictId
            val bookKey = dictScope.bookScopeKey
            val isPinnedForBook = bookKey != null && dictOverrides[bookKey] == viewedDictId
            val isAlreadyGlobalOnly = viewedDictId == globalEnglishDictId && !isPinnedForVol && !isPinnedForBook

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (bookKey != null && !dictScope.bookLabel.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .background(
                                color = if (isPinnedForBook) colors.content else colors.background,
                                shape = RoundedCornerShape(4.dp),
                            )
                            .border(
                                width = 1.dp,
                                color = colors.content.copy(alpha = if (isPinnedForBook) 1f else 0.4f),
                                shape = RoundedCornerShape(4.dp),
                            )
                            .lightClickable {
                                onSetDictOverride(bookKey, if (isPinnedForBook) null else viewedDictId)
                            }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        LightText(
                            text = if (isPinnedForBook) "★ ${dictScope.bookLabel}" else "☆ ${dictScope.bookLabel}",
                            variant = LightTextVariant.Detail,
                            color = if (isPinnedForBook) colors.background else colors.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .background(
                            color = if (isPinnedForVol) colors.content else colors.background,
                            shape = RoundedCornerShape(4.dp),
                        )
                        .border(
                            width = 1.dp,
                            color = colors.content.copy(alpha = if (isPinnedForVol) 1f else 0.4f),
                            shape = RoundedCornerShape(4.dp),
                        )
                        .lightClickable {
                            onSetDictOverride(
                                dictScope.volumeScopeKey,
                                if (isPinnedForVol) null else viewedDictId,
                            )
                        }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    val volChipLabel = when {
                        isPinnedForVol -> "★ ${dictScope.volumeLabel}"
                        isAlreadyGlobalOnly -> "★ Default (${dictScope.volumeLabel})"
                        else -> "☆ ${dictScope.volumeLabel}"
                    }
                    LightText(
                        text = volChipLabel,
                        variant = LightTextVariant.Detail,
                        color = if (isPinnedForVol) colors.background else colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        HorizontalDivider(
            color = colors.content.copy(alpha = 0.25f),
            thickness = 1.dp,
            modifier = Modifier.padding(vertical = 8.dp)
        )

        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            if (isLookingUp) {
                LightText(
                    text = "Looking up...",
                    variant = LightTextVariant.Detail,
                    lighten = true,
                )
            } else if (result != null) {
                LightText(
                    text = activeHit?.definition ?: result.definition,
                    variant = LightTextVariant.Paragraph
                )

                result.characterBreakdown?.let { ch ->
                    HorizontalDivider(
                        color = colors.content.copy(alpha = 0.2f),
                        thickness = 1.dp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    val readingPart = if (ch.reading.isNotBlank()) " (${ch.reading})" else ""
                    LightText(
                        text = "Character: ${ch.headword}$readingPart",
                        variant = LightTextVariant.Detail,
                        lighten = true
                    )
                    LightText(
                        text = ch.definition,
                        variant = LightTextVariant.Detail,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }

                result.englishVersePreview?.let { engVerse ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .border(
                                width = 1.dp,
                                color = colors.content.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(4.dp)
                            )
                            .lightClickable { showEnglishVerse = !showEnglishVerse }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        LightText(
                            text = if (isConferenceTalk) {
                                if (showEnglishVerse) "Hide English Paragraph" else "Compare English Paragraph"
                            } else {
                                if (showEnglishVerse) "Hide English Verse" else "Compare English Verse"
                            },
                            variant = LightTextVariant.Detail
                        )
                    }
                    if (showEnglishVerse) {
                        LightText(
                            text = engVerse,
                            variant = LightTextVariant.Detail,
                            lighten = true,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            } else if (!lookupEnabled) {
                LightText(
                    text = "Download an offline dictionary in Settings to see definitions here.",
                    variant = LightTextVariant.Detail,
                    lighten = true,
                )
            }

            // Show existing note(s) attached to this word if any
            val existingNotes = heldWord?.existingNotes.orEmpty()
            if (existingNotes.isNotEmpty()) {
                HorizontalDivider(
                    color = colors.content.copy(alpha = 0.2f),
                    thickness = 1.dp,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                existingNotes.take(2).forEach { note ->
                    val hasNoteText = note.noteText.isNotBlank()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .lightClickable { onEditNote(note) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            LightText(
                                text = if (hasNoteText) "NOTE" else "UNDERLINE",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                            )
                            LightText(
                                text = if (hasNoteText) {
                                    note.noteText
                                } else if (note.quotedText.isNotBlank()) {
                                    "\u201C${note.quotedText}\u201D"
                                } else {
                                    "Underlined passage"
                                },
                                variant = if (hasNoteText) LightTextVariant.Paragraph else LightTextVariant.Detail,
                                lighten = !hasNoteText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        LightText(
                            text = if (hasNoteText) "Edit" else "Add Note",
                            variant = LightTextVariant.Detail,
                            modifier = Modifier.padding(start = 10.dp),
                        )
                    }
                }
            }
        }

        // Action bar right below definition: Add Note
        if (heldWord != null) {
            HorizontalDivider(
                color = colors.content.copy(alpha = 0.25f),
                thickness = 1.dp,
                modifier = Modifier.padding(top = 10.dp, bottom = 8.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .border(
                            width = 1.dp,
                            color = colors.content,
                            shape = RoundedCornerShape(4.dp),
                        )
                        .lightClickable { onAddNote() }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LightText(
                        text = "Add Note",
                        variant = LightTextVariant.Paragraph,
                    )
                }
            }
        }
    }
}
