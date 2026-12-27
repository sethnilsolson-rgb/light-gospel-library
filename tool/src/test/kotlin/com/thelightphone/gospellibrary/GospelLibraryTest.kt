package com.thelightphone.gospellibrary

import com.thelightphone.gospellibrary.data.ComeFollowMeData
import com.thelightphone.gospellibrary.data.ComeFollowMeSyncService
import com.thelightphone.gospellibrary.data.ConferenceParagraphFormatter
import com.thelightphone.gospellibrary.data.ConferenceSyncService
import com.thelightphone.gospellibrary.data.GeneralConferenceData
import com.thelightphone.gospellibrary.data.GospelSearchEngine
import com.thelightphone.gospellibrary.data.HandbookData
import com.thelightphone.gospellibrary.data.HandbookSyncService
import com.thelightphone.gospellibrary.data.LanguageContentService
import com.thelightphone.gospellibrary.data.LanguageDictionaryService
import com.thelightphone.gospellibrary.data.SearchScope
import com.thelightphone.gospellibrary.data.StandardWorksData
import com.thelightphone.gospellibrary.db.LanguageDictEntryEntity
import com.thelightphone.gospellibrary.db.LanguageDictionaryDao
import com.thelightphone.gospellibrary.db.NoteEntity
import com.thelightphone.gospellibrary.model.ContentChapter
import com.thelightphone.gospellibrary.model.ContentType
import com.thelightphone.gospellibrary.model.ContentVerse
import com.thelightphone.gospellibrary.model.GospelLanguage
import com.thelightphone.gospellibrary.model.ReaderFontSize
import com.thelightphone.gospellibrary.model.ReaderPageMode
import com.thelightphone.gospellibrary.model.WordAnchor
import com.thelightphone.gospellibrary.model.WordNoteUtils
import com.thelightphone.gospellibrary.ui.GospelPageSlice
import com.thelightphone.gospellibrary.ui.GospelReaderPage
import com.thelightphone.gospellibrary.ui.GospelReaderPaginator
import com.thelightphone.gospellibrary.ui.GospelTextAnchor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GospelLibraryTest {

    @Test
    fun standardWorksContainsAllFiveVolumes() {
        assertEquals(5, StandardWorksData.volumes.size)
        val ids = StandardWorksData.volumes.map { it.id }
        assertTrue(ids.contains("bofm"))
        assertTrue(ids.contains("nt"))
        assertTrue(ids.contains("ot"))
        assertTrue(ids.contains("dc"))
        assertTrue(ids.contains("pgp"))

        assertEquals(15, StandardWorksData.getBooksForVolume("bofm").size)
        assertEquals(27, StandardWorksData.getBooksForVolume("nt").size)
        assertEquals(39, StandardWorksData.getBooksForVolume("ot").size)
        assertEquals(1, StandardWorksData.getBooksForVolume("dc").size)
        assertEquals(5, StandardWorksData.getBooksForVolume("pgp").size)
    }

    @Test
    fun scriptureChapterLoadingAndSwipeLinks() {
        val nephi1 = StandardWorksData.getChapter("bofm", "1-ne", 1)
        assertEquals("1 Nephi 1", nephi1.title)
        assertTrue(nephi1.verses.isNotEmpty())
        assertEquals(null, nephi1.prevId)
        assertEquals("scripture/bofm/1-ne/2", nephi1.nextId)
        assertEquals("1 Nephi 2", nephi1.nextLabel)

        val matt5 = StandardWorksData.getChapter("nt", "matt", 5)
        assertEquals("Matthew 5", matt5.title)
        assertTrue(matt5.verses.any { it.text.contains("light of the world") })

        val ps23 = StandardWorksData.getChapter("ot", "ps", 23)
        assertEquals("Psalms 23", ps23.title)
        assertTrue(ps23.verses.any { it.text.contains("shepherd") })

        val dc4 = StandardWorksData.getChapter("dc", "sections", 4)
        assertEquals("Section 4", dc4.title)
        assertTrue(dc4.verses.any { it.text.contains("marvelous work") })

        val aOfF = StandardWorksData.getChapter("pgp", "a-of-f", 1)
        assertEquals("Articles of Faith 1", aOfF.title)
        assertTrue(aOfF.verses.any { it.text.contains("We believe in God") })
    }

    @Test
    fun bundledOctober2026ConferenceIsCompleteAndAuthentic() {
        val assetFile = File("src/main/assets/conference/2026-10.json")
        assertTrue(assetFile.exists(), "Bundled October 2026 conference asset must exist at ${assetFile.absolutePath}")

        val loaded = GeneralConferenceData.ensureBundledLoaded { path ->
            File("src/main/assets/$path").takeIf { it.exists() }?.inputStream()
        }
        assertEquals(38, loaded.size, "October 2026 General Conference should contain all 38 talks")

        val periods = GeneralConferenceData.getConferencePeriods()
        assertEquals(1, periods.size)

        val october = periods.first()
        assertEquals("2026-10", october.id)
        assertEquals("October 2026", october.name)
        assertEquals(2026, october.year)
        assertEquals(4, october.sessions.size)

        // Verify every single talk has full authentic paragraphs and NO repetitive placeholder text
        val openingParagraphs = mutableSetOf<String>()
        loaded.forEach { entity ->
            val chapter = GeneralConferenceData.getTalkContent(entity.talkId)
            assertNotNull(chapter, "Chapter should load for ${entity.talkId}")
            assertTrue(chapter.verses.size >= 7, "Talk ${entity.title} should have full text, got ${chapter.verses.size} paragraphs")
            assertFalse(
                chapter.verses.any { it.text.contains("what a sacred privilege it is to assemble together across the nations") },
                "Talk ${entity.title} must not contain placeholder text"
            )
            openingParagraphs.add(chapter.verses.first().text)
        }
        assertTrue(openingParagraphs.size >= 35, "Talks should have distinct authentic openings")

        // Verify specific real October 2026 talks and prev/next navigation
        val gongTalk = GeneralConferenceData.getTalkContent("gc/2026-10/12gong")
        assertNotNull(gongTalk)
        assertEquals("Come to the Lord in His Holy House", gongTalk.title)
        assertTrue(gongTalk.subtitle.orEmpty().contains("Gerrit W. Gong"))
        assertEquals("gc/2026-10/11christofferson", gongTalk.prevId)
        assertEquals("gc/2026-10/13runia", gongTalk.nextId)
        assertTrue(gongTalk.verses.size >= 25)
    }

    @Test
    fun churchOrgHtmlManifestAndTalkParsing() {
        val sampleManifest = """
            <ul class="doc-map">
              <li data-content-type="general-conference-session">
                <h2 class="label"><p class="title">Saturday Morning Session</p></h2>
                <ul class="doc-map">
                  <li><a href="/study/general-conference/2027/04/saturday-morning-session?lang=eng">Session</a></li>
                  <li><a href="/study/general-conference/2027/04/11oaks?lang=eng">Opening Talk</a></li>
                </ul>
              </li>
            </ul>
        """.trimIndent()

        val sessions = ConferenceSyncService.parseChurchOrgManifest(sampleManifest, 2027, "04")
        assertEquals(1, sessions.size)
        assertEquals("Saturday Morning Session", sessions.first().sessionName)
        assertEquals(listOf("/general-conference/2027/04/11oaks"), sessions.first().talkUris)

        val sampleTalkHtml = """
            <header>
              <h1>Walking in Faith</h1>
              <div class="byline">
                <p class="author-name">By President Dallin&nbsp;H. Oaks</p>
                <p class="author-role">President of the Church</p>
              </div>
            </header>
            <div class="body-block">
              <p>Beloved brothers and sisters, we rejoice today.<sup class="marker">1</sup></p>
              <p>Hold fast to the iron rod&mdash;it leads to &ldquo;eternal life.&rdquo;</p>
            </div>
            <footer class="notes"><p>Footnote 1 should not appear.</p></footer>
        """.trimIndent()

        val parsed = ConferenceSyncService.parseChurchOrgTalkHtml(
            talkUri = "/general-conference/2027/04/11oaks",
            htmlBody = sampleTalkHtml,
            fallbackTitle = "Fallback",
            periodId = "2027-04",
            periodName = "April 2027",
            year = 2027,
            monthName = "April",
            sessionName = "Saturday Morning Session",
            sessionOrder = 0,
            talkOrder = 0,
        )

        assertNotNull(parsed)
        assertEquals("gc/2027-04/11oaks", parsed.talkId)
        assertEquals("Walking in Faith", parsed.title)
        assertEquals("President Dallin H. Oaks", parsed.speaker)
        assertEquals("President of the Church", parsed.speakerTitle)
        assertFalse(parsed.paragraphs.contains("Footnote 1"))
        assertFalse(parsed.paragraphs.contains("today.1"))
        assertTrue(parsed.paragraphs.contains("Hold fast to the iron rod—it leads to “eternal life.”"))

        // Verify candidate period generation from Oct 2026 onward
        val candidates = ConferenceSyncService.getCandidateConferencePeriods(2027, 10)
        assertEquals(listOf(2026 to 10, 2027 to 4, 2027 to 10), candidates)
    }

    @Test
    fun autoUpdateConferenceJsonParsing() {
        val sampleJson = """
            {
              "periods": [
                {
                  "id": "2027-04",
                  "name": "April 2027",
                  "year": 2027,
                  "month": "April",
                  "sessions": [
                    {
                      "sessionName": "Sunday Morning Session",
                      "talks": [
                        {
                          "id": "gc/2027-04/sample-talk",
                          "title": "A Future of Peace",
                          "speaker": "President Dallin H. Oaks",
                          "speakerTitle": "President of the Church",
                          "summary": "Finding tranquility in an ever-accelerating world.",
                          "paragraphs": [
                            "Beloved saints around the world, welcome to this blessed morning.",
                            "The Lord continues to guide His people with unceasing love."
                          ]
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val parsedTalks = ConferenceSyncService.parseConferenceJson(sampleJson)
        assertEquals(1, parsedTalks.size)
        val talk = parsedTalks.first()
        assertEquals("gc/2027-04/sample-talk", talk.talkId)
        assertEquals("April 2027", talk.periodName)
        assertEquals(2027, talk.year)
        assertTrue(talk.paragraphs.contains("Beloved saints around the world"))

        val dynamicPeriods = GeneralConferenceData.getConferencePeriods(parsedTalks)
        assertEquals("April 2027", dynamicPeriods.first().name)
        assertEquals(1, dynamicPeriods.first().sessions.size)
        assertEquals("A Future of Peace", dynamicPeriods.first().sessions.first().talks.first().title)
    }

    @Test
    fun readerFontSizeLabels() {
        assertEquals("Normal", ReaderFontSize.REGULAR.label)
        assertEquals("Aa", ReaderFontSize.REGULAR.displayLabel)
        assertEquals("Aa-", ReaderFontSize.COMPACT.displayLabel)
        assertEquals("Aa+", ReaderFontSize.LARGE.displayLabel)
    }

    @Test
    fun gospelLanguagesMetadataAndDownloadableList() {
        assertEquals(13, GospelLanguage.entries.size)
        assertEquals(12, GospelLanguage.downloadableLanguages.size)
        assertFalse(GospelLanguage.downloadableLanguages.contains(GospelLanguage.ENG))
        assertEquals(GospelLanguage.ZHO, GospelLanguage.fromCode("zho"))
        assertEquals(GospelLanguage.ZHS, GospelLanguage.fromCode("zhs"))
        assertEquals(GospelLanguage.SPA, GospelLanguage.fromCode("spa"))
        assertEquals(GospelLanguage.JPN, GospelLanguage.fromCode("jpn"))
        assertEquals(GospelLanguage.CES, GospelLanguage.fromCode("ces"))
        assertEquals(GospelLanguage.ENG, GospelLanguage.fromCode("unknown"))
        // Traditional and Simplified Chinese share the CC-CEDICT dictionary key
        assertEquals(GospelLanguage.ZHO.dictKey, GospelLanguage.ZHS.dictKey)
    }

    @Test
    fun pinyinToneMarksAndCedictParsing() {
        assertEquals("fú yīn", LanguageDictionaryService.formatNumberedPinyin("fu2 yin1"))
        assertEquals("lǜ", LanguageDictionaryService.formatNumberedPinyin("lu:4"))
        assertEquals("nǐ hǎo", LanguageDictionaryService.formatNumberedPinyin("ni3 hao3"))

        val cedictLine = "福音 福音 [fu2 yin1] /gospel/good news/"
        val sameFormEntries = LanguageDictionaryService.parseCedictLine(cedictLine)
        assertEquals(1, sameFormEntries.size)
        assertEquals("福音", sameFormEntries.first().headword)
        assertEquals("fú yīn", sameFormEntries.first().reading)
        assertTrue(sameFormEntries.first().definition.contains("gospel"))

        val tradSimpLine = "耶穌 耶稣 [Ye1 su1] /Jesus/"
        val bothEntries = LanguageDictionaryService.parseCedictLine(tradSimpLine)
        assertEquals(2, bothEntries.size)
        assertTrue(bothEntries.any { it.headword == "耶穌" })
        assertTrue(bothEntries.any { it.headword == "耶稣" })
    }

    @Test
    fun webster1828AndEdict2ParsingAndKjvStemming() {
        val websterRow = "\"FAITH\",\"Belief; the assent of the mind to the truth of what is declared by another.\""
        val websterEntry = LanguageDictionaryService.parseWebster1828CsvRow(websterRow)
        assertNotNull(websterEntry)
        assertEquals("eng_1828", websterEntry.dictKey)
        assertEquals("faith", websterEntry.headword)
        assertTrue(websterEntry.definition.contains("assent of the mind"))

        val edictLine = "福音 [ふくいん] /(n) gospel; good news/(P)/EntL1498700X/"
        val edictEntries = LanguageDictionaryService.parseEdict2Line(edictLine)
        assertTrue(edictEntries.any { it.headword == "福音" && it.reading == "ふくいん" })
        assertTrue(edictEntries.any { it.headword == "ふくいん" && it.definition.contains("gospel") })

        val extracted = LanguageDictionaryService.extractWordAt("For God so loved the world.", 13)
        assertEquals("loved", extracted)

        val kjvCandidates = LanguageDictionaryService.buildWordCandidates("believeth", GospelLanguage.ENG)
        assertTrue(kjvCandidates.contains("believe"), "Expected KJV stem 'believe' in $kjvCandidates")

        val pluralCandidates = LanguageDictionaryService.buildWordCandidates("commandments", GospelLanguage.ENG)
        assertTrue(pluralCandidates.contains("commandment"), "Expected stem 'commandment' in $pluralCandidates")
    }

    @Test
    fun languageContentUriMappingAndHtmlParsing() {
        assertEquals("/scriptures/dc-testament/dc/4", LanguageContentService.buildChurchOrgScriptureUri("dc", "sections", 4))
        assertEquals("/scriptures/bofm/moro/10", LanguageContentService.buildChurchOrgScriptureUri("bofm", "moroni", 10))
        assertEquals("/scriptures/bofm/1-ne/2", LanguageContentService.buildChurchOrgScriptureUri("bofm", "1-ne", 2))

        val sampleChineseHtml = """
            <header>
              <h1>尼腓一書 第2章</h1>
              <p class="subtitle">尼腓一書</p>
            </header>
            <div class="body-block">
              <p class="verse"><span class="verse-number">1 </span>看啊，事情是這樣的，主對我父親說話<sup class="marker">甲</sup>。</p>
              <p class="verse"><span class="verse-number">2 </span>事情是這樣的，主命令我父親在夢中帶家人離開。</p>
            </div>
        """.trimIndent()

        val entity = LanguageContentService.parseScriptureChapterHtml(
            langCode = "zho",
            contentId = "scripture/bofm/1-ne/2",
            htmlBody = sampleChineseHtml,
            fallbackTitle = "尼腓一書 第2章",
        )
        assertNotNull(entity)
        assertEquals("zho|scripture/bofm/1-ne/2", entity.cacheKey)
        assertEquals("尼腓一書 第2章", entity.title)

        // When meta title is blank, fall back to <h1> from HTML
        val h1Fallback = LanguageContentService.parseScriptureChapterHtml(
            langCode = "zho",
            contentId = "scripture/bofm/1-ne/2",
            htmlBody = sampleChineseHtml,
            fallbackTitle = "",
        )
        assertNotNull(h1Fallback)
        assertEquals("尼腓一書 第2章", h1Fallback.title)

        val verses = LanguageContentService.decodeVerses(entity.versesEncoded)
        assertEquals(2, verses.size)
        assertEquals(1, verses[0].number)
        assertEquals("看啊，事情是這樣的，主對我父親說話。", verses[0].text)
        assertEquals(2, verses[1].number)

        val roundTrip = LanguageContentService.decodeVerses(
            LanguageContentService.encodeVerses(listOf(ContentVerse(1, "Test verse"), ContentVerse(null, "Paragraph")))
        )
        assertEquals(2, roundTrip.size)
        assertEquals(1, roundTrip[0].number)
        assertEquals(null, roundTrip[1].number)
    }

    @Test
    fun czechWiktionaryTsvParsingWithInflections() {
        val sampleLine =
            "Abrahám|Abrahámem|Abrahámovi\t<i>name</i><br><ol><li>Abraham, a prophet in the Old Testament</li><li>Patriarch</li></ol>"
        val entries = LanguageDictionaryService.parseWiktionaryTsvLine("ces", sampleLine)
        assertEquals(3, entries.size)

        val base = entries.first { it.headword == "abrahám" }
        assertEquals("", base.reading)
        assertTrue(base.definition.contains("Abraham, a prophet in the Old Testament"))
        assertTrue(base.definition.contains("Patriarch"))
        assertFalse(base.definition.contains("<li>"))

        val inflected = entries.first { it.headword == "abrahámem" }
        assertEquals("Abrahám", inflected.reading)
        assertEquals(base.definition, inflected.definition)
    }

    @Test
    fun readerPageModeAndPaginatorPermilleMapping() {
        assertEquals(ReaderPageMode.PAGED, ReaderPageMode.SCROLL.toggle())
        assertEquals(ReaderPageMode.SCROLL, ReaderPageMode.PAGED.toggle())
        assertEquals(ReaderPageMode.PAGED, ReaderPageMode.fromName("PAGED"))
        assertEquals(ReaderPageMode.SCROLL, ReaderPageMode.fromName("unknown"))

        val samplePages = listOf(
            GospelReaderPage(0, listOf(GospelPageSlice(0, 1, true, "First page")), permilleStart = 0),
            GospelReaderPage(1, listOf(GospelPageSlice(1, 2, true, "Second page")), permilleStart = 320),
            GospelReaderPage(2, listOf(GospelPageSlice(2, 3, true, "Third page")), permilleStart = 680),
        )
        assertEquals(0, GospelReaderPaginator.pageIndexForPermille(samplePages, 0))
        assertEquals(0, GospelReaderPaginator.pageIndexForPermille(samplePages, 250))
        assertEquals(1, GospelReaderPaginator.pageIndexForPermille(samplePages, 320))
        assertEquals(1, GospelReaderPaginator.pageIndexForPermille(samplePages, 600))
        assertEquals(2, GospelReaderPaginator.pageIndexForPermille(samplePages, 700))
        assertEquals(2, GospelReaderPaginator.pageIndexForPermille(samplePages, 1000))
        assertEquals(0, GospelReaderPaginator.pageIndexForPermille(emptyList(), 500))
    }

    @Test
    fun bundledHymnbooksLoadAndSearchCorrectly() {
        val assetsRoot = java.io.File("src/main/assets")
        val provider: (String) -> java.io.InputStream? = { path ->
            val f = java.io.File(assetsRoot, path)
            if (f.isFile) f.inputStream() else null
        }

        com.thelightphone.gospellibrary.data.HymnsData.ensureBundledLoaded(provider)
        val homeAndChurch = com.thelightphone.gospellibrary.data.HymnsData.getHymnsForBook(
            com.thelightphone.gospellibrary.model.HymnBook.HOME_AND_CHURCH
        )
        val classic = com.thelightphone.gospellibrary.data.HymnsData.getHymnsForBook(
            com.thelightphone.gospellibrary.model.HymnBook.CLASSIC_1985
        )

        assertTrue(homeAndChurch.size >= 90, "Expected at least 90 Home & Church hymns, got ${homeAndChurch.size}")
        assertTrue(classic.size >= 335, "Expected at least 335 classic 1985 hymns, got ${classic.size}")

        val spiritOfGod = com.thelightphone.gospellibrary.data.HymnsData.getHymnContent("hymn/1985/2")
        assertNotNull(spiritOfGod)
        assertTrue(spiritOfGod.title.contains("The Spirit of God"))
        assertTrue(spiritOfGod.verses.isNotEmpty())
        assertEquals("hymn/1985/1", spiritOfGod.prevId)
        assertEquals("hymn/1985/3", spiritOfGod.nextId)

        val comeThouFount = com.thelightphone.gospellibrary.data.HymnsData.getHymnContent("hymn/home-and-church/1001")
        assertNotNull(comeThouFount)
        assertTrue(comeThouFount.title.contains("Come, Thou Fount"))
        assertTrue(comeThouFount.verses.isNotEmpty())

        val allHymns = com.thelightphone.gospellibrary.data.HymnsData.getAllMergedHymns()
        val numSearch = com.thelightphone.gospellibrary.data.GospelSearchEngine.search(
            rawQuery = "1001",
            scope = com.thelightphone.gospellibrary.data.SearchScope.HYMNS,
            assetStreamProvider = null,
            conferenceTalks = emptyList(),
            hymns = allHymns,
        )
        assertTrue(numSearch.results.any { it.contentId == "hymn/home-and-church/1001" })

        val lyricSearch = com.thelightphone.gospellibrary.data.GospelSearchEngine.search(
            rawQuery = "Spirit of God like a fire",
            scope = com.thelightphone.gospellibrary.data.SearchScope.HYMNS,
            assetStreamProvider = null,
            conferenceTalks = emptyList(),
            hymns = allHymns,
        )
        assertTrue(lyricSearch.results.any { it.contentId == "hymn/1985/2" })
    }

    @Test
    fun hymnSyncManifestAndHtmlParsing() {
        val manifestHtml = """
            <h2 class="label"><p class="title">Easter</p></h2>
            <a href="/study/music/hymns-for-home-and-church/he-is-risen-new?lang=eng" class="list-tile">
              <p class="title">He Is Risen (New)</p>
            </a>
        """.trimIndent()
        val entries = com.thelightphone.gospellibrary.data.HymnSyncService.parseHomeAndChurchManifest(manifestHtml)
        assertEquals(1, entries.size)
        assertEquals("Easter", entries.first().topic)
        assertEquals("he-is-risen-new", entries.first().slug)
        assertEquals("/music/hymns-for-home-and-church/he-is-risen-new", entries.first().uri)

        val hymnHtml = """
            <header>
              <p class="song-number">1099</p>
              <h1>New Sample Hymn</h1>
            </header>
            <div class="poetry">
              <div class="stanza">
                <p class="line">1. First line of verse one,</p>
                <p class="line">Second line of verse one.</p>
              </div>
              <div class="chorus">
                <p class="label">Chorus</p>
                <p class="line">Sing praises forevermore.</p>
              </div>
            </div>
            <p class="credit">Text: Sample Author</p>
        """.trimIndent()
        val parsed = com.thelightphone.gospellibrary.data.HymnSyncService.parseHymnHtml(
            book = com.thelightphone.gospellibrary.model.HymnBook.HOME_AND_CHURCH,
            uri = "/music/hymns-for-home-and-church/new-sample-hymn",
            slug = "new-sample-hymn",
            topic = "Easter",
            htmlBody = hymnHtml,
            fallbackTitle = "Fallback",
        )
        assertNotNull(parsed)
        assertEquals("hymn/home-and-church/1099", parsed.id)
        assertEquals(1099, parsed.number)
        assertEquals("New Sample Hymn", parsed.title)
        val stanzas = com.thelightphone.gospellibrary.data.HymnsData.decodeStanzas(parsed.stanzasEncoded)
        assertEquals(2, stanzas.size)
        assertTrue(stanzas[0].contains("First line of verse one"))
        assertTrue(stanzas[1].startsWith("[Chorus]"))
        assertEquals("Text: Sample Author", parsed.credits)
    }

    @Test
    fun webster1828SkipsHeaderButKeepsRealWordEntry() {
        assertNull(LanguageDictionaryService.parseWebster1828CsvRow("\"word\",\"definition\""))
        assertNull(LanguageDictionaryService.parseWebster1828CsvRow("Word,Definition"))

        val realWord = LanguageDictionaryService.parseWebster1828CsvRow(
            "\"WORD\",\"An articulate or vocal sound, or a combination of articulate and vocal sounds.\""
        )
        assertNotNull(realWord)
        assertEquals("word", realWord.headword)
        assertTrue(realWord.definition.contains("articulate or vocal sound"))
    }

    @Test
    fun cjkCandidatesPrioritizeShiftedCompoundsBeforeSingleChar() {
        val twoChar = LanguageDictionaryService.buildCjkCandidates("福音", 1)
        assertEquals(listOf("福音", "音"), twoChar)

        val threeChar = LanguageDictionaryService.buildCjkCandidates("傳福音", 2)
        assertTrue(threeChar.indexOf("傳福音") < threeChar.indexOf("音"))
        assertTrue(threeChar.indexOf("福音") < threeChar.indexOf("音"))
        assertEquals("音", threeChar.last())
    }

    @Test
    fun parseChurchOrgTalkHtmlPreservesListItemParagraphs() {
        val html = """
            <header><h1>List Talk</h1></header>
            <div class="body-block">
              <p>Opening paragraph.</p>
              <ul>
                <li>Plain list item.</li>
                <li><p>First nested list paragraph.</p><p>Second nested list paragraph.</p></li>
              </ul>
            </div>
        """.trimIndent()

        val parsed = ConferenceSyncService.parseChurchOrgTalkHtml(
            talkUri = "/general-conference/2027/04/12test",
            htmlBody = html,
            fallbackTitle = "Fallback",
            periodId = "2027-04",
            periodName = "April 2027",
            year = 2027,
            monthName = "April",
            sessionName = "Saturday Morning Session",
            sessionOrder = 0,
            talkOrder = 0,
        )
        assertNotNull(parsed)
        val paragraphs = parsed.paragraphs.split("\n\n")
        assertEquals(
            listOf(
                "Opening paragraph.",
                "Plain list item.",
                "First nested list paragraph.",
                "Second nested list paragraph.",
            ),
            paragraphs,
        )
    }

    @Test
    fun decodeHtmlEntitiesHandlesSupplementaryCodePointsWithoutDoubleDecoding() {
        assertEquals("&mdash;", ConferenceSyncService.decodeHtmlEntities("&amp;mdash;"))
        assertEquals("&#39;", ConferenceSyncService.decodeHtmlEntities("&amp;#39;"))
        assertEquals("— '", ConferenceSyncService.decodeHtmlEntities("&mdash; &#39;"))
        assertEquals("\uD83D\uDE00", ConferenceSyncService.decodeHtmlEntities("&#x1F600;"))
        assertEquals("\uD840\uDC00", ConferenceSyncService.decodeHtmlEntities("&#x20000;"))
        assertEquals("\uD83D\uDE00", ConferenceSyncService.decodeHtmlEntities("&#128512;"))
    }

    @Test
    fun myMemoryResponseRejectsRateLimitWarnings() {
        val rateLimited = """
            {
              "responseStatus": 429,
              "responseData": {
                "translatedText": "MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY."
              }
            }
        """.trimIndent()
        assertNull(LanguageDictionaryService.parseMyMemoryResponse(rateLimited, "fe"))

        val warningWith200 = """
            {
              "responseStatus": 200,
              "responseData": {
                "translatedText": "MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY."
              }
            }
        """.trimIndent()
        assertNull(LanguageDictionaryService.parseMyMemoryResponse(warningWith200, "fe"))

        val valid = """
            {
              "responseStatus": 200,
              "responseData": {
                "translatedText": "faith"
              }
            }
        """.trimIndent()
        assertEquals("faith", LanguageDictionaryService.parseMyMemoryResponse(valid, "fe"))
    }

    @Test
    fun conferenceSyncHandles404PartialFailuresAndCancellation() {
        runBlocking {
            // 1. HTTP 404 manifest returns empty success (not a network error)
            val notPublished = ConferenceSyncService.fetchConferenceFromChurchOrg(2027, 4) { null }
            assertTrue(notPublished.isSuccess)
            assertTrue(notPublished.getOrNull().orEmpty().isEmpty())

            // 2. Partial talk failure returns failure instead of saving incomplete period
            val manifestJson = """
                {
                  "content": {
                    "body": "<li data-content-type=\"general-conference-session\"><h2 class=\"label\"><p class=\"title\">Saturday Morning</p></h2><a href=\"/study/general-conference/2027/04/11first\">1</a><a href=\"/study/general-conference/2027/04/12second\">2</a></li>"
                  }
                }
            """.trimIndent()
            val talk1Json = """
                {
                  "meta": { "title": "First Talk" },
                  "content": { "body": "<h1>First Talk</h1><div class=\"body-block\"><p>Body text.</p></div>" }
                }
            """.trimIndent()
            val partialResult = ConferenceSyncService.fetchConferenceFromChurchOrg(2027, 4) { uri ->
                when (uri) {
                    "/general-conference/2027/04" -> manifestJson
                    "/general-conference/2027/04/11first" -> talk1Json
                    else -> throw IOException("Connection reset")
                }
            }
            assertTrue(partialResult.isFailure)

            // 3. CancellationException is rethrown rather than wrapped in Result.failure
            assertFailsWith<CancellationException> {
                ConferenceSyncService.fetchConferenceFromChurchOrg(2027, 4) {
                    throw CancellationException("Cancelled by caller")
                }
            }
        }
    }

    @Test
    fun interruptedDictionaryImportAllowsCleanRetry() {
        runBlocking {
            val storedEntries = mutableListOf<LanguageDictEntryEntity>()
            val fakeDao = object : LanguageDictionaryDao {
                override suspend fun lookupExact(dictKey: String, headword: String): List<LanguageDictEntryEntity> =
                    storedEntries.filter { it.dictKey == dictKey && it.headword == headword }

                override suspend fun countEntries(dictKey: String): Int =
                    storedEntries.count { it.dictKey == dictKey }

                override suspend fun insertEntries(entries: List<LanguageDictEntryEntity>) {
                    storedEntries.addAll(entries)
                }

                override suspend fun insertEntry(entry: LanguageDictEntryEntity) {
                    storedEntries.removeAll { it.dictKey == entry.dictKey && it.headword == entry.headword }
                    storedEntries.add(entry)
                }

                override suspend fun deleteDictionary(dictKey: String) {
                    storedEntries.removeAll { it.dictKey == dictKey }
                }
            }

            // First attempt inserts > 1,000 partial rows, then fails mid-download
            var attempt = 0
            val firstAttempt = LanguageDictionaryService.downloadOfflineDictionary(
                language = GospelLanguage.ENG,
                dao = fakeDao,
                onProgress = {},
            ) { lang, dao, _ ->
                attempt++
                dao.insertEntries(
                    (1..1500).map { i ->
                        LanguageDictEntryEntity(
                            dictKey = lang.dictKey,
                            headword = "w$i",
                            definition = "def $i",
                        )
                    }
                )
                throw IOException("Network dropped mid-stream")
            }
            assertTrue(firstAttempt.isFailure)
            assertFalse(LanguageDictionaryService.isDictionaryComplete(GospelLanguage.ENG.dictKey, fakeDao))

            // Retry must NOT skip due to > 1000 rows; it must run the importer and mark complete
            val secondAttempt = LanguageDictionaryService.downloadOfflineDictionary(
                language = GospelLanguage.ENG,
                dao = fakeDao,
                onProgress = {},
            ) { lang, dao, _ ->
                attempt++
                dao.deleteDictionary(lang.dictKey)
                dao.insertEntries(
                    (1..5).map { i ->
                        LanguageDictEntryEntity(
                            dictKey = lang.dictKey,
                            headword = "word$i",
                            definition = "def $i",
                        )
                    }
                )
                5
            }
            assertTrue(secondAttempt.isSuccess)
            assertEquals(2, attempt)
            assertEquals(5, secondAttempt.getOrNull())
            assertTrue(LanguageDictionaryService.isDictionaryComplete(GospelLanguage.ENG.dictKey, fakeDao))
        }
    }

    @Test
    fun wordNoteExtractToggleEncodeAndExcerptWorkCleanly() {
        val verse = "I will go and do the things which the Lord hath commanded."
        val goAnchor = WordNoteUtils.extractWordAnchor(verse, 6, 8)
        assertNotNull(goAnchor)
        assertEquals("go", WordNoteUtils.extractWordText(verse, goAnchor))

        val andAnchor = WordNoteUtils.extractWordAnchor(verse, 6, 11)!!
        val doAnchor = WordNoteUtils.extractWordAnchor(verse, 6, 15)!!
        val lordAnchor = WordNoteUtils.extractWordAnchor(verse, 6, 39)!!
        assertEquals("Lord", WordNoteUtils.extractWordText(verse, lordAnchor))

        // Toggle ON multiple words, then toggle OFF one word
        var selected = listOf(goAnchor)
        selected = WordNoteUtils.toggleWordAnchor(selected, doAnchor)
        selected = WordNoteUtils.toggleWordAnchor(selected, andAnchor)
        selected = WordNoteUtils.toggleWordAnchor(selected, lordAnchor)
        assertEquals(4, selected.size)

        // Adjacent words ("go", "and", "do") merge cleanly; non-adjacent ("Lord") joins with "…"
        val excerpt = WordNoteUtils.buildQuotedExcerpt(
            anchors = selected,
            paragraphLookup = { if (it == 6) verse else null },
        )
        assertEquals("go and do \u2026 Lord", excerpt)

        // Tapping an already underlined word removes its underline
        selected = WordNoteUtils.toggleWordAnchor(selected, andAnchor)
        assertEquals(3, selected.size)
        assertFalse(selected.contains(andAnchor))

        // Encode/decode round-trip preserves exact anchors
        val encoded = WordNoteUtils.encodeAnchors(selected)
        assertEquals(selected, WordNoteUtils.decodeAnchors(encoded))
    }

    @Test
    fun wordNoteHierarchyGroupsBooksChaptersAndOrdersNewestFirst() {
        val scriptureChapter = ContentChapter(
            id = "scripture/bofm/1-ne/3",
            type = ContentType.SCRIPTURE,
            title = "1 Nephi 3",
            subtitle = "Book of Mormon",
            verses = emptyList(),
        )
        val (sBook, sChap) = WordNoteUtils.deriveGospelBookAndChapter(scriptureChapter)
        assertEquals("1 Nephi", sBook)
        assertEquals("1 Nephi 3", sChap)

        val hymnChapter = ContentChapter(
            id = "hymn/home-and-church/1001",
            type = ContentType.HYMN,
            title = "#1001 · Come, Thou Fount",
            subtitle = null,
            verses = emptyList(),
        )
        val (hBook, _) = WordNoteUtils.deriveGospelBookAndChapter(hymnChapter)
        assertEquals("Hymns—For Home and Church", hBook)

        val notes = listOf(
            NoteEntity(
                id = 1,
                contentId = "scripture/bofm/1-ne/3",
                bookTitle = "1 Nephi",
                chapterTitle = "1 Nephi 3",
                anchorsEncoded = "6:7:9",
                quotedText = "go",
                noteText = "Older note",
                updatedAt = 1000L,
            ),
            NoteEntity(
                id = 2,
                contentId = "scripture/bofm/alma/32",
                bookTitle = "Alma",
                chapterTitle = "Alma 32",
                anchorsEncoded = "20:0:5",
                quotedText = "faith",
                noteText = "Seed of faith",
                updatedAt = 2000L,
            ),
            NoteEntity(
                id = 3,
                contentId = "scripture/bofm/1-ne/3",
                bookTitle = "1 Nephi",
                chapterTitle = "1 Nephi 3",
                anchorsEncoded = "6:38:42",
                quotedText = "Lord",
                noteText = "Newest note",
                updatedAt = 3000L,
            ),
        )

        val grouped = WordNoteUtils.groupNotesByBookAndChapter(notes)
        assertEquals(2, grouped.size)
        // 1 Nephi has the most recent note (3000L), so it appears highest
        assertEquals("1 Nephi", grouped[0].bookTitle)
        assertEquals(2, grouped[0].totalNoteCount)
        assertEquals(1, grouped[0].chapters.size)
        assertEquals("1 Nephi 3", grouped[0].chapters[0].chapterTitle)
        // Most recent note first inside the chapter
        assertEquals(listOf(3L, 1L), grouped[0].chapters[0].notes.map { it.id })

        assertEquals("Alma", grouped[1].bookTitle)
        assertEquals(1, grouped[1].totalNoteCount)

        // Underlined slice mapping works when slice starts mid-verse
        val annotated = WordNoteUtils.buildUnderlinedText(
            text = "Lord hath commanded.",
            paragraphIndex = 6,
            sliceOffsetInParagraph = 38,
            savedAnchors = listOf(WordAnchor(6, 38, 42)),
            selectedAnchors = emptyList(),
        )
        assertEquals(1, annotated.spanStyles.size)
        assertEquals(0, annotated.spanStyles[0].start)
        assertEquals(4, annotated.spanStyles[0].end)
    }

    @Test
    fun notesGroupByVolumeThenBookWithoutChapterBreakdown() {
        val notes = listOf(
            NoteEntity(
                id = 1,
                contentId = "scripture/ot/gen/1",
                bookTitle = "Genesis",
                chapterTitle = "Genesis 1",
                anchorsEncoded = "0:0:5",
                quotedText = "In the beginning",
                noteText = "Creation note",
                updatedAt = 5000L,
            ),
            NoteEntity(
                id = 2,
                contentId = "scripture/bofm/alma/32",
                bookTitle = "Alma",
                chapterTitle = "Alma 32",
                anchorsEncoded = "20:0:5",
                quotedText = "faith",
                noteText = "", // underline-only highlight
                updatedAt = 2000L,
            ),
            NoteEntity(
                id = 3,
                contentId = "scripture/bofm/1-ne/3",
                bookTitle = "1 Nephi",
                chapterTitle = "1 Nephi 3",
                anchorsEncoded = "6:7:9",
                quotedText = "go and do",
                noteText = "Older 1 Nephi note",
                updatedAt = 1000L,
            ),
            NoteEntity(
                id = 4,
                contentId = "scripture/bofm/1-ne/8",
                bookTitle = "1 Nephi",
                chapterTitle = "1 Nephi 8",
                anchorsEncoded = "10:0:4",
                quotedText = "tree",
                noteText = "Newer 1 Nephi note",
                updatedAt = 4000L,
            ),
            NoteEntity(
                id = 5,
                contentId = "handbook/38-church-policies-and-guidelines",
                bookTitle = "General Handbook",
                chapterTitle = "38. Church Policies and Guidelines",
                anchorsEncoded = "0:0:6",
                quotedText = "policy",
                noteText = "Handbook reminder",
                updatedAt = 6000L,
            ),
            NoteEntity(
                id = 6,
                contentId = "scripture/dc/dc/4",
                bookTitle = "Doctrine & Covenants",
                chapterTitle = "D&C 4",
                anchorsEncoded = "0:0:8",
                quotedText = "marvelous",
                noteText = "",
                updatedAt = 3500L,
            ),
        )

        val volumes = WordNoteUtils.groupNotesByVolumeAndBook(notes)
        assertEquals(
            listOf("Book of Mormon", "Old Testament", "Doctrine & Covenants", "General Handbook"),
            volumes.map { it.volumeTitle },
        )

        val bofm = volumes[0]
        assertFalse(bofm.isSingleBook)
        assertEquals(3, bofm.totalNoteCount)
        // Canonical book order within Book of Mormon: 1 Nephi before Alma
        assertEquals(listOf("1 Nephi", "Alma"), bofm.books.map { it.bookTitle })
        // Notes from multiple chapters of 1 Nephi appear directly in one flat list, newest first
        assertEquals(listOf(4L, 3L), bofm.books[0].notes.map { it.id })
        assertEquals(listOf("1 Nephi 8", "1 Nephi 3"), bofm.books[0].notes.map { it.chapterTitle })
        // Underline-only note (blank noteText) is preserved
        assertEquals("", bofm.books[1].notes[0].noteText)

        // Single-book volumes skip intermediate book list
        assertTrue(volumes[2].isSingleBook) // D&C
        assertTrue(volumes[3].isSingleBook) // General Handbook
    }

    @Test
    fun bundledGeneralHandbookLoadsAndSearchesCleanly() {
        val assetRoot = File("src/main/assets")
        val assetProvider: (String) -> java.io.InputStream? = { path ->
            val f = File(assetRoot, path)
            if (f.isFile) f.inputStream() else null
        }

        HandbookData.ensureBundledLoaded(assetProvider)
        val chapters = HandbookData.getChapters()
        assertTrue(chapters.size >= 40, "Expected >= 40 handbook chapters, got ${chapters.size}")
        assertTrue(chapters.any { it.number == 0 && it.title.contains("Introductory", ignoreCase = true) })
        assertTrue(chapters.any { it.number == 38 && it.paragraphs.size > 100 })

        val ch38 = chapters.first { it.number == 38 }
        val loaded = HandbookData.getChapterContent(ch38.id)
        assertNotNull(loaded)
        assertEquals(ContentType.HANDBOOK, loaded.type)
        assertTrue(loaded.verses.size > 100)
        assertNotNull(loaded.prevId)

        val (bookLabel, chapLabel) = WordNoteUtils.deriveGospelBookAndChapter(loaded)
        assertEquals("General Handbook", bookLabel)
        assertEquals(ch38.label, chapLabel)

        val secResp = GospelSearchEngine.search(
            rawQuery = "38.6",
            scope = SearchScope.HANDBOOK,
            assetStreamProvider = assetProvider,
            conferenceTalks = emptyList(),
            handbookChapters = chapters,
        )
        assertTrue(secResp.results.any { it.contentId == ch38.id }, "Expected direct section jump for 38.6")

        val parsed = HandbookSyncService.parseBodyParagraphs(
            """<div class="body-block"><section><header><p class="title-number">1.1</p><h2>God's Plan</h2></header><p>First paragraph.</p><ul><li><p>Bullet one</p></li></ul></section></div>"""
        )
        assertEquals(listOf("1.1 God's Plan", "First paragraph.", "• Bullet one"), parsed)
    }

    @Test
    fun bundledComeFollowMeResolvesCurrentWeekAndAllScriptureLinks() {
        val assetRoot = File("src/main/assets")
        val assetProvider: (String) -> java.io.InputStream? = { path ->
            val f = File(assetRoot, path)
            if (f.isFile) f.inputStream() else null
        }

        ComeFollowMeData.ensureLoaded(assetProvider)
        val weeks = ComeFollowMeData.getAllWeeks()
        assertEquals(104, weeks.size, "Expected 104 bundled Come, Follow Me weeks (2026 + 2027)")
        assertEquals(listOf(2026, 2027), ComeFollowMeData.getAvailableYears(weeks))
        assertEquals(52, ComeFollowMeData.getWeeksForYear(2026, weeks).size)
        assertEquals(52, ComeFollowMeData.getWeeksForYear(2027, weeks).size)

        // Nov 29, 2026 (Sunday) -> Amos; Obadiah; Jonah
        val nov29 = ComeFollowMeData.getWeekForDate("2026-11-29", weeks)
        assertNotNull(nov29)
        assertEquals("cfm/2026/48", nov29.id)
        assertEquals("Amos; Obadiah; Jonah", nov29.reading)

        // Nov 30, 2026 (Monday rollover) -> Micah; Nahum; Habakkuk; Zephaniah
        val nov30 = ComeFollowMeData.getWeekForDate("2026-11-30", weeks)
        assertNotNull(nov30)
        assertEquals("cfm/2026/49", nov30.id)
        assertTrue(nov30.reading.contains("Micah"))

        // Cross-year week: Jan 1, 2027 -> first week of 2027 New Testament
        val jan1_2027 = ComeFollowMeData.getWeekForDate("2027-01-01", weeks)
        assertNotNull(jan1_2027)
        assertEquals(2027, jan1_2027.year)
        assertEquals(1, jan1_2027.weekNumber)

        // Full lesson content opens cleanly in ReaderScreen & note grouping
        val lesson = ComeFollowMeData.getWeekContent("cfm/2026/48")
        assertNotNull(lesson)
        assertEquals(ContentType.COME_FOLLOW_ME, lesson.type)
        assertTrue(lesson.verses.size > 10, "Expected full lesson paragraphs")
        assertEquals("cfm/2026/47", lesson.prevId)
        assertEquals("cfm/2026/49", lesson.nextId)
        val (bookLabel, chapLabel) = WordNoteUtils.deriveGospelBookAndChapter(lesson)
        assertEquals("Come, Follow Me", bookLabel)
        assertEquals("Amos; Obadiah; Jonah", chapLabel)

        // Every parsed scripture link across all 104 weeks resolves to a real Standard Works chapter
        var totalLinks = 0
        for (week in weeks) {
            val links = ComeFollowMeData.parseChapterLinks(week.reading)
            for (link in links) {
                totalLinks++
                val parts = link.contentId.split("/")
                assertEquals(4, parts.size, "Invalid link id ${link.contentId} for ${week.reading}")
                val ch = StandardWorksData.getChapter(parts[1], parts[2], parts[3].toInt())
                assertNotNull(ch, "Unresolved scripture link ${link.contentId} for ${week.reading}")
            }
        }
        assertTrue(totalLinks >= 120, "Expected >= 120 parsed chapter links across 104 weeks, got $totalLinks")
    }

    @Test
    fun comeFollowMeChapterLinksAndDateRangeEdgeCases() {
        val amosLinks = ComeFollowMeData.parseChapterLinks("Amos; Obadiah; Jonah")
        assertEquals(
            listOf("scripture/ot/amos/1", "scripture/ot/obad/1", "scripture/ot/jonah/1"),
            amosLinks.map { it.contentId },
        )

        val exodusLinks = ComeFollowMeData.parseChapterLinks("Exodus 19–20; 24; 31–34")
        assertEquals(
            listOf("Exodus 19–20", "Exodus 24", "Exodus 31–34"),
            exodusLinks.map { it.label },
        )
        assertEquals(
            listOf("scripture/ot/ex/19", "scripture/ot/ex/24", "scripture/ot/ex/31"),
            exodusLinks.map { it.contentId },
        )

        val psalmsLinks = ComeFollowMeData.parseChapterLinks("Psalms 102–3; 110; 116–19; 127–28")
        assertEquals(
            listOf("Psalms 102–103", "Psalms 110", "Psalms 116–119", "Psalms 127–128"),
            psalmsLinks.map { it.label },
        )

        val peterLinks = ComeFollowMeData.parseChapterLinks("1 and 2 Peter")
        assertEquals(
            listOf("scripture/nt/1-pet/1", "scripture/nt/2-pet/1"),
            peterLinks.map { it.contentId },
        )

        val johnLinks = ComeFollowMeData.parseChapterLinks("1–3 John; Jude")
        assertEquals(
            listOf("scripture/nt/1-jn/1", "scripture/nt/2-jn/1", "scripture/nt/3-jn/1", "scripture/nt/jude/1"),
            johnLinks.map { it.contentId },
        )

        val jsmLinks = ComeFollowMeData.parseChapterLinks("Joseph Smith—Matthew 1; Matthew 24–25")
        assertEquals(
            listOf("scripture/pgp/js-m/1", "scripture/nt/matt/24"),
            jsmLinks.map { it.contentId },
        )

        val dcLinks = ComeFollowMeData.parseChapterLinks("Doctrine and Covenants 1")
        assertEquals(listOf("scripture/dc/sections/1"), dcLinks.map { it.contentId })

        assertTrue(ComeFollowMeData.parseChapterLinks("Easter").isEmpty())

        assertEquals("2025-12-29" to "2026-01-04", ComeFollowMeSyncService.parseDateRange("December 29–January 4", 2026))
        assertEquals("2026-11-23" to "2026-11-29", ComeFollowMeSyncService.parseDateRange("November 23–29", 2026))
        assertEquals("2026-11-30" to "2026-12-06", ComeFollowMeSyncService.parseDateRange("November 30–December 6", 2026))
    }

    @Test
    fun gospelPaginatorExactAnchorPreservesSpotAcrossFullScreenToggles() {
        val normalPages = listOf(
            GospelReaderPage(0, listOf(GospelPageSlice(0, 1, true, "v1a", false, 0)), permilleStart = 0),
            GospelReaderPage(1, listOf(GospelPageSlice(0, 1, false, "v1b", true, 110)), permilleStart = 200),
            GospelReaderPage(2, listOf(GospelPageSlice(1, 2, true, "v2a", false, 0)), permilleStart = 450),
            GospelReaderPage(3, listOf(GospelPageSlice(1, 2, false, "v2b", true, 85)), permilleStart = 600),
            GospelReaderPage(4, listOf(GospelPageSlice(2, 3, true, "v3", true, 0)), permilleStart = 600),
        )
        val fullScreenPages = listOf(
            GospelReaderPage(0, listOf(GospelPageSlice(0, 1, true, "v1", true, 0)), permilleStart = 0),
            GospelReaderPage(1, listOf(GospelPageSlice(1, 2, true, "v2", true, 0)), permilleStart = 450),
            GospelReaderPage(2, listOf(GospelPageSlice(2, 3, true, "v3", true, 0)), permilleStart = 600),
        )

        val anchor = normalPages[3].startAnchor()
        assertEquals(GospelTextAnchor(sourceIndex = 1, charOffset = 85), anchor)

        // Enter Full Screen -> page containing verse 2 char 85
        assertEquals(1, GospelReaderPaginator.pageIndexForAnchor(fullScreenPages, anchor!!))
        // Exit Full Screen -> returns to exact Normal Page 3 with zero drift
        assertEquals(3, GospelReaderPaginator.pageIndexForAnchor(normalPages, anchor))
        // Colliding permilleStart (600) still resolves Page 4 distinctly from Page 3
        val page4Anchor = normalPages[4].startAnchor()!!
        assertEquals(4, GospelReaderPaginator.pageIndexForAnchor(normalPages, page4Anchor))
        assertEquals(2, GospelReaderPaginator.pageIndexForAnchor(fullScreenPages, page4Anchor))
    }

    @Test
    fun hymnSheetMusicExtractsPdfUrlAndSafeCacheFilename() {
        val withSheetPdf = """
            {
              "meta": {
                "pdf": {"source": "https://assets.churchofjesuschrist.org/fallback.pdf"},
                "sheetMusicPdf": {"source": "https://assets.churchofjesuschrist.org/sheet.pdf"}
              }
            }
        """.trimIndent()
        assertEquals(
            "https://assets.churchofjesuschrist.org/sheet.pdf",
            com.thelightphone.gospellibrary.data.HymnSheetMusicService.extractSheetMusicPdfUrl(withSheetPdf),
        )

        val fallbackOnly = """
            {
              "meta": {
                "pdf": {"source": "https://assets.churchofjesuschrist.org/only_pdf.pdf"}
              }
            }
        """.trimIndent()
        assertEquals(
            "https://assets.churchofjesuschrist.org/only_pdf.pdf",
            com.thelightphone.gospellibrary.data.HymnSheetMusicService.extractSheetMusicPdfUrl(fallbackOnly),
        )

        val copyrightedNoPdf = """{"meta": {"title": "How Great Thou Art"}}"""
        assertEquals(
            null,
            com.thelightphone.gospellibrary.data.HymnSheetMusicService.extractSheetMusicPdfUrl(copyrightedNoPdf),
        )

        val sampleHymn = com.thelightphone.gospellibrary.model.HymnItem(
            id = "hymn/home-and-church/1001",
            bookId = "home-and-church",
            number = 1001,
            slug = "come-thou-fount-of-every-blessing",
            uri = "/music/hymns-for-home-and-church/come-thou-fount-of-every-blessing",
            title = "Come, Thou Fount of Every Blessing",
            topic = "Praise",
            stanzas = listOf("1. Come, thou Fount..."),
        )
        assertEquals(
            "home-and-church_1001.pdf",
            com.thelightphone.gospellibrary.data.HymnSheetMusicService.cacheFileName(sampleHymn),
        )
    }

    @Test
    fun bibleTranslationMappingHtmlCleanupAndRoundtripWork() {
        val svc = com.thelightphone.gospellibrary.data.BibleTranslationService
        // Canonical 1..66 mapping across OT (1..39) and NT (40..66)
        assertTrue(svc.isBibleContentId("scripture/ot/gen/1"))
        assertTrue(svc.isBibleContentId("scripture/nt/rev/22"))
        assertTrue(!svc.isBibleContentId("scripture/bofm/1-ne/1"))
        assertTrue(!svc.isBibleContentId("scripture/dc/sections/1"))
        assertEquals(1, svc.bookNumberFor("ot", "gen"))
        assertEquals(39, svc.bookNumberFor("ot", "mal"))
        assertEquals(40, svc.bookNumberFor("nt", "matt"))
        assertEquals(66, svc.bookNumberFor("nt", "rev"))
        assertEquals(null, svc.bookNumberFor("bofm", "1-ne"))

        // HTML / CSB footnote / entity stripping
        assertEquals(
            "In the beginning God created the heavens and the earth.",
            svc.cleanVerseHtml("In the beginning <sup>ⓐ</sup> God created <i>the</i> heavens and the earth."),
        )
        assertEquals(
            "The revelation of Jesus Christ",
            svc.cleanVerseHtml(" The revelation of <sup>[1]</sup> Jesus Christ<br/>"),
        )
        assertEquals(
            "He said, \"Let's go & see — it's good.\"",
            svc.cleanVerseHtml("He said, &quot;Let&#39;s go &amp; see &mdash; it&apos;s good.&quot;</>"),
        )

        // Streaming JSON import -> per-book write -> chapter read -> removal
        val tempRoot = java.nio.file.Files.createTempDirectory("bible_trans_test").toFile()
        try {
            val esv = com.thelightphone.gospellibrary.model.BibleTranslation.ESV
            val esvDir = java.io.File(java.io.File(tempRoot, "bible_translations"), esv.id)
            esvDir.mkdirs()

            val sampleJson = """
                [
                  {"pk": 1, "book": 1, "chapter": 1, "verse": 1, "text": "In the beginning, God created the heavens and the earth."},
                  {"pk": 2, "book": 1, "chapter": 1, "verse": 2, "text": "The earth was without form and void."},
                  {"pk": 3, "book": 1, "chapter": 2, "verse": 1, "text": "Thus the heavens and the earth were finished."},
                  {"pk": 4, "book": 40, "chapter": 1, "verse": 1, "text": " The book of the genealogy of Jesus Christ, <sup>[a]</sup> the son of David."},
                  {"pk": 5, "book": 70, "chapter": 1, "verse": 1, "text": "Deuterocanonical book ignored cleanly."}
                ]
            """.trimIndent()

            val stats = kotlinx.coroutines.runBlocking {
                svc.parseAndWriteBooksFromJsonStream(sampleJson.byteInputStream(Charsets.UTF_8), esvDir)
            }
            assertEquals(2, stats.bookCount)
            assertEquals(4, stats.verseCount)

            // Before ready.ok marker exists, only built-in translations (KJV + JST) are reported
            assertEquals(
                listOf(
                    com.thelightphone.gospellibrary.model.BibleTranslation.KJV,
                    com.thelightphone.gospellibrary.model.BibleTranslation.JST,
                ),
                svc.getDownloadedTranslations(tempRoot),
            )

            java.io.File(esvDir, "ready.ok").writeText("4\n", Charsets.UTF_8)
            assertEquals(
                listOf(
                    com.thelightphone.gospellibrary.model.BibleTranslation.KJV,
                    com.thelightphone.gospellibrary.model.BibleTranslation.JST,
                    esv,
                ),
                svc.getDownloadedTranslations(tempRoot),
            )

            val gen1 = svc.loadChapterVerses(tempRoot, esv, "ot", "gen", 1)
            assertEquals(2, gen1?.size)
            assertEquals(1, gen1?.get(0)?.number)
            assertEquals("In the beginning, God created the heavens and the earth.", gen1?.get(0)?.text)
            assertEquals(2, gen1?.get(1)?.number)

            val matt1 = svc.loadChapterVerses(tempRoot, esv, "nt", "matt", 1)
            assertEquals(1, matt1?.size)
            assertEquals("The book of the genealogy of Jesus Christ, the son of David.", matt1?.get(0)?.text)

            svc.removeTranslation(tempRoot, esv)
            assertEquals(
                listOf(
                    com.thelightphone.gospellibrary.model.BibleTranslation.KJV,
                    com.thelightphone.gospellibrary.model.BibleTranslation.JST,
                ),
                svc.getDownloadedTranslations(tempRoot),
            )
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun sheetMusicReflowDetectsGrandStavesAndSplitsCleanlyAtBarlines() {
        val w = 800
        val h = 900
        val buf = ByteArray(w * h) { 255.toByte() }
        fun drawDark(x: Int, y: Int) {
            if (x in 0 until w && y in 0 until h) buf[y * w + x] = 0
        }
        fun drawHLine(x0: Int, x1: Int, y: Int) {
            for (x in x0..x1) drawDark(x, y)
        }
        fun drawVLine(x: Int, y0: Int, y1: Int) {
            for (y in y0..y1) drawDark(x, y)
        }
        fun drawStaff(topY: Int) {
            for (line in 0 until 5) {
                drawHLine(40, 760, topY + line * 8)
            }
        }

        // Title block (y = 20..55)
        for (y in 25..45) drawHLine(240, 560, y)

        // Two 4-measure grand-staff systems with lyrics between treble & bass
        val barXs = listOf(210, 400, 590)
        val systemStaffTops = listOf(
            120 to 250, // System 1: treble 120..152, lyrics 180..220, bass 250..282
            380 to 510, // System 2: treble 380..412, lyrics 440..480, bass 510..542
        )
        for ((trebleY, bassY) in systemStaffTops) {
            drawStaff(trebleY)
            drawStaff(bassY)
            // Left & right system barlines
            drawVLine(40, trebleY, bassY + 32)
            drawVLine(760, trebleY, bassY + 32)
            // Internal measure barlines across treble & bass
            for (bx in barXs) {
                drawVLine(bx, trebleY, trebleY + 32)
                drawVLine(bx, bassY, bassY + 32)
            }
            // Lyrics ink between treble and bass (clean gaps at barlines!)
            for (ly in (trebleY + 55)..(bassY - 25) step 14) {
                drawHLine(80, 180, ly)
                drawHLine(240, 360, ly)
                drawHLine(430, 560, ly)
                drawHLine(620, 730, ly)
            }
        }

        // Footer credits block (y = 700..750 — realistic short text lines, not a 5-line staff)
        for (y in 710..735 step 12) {
            drawHLine(120, 260, y)
            drawHLine(290, 440, y)
            drawHLine(470, 580, y)
        }

        val luma: (Int, Int) -> Int = { x, y -> buf[y * w + x].toInt() and 0xFF }

        // 2x Reflow: Title + 2 systems * 2 half-systems + Footer = 6 strips
        val strips2x = com.thelightphone.gospellibrary.data.SheetMusicReflowAnalyzer.computeStrips(
            width = w,
            height = h,
            pageIndex = 0,
            splitsPerSystem = 2,
            lumaAt = luma,
        )
        val music2x = strips2x.filter { !it.isFullWidthBlock }
        assertEquals(4, music2x.size)
        assertTrue(strips2x.first().isFullWidthBlock)
        assertTrue(strips2x.last().isFullWidthBlock)
        // First strip of each system should split right around barline x=400 (+ barPad)
        assertTrue(music2x[0].isSystemStart && !music2x[0].isContinuation)
        assertTrue(!music2x[1].isSystemStart && music2x[1].isContinuation)
        assertTrue(music2x[0].srcRight in 400..412)
        assertTrue(music2x[1].srcLeft in 388..400)
        // Uniform virtual width across all musical strips
        assertEquals(1, music2x.map { it.virtualWidthPx }.distinct().size)

        // 3x XL Reflow: each 4-measure system splits at barlines 210, 400, 590 -> 4 strips/system = 8 music strips
        val strips3x = com.thelightphone.gospellibrary.data.SheetMusicReflowAnalyzer.computeStrips(
            width = w,
            height = h,
            pageIndex = 0,
            splitsPerSystem = 3,
            lumaAt = luma,
        )
        val music3x = strips3x.filter { !it.isFullWidthBlock }
        assertTrue(music3x.size >= 6)
        assertTrue(music3x.all { it.virtualWidthPx < music2x.first().virtualWidthPx })
    }

    @Test
    fun conferenceTalksHaveSequentialParagraphNumbersSkippingSubheadings() {
        val loaded = GeneralConferenceData.ensureBundledLoaded { path ->
            File("src/main/assets/$path").takeIf { it.exists() }?.inputStream()
        }
        assertTrue(loaded.isNotEmpty())

        // Every bundled talk must have sequential 1..N paragraph numbers with zero gaps or duplicates
        loaded.forEach { entity ->
            val chapter = GeneralConferenceData.getTalkContent(entity.talkId)
            assertNotNull(chapter, "Talk should load: ${entity.talkId}")
            val numbers = chapter.verses.mapNotNull { it.number }
            assertTrue(numbers.size >= 7, "Talk ${entity.talkId} should have numbered paragraphs")
            assertEquals((1..numbers.size).toList(), numbers, "Talk ${entity.talkId} numbers must be sequential 1..N")
        }

        // Standard talk with no subheadings starts at 1 ("Welcome to conference!")
        val gong = GeneralConferenceData.getTalkContent("gc/2026-10/12gong")!!
        assertEquals(1, gong.verses[0].number)
        assertEquals("Welcome to conference!", gong.verses[0].text)
        assertEquals(2, gong.verses[1].number)

        // Talk opening with an exclamation paragraph stays numbered 1, while subheadings are unnumbered
        val hathaway = GeneralConferenceData.getTalkContent("gc/2026-10/16hathaway")!!
        assertEquals(1, hathaway.verses[0].number)
        assertEquals("Jesus Christ is the Great Deliverer!", hathaway.verses[0].text)
        val headingIdx = hathaway.verses.indexOfFirst { it.text == "Opposition, Heartrending Questions, and Emotions" }
        assertTrue(headingIdx > 0)
        assertEquals(null, hathaway.verses[headingIdx].number)
        assertEquals(
            hathaway.verses[headingIdx - 1].number!! + 1,
            hathaway.verses[headingIdx + 1].number,
        )

        // Title-case question heading ("It’s What We Do, Isn’t It?") is unnumbered; body sentence-case questions stay numbered
        val farnes = GeneralConferenceData.getTalkContent("gc/2026-10/22farnes")!!
        assertEquals(null, farnes.verses[0].number)
        assertEquals("It’s What We Do, Isn’t It?", farnes.verses[0].text)
        assertEquals(1, farnes.verses[1].number)

        val reid = GeneralConferenceData.getTalkContent("gc/2026-10/58reid")!!
        val bodyQuestion = reid.verses.first { it.text == "Do I know enough?" }
        assertNotNull(bodyQuestion.number, "Sentence-case body question must be numbered")

        val lebethoa = GeneralConferenceData.getTalkContent("gc/2026-10/55lebethoa")!!
        val headingQuestion = lebethoa.verses.first {
            it.text == "How Can We Receive More of the Savior’s Light in Our Lives?"
        }
        assertEquals(null, headingQuestion.number, "Title-case question subheading must stay unnumbered")

        // Structured talk with Introduction / Principle 1..5 / Closing skips all headings
        val gilbert = GeneralConferenceData.getTalkContent("gc/2026-10/59gilbert")!!
        assertEquals(null, gilbert.verses.first { it.text == "Introduction" }.number)
        assertEquals(null, gilbert.verses.first { it.text.startsWith("Principle 1:") }.number)
        assertEquals(null, gilbert.verses.first { it.text == "Closing" }.number)
        assertEquals(1, gilbert.verses[1].number)
    }

    @Test
    fun futureSyncedAndLegacyCachedConferenceTalksReceiveParagraphNumbers() {
        val futureHtml = """
            <h1>Walking in His Light</h1>
            <p class="author-name">By Elder Sample Speaker</p>
            <p class="author-role">Of the Quorum of the Twelve Apostles</p>
            <div class="body-block">
              <p id="p1">Brothers and sisters, welcome to general conference.</p>
              <h2 id="title2">Finding Peace in Christ</h2>
              <p id="p2">How can we feel greater peace each day?</p>
              <p id="p3">We find peace as we keep our covenants.</p>
            </div>
        """.trimIndent()

        val parsed = ConferenceSyncService.parseChurchOrgTalkHtml(
            talkUri = "/general-conference/2027/04/11sample",
            htmlBody = futureHtml,
            fallbackTitle = "Walking in His Light",
            periodId = "2027-04",
            periodName = "April 2027",
            year = 2027,
            monthName = "April",
            sessionName = "Saturday Morning Session",
            sessionOrder = 0,
            talkOrder = 0,
        )
        assertNotNull(parsed)

        val chapter = GeneralConferenceData.getTalkContent(parsed.talkId, dbTalks = listOf(parsed))
        assertNotNull(chapter)
        assertEquals(4, chapter.verses.size)
        assertEquals(listOf(1, null, 2, 3), chapter.verses.map { it.number })

        // Legacy cached translated talk (all numbers == null) upgrades cleanly while preserving exact text & indices
        val legacyCached = listOf(
            ContentVerse(number = null, text = "Introducción"),
            ContentVerse(number = null, text = "Hermanos y hermanas, bienvenidos a la conferencia."),
            ContentVerse(number = null, text = "救い主の愛"),
            ContentVerse(number = null, text = "主イエス・キリストはわたしたちを愛しておられます。"),
        )
        val upgraded = ConferenceParagraphFormatter.applyParagraphNumbersIfMissing(legacyCached)
        assertEquals(legacyCached.map { it.text }, upgraded.map { it.text })
        assertEquals(listOf(null, 1, null, 2), upgraded.map { it.number })

        // Already-numbered list is returned unchanged
        assertEquals(upgraded, ConferenceParagraphFormatter.applyParagraphNumbersIfMissing(upgraded))
    }

    @Test
    fun hymnNoteUnderlinesAndPagedAnchorResolutionStayStableAcrossMultiLineStanzas() {
        val stanza = "1. Come, Thou Fount of every blessing,\nTune my heart to sing Thy grace;\nStreams of mercy, never ceasing,\nCall for songs of loudest praise."
        val sliceStart = stanza.indexOf("Streams of mercy")
        val sliceText = stanza.substring(sliceStart)

        val anchor = WordNoteUtils.extractWordAnchor(stanza, paragraphIndex = 0, charIndex = stanza.indexOf("mercy") + 1)
        assertNotNull(anchor)
        assertEquals("mercy", WordNoteUtils.extractWordText(stanza, anchor))

        val annotated = WordNoteUtils.buildUnderlinedText(
            text = sliceText,
            paragraphIndex = 0,
            sliceOffsetInParagraph = sliceStart,
            savedAnchors = listOf(anchor),
            selectedAnchors = emptyList(),
        )
        assertEquals(sliceText, annotated.text)
        assertEquals(1, annotated.spanStyles.size)
        val span = annotated.spanStyles.first()
        assertEquals("mercy", sliceText.substring(span.start, span.end))

        // Verify pageIndexForPermille and pageIndexForAnchor round-trip cleanly on a 2-page hymn
        val page0 = GospelReaderPage(
            pageIndex = 0,
            slices = listOf(GospelPageSlice(0, null, false, stanza.substring(0, sliceStart).trimEnd(), false, 0)),
            permilleStart = 0,
        )
        val page1 = GospelReaderPage(
            pageIndex = 1,
            slices = listOf(GospelPageSlice(0, null, false, sliceText, true, sliceStart)),
            permilleStart = 520,
        )
        val pages = listOf(page0, page1)
        assertEquals(0, GospelReaderPaginator.pageIndexForPermille(pages, 0))
        assertEquals(1, GospelReaderPaginator.pageIndexForPermille(pages, 520))
        assertEquals(1, GospelReaderPaginator.pageIndexForPermille(pages, 800))
        assertEquals(1, GospelReaderPaginator.pageIndexForAnchor(pages, page1.startAnchor()!!))
        assertEquals(0, GospelReaderPaginator.pageIndexForAnchor(pages, page0.startAnchor()!!))
    }

    @Test
    fun bundledOctober2026TalksIncludeAllRestoredListSectionsAndAudioUrls() {
        val loaded = GeneralConferenceData.ensureBundledLoaded { path ->
            File("src/main/assets/$path").takeIf { it.exists() }?.inputStream()
        }
        assertEquals(38, loaded.size, "Expected all 38 October 2026 General Conference talks")

        // Every talk must have a verified MP3 audio URL
        loaded.forEach { talk ->
            assertTrue(
                talk.audioUrl.startsWith("https://") && talk.audioUrl.endsWith(".mp3"),
                "Expected valid MP3 audioUrl for ${talk.talkId}, got: ${talk.audioUrl}",
            )
        }

        // Verify the 4 talks that previously missed <ol>/<ul> list items now have 100% of their text
        val byId = loaded.associateBy { it.talkId }

        val chibotaParas = byId["gc/2026-10/42chibota"]!!.paragraphs.split("\n\n")
        assertTrue(chibotaParas.any { it.startsWith("1. ") }, "Chibota missing numbered item 1")
        assertTrue(chibotaParas.any { it.startsWith("2. ") }, "Chibota missing numbered item 2")
        assertTrue(chibotaParas.any { it.startsWith("3. ") }, "Chibota missing numbered item 3")

        val dubeParas = byId["gc/2026-10/45dube"]!!.paragraphs.split("\n\n")
        assertTrue(dubeParas.any { it.startsWith("1. ") }, "Dube missing numbered item 1")
        assertTrue(dubeParas.any { it.startsWith("2. ") }, "Dube missing numbered item 2")
        assertTrue(dubeParas.any { it.startsWith("3. ") }, "Dube missing numbered item 3")

        val spannaus = byId["gc/2026-10/52munoz-spannaus"]!!
        val spannausParas = spannaus.paragraphs.split("\n\n")
        for (n in 1..7) {
            assertTrue(
                spannausParas.any { it.startsWith("$n. ") },
                "Spannaus missing numbered item $n",
            )
        }

        val villanuevaParas = byId["gc/2026-10/53villanueva"]!!.paragraphs.split("\n\n")
        val bulletCount = villanuevaParas.count { it.startsWith("• ") }
        assertEquals(6, bulletCount, "Villanueva should contain all 6 bulleted tithing blessings")

        // Bundled verified talks must override any older stale DB rows with missing paragraphs or blank audioUrl
        val staleSpannaus = spannaus.copy(
            paragraphs = "Truncated old copy",
            audioUrl = "",
        )
        val mergedChapter = GeneralConferenceData.getTalkContent(
            "gc/2026-10/52munoz-spannaus",
            dbTalks = listOf(staleSpannaus),
        )
        assertNotNull(mergedChapter)
        assertTrue(mergedChapter.verses.size > 20, "Bundled verified text must override stale DB row")
        assertEquals(spannaus.audioUrl, mergedChapter.audioUrl)

        // Talk queue contains all 38 talks in conference order with audio URLs
        val queue = GeneralConferenceData.getTalkQueueForTalk("gc/2026-10/52munoz-spannaus")
        assertEquals(38, queue.size)
        assertTrue(queue.all { !it.audioUrl.isNullOrBlank() })
    }

    @Test
    fun conferenceSyncParserExtractsListsNestedFootersSsrManifestAndAudioUrls() {
        val ssrHtml = """
            <html>
            <head><script>window.__DATA__={"mediaUrl":"https:\/\/binary-lookup.churchofjesuschrist.org\/v1\/assets\/abc-123\/default\/default.mp3"}</script></head>
            <body>
            <article>
              <header>
                <h1>Faith in Every Step</h1>
                <p class="author-name">By Elder Sample Speaker</p>
                <p class="author-role">Of the Seventy</p>
              </header>
              <div class="body-block">
                <p id="p1">Opening paragraph.</p>
                <div class="blockquote">
                  <p>Quoted scripture text.</p>
                  <footer><p>1 Nephi 3:7</p></footer>
                </div>
                <ol class="decimal">
                  <li data-marker="1."><p>First invitation.</p></li>
                  <li data-marker="2."><p>Second invitation.</p></li>
                </ol>
                <ul class="bullet">
                  <li><p>First blessing.</p></li>
                  <li><p>Second blessing.</p></li>
                </ul>
                <p id="p_end">Closing testimony in the name of Jesus Christ, amen.</p>
              </div>
              <footer class="notes"><p>Footnote 1 should not be included.</p></footer>
            </article>
            </body>
            </html>
        """.trimIndent()

        val extractedAudio = ConferenceSyncService.extractAudioUrl(ssrHtml)
        assertEquals(
            "https://binary-lookup.churchofjesuschrist.org/v1/assets/abc-123/default/default.mp3",
            extractedAudio,
        )

        val parsed = ConferenceSyncService.parseChurchOrgTalkHtml(
            talkUri = "/general-conference/2027/04/21sample",
            htmlBody = ssrHtml,
            fallbackTitle = "Faith in Every Step",
            periodId = "2027-04",
            periodName = "April 2027",
            year = 2027,
            monthName = "April",
            sessionName = "Saturday Afternoon Session",
            sessionOrder = 1,
            talkOrder = 0,
            audioUrl = extractedAudio,
        )
        assertNotNull(parsed)
        assertEquals(extractedAudio, parsed.audioUrl)
        val parsedParas = parsed.paragraphs.split("\n\n")
        assertTrue(parsedParas.contains("1. First invitation."), "Missing <ol> item 1: $parsedParas")
        assertTrue(parsedParas.contains("2. Second invitation."), "Missing <ol> item 2: $parsedParas")
        assertTrue(parsedParas.contains("• First blessing."), "Missing <ul> item 1: $parsedParas")
        assertTrue(parsedParas.contains("• Second blessing."), "Missing <ul> item 2: $parsedParas")
        assertTrue(
            parsedParas.any { it.contains("Closing testimony") },
            "Embedded <footer> inside body-block must not truncate talk!",
        )
        assertTrue(
            parsedParas.none { it.contains("Footnote 1") },
            "Outer notes footer should stay excluded",
        )

        val ssrManifest = """
            <html>
            <script>var ignored = "/study/general-conference/2027/04/99script?lang=eng";</script>
            <div class="body">
              <h2 id="s1"><p class="title">Saturday Morning Session</p></h2>
              <a href="/study/general-conference/2027/04/11first?lang=eng"><p class="title">First Talk</p></a>
              <a href="/study/general-conference/2027/04/saturday-morning-session?lang=eng"><p class="title">Full Session</p></a>
              <h2 id="s2"><p class="title">Sunday Afternoon Session</p></h2>
              <a href="/study/general-conference/2027/04/51final?lang=eng"><p class="title">Final Talk</p></a>
            </div>
            </html>
        """.trimIndent()
        val manifest = ConferenceSyncService.parseChurchOrgManifest(ssrManifest, 2027, "04")
        assertEquals(2, manifest.size)
        assertEquals("Saturday Morning Session", manifest[0].sessionName)
        assertEquals(listOf("/general-conference/2027/04/11first"), manifest[0].talkUris)
        assertEquals("Sunday Afternoon Session", manifest[1].sessionName)
        assertEquals(listOf("/general-conference/2027/04/51final"), manifest[1].talkUris)
    }

    @Test
    fun conferenceAudioHelpersFormatTimeSpeedIdsAndOfflineNames() {
        val ctrl = com.thelightphone.gospellibrary.data.ConferenceAudioController
        assertEquals("0:00", ctrl.formatAudioTime(0L))
        assertEquals("3:05", ctrl.formatAudioTime(185_000L))
        assertEquals("1:02:09", ctrl.formatAudioTime(3_729_000L))

        assertEquals("1×", ctrl.formatPlaybackSpeed(1.0f))
        assertEquals("1.25×", ctrl.formatPlaybackSpeed(1.25f))
        assertEquals("1.5×", ctrl.formatPlaybackSpeed(1.5f))
        assertEquals("2×", ctrl.formatPlaybackSpeed(2.0f))
        assertEquals("0.8×", ctrl.formatPlaybackSpeed(0.8f))
        assertEquals(1.25f, ctrl.nextPlaybackSpeed(1.0f))
        assertEquals(0.8f, ctrl.nextPlaybackSpeed(2.0f))

        val encoded = ctrl.encodeAudioItemId("eng", "gc/2026-10/52munoz-spannaus")
        assertEquals("eng|gc/2026-10/52munoz-spannaus", encoded)
        assertEquals("gc/2026-10/52munoz-spannaus", ctrl.decodeTalkIdFromItemId(encoded))
        assertEquals("eng", ctrl.decodeLangFromItemId(encoded))
        assertEquals(
            "eng__gc__2026-10__52munoz-spannaus.mp3",
            ctrl.offlineAudioFileName("gc/2026-10/52munoz-spannaus", "eng"),
        )
    }
}
