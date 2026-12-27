package com.thelightphone.gospellibrary.model

enum class ContentType {
    SCRIPTURE,
    GENERAL_CONFERENCE,
    HYMN,
    HANDBOOK,
    COME_FOLLOW_ME,
}

data class ComeFollowMeChapterLink(
    val label: String,
    val contentId: String,
)

data class ComeFollowMeWeek(
    val id: String,
    val year: Int,
    val weekNumber: Int,
    val volume: String,
    val uri: String,
    val dateRange: String,
    val startDate: String, // YYYY-MM-DD (inclusive Monday)
    val endDate: String,   // YYYY-MM-DD (inclusive Sunday)
    val reading: String,
    val title: String,
    val paragraphs: List<String>,
)

data class HandbookChapterItem(
    val id: String,
    val slug: String,
    val uri: String,
    val order: Int,
    val number: Int,
    val title: String,
    val label: String,
    val paragraphs: List<String>,
)

enum class HymnBook(
    val id: String,
    val title: String,
    val shortTitle: String,
    val assetPath: String,
    val supportsSync: Boolean,
) {
    HOME_AND_CHURCH(
        id = "home-and-church",
        title = "Hymns—For Home and Church",
        shortTitle = "Home & Church",
        assetPath = "hymns/hymns-home-and-church.bin",
        supportsSync = true,
    ),
    CLASSIC_1985(
        id = "1985",
        title = "Hymns (1985)",
        shortTitle = "Classic (1985)",
        assetPath = "hymns/hymns-1985.bin",
        supportsSync = false,
    );

    companion object {
        fun fromId(id: String?): HymnBook =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: HOME_AND_CHURCH
    }
}

data class HymnItem(
    val id: String,
    val bookId: String,
    val number: Int,
    val slug: String,
    val uri: String,
    val title: String,
    val topic: String,
    val stanzas: List<String>,
    val credits: String = "",
)

enum class GospelLanguage(
    val code: String,
    val shortBadge: String,
    val englishName: String,
    val nativeName: String,
    val dictKey: String,
    val dictLabel: String,
    val iso2: String,
    val isCjkNoSpaces: Boolean = false,
) {
    ENG(
        code = "eng",
        shortBadge = "EN",
        englishName = "English",
        nativeName = "English",
        dictKey = "eng_1828",
        dictLabel = "Webster's 1828 Dictionary",
        iso2 = "en",
    ),
    ZHO(
        code = "zho",
        shortBadge = "繁",
        englishName = "Chinese (Traditional)",
        nativeName = "中文 (繁體)",
        dictKey = "zh",
        dictLabel = "CC-CEDICT Chinese–English",
        iso2 = "zh-TW",
        isCjkNoSpaces = true,
    ),
    ZHS(
        code = "zhs",
        shortBadge = "简",
        englishName = "Chinese (Simplified)",
        nativeName = "中文 (简体)",
        dictKey = "zh",
        dictLabel = "CC-CEDICT Chinese–English",
        iso2 = "zh-CN",
        isCjkNoSpaces = true,
    ),
    SPA(
        code = "spa",
        shortBadge = "ES",
        englishName = "Spanish",
        nativeName = "Español",
        dictKey = "spa",
        dictLabel = "Spanish–English Dictionary",
        iso2 = "es",
    ),
    POR(
        code = "por",
        shortBadge = "PT",
        englishName = "Portuguese",
        nativeName = "Português",
        dictKey = "por",
        dictLabel = "Portuguese–English Dictionary",
        iso2 = "pt",
    ),
    JPN(
        code = "jpn",
        shortBadge = "日",
        englishName = "Japanese",
        nativeName = "日本語",
        dictKey = "jpn",
        dictLabel = "EDICT2 Japanese–English",
        iso2 = "ja",
        isCjkNoSpaces = true,
    ),
    KOR(
        code = "kor",
        shortBadge = "한",
        englishName = "Korean",
        nativeName = "한국어",
        dictKey = "kor",
        dictLabel = "Korean–English Lookup",
        iso2 = "ko",
    ),
    FRA(
        code = "fra",
        shortBadge = "FR",
        englishName = "French",
        nativeName = "Français",
        dictKey = "fra",
        dictLabel = "French–English Dictionary",
        iso2 = "fr",
    ),
    DEU(
        code = "deu",
        shortBadge = "DE",
        englishName = "German",
        nativeName = "Deutsch",
        dictKey = "deu",
        dictLabel = "German–English Lookup",
        iso2 = "de",
    ),
    TGL(
        code = "tgl",
        shortBadge = "TL",
        englishName = "Tagalog",
        nativeName = "Tagalog",
        dictKey = "tgl",
        dictLabel = "Tagalog–English Lookup",
        iso2 = "tl",
    ),
    ITA(
        code = "ita",
        shortBadge = "IT",
        englishName = "Italian",
        nativeName = "Italiano",
        dictKey = "ita",
        dictLabel = "Italian–English Lookup",
        iso2 = "it",
    ),
    RUS(
        code = "rus",
        shortBadge = "RU",
        englishName = "Russian",
        nativeName = "Русский",
        dictKey = "rus",
        dictLabel = "Russian–English Lookup",
        iso2 = "ru",
    ),
    CES(
        code = "ces",
        shortBadge = "CS",
        englishName = "Czech",
        nativeName = "Čeština",
        dictKey = "ces",
        dictLabel = "Czech–English Dictionary (Wiktionary)",
        iso2 = "cs",
    );

    companion object {
        fun fromCode(code: String?): GospelLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ENG

        val downloadableLanguages: List<GospelLanguage>
            get() = entries.filter { it != ENG }
    }
}

enum class BibleTranslation(
    val id: String,
    val shortBadge: String,
    val displayName: String,
    val subtitle: String,
    val remoteCode: String,
    val approxSizeMb: String,
    val isBuiltIn: Boolean = false,
) {
    KJV(
        id = "kjv",
        shortBadge = "KJV",
        displayName = "King James Version",
        subtitle = "Built-in LDS edition",
        remoteCode = "",
        approxSizeMb = "",
        isBuiltIn = true,
    ),
    JST(
        id = "jst",
        shortBadge = "JST",
        displayName = "Joseph Smith Translation",
        subtitle = "Built-in Inspired Version (1867)",
        remoteCode = "",
        approxSizeMb = "",
        isBuiltIn = true,
    ),
    NRSV(
        id = "nrsv",
        shortBadge = "NRSV",
        displayName = "New Revised Standard",
        subtitle = "Scholarly modern translation",
        remoteCode = "NRSVCE",
        approxSizeMb = "~1.9 MB",
    ),
    ESV(
        id = "esv",
        shortBadge = "ESV",
        displayName = "English Standard Version",
        subtitle = "Word-for-word modern English",
        remoteCode = "ESV",
        approxSizeMb = "~2.4 MB",
    ),
    NLT(
        id = "nlt",
        shortBadge = "NLT",
        displayName = "New Living Translation",
        subtitle = "Clear, natural modern English",
        remoteCode = "NLT",
        approxSizeMb = "~1.8 MB",
    ),
    NKJV(
        id = "nkjv",
        shortBadge = "NKJV",
        displayName = "New King James Version",
        subtitle = "Modernized King James style",
        remoteCode = "NKJV",
        approxSizeMb = "~2.3 MB",
    ),
    NASB(
        id = "nasb",
        shortBadge = "NASB",
        displayName = "New American Standard",
        subtitle = "Literal word-for-word study",
        remoteCode = "NASB",
        approxSizeMb = "~1.6 MB",
    ),
    BSB(
        id = "bsb",
        shortBadge = "BSB",
        displayName = "Berean Standard Bible",
        subtitle = "Clean, modern open translation",
        remoteCode = "BSB",
        approxSizeMb = "~1.5 MB",
    ),
    CSB(
        id = "csb",
        shortBadge = "CSB",
        displayName = "Christian Standard Bible",
        subtitle = "Balanced clarity & accuracy",
        remoteCode = "CSB17",
        approxSizeMb = "~2.5 MB",
    ),
    RSV(
        id = "rsv",
        shortBadge = "RSV",
        displayName = "Revised Standard Version",
        subtitle = "Classic 20th-century revision",
        remoteCode = "RSV",
        approxSizeMb = "~1.6 MB",
    ),
    AMP(
        id = "amp",
        shortBadge = "AMP",
        displayName = "Amplified Bible",
        subtitle = "Expanded word meanings inline",
        remoteCode = "AMP",
        approxSizeMb = "~2.1 MB",
    ),
    MSG(
        id = "msg",
        shortBadge = "MSG",
        displayName = "The Message",
        subtitle = "Contemporary paraphrase",
        remoteCode = "MSG",
        approxSizeMb = "~1.7 MB",
    );

    companion object {
        fun fromId(id: String?): BibleTranslation =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: KJV

        val downloadable: List<BibleTranslation>
            get() = entries.filter { !it.isBuiltIn }
    }
}

enum class EnglishDictionaryPack(
    val id: String,
    val shortLabel: String,
    val displayName: String,
    val subtitle: String,
    val approxSize: String,
    val isOnline: Boolean = false,
) {
    WEBSTER_1828(
        id = "eng_1828",
        shortLabel = "1828",
        displayName = "Webster's 1828 Dictionary",
        subtitle = "Historic Restoration-era scripture definitions",
        approxSize = "~12 MB",
    ),
    MODERN_WORDSET(
        id = "eng_modern",
        shortLabel = "Modern",
        displayName = "Modern English (Wordset)",
        subtitle = "Clear everyday definitions & examples",
        approxSize = "~18 MB",
    ),
    CONCISE_GCIDE(
        id = "eng_gcide",
        shortLabel = "Literary",
        displayName = "Classic Literary (GCIDE)",
        subtitle = "Broad classic & theological English vocabulary",
        approxSize = "~14 MB",
    ),
    ONLINE_MODERN(
        id = "eng_online",
        shortLabel = "Online",
        displayName = "Live Modern Dictionary",
        subtitle = "Instant modern lookup (auto-caches offline)",
        approxSize = "On-demand",
        isOnline = true,
    );

    companion object {
        fun fromId(id: String?): EnglishDictionaryPack? =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) }
    }
}

data class DictionaryHit(
    val dictId: String,
    val shortLabel: String,
    val sourceLabel: String,
    val headword: String,
    val reading: String = "",
    val definition: String,
)

data class DictionaryScopeInfo(
    val volumeScopeKey: String,
    val volumeLabel: String,
    val bookScopeKey: String? = null,
    val bookLabel: String? = null,
)

/**
 * Resolves per-book and per-volume favorite dictionary scopes for any Gospel Library content ID.
 * Priority: Book override -> Volume override -> Global default dictionary.
 */
object DictionaryScopeHelper {
    val configurableVolumes: List<Pair<String, String>> = listOf(
        "vol:bofm" to "Book of Mormon",
        "vol:ot" to "Old Testament",
        "vol:nt" to "New Testament",
        "vol:dc" to "Doctrine & Covenants",
        "vol:pgp" to "Pearl of Great Price",
        "vol:gc" to "General Conference",
        "vol:cfm" to "Come, Follow Me",
        "vol:handbook" to "General Handbook",
    )

    fun volumeLabelForId(volumeId: String): String = when (volumeId.lowercase()) {
        "bofm" -> "Book of Mormon"
        "ot" -> "Old Testament"
        "nt" -> "New Testament"
        "dc" -> "Doctrine & Covenants"
        "pgp" -> "Pearl of Great Price"
        else -> "Scriptures"
    }

    fun resolveScope(contentId: String, bookDisplayName: String? = null): DictionaryScopeInfo {
        val id = contentId.trim()
        return when {
            id.startsWith("scripture/") -> {
                val parts = id.split("/")
                val vol = parts.getOrNull(1)?.lowercase().orEmpty().ifBlank { "bofm" }
                val book = parts.getOrNull(2)?.lowercase()
                val bookKey = if (!book.isNullOrBlank() && vol != "dc") "book:$vol/$book" else null
                DictionaryScopeInfo(
                    volumeScopeKey = "vol:$vol",
                    volumeLabel = volumeLabelForId(vol),
                    bookScopeKey = bookKey,
                    bookLabel = bookDisplayName?.takeIf { it.isNotBlank() } ?: book?.uppercase(),
                )
            }
            id.startsWith("bofm/") -> {
                val parts = id.split("/")
                val book = parts.getOrNull(1)?.lowercase()
                DictionaryScopeInfo(
                    volumeScopeKey = "vol:bofm",
                    volumeLabel = "Book of Mormon",
                    bookScopeKey = book?.let { "book:bofm/$it" },
                    bookLabel = bookDisplayName?.takeIf { it.isNotBlank() } ?: book?.uppercase(),
                )
            }
            id.startsWith("gc/") -> DictionaryScopeInfo(
                volumeScopeKey = "vol:gc",
                volumeLabel = "General Conference",
            )
            id.startsWith("cfm/") -> DictionaryScopeInfo(
                volumeScopeKey = "vol:cfm",
                volumeLabel = "Come, Follow Me",
            )
            id.startsWith("handbook/") -> DictionaryScopeInfo(
                volumeScopeKey = "vol:handbook",
                volumeLabel = "General Handbook",
            )
            id.startsWith("hymn/") -> DictionaryScopeInfo(
                volumeScopeKey = "vol:hymns",
                volumeLabel = "Hymns",
            )
            else -> DictionaryScopeInfo(
                volumeScopeKey = "vol:general",
                volumeLabel = "Gospel Library",
            )
        }
    }

    fun resolvePreferredDictId(
        contentId: String,
        overrides: Map<String, String>,
        globalDictId: String,
    ): String {
        val scope = resolveScope(contentId)
        scope.bookScopeKey?.let { bookKey ->
            overrides[bookKey]?.takeIf { it.isNotBlank() }?.let { return it }
        }
        overrides[scope.volumeScopeKey]?.takeIf { it.isNotBlank() }?.let { return it }
        return globalDictId
    }
}

data class WordLookupMatch(
    val headword: String,
    val reading: String = "",
    val definition: String,
)

data class WordLookupResult(
    val query: String,
    val headword: String,
    val reading: String = "",
    val definition: String,
    val sourceLabel: String,
    val characterBreakdown: WordLookupMatch? = null,
    val englishVersePreview: String? = null,
    val notFound: Boolean = false,
    val hits: List<DictionaryHit> = emptyList(),
)

data class ScriptureVolume(
    val id: String,
    val title: String,
    val shortTitle: String,
    val bookCount: Int,
    val description: String,
)

data class ScriptureBook(
    val id: String,
    val volumeId: String,
    val title: String,
    val shortTitle: String,
    val chapterCount: Int,
    val summary: String,
)

data class ConferenceTalk(
    val id: String,
    val title: String,
    val speaker: String,
    val speakerTitle: String,
    val session: String,
    val period: String,
    val summary: String,
    val audioUrl: String? = null,
)

data class ConferenceSessionGroup(
    val sessionName: String,
    val talks: List<ConferenceTalk>,
)

data class ConferencePeriod(
    val id: String,
    val name: String,
    val year: Int,
    val month: String,
    val sessions: List<ConferenceSessionGroup>,
)

data class ContentVerse(
    val number: Int?,
    val text: String,
)

data class ContentChapter(
    val id: String,
    val type: ContentType,
    val title: String,
    val subtitle: String?,
    val verses: List<ContentVerse>,
    val prevId: String? = null,
    val nextId: String? = null,
    val nextLabel: String? = null,
    val prevLabel: String? = null,
    val langCode: String = "eng",
    val audioUrl: String? = null,
)

enum class ReaderFontSize(val label: String, val displayLabel: String) {
    COMPACT("Small", "Aa-"),
    REGULAR("Normal", "Aa"),
    LARGE("Large", "Aa+");

    companion object {
        fun fromName(name: String?): ReaderFontSize =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: REGULAR
    }
}

enum class ReaderPageMode(val label: String, val chipLabel: String) {
    SCROLL("Scroll", "Scroll"),
    PAGED("Pages", "Pages");

    fun toggle(): ReaderPageMode = if (this == SCROLL) PAGED else SCROLL

    companion object {
        fun fromName(name: String?): ReaderPageMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: SCROLL
    }
}

enum class HomeShortcutKind {
    NONE,
    VOLUME,
    BOOK,
    CONFERENCE,
    HANDBOOK,
    HYMN_BOOK,
    CONTENT,
}

data class HomeShortcut(
    val kind: HomeShortcutKind,
    val targetId: String,
    val title: String,
    val subtitle: String? = null,
) {
    val isEmpty: Boolean
        get() = kind == HomeShortcutKind.NONE || title.isBlank()

    fun serialize(): String {
        fun clean(s: String): String = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()
        return listOf(
            kind.name,
            clean(targetId),
            clean(title),
            clean(subtitle.orEmpty()),
        ).joinToString("\t")
    }

    companion object {
        val EMPTY = HomeShortcut(
            kind = HomeShortcutKind.NONE,
            targetId = "",
            title = "",
            subtitle = null,
        )

        val DEFAULT_PRIMARY = HomeShortcut(
            kind = HomeShortcutKind.VOLUME,
            targetId = "bofm",
            title = "Book of Mormon",
            subtitle = null,
        )

        val DEFAULT_SECONDARY = HomeShortcut(
            kind = HomeShortcutKind.HANDBOOK,
            targetId = "all",
            title = "General Handbook",
            subtitle = null,
        )

        fun deserialize(raw: String?, fallback: HomeShortcut): HomeShortcut {
            if (raw.isNullOrBlank()) return fallback
            val parts = raw.split('\t')
            if (parts.isEmpty()) return fallback
            val kind = HomeShortcutKind.entries.firstOrNull {
                it.name.equals(parts[0].trim(), ignoreCase = true)
            } ?: return fallback
            if (kind == HomeShortcutKind.NONE) return EMPTY
            val targetId = parts.getOrNull(1)?.trim().orEmpty()
            val title = parts.getOrNull(2)?.trim().orEmpty()
            val subtitle = parts.getOrNull(3)?.trim()?.takeIf { it.isNotBlank() }
            if (title.isBlank() || targetId.isBlank()) return fallback
            return HomeShortcut(
                kind = kind,
                targetId = targetId,
                title = title,
                subtitle = subtitle,
            )
        }
    }
}
