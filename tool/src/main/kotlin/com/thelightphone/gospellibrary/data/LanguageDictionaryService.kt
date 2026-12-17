package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.db.LanguageDictEntryEntity
import com.thelightphone.gospellibrary.db.LanguageDictionaryDao
import com.thelightphone.gospellibrary.model.DictionaryHit
import com.thelightphone.gospellibrary.model.EnglishDictionaryPack
import com.thelightphone.gospellibrary.model.GospelLanguage
import com.thelightphone.gospellibrary.model.WordLookupMatch
import com.thelightphone.gospellibrary.model.WordLookupResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

object LanguageDictionaryService {

    private const val WEBSTER_1828_CSV_URL =
        "https://raw.githubusercontent.com/akaitsurugi/webster1828/main/webster1828.csv"
    private const val WORDSET_BASE_URL =
        "https://raw.githubusercontent.com/wordset/wordset-dictionary/master/data/"
    private const val GCIDE_CSV_URL =
        "https://raw.githubusercontent.com/benjihillard/English-Dictionary-Database/main/english%20Dictionary.csv"
    private const val CC_CEDICT_GZ_URL =
        "https://www.mdbg.net/chinese/export/cedict/cedict_1_0_ts_utf-8_mdbg.txt.gz"
    private const val EDICT2_GZ_URL =
        "https://www.edrdg.org/pub/Nihongo/edict2.gz"
    private const val CZECH_WIKTIONARY_TSV_URL =
        "https://raw.githubusercontent.com/Vuizur/Wiktionary-Dictionaries/master/Czech-English%20Wiktionary%20dictionary.tsv"

    private fun freedictUrl(pair: String) =
        "https://raw.githubusercontent.com/freedict/fd-dictionaries/master/$pair/$pair.tei"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    internal const val COMPLETE_MARKER_HEADWORD = "__dict_complete__"

    suspend fun isDictionaryComplete(dictKey: String, dao: LanguageDictionaryDao): Boolean =
        dao.lookupExact(dictKey, COMPLETE_MARKER_HEADWORD).isNotEmpty()

    /**
     * Downloads and indexes the best offline dictionary for [language] directly into Room SQLite.
     * Returns the total number of offline entries stored (0 for on-demand cached languages).
     */
    suspend fun downloadOfflineDictionary(
        language: GospelLanguage,
        dao: LanguageDictionaryDao,
        onProgress: (String) -> Unit,
    ): Result<Int> = downloadOfflineDictionary(
        language = language,
        dao = dao,
        onProgress = onProgress,
        importer = ::runDictionaryImporter,
    )

    internal suspend fun downloadOfflineDictionary(
        language: GospelLanguage,
        dao: LanguageDictionaryDao,
        onProgress: (String) -> Unit,
        importer: suspend (GospelLanguage, LanguageDictionaryDao, (String) -> Unit) -> Int,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            if (isDictionaryComplete(language.dictKey, dao)) {
                val existing = (dao.countEntries(language.dictKey) - 1).coerceAtLeast(0)
                onProgress("${language.dictLabel} ready ($existing entries)")
                return@withContext Result.success(existing)
            }

            val inserted = importer(language, dao, onProgress)
            if (inserted > 0) {
                dao.insertEntry(
                    LanguageDictEntryEntity(
                        dictKey = language.dictKey,
                        headword = COMPLETE_MARKER_HEADWORD,
                        reading = "",
                        definition = "complete",
                    )
                )
            }
            Result.success(inserted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun runDictionaryImporter(
        language: GospelLanguage,
        dao: LanguageDictionaryDao,
        onProgress: (String) -> Unit,
    ): Int = when (language.dictKey) {
        "eng_1828" -> downloadWebster1828(dao, onProgress)
        "zh" -> downloadCcCedict(dao, onProgress)
        "jpn" -> downloadEdict2(dao, onProgress)
        "spa" -> downloadFreeDictTei("spa", "spa-eng", dao, onProgress)
        "por" -> downloadFreeDictTei("por", "por-eng", dao, onProgress)
        "fra" -> downloadFreeDictTei("fra", "fra-eng", dao, onProgress)
        "ces" -> downloadWiktionaryTsv("ces", CZECH_WIKTIONARY_TSV_URL, "Czech", dao, onProgress)
        else -> {
            // Korean, German, Tagalog, Italian, Russian use instant online lookup
            // that automatically caches every looked-up word offline in Room.
            onProgress("${language.dictLabel} enabled (auto-caches offline)")
            0
        }
    }

    /**
     * Downloads an English dictionary pack (Webster's 1828, Modern English Wordset,
     * Classic Literary GCIDE, or enables Live Modern Online) into Room SQLite.
     */
    suspend fun downloadEnglishPack(
        pack: EnglishDictionaryPack,
        dao: LanguageDictionaryDao,
        onProgress: (String) -> Unit,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            if (pack == EnglishDictionaryPack.ONLINE_MODERN) {
                onProgress("Live Modern Dictionary enabled (auto-caches offline)")
                val existing = dao.countEntries(pack.id)
                return@withContext Result.success(existing)
            }
            if (isDictionaryComplete(pack.id, dao)) {
                val existing = (dao.countEntries(pack.id) - 1).coerceAtLeast(0)
                onProgress("${pack.displayName} ready ($existing entries)")
                return@withContext Result.success(existing)
            }
            val inserted = when (pack) {
                EnglishDictionaryPack.WEBSTER_1828 -> downloadWebster1828(dao, onProgress)
                EnglishDictionaryPack.MODERN_WORDSET -> downloadWordsetEnglish(dao, onProgress)
                EnglishDictionaryPack.CONCISE_GCIDE -> downloadGcideEnglish(dao, onProgress)
                EnglishDictionaryPack.ONLINE_MODERN -> 0
            }
            if (inserted > 0) {
                dao.insertEntry(
                    LanguageDictEntryEntity(
                        dictKey = pack.id,
                        headword = COMPLETE_MARKER_HEADWORD,
                        reading = "",
                        definition = "complete",
                    )
                )
            }
            Result.success(inserted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun downloadWordsetEnglish(
        dao: LanguageDictionaryDao,
        onProgress: (String) -> Unit,
    ): Int {
        val shards = ('a'..'z').map { "$it.json" } + "misc.json"
        var clearedExisting = false
        var totalInserted = 0
        val batch = ArrayList<LanguageDictEntryEntity>(1500)

        try {
            dao.deleteDictionary(EnglishDictionaryPack.MODERN_WORDSET.id)
            clearedExisting = true
            for ((idx, shard) in shards.withIndex()) {
                val label = shard.removeSuffix(".json").uppercase()
                onProgress("Modern English ($label • ${idx + 1}/${shards.size})...")
                var conn: HttpURLConnection? = null
                try {
                    conn = openConnection("$WORDSET_BASE_URL$shard", readTimeoutMs = 30000)
                    val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8), 65536).use {
                        it.readText()
                    }
                    val parsed = parseWordsetJson(body)
                    for (entry in parsed) {
                        batch.add(entry)
                        if (batch.size >= 1500) {
                            dao.insertEntries(batch)
                            totalInserted += batch.size
                            batch.clear()
                        }
                    }
                } finally {
                    conn?.disconnect()
                }
            }
            if (batch.isNotEmpty()) {
                dao.insertEntries(batch)
                totalInserted += batch.size
                batch.clear()
            }
        } catch (t: Throwable) {
            if (clearedExisting) cleanupPartialImport(EnglishDictionaryPack.MODERN_WORDSET.id, dao)
            throw t
        }
        onProgress("Modern English ready ($totalInserted words)")
        return totalInserted
    }

    internal fun parseWordsetJson(rawJson: String): List<LanguageDictEntryEntity> {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return emptyList()
        val result = ArrayList<LanguageDictEntryEntity>(root.size)
        for ((key, value) in root) {
            val obj = runCatching { value.jsonObject }.getOrNull() ?: continue
            val word = obj["word"]?.jsonPrimitive?.content?.trim()?.ifBlank { key } ?: key
            val meanings = obj["meanings"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: continue
            if (meanings.isEmpty()) continue

            val parts = mutableListOf<String>()
            for (mElem in meanings.take(3)) {
                val mObj = runCatching { mElem.jsonObject }.getOrNull() ?: continue
                val def = mObj["def"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (def.isBlank()) continue
                val pos = mObj["speech_part"]?.jsonPrimitive?.content?.trim().orEmpty()
                val example = mObj["example"]?.jsonPrimitive?.content?.trim().orEmpty()
                val line = buildString {
                    if (pos.isNotBlank()) append("($pos) ")
                    append(def)
                    if (example.isNotBlank() && parts.isEmpty()) {
                        append("\n  \"$example\"")
                    }
                }
                parts.add(line)
            }
            if (parts.isEmpty()) continue
            result.add(
                LanguageDictEntryEntity(
                    dictKey = EnglishDictionaryPack.MODERN_WORDSET.id,
                    headword = word.lowercase(),
                    reading = "",
                    definition = parts.joinToString("\n").take(750),
                )
            )
        }
        return result
    }

    private suspend fun downloadGcideEnglish(
        dao: LanguageDictionaryDao,
        onProgress: (String) -> Unit,
    ): Int {
        onProgress("Downloading Classic Literary English...")
        var conn: HttpURLConnection? = null
        var clearedExisting = false
        var inserted = 0
        val batch = ArrayList<LanguageDictEntryEntity>(1500)
        var currentWord: String? = null
        val currentSenses = mutableListOf<String>()

        suspend fun flushWord() {
            val w = currentWord ?: return
            if (currentSenses.isNotEmpty()) {
                batch.add(
                    LanguageDictEntryEntity(
                        dictKey = EnglishDictionaryPack.CONCISE_GCIDE.id,
                        headword = w,
                        reading = "",
                        definition = currentSenses.take(3).joinToString("\n").take(750),
                    )
                )
                if (batch.size >= 1500) {
                    dao.insertEntries(batch)
                    inserted += batch.size
                    batch.clear()
                    if (inserted % 9000 == 0) {
                        onProgress("Indexing Literary English... $inserted words")
                    }
                }
            }
            currentWord = null
            currentSenses.clear()
        }

        try {
            conn = openConnection(GCIDE_CSV_URL, readTimeoutMs = 45000)
            dao.deleteDictionary(EnglishDictionaryPack.CONCISE_GCIDE.id)
            clearedExisting = true
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8), 65536).use { reader ->
                val record = StringBuilder()
                var insideQuotes = false
                var isHeader = true
                var line = reader.readLine()
                while (line != null) {
                    if (record.isNotEmpty()) record.append('\n')
                    record.append(line)
                    var i = 0
                    while (i < line.length) {
                        if (line[i] == '"') {
                            if (i + 1 < line.length && line[i + 1] == '"') i++ else insideQuotes = !insideQuotes
                        }
                        i++
                    }
                    if (!insideQuotes) {
                        if (isHeader) {
                            isHeader = false
                        } else {
                            parseGcideCsvRow(record.toString())?.let { (hw, sense) ->
                                if (currentWord != null && currentWord != hw) flushWord()
                                currentWord = hw
                                if (currentSenses.size < 3 && sense !in currentSenses) {
                                    currentSenses.add(sense)
                                }
                            }
                        }
                        record.clear()
                    }
                    line = reader.readLine()
                }
                if (record.isNotEmpty() && !isHeader) {
                    parseGcideCsvRow(record.toString())?.let { (hw, sense) ->
                        if (currentWord != null && currentWord != hw) flushWord()
                        currentWord = hw
                        if (currentSenses.size < 3 && sense !in currentSenses) currentSenses.add(sense)
                    }
                }
            }
            flushWord()
            if (batch.isNotEmpty()) {
                dao.insertEntries(batch)
                inserted += batch.size
                batch.clear()
            }
        } catch (t: Throwable) {
            if (clearedExisting) cleanupPartialImport(EnglishDictionaryPack.CONCISE_GCIDE.id, dao)
            throw t
        } finally {
            conn?.disconnect()
        }
        onProgress("Literary English ready ($inserted words)")
        return inserted
    }

    internal fun parseGcideCsvRow(row: String): Pair<String, String>? {
        val fields = splitCsvFields(row)
        if (fields.size < 3) return null
        val word = fields[0].trim()
        val pos = fields[1].trim()
        val def = fields[2].trim().replace(Regex("""\s+"""), " ")
        if (word.isBlank() || def.isBlank()) return null
        val formatted = if (pos.isNotBlank()) "($pos) $def" else def
        return word.lowercase() to formatted.take(280)
    }

    private fun splitCsvFields(row: String): List<String> {
        if (row.isBlank()) return emptyList()
        val fields = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < row.length) {
            val ch = row[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < row.length && row[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    fields.add(cur.toString())
                    cur.clear()
                }
                else -> cur.append(ch)
            }
            i++
        }
        fields.add(cur.toString())
        return fields
    }

    private suspend fun cleanupPartialImport(dictKey: String, dao: LanguageDictionaryDao) {
        withContext(NonCancellable) {
            runCatching { dao.deleteDictionary(dictKey) }
        }
    }

    private suspend fun downloadWebster1828(
        dao: LanguageDictionaryDao,
        onProgress: (String) -> Unit,
    ): Int {
        onProgress("Downloading Webster's 1828 Dictionary...")
        var connection: HttpURLConnection? = null
        var clearedExisting = false
        var inserted = 0
        val batch = ArrayList<LanguageDictEntryEntity>(1500)

        try {
            connection = openConnection(WEBSTER_1828_CSV_URL, readTimeoutMs = 30000)
            dao.deleteDictionary("eng_1828")
            clearedExisting = true
            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8), 65536).use { reader ->
                val record = StringBuilder()
                var insideQuotes = false
                var line = reader.readLine()
                while (line != null) {
                    if (record.isNotEmpty()) record.append('\n')
                    record.append(line)

                    // Count unescaped quotes to see if CSV row is complete
                    var i = 0
                    while (i < line.length) {
                        if (line[i] == '"') {
                            if (i + 1 < line.length && line[i + 1] == '"') {
                                i++ // escaped quote
                            } else {
                                insideQuotes = !insideQuotes
                            }
                        }
                        i++
                    }

                    if (!insideQuotes) {
                        parseWebster1828CsvRow(record.toString())?.let { entry ->
                            batch.add(entry)
                            if (batch.size >= 1500) {
                                dao.insertEntries(batch)
                                inserted += batch.size
                                batch.clear()
                                if (inserted % 6000 == 0) {
                                    onProgress("Indexing Webster 1828: $inserted words...")
                                }
                            }
                        }
                        record.clear()
                    }
                    line = reader.readLine()
                }
                if (record.isNotEmpty()) {
                    parseWebster1828CsvRow(record.toString())?.let { batch.add(it) }
                }
            }
            if (batch.isNotEmpty()) {
                dao.insertEntries(batch)
                inserted += batch.size
                batch.clear()
            }
        } catch (t: Throwable) {
            if (clearedExisting) cleanupPartialImport("eng_1828", dao)
            throw t
        } finally {
            connection?.disconnect()
        }
        onProgress("Webster's 1828 ready ($inserted words)")
        return inserted
    }

    internal fun parseWebster1828CsvRow(row: String): LanguageDictEntryEntity? {
        val trimmed = row.trim()
        if (trimmed.isEmpty()) return null
        val fields = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < trimmed.length) {
            val ch = trimmed[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < trimmed.length && trimmed[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    fields.add(cur.toString())
                    cur.clear()
                }
                else -> cur.append(ch)
            }
            i++
        }
        fields.add(cur.toString())

        if (fields.size < 2) return null
        val headword = fields[0].trim().lowercase()
        val rawFieldDef = fields[1].trim()
        if (headword.isBlank() || (headword == "word" && rawFieldDef.equals("definition", ignoreCase = true))) {
            return null
        }

        val rawDef = fields[1]
            .replace(Regex("""</p>\s*<p[^>]*>""", RegexOption.IGNORE_CASE), "\n\n")
            .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<[^>]+>"""), "")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("""[ \t]+"""), " ")
            .trim()

        if (rawDef.isBlank()) return null
        val compactDef = if (rawDef.length > 900) rawDef.take(900).trimEnd() + "…" else rawDef

        return LanguageDictEntryEntity(
            dictKey = "eng_1828",
            headword = headword,
            reading = "",
            definition = compactDef,
        )
    }

    private suspend fun downloadCcCedict(
        dao: LanguageDictionaryDao,
        onProgress: (String) -> Unit,
    ): Int {
        onProgress("Downloading CC-CEDICT Chinese dictionary...")
        var connection: HttpURLConnection? = null
        var clearedExisting = false
        var inserted = 0
        var nextProgress = 20000
        val batch = ArrayList<LanguageDictEntryEntity>(2000)

        try {
            connection = openConnection(CC_CEDICT_GZ_URL, readTimeoutMs = 30000)
            dao.deleteDictionary("zh")
            clearedExisting = true
            GZIPInputStream(connection.inputStream).use { gz ->
                BufferedReader(InputStreamReader(gz, Charsets.UTF_8), 65536).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        val parsedList = parseCedictLine(line)
                        if (parsedList.isNotEmpty()) {
                            batch.addAll(parsedList)
                            if (batch.size >= 2000) {
                                dao.insertEntries(batch)
                                inserted += batch.size
                                batch.clear()
                                if (inserted >= nextProgress) {
                                    onProgress("Indexing Chinese dictionary: $inserted entries...")
                                    while (nextProgress <= inserted) nextProgress += 20000
                                }
                            }
                        }
                        line = reader.readLine()
                    }
                }
            }
            if (batch.isNotEmpty()) {
                dao.insertEntries(batch)
                inserted += batch.size
                batch.clear()
            }
        } catch (t: Throwable) {
            if (clearedExisting) cleanupPartialImport("zh", dao)
            throw t
        } finally {
            connection?.disconnect()
        }
        onProgress("CC-CEDICT ready ($inserted entries)")
        return inserted
    }

    /**
     * Parses a CC-CEDICT line:
     *   福音 福音 [fu2 yin1] /gospel/good news/
     * Returns entries for Traditional (and Simplified if distinct) with proper Pinyin tone marks.
     */
    internal fun parseCedictLine(line: String): List<LanguageDictEntryEntity> {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return emptyList()

        val firstSpace = trimmed.indexOf(' ')
        if (firstSpace <= 0) return emptyList()
        val secondSpace = trimmed.indexOf(' ', firstSpace + 1)
        if (secondSpace <= firstSpace) return emptyList()

        val traditional = trimmed.substring(0, firstSpace)
        val simplified = trimmed.substring(firstSpace + 1, secondSpace)

        val bracketStart = trimmed.indexOf('[', secondSpace)
        val bracketEnd = trimmed.indexOf(']', bracketStart + 1)
        if (bracketStart == -1 || bracketEnd == -1) return emptyList()

        val rawPinyin = trimmed.substring(bracketStart + 1, bracketEnd)
        val pinyin = formatNumberedPinyin(rawPinyin)

        val slashStart = trimmed.indexOf('/', bracketEnd)
        if (slashStart == -1) return emptyList()
        val defs = trimmed.substring(slashStart + 1)
            .trimEnd('/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .take(5)
            .joinToString("; ")

        if (defs.isBlank()) return emptyList()

        val out = mutableListOf(
            LanguageDictEntryEntity(
                dictKey = "zh",
                headword = traditional,
                reading = pinyin,
                definition = defs,
            )
        )
        if (simplified != traditional) {
            out.add(
                LanguageDictEntryEntity(
                    dictKey = "zh",
                    headword = simplified,
                    reading = pinyin,
                    definition = defs,
                )
            )
        }
        return out
    }

    internal fun formatNumberedPinyin(numbered: String): String {
        return numbered.split(" ").joinToString(" ") { syllable ->
            convertPinyinSyllable(syllable)
        }
    }

    private fun convertPinyinSyllable(syllable: String): String {
        if (syllable.length < 2) return syllable
        val last = syllable.last()
        val tone = last - '0'
        if (tone !in 1..5) return syllable
        val base = syllable.dropLast(1).replace("u:", "ü").replace("U:", "Ü")
        if (tone == 5) return base

        val toneMap = mapOf(
            'a' to "āáǎà", 'e' to "ēéěè", 'i' to "īíǐì", 'o' to "ōóǒò", 'u' to "ūúǔù", 'ü' to "ǖǘǚǜ",
            'A' to "ĀÁǍÀ", 'E' to "ĒÉĚÈ", 'I' to "ĪÍǏÌ", 'O' to "ŌÓǑÒ", 'U' to "ŪÚǓÙ", 'Ü' to "ǕǗǙǛ",
        )

        val lower = base.lowercase()
        val idx = when {
            lower.contains('a') -> lower.indexOf('a')
            lower.contains('e') -> lower.indexOf('e')
            lower.contains("ou") -> lower.indexOf('o')
            else -> lower.indexOfLast { it in "aeiouü" }
        }
        if (idx == -1) return base
        val targetChar = base[idx]
        val marked = toneMap[targetChar]?.getOrNull(tone - 1) ?: return base
        return base.substring(0, idx) + marked + base.substring(idx + 1)
    }

    private suspend fun downloadEdict2(
        dao: LanguageDictionaryDao,
        onProgress: (String) -> Unit,
    ): Int {
        onProgress("Downloading EDICT2 Japanese dictionary...")
        var connection: HttpURLConnection? = null
        var clearedExisting = false
        var inserted = 0
        var nextProgress = 20000
        val batch = ArrayList<LanguageDictEntryEntity>(2000)

        try {
            connection = openConnection(EDICT2_GZ_URL, readTimeoutMs = 30000)
            dao.deleteDictionary("jpn")
            clearedExisting = true
            GZIPInputStream(connection.inputStream).use { gz ->
                BufferedReader(InputStreamReader(gz, Charset.forName("EUC-JP")), 65536).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        val parsed = parseEdict2Line(line)
                        if (parsed.isNotEmpty()) {
                            batch.addAll(parsed)
                            if (batch.size >= 2000) {
                                dao.insertEntries(batch)
                                inserted += batch.size
                                batch.clear()
                                if (inserted >= nextProgress) {
                                    onProgress("Indexing Japanese dictionary: $inserted entries...")
                                    while (nextProgress <= inserted) nextProgress += 20000
                                }
                            }
                        }
                        line = reader.readLine()
                    }
                }
            }
            if (batch.isNotEmpty()) {
                dao.insertEntries(batch)
                inserted += batch.size
                batch.clear()
            }
        } catch (t: Throwable) {
            if (clearedExisting) cleanupPartialImport("jpn", dao)
            throw t
        } finally {
            connection?.disconnect()
        }
        onProgress("EDICT2 ready ($inserted entries)")
        return inserted
    }

    internal fun parseEdict2Line(line: String): List<LanguageDictEntryEntity> {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("　???")) return emptyList()
        val slashIdx = trimmed.indexOf('/')
        if (slashIdx <= 0) return emptyList()

        val headPart = trimmed.substring(0, slashIdx).trim()
        val glossPart = trimmed.substring(slashIdx + 1)
            .split('/')
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("EntL") && it != "(P)" }
            .take(4)
            .joinToString("; ")
        if (glossPart.isBlank()) return emptyList()

        val bracketStart = headPart.indexOf('[')
        val bracketEnd = headPart.indexOf(']', bracketStart + 1)

        val kanjiForms: List<String>
        val reading: String
        if (bracketStart != -1 && bracketEnd != -1) {
            kanjiForms = headPart.substring(0, bracketStart).trim()
                .split(';')
                .map { it.replace(Regex("""\([^)]*\)"""), "").trim() }
                .filter { it.isNotBlank() }
                .take(2)
            reading = headPart.substring(bracketStart + 1, bracketEnd)
                .split(';')
                .firstOrNull()
                ?.replace(Regex("""\([^)]*\)"""), "")
                ?.trim()
                ?: ""
        } else {
            kanjiForms = headPart.split(';')
                .map { it.replace(Regex("""\([^)]*\)"""), "").trim() }
                .filter { it.isNotBlank() }
                .take(2)
            reading = ""
        }

        val out = mutableListOf<LanguageDictEntryEntity>()
        kanjiForms.forEach { form ->
            out.add(
                LanguageDictEntryEntity(
                    dictKey = "jpn",
                    headword = form,
                    reading = reading,
                    definition = glossPart,
                )
            )
        }
        if (reading.isNotBlank() && reading !in kanjiForms) {
            out.add(
                LanguageDictEntryEntity(
                    dictKey = "jpn",
                    headword = reading,
                    reading = "",
                    definition = glossPart,
                )
            )
        }
        return out
    }

    private suspend fun downloadFreeDictTei(
        dictKey: String,
        pair: String,
        dao: LanguageDictionaryDao,
        onProgress: (String) -> Unit,
    ): Int {
        onProgress("Downloading $pair dictionary...")
        var connection: HttpURLConnection? = null
        var clearedExisting = false
        var inserted = 0
        val batch = ArrayList<LanguageDictEntryEntity>(1000)

        try {
            connection = openConnection(freedictUrl(pair), readTimeoutMs = 25000)
            val fullXml = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            dao.deleteDictionary(dictKey)
            clearedExisting = true
            val entryRegex = Regex("""<entry[^>]*>(.*?)</entry>""", setOf(RegexOption.DOT_MATCHES_ALL))
            val orthRegex = Regex("""<orth[^>]*>(.*?)</orth>""", setOf(RegexOption.DOT_MATCHES_ALL))
            val quoteRegex = Regex("""<quote[^>]*>(.*?)</quote>""", setOf(RegexOption.DOT_MATCHES_ALL))
            val defRegex = Regex("""<def[^>]*>(.*?)</def>""", setOf(RegexOption.DOT_MATCHES_ALL))

            entryRegex.findAll(fullXml).forEach { match ->
                val block = match.groupValues[1]
                val orth = orthRegex.find(block)?.groupValues?.getOrNull(1)
                    ?.let { ConferenceSyncService.cleanHtmlText(it) }
                    ?.lowercase()
                    ?: return@forEach

                val quotes = quoteRegex.findAll(block)
                    .map { ConferenceSyncService.cleanHtmlText(it.groupValues[1]) }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(5)
                    .toList()
                val defText = if (quotes.isNotEmpty()) {
                    quotes.joinToString("; ")
                } else {
                    defRegex.findAll(block)
                        .map { ConferenceSyncService.cleanHtmlText(it.groupValues[1]) }
                        .filter { it.isNotBlank() }
                        .take(3)
                        .joinToString("; ")
                }

                if (orth.isNotBlank() && defText.isNotBlank()) {
                    batch.add(
                        LanguageDictEntryEntity(
                            dictKey = dictKey,
                            headword = orth,
                            reading = "",
                            definition = defText,
                        )
                    )
                    if (batch.size >= 1000) {
                        dao.insertEntries(batch)
                        inserted += batch.size
                        batch.clear()
                    }
                }
            }
            if (batch.isNotEmpty()) {
                dao.insertEntries(batch)
                inserted += batch.size
                batch.clear()
            }
        } catch (t: Throwable) {
            if (clearedExisting) cleanupPartialImport(dictKey, dao)
            throw t
        } finally {
            connection?.disconnect()
        }
        onProgress("Dictionary ready ($inserted words)")
        return inserted
    }

    private suspend fun downloadWiktionaryTsv(
        dictKey: String,
        url: String,
        languageLabel: String,
        dao: LanguageDictionaryDao,
        onProgress: (String) -> Unit,
    ): Int {
        onProgress("Downloading $languageLabel–English dictionary...")
        var connection: HttpURLConnection? = null
        var clearedExisting = false
        var inserted = 0
        var nextProgress = 20000
        val batch = ArrayList<LanguageDictEntryEntity>(2000)

        try {
            connection = openConnection(url, readTimeoutMs = 30000)
            dao.deleteDictionary(dictKey)
            clearedExisting = true
            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                var line: String? = reader.readLine()
                while (line != null) {
                    val parsed = parseWiktionaryTsvLine(dictKey, line)
                    for (entry in parsed) {
                        batch.add(entry)
                        if (batch.size >= 2000) {
                            dao.insertEntries(batch)
                            inserted += batch.size
                            batch.clear()
                            if (inserted >= nextProgress) {
                                onProgress("Indexing $languageLabel dictionary... $inserted forms")
                                while (nextProgress <= inserted) nextProgress += 20000
                            }
                        }
                    }
                    line = reader.readLine()
                }
            }
            if (batch.isNotEmpty()) {
                dao.insertEntries(batch)
                inserted += batch.size
                batch.clear()
            }
        } catch (t: Throwable) {
            if (clearedExisting) cleanupPartialImport(dictKey, dao)
            throw t
        } finally {
            connection?.disconnect()
        }
        onProgress("$languageLabel dictionary ready ($inserted forms)")
        return inserted
    }

    internal fun parseWiktionaryTsvLine(
        dictKey: String,
        line: String,
    ): List<LanguageDictEntryEntity> {
        val tabIdx = line.indexOf('\t')
        if (tabIdx <= 0 || tabIdx >= line.lastIndex) return emptyList()

        val rawForms = line.substring(0, tabIdx)
            .split('|')
            .map { it.trim() }
            .filter { it.isNotBlank() }
        if (rawForms.isEmpty()) return emptyList()

        val lemma = rawForms.first()
        val rawHtml = line.substring(tabIdx + 1)
        val formattedDef = formatWiktionaryHtml(rawHtml)
        if (formattedDef.isBlank()) return emptyList()

        val seen = HashSet<String>()
        val results = ArrayList<LanguageDictEntryEntity>(rawForms.size)
        for (form in rawForms) {
            val key = form.lowercase()
            if (seen.add(key)) {
                results.add(
                    LanguageDictEntryEntity(
                        dictKey = dictKey,
                        headword = key,
                        reading = if (form.equals(lemma, ignoreCase = true)) "" else lemma,
                        definition = formattedDef,
                    )
                )
            }
        }
        return results
    }

    private fun formatWiktionaryHtml(html: String): String {
        val withSeparators = html
            .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), " — ")
            .replace(Regex("""</li>\s*<li[^>]*>""", RegexOption.IGNORE_CASE), "; ")
            .replace(Regex("""</?ol[^>]*>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""</?ul[^>]*>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""</?li[^>]*>""", RegexOption.IGNORE_CASE), " ")
        val cleaned = ConferenceSyncService.cleanHtmlText(withSeparators)
            .replace(Regex("""\s+—\s+"""), " — ")
            .replace(Regex("""^—\s*"""), "")
            .replace(Regex("""\s*;\s*"""), "; ")
            .trim()
        return if (cleaned.length > 380) cleaned.take(377) + "..." else cleaned
    }

    /**
     * Looks up the word or character at [charIndex] inside [text] for [language].
     * For English, searches across all installed English packs (Webster's 1828, Modern English,
     * Classic Literary, and optional Live Modern Online) and ranks [preferredEnglishDictId] first.
     */
    suspend fun lookupAtOffset(
        text: String,
        charIndex: Int,
        language: GospelLanguage,
        dao: LanguageDictionaryDao,
        englishVersePreview: String? = null,
        preferredEnglishDictId: String = EnglishDictionaryPack.WEBSTER_1828.id,
        onlineEnglishEnabled: Boolean = false,
    ): WordLookupResult? = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext null
        val safeIdx = charIndex.coerceIn(0, text.lastIndex)

        if (language.isCjkNoSpaces) {
            return@withContext lookupCjk(text, safeIdx, language, dao, englishVersePreview)
        } else if (language == GospelLanguage.ENG) {
            return@withContext lookupEnglishMultiDict(
                text = text,
                charIndex = safeIdx,
                dao = dao,
                preferredDictId = preferredEnglishDictId,
                onlineEnabled = onlineEnglishEnabled,
            )
        } else {
            return@withContext lookupSpaceDelimited(text, safeIdx, language, dao, englishVersePreview)
        }
    }

    private suspend fun lookupEnglishMultiDict(
        text: String,
        charIndex: Int,
        dao: LanguageDictionaryDao,
        preferredDictId: String,
        onlineEnabled: Boolean,
    ): WordLookupResult? {
        val rawWord = extractWordAt(text, charIndex) ?: return null
        val normalized = rawWord.lowercase()
        val candidates = buildWordCandidates(normalized, GospelLanguage.ENG)

        val hitsByDict = LinkedHashMap<String, DictionaryHit>()
        val packsToCheck = EnglishDictionaryPack.entries
        for (pack in packsToCheck) {
            for (cand in candidates) {
                val rows = dao.lookupExact(pack.id, cand)
                if (rows.isNotEmpty()) {
                    val merged = mergeEntries(rows)
                    hitsByDict[pack.id] = DictionaryHit(
                        dictId = pack.id,
                        shortLabel = pack.shortLabel,
                        sourceLabel = pack.displayName,
                        headword = if (pack == EnglishDictionaryPack.WEBSTER_1828) {
                            merged.headword.uppercase()
                        } else {
                            merged.headword
                        },
                        reading = merged.reading,
                        definition = merged.definition,
                    )
                    break
                }
            }
        }

        // Fetch live online modern definition if enabled and either preferred or nothing offline matched
        val needOnlineFetch = onlineEnabled &&
            (EnglishDictionaryPack.ONLINE_MODERN.id !in hitsByDict) &&
            (hitsByDict.isEmpty() || preferredDictId == EnglishDictionaryPack.ONLINE_MODERN.id)

        if (needOnlineFetch) {
            fetchOnlineModernEnglishAndCache(normalized, dao)?.let { hit ->
                hitsByDict[hit.dictId] = hit
            }
        }

        val orderedHits = hitsByDict.values.sortedWith(
            compareBy<DictionaryHit> { if (it.dictId == preferredDictId) 0 else 1 }
                .thenBy { EnglishDictionaryPack.fromId(it.dictId)?.ordinal ?: 99 }
        )

        if (orderedHits.isNotEmpty()) {
            val primary = orderedHits.first()
            return WordLookupResult(
                query = rawWord,
                headword = primary.headword,
                reading = primary.reading,
                definition = primary.definition,
                sourceLabel = primary.sourceLabel,
                hits = orderedHits,
            )
        }

        val fallbackLabel = EnglishDictionaryPack.fromId(preferredDictId)?.displayName
            ?: EnglishDictionaryPack.WEBSTER_1828.displayName
        return WordLookupResult(
            query = rawWord,
            headword = rawWord,
            definition = "No entry found for \"$rawWord\".",
            sourceLabel = fallbackLabel,
            notFound = true,
        )
    }

    private suspend fun fetchOnlineModernEnglishAndCache(
        word: String,
        dao: LanguageDictionaryDao,
    ): DictionaryHit? {
        val parsed = withTimeoutOrNull(5000L) {
            runCatching {
                var conn: HttpURLConnection? = null
                try {
                    val encoded = URLEncoder.encode(word, "UTF-8")
                    conn = openConnection("https://api.dictionaryapi.dev/api/v2/entries/en/$encoded", readTimeoutMs = 4500)
                    val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                    parseFreeDictionaryApiJson(body)
                } finally {
                    conn?.disconnect()
                }
            }.getOrNull()
        } ?: return null

        val (headword, def) = parsed
        runCatching {
            dao.insertEntry(
                LanguageDictEntryEntity(
                    dictKey = EnglishDictionaryPack.ONLINE_MODERN.id,
                    headword = word,
                    reading = "",
                    definition = def,
                )
            )
        }
        return DictionaryHit(
            dictId = EnglishDictionaryPack.ONLINE_MODERN.id,
            shortLabel = EnglishDictionaryPack.ONLINE_MODERN.shortLabel,
            sourceLabel = EnglishDictionaryPack.ONLINE_MODERN.displayName,
            headword = headword.ifBlank { word },
            definition = def,
        )
    }

    internal fun parseFreeDictionaryApiJson(rawJson: String): Pair<String, String>? {
        val arr = runCatching { json.parseToJsonElement(rawJson).jsonArray }.getOrNull() ?: return null
        val first = arr.firstOrNull()?.let { runCatching { it.jsonObject }.getOrNull() } ?: return null
        val word = first["word"]?.jsonPrimitive?.content?.trim().orEmpty()
        val phonetic = first["phonetic"]?.jsonPrimitive?.content?.trim().orEmpty()
        val meanings = first["meanings"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: return null

        val lines = mutableListOf<String>()
        if (phonetic.isNotBlank()) lines.add(phonetic)

        for (mElem in meanings.take(3)) {
            val mObj = runCatching { mElem.jsonObject }.getOrNull() ?: continue
            val pos = mObj["partOfSpeech"]?.jsonPrimitive?.content?.trim().orEmpty()
            val defs = mObj["definitions"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: continue
            val firstDefObj = defs.firstOrNull()?.let { runCatching { it.jsonObject }.getOrNull() } ?: continue
            val defText = firstDefObj["definition"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (defText.isBlank()) continue
            val example = firstDefObj["example"]?.jsonPrimitive?.content?.trim().orEmpty()
            lines.add(
                buildString {
                    if (pos.isNotBlank()) append("($pos) ")
                    append(defText)
                    if (example.isNotBlank() && lines.size <= 2) append("\n  \"$example\"")
                }
            )
        }
        if (lines.isEmpty()) return null
        return word to lines.joinToString("\n").take(750)
    }

    private suspend fun lookupCjk(
        text: String,
        charIndex: Int,
        language: GospelLanguage,
        dao: LanguageDictionaryDao,
        englishVersePreview: String?,
    ): WordLookupResult? {
        // Snap to nearest CJK/Kana character if user tapped adjacent punctuation
        var idx = charIndex
        if (!isCjkOrKana(text[idx])) {
            val right = (idx + 1).takeIf { it < text.length && isCjkOrKana(text[it]) }
            val left = (idx - 1).takeIf { it >= 0 && isCjkOrKana(text[it]) }
            idx = right ?: left ?: return null
        }

        // Build candidate compound spans covering idx: prioritize longest multi-character compounds
        // (starting at idx or shifted left to cover idx) before falling back to the single character.
        val candidates = buildCjkCandidates(text, idx)

        val singleChar = text[idx].toString()
        var bestMatch: LanguageDictEntryEntity? = null
        for (cand in candidates) {
            val rows = dao.lookupExact(language.dictKey, cand)
            if (rows.isNotEmpty()) {
                bestMatch = mergeEntries(rows)
                break
            }
        }

        val singleBreakdown = if (bestMatch != null && bestMatch.headword.length > 1) {
            val singleRows = dao.lookupExact(language.dictKey, singleChar)
            if (singleRows.isNotEmpty()) {
                val merged = mergeEntries(singleRows)
                WordLookupMatch(merged.headword, merged.reading, merged.definition)
            } else null
        } else null

        if (bestMatch != null) {
            return WordLookupResult(
                query = bestMatch.headword,
                headword = bestMatch.headword,
                reading = bestMatch.reading,
                definition = bestMatch.definition,
                sourceLabel = language.dictLabel,
                characterBreakdown = singleBreakdown,
                englishVersePreview = englishVersePreview,
            )
        }

        // Online fallback (cached permanently in SQLite)
        val onlineQuery = candidates.firstOrNull { it.length == 2 } ?: singleChar
        val translated = fetchMyMemoryTranslation(onlineQuery, language.iso2)
        if (!translated.isNullOrBlank()) {
            runCatching {
                dao.insertEntry(
                    LanguageDictEntryEntity(
                        dictKey = language.dictKey,
                        headword = onlineQuery,
                        reading = "",
                        definition = translated,
                    )
                )
            }
            return WordLookupResult(
                query = onlineQuery,
                headword = onlineQuery,
                reading = "",
                definition = translated,
                sourceLabel = "${language.nativeName} → English",
                englishVersePreview = englishVersePreview,
            )
        }

        return WordLookupResult(
            query = singleChar,
            headword = singleChar,
            definition = "No entry found for \"$singleChar\".",
            sourceLabel = language.dictLabel,
            englishVersePreview = englishVersePreview,
            notFound = true,
        )
    }

    private suspend fun lookupSpaceDelimited(
        text: String,
        charIndex: Int,
        language: GospelLanguage,
        dao: LanguageDictionaryDao,
        englishVersePreview: String?,
    ): WordLookupResult? {
        val rawWord = extractWordAt(text, charIndex) ?: return null
        val normalized = rawWord.lowercase()

        val candidates = buildWordCandidates(normalized, language)
        for (cand in candidates) {
            val rows = dao.lookupExact(language.dictKey, cand)
            if (rows.isNotEmpty()) {
                val merged = mergeEntries(rows)
                return WordLookupResult(
                    query = rawWord,
                    headword = if (language == GospelLanguage.ENG) merged.headword.uppercase() else merged.headword,
                    reading = merged.reading,
                    definition = merged.definition,
                    sourceLabel = language.dictLabel,
                    englishVersePreview = englishVersePreview,
                )
            }
        }

        // For non-English languages, fall back to fast online bilingual translation + permanent offline cache
        if (language != GospelLanguage.ENG) {
            val translated = fetchMyMemoryTranslation(normalized, language.iso2)
            if (!translated.isNullOrBlank()) {
                runCatching {
                    dao.insertEntry(
                        LanguageDictEntryEntity(
                            dictKey = language.dictKey,
                            headword = normalized,
                            reading = "",
                            definition = translated,
                        )
                    )
                }
                return WordLookupResult(
                    query = rawWord,
                    headword = rawWord,
                    definition = translated,
                    sourceLabel = "${language.nativeName} → English",
                    englishVersePreview = englishVersePreview,
                )
            }
        }

        return WordLookupResult(
            query = rawWord,
            headword = rawWord,
            definition = "No entry found for \"$rawWord\".",
            sourceLabel = language.dictLabel,
            englishVersePreview = englishVersePreview,
            notFound = true,
        )
    }

    internal fun extractWordAt(text: String, charIndex: Int): String? {
        if (text.isEmpty()) return null
        var idx = charIndex.coerceIn(0, text.lastIndex)
        if (!isWordChar(text[idx])) {
            val right = (idx + 1).takeIf { it < text.length && isWordChar(text[it]) }
            val left = (idx - 1).takeIf { it >= 0 && isWordChar(text[it]) }
            idx = right ?: left ?: return null
        }
        var start = idx
        while (start > 0 && isWordChar(text[start - 1])) start--
        var end = idx
        while (end < text.lastIndex && isWordChar(text[end + 1])) end++
        val word = text.substring(start, end + 1).trim('\'', '-', '’')
        return word.takeIf { it.isNotBlank() }
    }

    internal fun buildWordCandidates(normalized: String, language: GospelLanguage): List<String> {
        val list = LinkedHashSet<String>()
        list.add(normalized)

        if (language == GospelLanguage.ENG) {
            // Handle KJV / Book of Mormon archaic verb endings & common English inflections
            if (normalized.endsWith("ieth") && normalized.length > 5) {
                list.add(normalized.dropLast(4) + "y")
            }
            if (normalized.endsWith("eth") && normalized.length > 4) {
                list.add(normalized.dropLast(3))
                list.add(normalized.dropLast(3) + "e")
            }
            if (normalized.endsWith("est") && normalized.length > 4) {
                list.add(normalized.dropLast(3))
                list.add(normalized.dropLast(3) + "e")
            }
            if (normalized.endsWith("ies") && normalized.length > 4) {
                list.add(normalized.dropLast(3) + "y")
            }
            if (normalized.endsWith("ied") && normalized.length > 4) {
                list.add(normalized.dropLast(3) + "y")
            }
            if (normalized.endsWith("ing") && normalized.length > 5) {
                val stem = normalized.dropLast(3)
                list.add(stem)
                list.add(stem + "e")
                if (stem.length >= 2 && stem.last() == stem[stem.lastIndex - 1]) {
                    list.add(stem.dropLast(1))
                }
            }
            if (normalized.endsWith("ed") && normalized.length > 4) {
                val stem = normalized.dropLast(2)
                list.add(stem)
                list.add(stem + "e")
                if (stem.length >= 2 && stem.last() == stem[stem.lastIndex - 1]) {
                    list.add(stem.dropLast(1))
                }
            }
            if (normalized.endsWith("es") && normalized.length > 3) {
                list.add(normalized.dropLast(2))
            }
            if (normalized.endsWith("s") && normalized.length > 3 && !normalized.endsWith("ss")) {
                list.add(normalized.dropLast(1))
            }
        } else {
            // Simple plural stripping for Romance/Germanic languages
            if (normalized.endsWith("es") && normalized.length > 4) list.add(normalized.dropLast(2))
            if (normalized.endsWith("s") && normalized.length > 3) list.add(normalized.dropLast(1))
        }

        return list.toList()
    }

    private fun mergeEntries(rows: List<LanguageDictEntryEntity>): LanguageDictEntryEntity {
        if (rows.size == 1) return rows.first()
        val first = rows.first()
        val readings = rows.map { it.reading }.filter { it.isNotBlank() }.distinct().joinToString(" / ")
        val defs = rows.map { it.definition }.distinct().take(3).joinToString("\n\n")
        return first.copy(reading = readings, definition = defs)
    }

    internal fun buildCjkCandidates(text: String, idx: Int): List<String> {
        val candidates = LinkedHashSet<String>()
        for (len in 4 downTo 2) {
            val maxShift = minOf(2, len - 1)
            for (startShift in 0..maxShift) {
                val start = idx - startShift
                if (start >= 0 && start + len <= text.length) {
                    val sub = text.substring(start, start + len)
                    if (sub.all { isCjkOrKana(it) }) candidates.add(sub)
                }
            }
        }
        val single = text.substring(idx, idx + 1)
        if (single.all { isCjkOrKana(it) }) candidates.add(single)
        return candidates.toList()
    }

    internal fun parseMyMemoryResponse(body: String, query: String): String? {
        val root = json.parseToJsonElement(body).jsonObject
        val responseStatus = root["responseStatus"]?.jsonPrimitive?.content?.toIntOrNull()
        if (responseStatus != HttpURLConnection.HTTP_OK) return null
        val translated = root["responseData"]
            ?.jsonObject
            ?.get("translatedText")
            ?.jsonPrimitive
            ?.content
            ?.trim()
            ?: return null
        if (translated.isBlank()) return null
        if (translated.equals(query, ignoreCase = true)) return null
        if (translated.startsWith("MYMEMORY WARNING", ignoreCase = true)) return null
        if (translated.startsWith("QUERY LENGTH LIMIT", ignoreCase = true)) return null
        return translated
    }

    private fun fetchMyMemoryTranslation(query: String, sourceIso2: String): String? {
        var connection: HttpURLConnection? = null
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val langPair = URLEncoder.encode("$sourceIso2|en", "UTF-8")
            val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=$langPair"
            val conn = openConnection(url, readTimeoutMs = 5000)
            connection = conn
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseMyMemoryResponse(body, query)
        }.getOrNull().also {
            connection?.disconnect()
        }
    }

    private fun openConnection(urlString: String, readTimeoutMs: Int): HttpURLConnection {
        val url = URI(urlString).toURL()
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Mozilla/5.0 (LightPhone GospelLibrary/1.0)")
        }
        if (conn.responseCode != HttpURLConnection.HTTP_OK) {
            val code = conn.responseCode
            conn.disconnect()
            error("HTTP $code downloading $urlString")
        }
        return conn
    }

    private fun isWordChar(ch: Char): Boolean =
        ch.isLetter() || ch == '\'' || ch == '’' || ch == '-'

    private fun isCjkOrKana(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x4E00..0x9FFF) || // CJK Unified Ideographs
            (code in 0x3400..0x4DBF) ||    // CJK Extension A
            (code in 0x3040..0x309F) ||    // Hiragana
            (code in 0x30A0..0x30FF)       // Katakana
    }
}
