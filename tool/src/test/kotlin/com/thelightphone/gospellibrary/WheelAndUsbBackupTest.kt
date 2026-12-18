package com.thelightphone.gospellibrary

import com.thelightphone.gospellibrary.data.GospelStudyBackup
import com.thelightphone.gospellibrary.db.BookmarkEntity
import com.thelightphone.gospellibrary.db.NoteEntity
import com.thelightphone.gospellibrary.ui.LIGHT_KEYCODE_ROTARY_BUTTON_PRESS
import com.thelightphone.gospellibrary.ui.LIGHT_KEYCODE_ROTARY_TURN_DOWN
import com.thelightphone.gospellibrary.ui.LIGHT_KEYCODE_ROTARY_TURN_UP
import com.thelightphone.gospellibrary.ui.SmoothWheelScrollEngine
import com.thelightphone.gospellibrary.ui.WheelClickDecision
import com.thelightphone.gospellibrary.ui.WheelMultiClickClassifier
import com.thelightphone.gospellibrary.ui.WheelPageCallbacks
import com.thelightphone.gospellibrary.ui.WheelPageClickTracker
import com.thelightphone.gospellibrary.ui.WheelPressDecision
import com.thelightphone.gospellibrary.ui.WheelReaderAction
import com.thelightphone.gospellibrary.ui.WheelSensitivity
import com.thelightphone.gospellibrary.ui.findMatchingGospelBookmark
import com.thelightphone.gospellibrary.ui.resolveWheelReaderAction
import com.thelightphone.toolmanager.ClientLeafNode
import com.thelightphone.toolmanager.FileBrowserSpec
import com.thelightphone.toolmanager.JobSpec
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WheelAndUsbBackupTest {

    @Test
    fun wheelClickAdvancesPageInPagesModeWhileTurnsStayFreeForBrightness() {
        assertEquals(
            WheelReaderAction.NEXT_PAGE,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_BUTTON_PRESS,
                wheelControlsEnabled = true,
                isPagedMode = true,
                isSheetMusic = false,
                isOverlayBlocked = false,
            ),
        )
        assertEquals(
            WheelReaderAction.NONE,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_TURN_UP,
                wheelControlsEnabled = true,
                isPagedMode = true,
                isSheetMusic = false,
                isOverlayBlocked = false,
            ),
        )
        assertEquals(
            WheelReaderAction.NONE,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_TURN_DOWN,
                wheelControlsEnabled = true,
                isPagedMode = true,
                isSheetMusic = false,
                isOverlayBlocked = false,
            ),
        )
    }

    @Test
    fun wheelTurnScrollsAndClickAdvancesChapterInScrollAndSheetMusicModes() {
        assertEquals(
            WheelReaderAction.SCROLL_UP,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_TURN_UP,
                wheelControlsEnabled = true,
                isPagedMode = false,
                isSheetMusic = false,
                isOverlayBlocked = false,
            ),
        )
        assertEquals(
            WheelReaderAction.SCROLL_DOWN,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_TURN_DOWN,
                wheelControlsEnabled = true,
                isPagedMode = true,
                isSheetMusic = true, // Sheet music is always vertically scrollable
                isOverlayBlocked = false,
            ),
        )
        assertEquals(
            WheelReaderAction.NEXT_PAGE,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_BUTTON_PRESS,
                wheelControlsEnabled = true,
                isPagedMode = false,
                isSheetMusic = false,
                isOverlayBlocked = false,
            ),
        )
        assertEquals(
            WheelReaderAction.NEXT_PAGE,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_BUTTON_PRESS,
                wheelControlsEnabled = true,
                isPagedMode = false,
                isSheetMusic = true,
                isOverlayBlocked = false,
            ),
        )
    }

    @Test
    fun wheelInvertSwapsScrollUpAndScrollDownWithoutAffectingButtonPress() {
        assertEquals(
            WheelReaderAction.SCROLL_DOWN,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_TURN_UP,
                wheelControlsEnabled = true,
                isPagedMode = false,
                isSheetMusic = false,
                isOverlayBlocked = false,
                wheelInverted = true,
            ),
        )
        assertEquals(
            WheelReaderAction.SCROLL_UP,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_TURN_DOWN,
                wheelControlsEnabled = true,
                isPagedMode = false,
                isSheetMusic = false,
                isOverlayBlocked = false,
                wheelInverted = true,
            ),
        )
        assertEquals(
            WheelReaderAction.NEXT_PAGE,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_BUTTON_PRESS,
                wheelControlsEnabled = true,
                isPagedMode = false,
                isSheetMusic = false,
                isOverlayBlocked = false,
                wheelInverted = true,
            ),
        )
    }

    @Test
    fun wheelControlsRespectDisabledAndOverlayBlockedStates() {
        assertEquals(
            WheelReaderAction.NONE,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_BUTTON_PRESS,
                wheelControlsEnabled = false,
                isPagedMode = true,
                isSheetMusic = false,
                isOverlayBlocked = false,
            ),
        )
        assertEquals(
            WheelReaderAction.NONE,
            resolveWheelReaderAction(
                keyCode = LIGHT_KEYCODE_ROTARY_TURN_DOWN,
                wheelControlsEnabled = true,
                isPagedMode = false,
                isSheetMusic = false,
                isOverlayBlocked = true,
            ),
        )
    }

    @Test
    fun wheelClickTrackerSingleAdvancesAndDoubleClickGoesBack() {
        val tracker = WheelPageClickTracker(doubleClickWindowMs = 320L)

        // Single click commits forward page turn
        assertEquals(WheelClickDecision.SCHEDULE_NEXT_PAGE, tracker.onPress(1_000L))
        assertTrue(tracker.onSingleClickCommitted(1_000L))

        // Rapid double click cancels pending forward turn and triggers previous page
        assertEquals(WheelClickDecision.SCHEDULE_NEXT_PAGE, tracker.onPress(2_000L))
        assertEquals(WheelClickDecision.TRIGGER_PREV_PAGE, tracker.onPress(2_180L))
        assertEquals(false, tracker.onSingleClickCommitted(2_000L))

        // Immediate second double-click goes back another page
        assertEquals(WheelClickDecision.SCHEDULE_NEXT_PAGE, tracker.onPress(2_400L))
        assertEquals(WheelClickDecision.TRIGGER_PREV_PAGE, tracker.onPress(2_620L))

        // Slow clicks beyond window advance page by page
        assertEquals(WheelClickDecision.SCHEDULE_NEXT_PAGE, tracker.onPress(4_000L))
        assertEquals(WheelClickDecision.SCHEDULE_NEXT_PAGE, tracker.onPress(4_500L))
        assertEquals(false, tracker.onSingleClickCommitted(4_000L))
        assertTrue(tracker.onSingleClickCommitted(4_500L))
    }

    @Test
    fun smoothWheelScrollEngineEasesGraduallyAndReversesImmediately() {
        val engine = SmoothWheelScrollEngine()
        val needsGlide = engine.onPulse(
            direction = 1,
            nowMs = 1_000L,
            actualScrollPx = 0f,
            maxScrollPx = 3_000f,
            baseStepPx = 100f,
            isGliding = false,
        )
        assertTrue(needsGlide)
        assertEquals(100f, engine.targetPx, 0.01f)

        // Critically-damped spring accelerates gently from rest (no harsh 1st-order bump)
        val firstStep = engine.stepFrame(dtSec = 1f / 60f, maxScrollPx = 3_000f)
        assertTrue(firstStep in 3f..15f, "Expected gentle C1 first-frame step, got $firstStep")

        // Converges monotonically to target with zero overshoot
        var total = firstStep
        repeat(60) {
            if (!engine.isSettled) {
                val delta = engine.stepFrame(dtSec = 1f / 60f, maxScrollPx = 3_000f)
                assertTrue(delta >= 0f, "Spring must not overshoot target, got delta=$delta")
                total += delta
            }
        }
        assertTrue(engine.isSettled)
        assertEquals(100f, total, 0.8f)

        // Rapid continuous pulses accelerate smoothly and reverse immediately on opposite turn
        engine.onPulse(1, 2_000L, 100f, 3_000f, 100f, isGliding = false)
        engine.onPulse(1, 2_030L, 100f, 3_000f, 100f, isGliding = true)
        assertTrue(engine.targetPx > 350f)

        engine.onPulse(-1, 2_060L, 100f, 3_000f, 100f, isGliding = true)
        assertEquals(0f, engine.targetPx, 0.01f)
    }

    @Test
    fun bookmarkMatchingStaysSyncedAcrossNormalAndFullScreen() {
        // Saved in normal scroll mode (maxScroll = 1350px, scrollY = 600px -> 444 permille)
        val normalBm = BookmarkEntity(
            id = 1L,
            contentId = "bom/1-ne/1",
            title = "1 Nephi 1",
            snippet = "I, Nephi...",
            verseNumber = 1,
            scrollPermille = 444,
        )
        // Entering full-screen shrinks maxScroll by chromeDelta (400px) to 950px while scrollY stays 600px (632 permille)
        val matchedInFull = findMatchingGospelBookmark(
            bookmarks = listOf(normalBm),
            isPagedMode = false,
            pagePermilleStart = 0,
            pagePermilleEnd = 1000,
            isLastPage = false,
            pageVerseNumbers = emptySet(),
            scrollPx = 600,
            maxScrollPx = 950,
            isFullScreen = true,
            chromeDeltaPx = 400,
            topVisibleVerseNumbers = emptySet(),
        )
        assertNotNull(matchedInFull, "Bookmark saved in normal mode must stay active in full-screen")
        assertEquals(1L, matchedInFull.id)

        // Scrolling far away turns bookmark off cleanly
        val farAway = findMatchingGospelBookmark(
            bookmarks = listOf(normalBm),
            isPagedMode = false,
            pagePermilleStart = 0,
            pagePermilleEnd = 1000,
            isLastPage = false,
            pageVerseNumbers = emptySet(),
            scrollPx = 50,
            maxScrollPx = 950,
            isFullScreen = true,
            chromeDeltaPx = 400,
            topVisibleVerseNumbers = emptySet(),
        )
        assertNull(farAway)

        // Short chapter fitting on 1 full screen (maxScroll = 0) still matches its bookmark
        val singleScreenMatch = findMatchingGospelBookmark(
            bookmarks = listOf(normalBm),
            isPagedMode = false,
            pagePermilleStart = 0,
            pagePermilleEnd = 1000,
            isLastPage = true,
            pageVerseNumbers = emptySet(),
            scrollPx = 0,
            maxScrollPx = 0,
            isFullScreen = true,
            chromeDeltaPx = 400,
            topVisibleVerseNumbers = emptySet(),
        )
        assertNotNull(singleScreenMatch)

        // Paged mode: bookmark at 380 matches repaginated full-screen page spanning 260..510
        val pagedBm = normalBm.copy(id = 2L, scrollPermille = 380, verseNumber = null)
        val matchedOnPage = findMatchingGospelBookmark(
            bookmarks = listOf(pagedBm),
            isPagedMode = true,
            pagePermilleStart = 260,
            pagePermilleEnd = 510,
            isLastPage = false,
            pageVerseNumbers = emptySet(),
            scrollPx = 0,
            maxScrollPx = 0,
            isFullScreen = true,
            chromeDeltaPx = 400,
            topVisibleVerseNumbers = emptySet(),
        )
        assertNotNull(matchedOnPage)
        assertEquals(2L, matchedOnPage.id)
    }

    @Test
    fun wheelPageCallbacksAlwaysInvokeLatestPaginatedClosure() {
        val callbacks = WheelPageCallbacks()
        var currentPage = 0
        val totalPages = 5
        var chapterAdvances = 0

        fun rebind() {
            val capturedPage = currentPage
            callbacks.goNext = {
                if (capturedPage < totalPages - 1) {
                    currentPage = capturedPage + 1
                } else {
                    chapterAdvances += 1
                }
            }
            callbacks.goPrev = {
                if (capturedPage > 0) {
                    currentPage = capturedPage - 1
                }
            }
        }

        rebind()
        callbacks.goNext()
        assertEquals(1, currentPage)
        assertEquals(0, chapterAdvances)

        rebind()
        callbacks.goNext()
        assertEquals(2, currentPage)
        assertEquals(0, chapterAdvances)

        rebind()
        callbacks.goPrev()
        assertEquals(1, currentPage)
    }

    @Test
    fun studyBackupRoundTripsAndDeduplicatesCleanly() {
        val bookmarks = listOf(
            BookmarkEntity(
                id = 1,
                contentId = "scripture/bofm/1-ne/1",
                title = "1 Nephi 1:1",
                snippet = "I, Nephi, having been born of goodly parents...",
                verseNumber = 1,
                scrollPermille = 50,
            ),
        )
        val notes = listOf(
            NoteEntity(
                id = 1,
                contentId = "scripture/bofm/1-ne/1",
                bookTitle = "1 Nephi",
                chapterTitle = "1 Nephi 1",
                anchorsEncoded = "0:0:9",
                quotedText = "I, Nephi",
                noteText = "Gratitude for parents",
                scrollPermille = 50,
            ),
        )

        val encoded = GospelStudyBackup.encodeBackupJson(bookmarks, notes)
        val decoded = GospelStudyBackup.decodeBackupJson(encoded)
        assertEquals(1, decoded.bookmarks.size)
        assertEquals(1, decoded.notes.size)

        // Importing the same backup again produces 0 duplicates
        assertEquals(0, GospelStudyBackup.filterNewBookmarks(bookmarks, decoded.bookmarks).size)
        assertEquals(0, GospelStudyBackup.filterNewNotes(notes, decoded.notes).size)

        // ZIP archive includes README.txt, JSON, and Markdown
        val zipBytes = GospelStudyBackup.exportStudyZipBytes(bookmarks, notes)
        val names = mutableSetOf<String>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                names += e.name
                e = zis.nextEntry
            }
        }
        assertTrue("README.txt" in names)
        assertTrue(GospelStudyBackup.BACKUP_JSON_NAME in names)
        assertTrue(GospelStudyBackup.BACKUP_MD_NAME in names)
    }

    @Test
    fun gospelEntryPointExposesStudyBackupImportAndExportJob() {
        val manifest = ToolEntryPoint.getToolManagerManifest()
        assertEquals("Gospel Library", manifest.title)
        val leaves = manifest.roots.filterIsInstance<ClientLeafNode>()
        val browsers = leaves.mapNotNull { it.spec as? FileBrowserSpec }
        val jobs = leaves.mapNotNull { it.spec as? JobSpec }

        assertTrue(browsers.any { it.path == "study_backup" })
        assertTrue(leaves.any { (it.spec as? FileBrowserSpec)?.path == "study_backup" && it.canBeBackedUp })
        assertTrue(browsers.any { it.path == "import" })
        assertTrue(jobs.any { it.path == GOSPEL_EXPORT_JOB_KEY })
    }

    @Test
    fun multiClickClassifierHandlesSingleDoubleAndInstantTripleClick() {
        val instantDouble = WheelMultiClickClassifier(clickWindowMs = 360L)

        // Single click commits cleanly
        val d1 = instantDouble.onPress(1_000L)
        assertTrue(d1 is WheelPressDecision.ScheduleSingle)
        assertTrue(instantDouble.commitPending(1_000L, 1))

        // Default classifier triggers instant double-click on the 2nd press
        val d2a = instantDouble.onPress(2_000L)
        assertTrue(d2a is WheelPressDecision.ScheduleSingle)
        assertEquals(WheelPressDecision.TriggerDoubleNow, instantDouble.onPress(2_180L))
        assertFalse(instantDouble.commitPending(2_000L, 1))

        // Optional triple-click mode schedules double and fires triple immediately on 3rd press
        val tripleMode = WheelMultiClickClassifier(
            clickWindowMs = 360L,
            tripleWindowMs = 300L,
            enableTripleClick = true,
        )
        assertTrue(tripleMode.onPress(3_000L) is WheelPressDecision.ScheduleSingle)
        assertTrue(tripleMode.onPress(3_150L) is WheelPressDecision.ScheduleDouble)
        assertEquals(WheelPressDecision.TriggerTripleNow, tripleMode.onPress(3_320L))
    }

    @Test
    fun spinToFlyAccelerationRampsOnSustainedSpinAndResetsOnPauseOrDisable() {
        val accelEngine = SmoothWheelScrollEngine()
        val linearEngine = SmoothWheelScrollEngine()

        // Sustained fast spin: 12 ticks at 40ms intervals
        var t = 1_000L
        repeat(12) { idx ->
            accelEngine.onPulse(
                direction = 1,
                nowMs = t,
                actualScrollPx = accelEngine.currentPx,
                maxScrollPx = 20_000f,
                baseStepPx = 40f,
                isGliding = idx > 0,
                accelerationEnabled = true,
            )
            linearEngine.onPulse(
                direction = 1,
                nowMs = t,
                actualScrollPx = linearEngine.currentPx,
                maxScrollPx = 20_000f,
                baseStepPx = 40f,
                isGliding = idx > 0,
                accelerationEnabled = false,
            )
            accelEngine.stepFrame(0.016f, 20_000f)
            linearEngine.stepFrame(0.016f, 20_000f)
            t += 40L
        }
        // Sustained spin accelerates well beyond fixed linear steps
        assertTrue(
            accelEngine.targetPx > linearEngine.targetPx * 2.5f,
            "Expected Spin-to-Fly target (${accelEngine.targetPx}) > 2.5x linear (${linearEngine.targetPx})",
        )
        assertEquals(WheelSensitivity.FINE, WheelSensitivity.fromName("FINE"))
        assertEquals(WheelSensitivity.BALANCED, WheelSensitivity.fromName("unknown"))
    }
}
