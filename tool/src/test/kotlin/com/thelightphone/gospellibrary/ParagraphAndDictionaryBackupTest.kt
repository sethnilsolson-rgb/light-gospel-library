package com.thelightphone.gospellibrary

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.thelightphone.gospellibrary.data.BibleParagraphBreaks
import com.thelightphone.gospellibrary.data.BibleTranslationService
import com.thelightphone.gospellibrary.data.Bom1830ParagraphBreaks
import com.thelightphone.gospellibrary.data.GospelBackupMirrorStatus
import com.thelightphone.gospellibrary.data.GospelStudyBackup
import com.thelightphone.gospellibrary.data.GospelStudyImportResult
import com.thelightphone.gospellibrary.data.LanguageDictionaryService
import com.thelightphone.gospellibrary.data.StandardWorksData
import com.thelightphone.toolmanager.ClientLeafNode
import com.thelightphone.toolmanager.FileBrowserSpec
import com.thelightphone.toolmanager.JobSpec
import com.thelightphone.gospellibrary.db.BookmarkEntity
import com.thelightphone.gospellibrary.db.HighlightEntity
import com.thelightphone.gospellibrary.db.LastReadEntity
import com.thelightphone.gospellibrary.db.NoteEntity
import com.thelightphone.gospellibrary.model.BibleTranslation
import com.thelightphone.gospellibrary.model.ContentType
import com.thelightphone.gospellibrary.model.ContentVerse
import com.thelightphone.gospellibrary.model.DictionaryScopeHelper
import com.thelightphone.gospellibrary.model.EnglishDictionaryPack
import com.thelightphone.gospellibrary.model.ParagraphModeFormatter
import com.thelightphone.gospellibrary.model.StudySessionReducer
import com.thelightphone.gospellibrary.model.StudySessionState
import com.thelightphone.gospellibrary.model.WordAnchor
import com.thelightphone.gospellibrary.model.WordNoteUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

class ParagraphAndDictionaryBackupTest {

    @Test
    fun `paragraph mode groups scripture verses while keeping inline verse numbers visible and mappable`() {
        val verses = listOf(
            ContentVerse(1, "I, Nephi, having been born of goodly parents, therefore I was taught somewhat in all the learning of my father."),
            ContentVerse(2, "Yea, I make a record in the language of my father, which consists of the learning of the Jews and the language of the Egyptians."),
            ContentVerse(3, "And I know that the record which I make is true; and I make it with mine own hand; and I make it according to my knowledge."),
            ContentVerse(4, "And it came to pass in the commencement of the first year of the reign of Zedekiah, king of Judah, my father Lehi dwelt at Jerusalem."),
            ContentVerse(5, "Wherefore it came to pass that my father, Lehi, as he went forth prayed unto the Lord, yea, even with all his heart."),
        )

        val paragraphs = ParagraphModeFormatter.groupVerses(verses, ContentType.SCRIPTURE)
        assertTrue("Expected fewer flowing paragraphs than raw verses", paragraphs.size in 1..3)

        // Every verse number 1..5 must be visible inside combinedText
        val allText = paragraphs.joinToString("\n") { it.combinedText }
        for (n in 1..5) {
            assertTrue("Verse number $n should remain visible inline", allText.contains("$n\u00A0"))
        }

        // Exact bidirectional mapping: tapping a word inside verse 2 maps back to sourceIndex=1, verseNumber=2
        val firstPara = paragraphs.first()
        val seg2 = firstPara.segments.first { it.verseNumber == 2 }
        val recordIdxInVerse2 = verses[1].text.indexOf("record")
        assertTrue(recordIdxInVerse2 > 0)
        val combinedOffset = seg2.textStart + recordIdxInVerse2
        val mapped = firstPara.mapCombinedOffsetToSource(combinedOffset)
        assertNotNull(mapped)
        assertEquals(1, mapped!!.sourceIndex)
        assertEquals(2, mapped.verseNumber)
        assertEquals(recordIdxInVerse2, mapped.charIndexInSource)

        val anchor = WordNoteUtils.extractWordAnchor(verses[1].text, mapped.sourceIndex, mapped.charIndexInSource)
        assertNotNull(anchor)
        assertEquals("record", WordNoteUtils.extractWordText(verses[1].text, anchor!!))

        // Saved underlines render cleanly onto flowing AnnotatedString
        val annotated = firstPara.buildAnnotatedText(
            savedAnchors = listOf(anchor),
            verseNumberColor = Color.Gray,
            verseNumberFontSize = 12.sp,
        )
        assertTrue(annotated.spanStyles.size >= firstPara.segments.size + 1)
    }

    @Test
    fun `paragraph mode merges short talk paragraphs and preserves standalone headings`() {
        val talkParagraphs = listOf(
            ContentVerse(null, "A Living Witness"),
            ContentVerse(1, "Brothers and sisters, I am grateful to speak with you today."),
            ContentVerse(2, "The Lord knows each of us by name and hears our prayers."),
            ContentVerse(3, "When we turn our hearts to Him, peace follows."),
        )

        val grouped = ParagraphModeFormatter.groupVerses(talkParagraphs, ContentType.GENERAL_CONFERENCE)
        assertEquals("Heading should stay standalone and short body paragraphs merge", 2, grouped.size)
        assertEquals("A Living Witness", grouped[0].combinedText)
        assertTrue(grouped[1].combinedText.contains("1\u00A0"))
        assertTrue(grouped[1].combinedText.contains("2\u00A0"))
        assertTrue(grouped[1].combinedText.contains("3\u00A0"))
        assertFalse(ParagraphModeFormatter.supportsParagraphMode(ContentType.HYMN))
    }

    @Test
    fun `dictionary scope resolves book override then volume override then global default`() {
        val overrides = mapOf(
            "vol:bofm" to EnglishDictionaryPack.WEBSTER_1828.id,
            "book:bofm/2-ne" to EnglishDictionaryPack.CONCISE_GCIDE.id,
            "vol:gc" to EnglishDictionaryPack.MODERN_WORDSET.id,
        )

        // Book override beats volume override
        assertEquals(
            EnglishDictionaryPack.CONCISE_GCIDE.id,
            DictionaryScopeHelper.resolvePreferredDictId(
                contentId = "scripture/bofm/2-ne/2",
                overrides = overrides,
                globalDictId = EnglishDictionaryPack.ONLINE_MODERN.id,
            ),
        )

        // Volume override applies when book has no override
        assertEquals(
            EnglishDictionaryPack.WEBSTER_1828.id,
            DictionaryScopeHelper.resolvePreferredDictId(
                contentId = "scripture/bofm/1-ne/3",
                overrides = overrides,
                globalDictId = EnglishDictionaryPack.ONLINE_MODERN.id,
            ),
        )

        // General Conference uses its volume favorite
        assertEquals(
            EnglishDictionaryPack.MODERN_WORDSET.id,
            DictionaryScopeHelper.resolvePreferredDictId(
                contentId = "gc/2026-10/test-talk",
                overrides = overrides,
                globalDictId = EnglishDictionaryPack.WEBSTER_1828.id,
            ),
        )

        // Unconfigured volume falls back to global default
        assertEquals(
            EnglishDictionaryPack.ONLINE_MODERN.id,
            DictionaryScopeHelper.resolvePreferredDictId(
                contentId = "scripture/nt/john/3",
                overrides = overrides,
                globalDictId = EnglishDictionaryPack.ONLINE_MODERN.id,
            ),
        )
    }

    @Test
    fun `wordset gcide and free dictionary api parsers extract clean English definitions`() {
        val wordsetSample = """
            {
              "faith": {
                "word": "faith",
                "meanings": [
                  {
                    "speech_part": "noun",
                    "def": "complete trust or confidence in someone or something",
                    "example": "This restores one's faith in humanity."
                  }
                ]
              }
            }
        """.trimIndent()
        val wsEntries = LanguageDictionaryService.parseWordsetJson(wordsetSample)
        assertEquals(1, wsEntries.size)
        assertEquals("faith", wsEntries[0].headword)
        assertTrue(wsEntries[0].definition.contains("(noun)"))

        val gcideParsed = LanguageDictionaryService.parseGcideCsvRow("\"Charity\",\"n.\",\"Love, benevolence, good will.\"")
        assertNotNull(gcideParsed)
        assertEquals("charity", gcideParsed!!.first)
        assertTrue(gcideParsed.second.contains("Love, benevolence"))

        val apiSample = """
            [
              {
                "word": "hope",
                "phonetic": "/hoʊp/",
                "meanings": [
                  {
                    "partOfSpeech": "noun",
                    "definitions": [
                      {"definition": "A feeling of expectation and desire for a certain thing to happen."}
                    ]
                  }
                ]
              }
            ]
        """.trimIndent()
        val apiParsed = LanguageDictionaryService.parseFreeDictionaryApiJson(apiSample)
        assertNotNull(apiParsed)
        assertEquals("hope", apiParsed!!.first)
        assertTrue(apiParsed.second.contains("/hoʊp/"))
    }

    @Test
    fun `study backup v2 round-trips notes bookmarks highlights lastRead and per-volume dictionary settings`() {
        val bookmarks = listOf(
            BookmarkEntity(
                contentId = "scripture/bofm/1-ne/3",
                title = "1 Nephi 3:7",
                snippet = "I will go and do",
                verseNumber = 7,
                scrollPermille = 320,
                createdAt = 1_700_000_000_000L,
            )
        )
        val notes = listOf(
            NoteEntity(
                contentId = "scripture/bofm/1-ne/3",
                bookTitle = "1 Nephi",
                chapterTitle = "1 Nephi 3",
                anchorsEncoded = WordNoteUtils.encodeAnchors(listOf(WordAnchor(6, 0, 10))),
                quotedText = "I will go and do",
                noteText = "Obedience opens the way.",
                scrollPermille = 320,
                createdAt = 1_700_000_000_000L,
                updatedAt = 1_700_000_005_000L,
            )
        )
        val highlights = listOf(
            HighlightEntity(contentId = "scripture/bofm/1-ne/3", verseNumber = 7, createdAt = 1_700_000_000_000L)
        )
        val lastRead = LastReadEntity(
            contentId = "scripture/bofm/1-ne/3",
            title = "1 Nephi 3",
            subtitle = "Book of Mormon",
            scrollPermille = 320,
            updatedAt = 1_700_000_010_000L,
        )
        val settings = mapOf(
            "paragraphMode" to "true",
            "bookmarkOnLeft" to "true",
            "globalEnglishDict" to EnglishDictionaryPack.WEBSTER_1828.id,
            "dictOverride.vol:gc" to EnglishDictionaryPack.MODERN_WORDSET.id,
            "dictOverride.book:bofm/2-ne" to EnglishDictionaryPack.CONCISE_GCIDE.id,
        )

        val zipBytes = GospelStudyBackup.exportStudyZipBytes(
            bookmarks = bookmarks,
            notes = notes,
            highlights = highlights,
            lastRead = lastRead,
            settings = settings,
        )

        var jsonPayload: String? = null
        var hasMarkdown = false
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == GospelStudyBackup.BACKUP_JSON_NAME) {
                    jsonPayload = zis.readBytes().toString(Charsets.UTF_8)
                } else if (entry.name == GospelStudyBackup.BACKUP_MD_NAME) {
                    hasMarkdown = true
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        assertNotNull(jsonPayload)
        assertTrue(hasMarkdown)

        val decoded = GospelStudyBackup.decodeBackupJson(jsonPayload!!)
        assertEquals(2, decoded.formatVersion)
        assertEquals(1, decoded.bookmarks.size)
        assertEquals(1, decoded.notes.size)
        assertEquals(1, decoded.highlights.size)
        assertEquals("scripture/bofm/1-ne/3", decoded.lastRead?.contentId)
        assertEquals("true", decoded.settings["paragraphMode"])
        assertEquals(EnglishDictionaryPack.MODERN_WORDSET.id, decoded.settings["dictOverride.vol:gc"])
        assertEquals(EnglishDictionaryPack.CONCISE_GCIDE.id, decoded.settings["dictOverride.book:bofm/2-ne"])

        // Deduplication check on highlights
        val deduped = GospelStudyBackup.filterNewHighlights(highlights, decoded.highlights)
        assertTrue(deduped.isEmpty())
    }

    private fun resolveAssetFile(relativeAssetPath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relativeAssetPath"),
            File("tool/src/main/assets/$relativeAssetPath"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate asset $relativeAssetPath from ${File(".").absolutePath}")
    }

    @Test
    fun `1830 Book of Mormon paragraph breaks asset covers all 239 chapters and drives strict paragraph grouping`() {
        val assetFile = resolveAssetFile(Bom1830ParagraphBreaks.ASSET_PATH)
        Bom1830ParagraphBreaks.ensureLoaded { path ->
            if (path == Bom1830ParagraphBreaks.ASSET_PATH) assetFile.inputStream() else null
        }

        assertEquals(239, Bom1830ParagraphBreaks.chapterCount())
        val firstNephi1 = Bom1830ParagraphBreaks.getParagraphStartVerses("scripture/bofm/1-ne/1")
        assertEquals(setOf(1, 4, 6, 7, 9, 12, 14, 18, 19, 20), firstNephi1)

        // Alias & shorthand normalization
        assertEquals(setOf(1), Bom1830ParagraphBreaks.getParagraphStartVerses("scripture/bofm/moroni/10"))
        assertEquals(setOf(1), Bom1830ParagraphBreaks.getParagraphStartVerses("bofm/moro/10"))
        assertNull(Bom1830ParagraphBreaks.getParagraphStartVerses("scripture/nt/john/1"))

        // Strict 1830 grouping: 10 verses with breaks at {1, 4, 8} must produce exactly 3 paragraphs
        val syntheticVerses = (1..10).map { n ->
            ContentVerse(n, "Verse $n text with plenty of words so a heuristic would normally split it earlier. ".repeat(3))
        }
        val grouped = ParagraphModeFormatter.groupVerses(
            verses = syntheticVerses,
            type = ContentType.SCRIPTURE,
            paragraphStartVerses = setOf(1, 4, 8),
        )
        assertEquals(3, grouped.size)
        assertEquals(setOf(1, 2, 3), grouped[0].verseNumbers)
        assertEquals(setOf(4, 5, 6, 7), grouped[1].verseNumbers)
        assertEquals(setOf(8, 9, 10), grouped[2].verseNumbers)
    }

    @Test
    fun `bundled Joseph Smith Translation Bible asset loads all 65 books and handles Song of Solomon`() {
        val jstFile = resolveAssetFile(BibleTranslationService.JST_ASSET_PATH)
        val provider: (String) -> java.io.InputStream? = { path ->
            if (path == BibleTranslationService.JST_ASSET_PATH) jstFile.inputStream() else null
        }

        val allBooks = BibleTranslationService.ensureJstLoaded(provider)
        assertNotNull(allBooks)
        assertEquals(65, allBooks!!.size)

        // Verify iconic JST passages
        val john1 = BibleTranslationService.loadChapterVerses(
            filesDir = null,
            translation = BibleTranslation.JST,
            volumeId = "nt",
            bookId = "john",
            chapterNum = 1,
            assetStreamProvider = provider,
        )
        assertNotNull(john1)
        assertTrue(john1!!.first().text.startsWith("In the beginning was the gospel preached through the Son."))

        val gen1 = BibleTranslationService.loadChapterVerses(
            filesDir = null,
            translation = BibleTranslation.JST,
            volumeId = "ot",
            bookId = "gen",
            chapterNum = 1,
            assetStreamProvider = provider,
        )
        assertNotNull(gen1)
        assertTrue(gen1!!.first().text.contains("the Lord spake unto Moses"))

        val cor15 = BibleTranslationService.loadChapterVerses(
            filesDir = null,
            translation = BibleTranslation.JST,
            volumeId = "nt",
            bookId = "1-cor",
            chapterNum = 15,
            assetStreamProvider = provider,
        )
        assertNotNull(cor15)
        assertTrue(cor15!!.any { it.number == 40 && it.text.contains("telestial", ignoreCase = true) })

        // Verify Song of Solomon returns the clear historical note
        val song1 = BibleTranslationService.loadChapterVerses(
            filesDir = null,
            translation = BibleTranslation.JST,
            volumeId = "ot",
            bookId = "song",
            chapterNum = 1,
            assetStreamProvider = provider,
        )
        assertNotNull(song1)
        assertEquals(1, song1!!.size)
        assertNull(song1.first().number)
        assertTrue(song1.first().text.contains("not inspired writings", ignoreCase = true))
    }

    @Test
    fun `study screens enforce strict cap of 5, prevent duplicates, and preserve exact scroll and translation`() {
        var state = StudySessionState()
        var seq = 1
        fun nextId() = "s${seq++}"

        // Initial open creates 1 screen
        state = StudySessionReducer.openExternalOrSyncActive(
            state = state,
            contentId = "scripture/ot/gen/1",
            title = "Genesis 1",
            subtitle = "Old Testament",
            scrollPermille = 0,
            bibleTranslationId = BibleTranslation.JST.id,
            nowMs = 100L,
            newIdProvider = ::nextId,
        )
        assertEquals(1, state.screens.size)
        assertEquals("s1", state.activeScreenId)

        // Normal jump updates active screen in place (no orphan screen created!) and records trail
        state = StudySessionReducer.openExternalOrSyncActive(
            state = state,
            contentId = "scripture/ot/ex/20",
            title = "Exodus 20",
            subtitle = "Old Testament",
            scrollPermille = 0,
            bibleTranslationId = BibleTranslation.KJV.id,
            departingScrollPermille = 420,
            departingTranslationId = BibleTranslation.JST.id,
            nowMs = 200L,
            newIdProvider = ::nextId,
        )
        assertEquals(1, state.screens.size)
        assertEquals("scripture/ot/ex/20", state.activeScreen?.contentId)
        assertEquals("scripture/ot/gen/1", state.previousTrailEntry?.contentId)
        assertEquals(420, state.previousTrailEntry?.scrollPermille)
        assertEquals(BibleTranslation.JST.id, state.previousTrailEntry?.bibleTranslationId)

        // Ping-pong cross-reference trail: back -> Genesis 1 (420, JST), forward -> Exodus 20 (610, KJV)
        val (afterBack, backDest) = StudySessionReducer.goBackInTrail(
            state = state,
            currentScrollPermille = 610,
            currentTranslationId = BibleTranslation.KJV.id,
            nowMs = 300L,
        )
        assertNotNull(backDest)
        assertEquals("scripture/ot/gen/1", backDest!!.contentId)
        assertEquals(420, backDest.scrollPermille)
        assertEquals(BibleTranslation.JST.id, backDest.bibleTranslationId)
        assertEquals("scripture/ot/ex/20", afterBack.nextTrailEntry?.contentId)

        val (afterForward, fwdDest) = StudySessionReducer.goForwardInTrail(
            state = afterBack,
            currentScrollPermille = 450,
            currentTranslationId = BibleTranslation.JST.id,
            nowMs = 400L,
        )
        assertNotNull(fwdDest)
        assertEquals("scripture/ot/ex/20", fwdDest!!.contentId)
        assertEquals(610, fwdDest.scrollPermille)
        state = afterForward

        // Explicitly open 4 more screens -> hits strict cap of 5
        val extras = listOf(
            "scripture/bofm/1-ne/1" to "1 Nephi 1",
            "scripture/bofm/2-ne/2" to "2 Nephi 2",
            "scripture/nt/john/1" to "John 1",
            "scripture/dc/sections/76" to "D&C 76",
        )
        for ((idx, pair) in extras.withIndex()) {
            state = StudySessionReducer.openInNewScreen(
                state = state,
                contentId = pair.first,
                title = pair.second,
                subtitle = "Scriptures",
                departingScrollPermille = 250 + idx * 50,
                departingTranslationId = BibleTranslation.KJV.id,
                nowMs = 500L + idx * 100L,
                newIdProvider = ::nextId,
            )
        }
        assertEquals(StudySessionReducer.MAX_STUDY_SCREENS, state.screens.size)
        assertFalse(state.canAddScreen)

        // Attempting to add a 6th screen never exceeds MAX_STUDY_SCREENS (5)
        state = StudySessionReducer.openInNewScreen(
            state = state,
            contentId = "scripture/pgp/moses/1",
            title = "Moses 1",
            subtitle = "Pearl of Great Price",
            nowMs = 950L,
            newIdProvider = ::nextId,
        )
        assertEquals(StudySessionReducer.MAX_STUDY_SCREENS, state.screens.size)

        // Deduplication: opening an already-open contentId activates it without duplicating
        val existingJohnId = state.screens.first { it.contentId == "scripture/nt/john/1" }.id
        state = StudySessionReducer.openInNewScreen(
            state = state,
            contentId = "scripture/nt/john/1",
            title = "John 1",
            subtitle = "New Testament",
            nowMs = 1000L,
            newIdProvider = ::nextId,
        )
        assertEquals(existingJohnId, state.activeScreenId)
        assertEquals(5, state.screens.size)

        // Switching screens snapshots departing scroll position accurately
        val targetFirst = state.screens.first()
        state = StudySessionReducer.switchToScreen(
            state = state,
            targetScreenId = targetFirst.id,
            departingScrollPermille = 777,
            departingTranslationId = BibleTranslation.JST.id,
            nowMs = 1100L,
        )
        assertEquals(targetFirst.id, state.activeScreenId)
        val savedJohn = state.screens.first { it.id == existingJohnId }
        assertEquals(777, savedJohn.scrollPermille)
        assertEquals(BibleTranslation.JST.id, savedJohn.bibleTranslationId)

        // Persistence round-trip preserves screens, active ID, scroll positions, and back trail
        val encoded = StudySessionReducer.encodeState(state)
        val decoded = StudySessionReducer.decodeState(encoded)
        assertEquals(state.screens.size, decoded.screens.size)
        assertEquals(state.activeScreenId, decoded.activeScreenId)
        assertEquals(777, decoded.screens.first { it.id == existingJohnId }.scrollPermille)
        assertTrue(decoded.backTrail.isNotEmpty())

        // Closing active screen cleanly activates the most recently used remaining screen
        val closedActive = StudySessionReducer.closeScreen(state, state.activeScreenId!!)
        assertEquals(4, closedActive.screens.size)
        assertNotNull(closedActive.activeScreen)

        // Close others leaves only the active screen
        val onlyOne = StudySessionReducer.closeOtherScreens(closedActive)
        assertEquals(1, onlyOne.screens.size)
        assertTrue(onlyOne.canAddScreen)
    }

    @Test
    fun `Light Phone Dashboard manifest exposes auto-synced backup, import, and zip export`() {
        val manifest = ToolEntryPoint.getToolManagerManifest()
        assertEquals("Gospel Library", manifest.title)
        val leaves = manifest.roots.filterIsInstance<ClientLeafNode>()
        assertEquals(3, leaves.size)

        val studyBackupLeaf = leaves.first { (it.spec as? FileBrowserSpec)?.path == "study_backup" }
        assertTrue(studyBackupLeaf.canBeBackedUp)
        assertFalse((studyBackupLeaf.spec as FileBrowserSpec).headerText.isNullOrBlank())

        val importLeaf = leaves.first { (it.spec as? FileBrowserSpec)?.path == "import" }
        assertFalse(importLeaf.canBeBackedUp)
        assertFalse((importLeaf.spec as FileBrowserSpec).headerText.isNullOrBlank())

        val exportLeaf = leaves.first { (it.spec as? JobSpec)?.path == GOSPEL_EXPORT_JOB_KEY }
        assertFalse((exportLeaf.spec as JobSpec).headerText.isNullOrBlank())
    }

    @Test
    fun `hasExternalMirrorUpdate detects Cloud Backup restores and external Dashboard replacements`() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "gospel-dash-test-${System.nanoTime()}")
        tempDir.mkdirs()
        try {
            // Fresh install with no mirror yet -> no external update
            assertFalse(GospelStudyBackup.hasExternalMirrorUpdate(tempDir))

            // Simulate LightOS Cloud Backup restoring study_backup/gospel_study_backup.json
            // without an internal gospel_backup_mirror.meta file
            val mirrorDir = GospelStudyBackup.studyBackupDir(tempDir)
            val mirrorJsonFile = File(mirrorDir, GospelStudyBackup.BACKUP_JSON_NAME)
            val restoredPayload = GospelStudyBackup.encodeBackupJson(
                bookmarks = listOf(
                    BookmarkEntity(
                        contentId = "scripture/bofm/1-ne/3",
                        title = "1 Nephi 3:7",
                        snippet = "I will go and do",
                        verseNumber = 7,
                        scrollPermille = 150,
                    )
                ),
                notes = emptyList(),
            ).toByteArray(Charsets.UTF_8)
            mirrorJsonFile.writeBytes(restoredPayload)
            assertTrue(GospelStudyBackup.hasExternalMirrorUpdate(tempDir))

            // Once Gospel Library records its baseline SHA-256 meta, local state is in sync
            GospelStudyBackup.mirrorMetaFile(tempDir)
                .writeText(GospelStudyBackup.sha256Hex(restoredPayload), Charsets.UTF_8)
            assertFalse(GospelStudyBackup.hasExternalMirrorUpdate(tempDir))

            // If user replaces study_backup/gospel_study_backup.json via Light Phone Dashboard,
            // hash changes and is detected immediately
            val updatedPayload = GospelStudyBackup.encodeBackupJson(
                bookmarks = emptyList(),
                notes = listOf(
                    NoteEntity(
                        contentId = "scripture/bofm/moro/10",
                        bookTitle = "Moroni",
                        chapterTitle = "Moroni 10",
                        anchorsEncoded = "4:0:5",
                        quotedText = "ask God",
                        noteText = "Promise of Moroni",
                    )
                ),
            ).toByteArray(Charsets.UTF_8)
            mirrorJsonFile.writeBytes(updatedPayload)
            assertTrue(GospelStudyBackup.hasExternalMirrorUpdate(tempDir))

            // Old export zip cleanup removes stale archives cleanly
            val exportDir = File(GospelStudyBackup.sharedRoot(tempDir), GOSPEL_EXPORT_JOB_KEY)
            exportDir.mkdirs()
            val oldZip = File(exportDir, "GospelLibrary-FullBackup-2026-01-01.zip").apply {
                writeText("old")
            }
            val keepTxt = File(exportDir, "notes.txt").apply { writeText("keep") }
            GospelStudyBackup.cleanOldExportZips(tempDir, GOSPEL_EXPORT_JOB_KEY)
            assertFalse(oldZip.exists())
            assertTrue(keepTxt.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `export ZIP README directs users to Light Phone Dashboard and mirror status formats cleanly`() {
        val zipBytes = GospelStudyBackup.exportStudyZipBytes(
            bookmarks = emptyList(),
            notes = emptyList(),
        )
        var readmeText: String? = null
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "README.txt") {
                    readmeText = zis.readBytes().toString(Charsets.UTF_8)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertNotNull(readmeText)
        val resolvedReadme = requireNotNull(readmeText)
        assertTrue(resolvedReadme.contains("Light Phone Dashboard"))
        assertTrue(resolvedReadme.contains("Restore / Import Backup"))

        assertEquals("No notes or bookmarks yet", GospelBackupMirrorStatus().countsSummary())
        assertEquals(
            "2 notes · 1 bookmark · 3 highlights",
            GospelBackupMirrorStatus(noteCount = 2, bookmarkCount = 1, highlightCount = 3).countsSummary(),
        )

        val combined = GospelStudyImportResult(notesAdded = 1, filesProcessed = 1) +
            GospelStudyImportResult(bookmarksAdded = 2, filesProcessed = 1)
        assertTrue(combined.hasChanges)
        assertEquals("Restored 1 note, 2 bookmarks", combined.summaryText())
    }

    @Test
    fun `bible paragraph breaks asset covers all 66 books 1189 chapters and groups OT and NT cleanly`() {
        val assetCandidates = listOf(
            File("src/main/assets/scriptures/bible-paragraphs.txt"),
            File("tool/src/main/assets/scriptures/bible-paragraphs.txt"),
        )
        val assetFile = assetCandidates.firstOrNull { it.exists() }
        assertNotNull("bible-paragraphs.txt asset must exist", assetFile)
        assetFile!!.inputStream().use { BibleParagraphBreaks.loadFromStream(it) }

        assertEquals(1_189, BibleParagraphBreaks.chapterCount())

        // Every single OT & NT chapter in StandardWorksData must resolve to real paragraph breaks
        var verifiedChapters = 0
        for (vol in listOf("ot", "nt")) {
            for (book in StandardWorksData.getBooksForVolume(vol)) {
                for (ch in 1..book.chapterCount) {
                    val contentId = "scripture/$vol/${book.id}/$ch"
                    val breaks = BibleParagraphBreaks.getParagraphStartVerses(contentId)
                    assertNotNull("Missing paragraph breaks for $contentId", breaks)
                    assertTrue("Empty paragraph breaks for $contentId", breaks!!.isNotEmpty())
                    verifiedChapters++
                }
            }
        }
        assertEquals(1_189, verifiedChapters)

        // Genesis 1 (OT)
        val gen1 = BibleParagraphBreaks.getParagraphStartVerses("scripture/ot/gen/1")
        assertNotNull(gen1)
        assertTrue(1 in gen1!!)
        assertTrue(3 in gen1)
        assertTrue(gen1.size >= 8)

        // Psalm 23 (OT poetry stanzas — StandardWorksData slug is "ps")
        val ps23 = BibleParagraphBreaks.getParagraphStartVerses("scripture/ot/ps/23")
        assertNotNull(ps23)
        assertTrue(1 in ps23!!)
        assertTrue(ps23.size >= 2)

        // Isaiah 53 (OT prophecy)
        val isa53 = BibleParagraphBreaks.getParagraphStartVerses("scripture/ot/isa/53")
        assertNotNull(isa53)
        assertTrue(1 in isa53!!)
        assertTrue(4 in isa53)

        // Romans 8 (NT epistle)
        val rom8 = BibleParagraphBreaks.getParagraphStartVerses("scripture/nt/rom/8")
        assertNotNull(rom8)
        assertEquals(setOf(1, 5, 9, 12, 15, 18, 22, 26, 28, 31, 35, 37), rom8)

        // 1 Corinthians 13 (hyphenated NT book ID)
        val cor13 = BibleParagraphBreaks.getParagraphStartVerses("scripture/nt/1-cor/13")
        assertNotNull(cor13)
        assertTrue(1 in cor13!!)
        assertTrue(4 in cor13)
        assertTrue(8 in cor13)

        // Revelation 22 (last chapter of the Bible)
        val rev22 = BibleParagraphBreaks.getParagraphStartVerses("scripture/nt/rev/22")
        assertNotNull(rev22)
        assertTrue(1 in rev22!!)

        // Non-Bible scripture IDs return null
        assertNull(BibleParagraphBreaks.getParagraphStartVerses("scripture/bofm/1-ne/1"))
        assertNull(BibleParagraphBreaks.getParagraphStartVerses("scripture/dc-testament/dc/1"))

        // ParagraphModeFormatter uses Bible breaks cleanly on Romans 8:1-11
        val sampleVerses = (1..11).map { v -> ContentVerse(v, "Romans 8 verse $v text.") }
        val grouped = ParagraphModeFormatter.groupVerses(
            verses = sampleVerses,
            type = ContentType.SCRIPTURE,
            paragraphStartVerses = rom8,
        )
        assertEquals(3, grouped.size)
        assertEquals(listOf(1, 2, 3, 4), grouped[0].segments.map { it.verseNumber })
        assertEquals(listOf(5, 6, 7, 8), grouped[1].segments.map { it.verseNumber })
        assertEquals(listOf(9, 10, 11), grouped[2].segments.map { it.verseNumber })
    }
}
