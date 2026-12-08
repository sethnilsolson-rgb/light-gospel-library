package com.thelightphone.gospellibrary

import com.thelightphone.gospellibrary.data.GospelStudyBackup
import com.thelightphone.gospellibrary.db.BookmarkEntity
import com.thelightphone.gospellibrary.db.NoteEntity
import com.thelightphone.gospellibrary.ui.LIGHT_KEYCODE_ROTARY_BUTTON_PRESS
import com.thelightphone.gospellibrary.ui.LIGHT_KEYCODE_ROTARY_TURN_DOWN
import com.thelightphone.gospellibrary.ui.LIGHT_KEYCODE_ROTARY_TURN_UP
import com.thelightphone.gospellibrary.ui.SmoothWheelScrollEngine
import com.thelightphone.gospellibrary.ui.WheelClickDecision
import com.thelightphone.gospellibrary.ui.WheelPageCallbacks
import com.thelightphone.gospellibrary.ui.WheelPageClickTracker
import com.thelightphone.gospellibrary.ui.WheelReaderAction
import com.thelightphone.gospellibrary.ui.resolveWheelReaderAction
import com.thelightphone.toolmanager.ClientLeafNode
import com.thelightphone.toolmanager.FileBrowserSpec
import com.thelightphone.toolmanager.JobSpec
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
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

        // First 60fps frame moves a smooth fraction (~23px), never teleporting the full 100px
        val firstStep = engine.stepFrame(dtSec = 1f / 60f, maxScrollPx = 3_000f)
        assertTrue(firstStep in 15f..35f, "Expected smooth first-frame step, got $firstStep")

        // Converges cleanly to target without overshoot
        var total = firstStep
        repeat(40) {
            if (!engine.isSettled) {
                total += engine.stepFrame(dtSec = 1f / 60f, maxScrollPx = 3_000f)
            }
        }
        assertTrue(engine.isSettled)
        assertEquals(100f, total, 1.0f)

        // Rapid continuous pulses accumulate smoothly and reverse immediately on opposite turn
        engine.onPulse(1, 2_000L, 100f, 3_000f, 100f, isGliding = false)
        engine.onPulse(1, 2_030L, 100f, 3_000f, 100f, isGliding = true)
        assertTrue(engine.targetPx > 250f)

        engine.onPulse(-1, 2_060L, 100f, 3_000f, 100f, isGliding = true)
        assertEquals(0f, engine.targetPx, 0.01f)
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
}
