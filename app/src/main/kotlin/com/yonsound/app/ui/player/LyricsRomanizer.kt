package com.yonsound.app.ui.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

internal object LyricsRomanizer {

    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 6_000
    private const val MAX_CACHE_ENTRIES = 48
    private const val MAX_BATCH_LINES = 35
    private const val MAX_BATCH_ENCODED_LEN = 1_400

    private data class TranslationCacheKey(
        val targetLang: String,
        val linesHash: Int,
        val lineCount: Int,
        val joined: String
    )

    private val cacheLock = Any()
    private val translationCache = object : LinkedHashMap<TranslationCacheKey, List<String?>>(
        MAX_CACHE_ENTRIES + 1,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<TranslationCacheKey, List<String?>>?
        ): Boolean = size > MAX_CACHE_ENTRIES
    }

    fun hasNonLatinScript(text: String): Boolean = text.any { ch ->
        isHangul(ch) ||
            isHiragana(ch) ||
            isKatakana(ch) ||
            isCjk(ch) ||
            isCyrillic(ch) ||
            isGreek(ch) ||
            isThai(ch) ||
            isArabic(ch)
    }

    fun hasNonLatinScript(lines: List<String>): Boolean = lines.any { hasNonLatinScript(it) }

    fun romanizeLines(lines: List<String>): List<String?> = lines.map { romanizeLine(it) }

    fun romanizeLine(line: String): String? {
        if (line.isBlank()) return null
        val sb = StringBuilder(line.length * 2)
        var changed = false
        var i = 0
        val len = line.length

        while (i < len) {
            val ch = line[i]
            when {
                isHangulSyllable(ch) -> {
                    val code = ch.code - HANGUL_BASE
                    val lIndex = code / (V_COUNT * T_COUNT)
                    val vIndex = (code % (V_COUNT * T_COUNT)) / T_COUNT
                    val tIndex = code % T_COUNT

                    val prevCode = if (i > 0 && isHangulSyllable(line[i - 1])) {
                        line[i - 1].code - HANGUL_BASE
                    } else {
                        -1
                    }
                    val prevT = if (prevCode >= 0) prevCode % T_COUNT else 0

                    val nextCode = if (i + 1 < len && isHangulSyllable(line[i + 1])) {
                        line[i + 1].code - HANGUL_BASE
                    } else {
                        -1
                    }
                    val nextL = if (nextCode >= 0) nextCode / (V_COUNT * T_COUNT) else -1

                    val initial = when {
                        // ㄹ+ㄹ or ㄴ+ㄹ liaison -> 'l' onset
                        lIndex == 5 && (prevT == 8 || prevT == 4) -> "l"
                        else -> HANGUL_INITIALS[lIndex]
                    }

                    val medial = HANGUL_MEDIALS[vIndex]

                    val final = when {
                        tIndex == 0 -> ""
                        // Liaison with following vowel-initial ㅇ (lIndex == 11)
                        nextL == 11 -> HANGUL_FINALS_LIAISON[tIndex]
                        // ㄴ + ㄹ -> 'l' + 'l'
                        tIndex == 4 && nextL == 5 -> "l"
                        else -> HANGUL_FINALS[tIndex]
                    }

                    sb.append(initial).append(medial).append(final)
                    changed = true
                    i++
                }

                ch in '\u3131'..'\u3163' -> {
                    val jamo = HANGUL_COMPAT_JAMO[ch]
                    if (jamo != null) {
                        sb.append(jamo)
                        changed = true
                    } else {
                        sb.append(ch)
                    }
                    i++
                }

                ch == 'っ' || ch == 'ッ' -> {
                    val nextPair = if (i + 1 < len) lookupKana(line, i + 1) else null
                    val nextRomaji = nextPair?.first
                    if (!nextRomaji.isNullOrEmpty()) {
                        val first = nextRomaji[0]
                        if (nextRomaji.startsWith("ch")) {
                            sb.append('t')
                            changed = true
                        } else if (first !in VOWELS && first in 'a'..'z') {
                            sb.append(first)
                            changed = true
                        }
                    }
                    i++
                }

                ch == 'ん' || ch == 'ン' -> {
                    val nextRomaji = if (i + 1 < len) lookupKana(line, i + 1)?.first else null
                    if (!nextRomaji.isNullOrEmpty() && (nextRomaji[0] in VOWELS || nextRomaji[0] == 'y')) {
                        sb.append("n'")
                    } else {
                        sb.append('n')
                    }
                    changed = true
                    i++
                }

                ch == 'ー' -> {
                    val lastVowel = sb.lastOrNull()?.takeIf { it.lowercaseChar() in VOWELS }
                    if (lastVowel != null) {
                        sb.append(lastVowel)
                        changed = true
                    } else {
                        sb.append('-')
                        changed = true
                    }
                    i++
                }

                isHiragana(ch) || isKatakana(ch) -> {
                    val match = lookupKana(line, i)
                    if (match != null) {
                        sb.append(match.first)
                        changed = true
                        i += match.second
                    } else {
                        when (ch) {
                            '・' -> {
                                sb.append(' ')
                                changed = true
                            }
                            else -> sb.append(ch)
                        }
                        i++
                    }
                }

                ch == '\u3000' -> {
                    sb.append(' ')
                    changed = true
                    i++
                }

                isCyrillic(ch) -> {
                    val mapped = CYRILLIC_MAP[ch]
                    if (mapped != null) {
                        if (ch.isUpperCase() && mapped.length > 1) {
                            val nextIsUpper = i + 1 < len && line[i + 1].isLetter() && line[i + 1].isUpperCase()
                            val prevIsUpper = i > 0 && line[i - 1].isLetter() && line[i - 1].isUpperCase()
                            sb.append(if (nextIsUpper || prevIsUpper) mapped.uppercase(Locale.ROOT) else mapped)
                        } else {
                            sb.append(mapped)
                        }
                        changed = true
                    } else {
                        sb.append(ch)
                    }
                    i++
                }

                else -> {
                    sb.append(ch)
                    i++
                }
            }
        }

        if (!changed) return null
        val result = sb.toString().trim()
        return result.takeIf { it.isNotEmpty() && it != line.trim() }
    }

    suspend fun translateLines(lines: List<String>, targetLang: String): List<String?> {
        if (lines.isEmpty()) return emptyList()

        val normalizedLang = when (val lang = targetLang.trim().lowercase(Locale.ROOT)) {
            "in" -> "id"
            "" -> "en"
            else -> lang
        }

        val nonBlankIndices = ArrayList<Int>(lines.size)
        for (idx in lines.indices) {
            if (lines[idx].isNotBlank()) nonBlankIndices.add(idx)
        }
        if (nonBlankIndices.isEmpty()) return List(lines.size) { null }

        val cacheKey = TranslationCacheKey(
            targetLang = normalizedLang,
            linesHash = lines.hashCode(),
            lineCount = lines.size,
            joined = lines.joinToString("\n")
        )
        synchronized(cacheLock) {
            translationCache[cacheKey]?.let { return it }
        }

        return withContext(Dispatchers.IO) {
            try {
                val results = MutableList<String?>(lines.size) { null }
                val batches = buildBatches(lines, nonBlankIndices)

                for (batch in batches) {
                    val batchTexts = batch.map { lines[it].trim() }
                    val translated = fetchBatchTranslation(batchTexts, normalizedLang)
                        ?: return@withContext List(lines.size) { null }

                    for (pos in batch.indices) {
                        val originalIndex = batch[pos]
                        val lineText = translated.getOrNull(pos)?.trim()
                        results[originalIndex] = lineText?.takeIf { it.isNotEmpty() }
                    }
                }

                synchronized(cacheLock) {
                    translationCache[cacheKey] = results
                }
                results
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                List(lines.size) { null }
            }
        }
    }

    private fun buildBatches(lines: List<String>, nonBlankIndices: List<Int>): List<List<Int>> {
        val batches = ArrayList<List<Int>>()
        var current = ArrayList<Int>()
        var currentEncodedLen = 0

        for (index in nonBlankIndices) {
            val trimmed = lines[index].trim()
            val estimatedLen = URLEncoder.encode(trimmed, "UTF-8").length + 3
            if (current.isNotEmpty() &&
                (current.size >= MAX_BATCH_LINES || currentEncodedLen + estimatedLen > MAX_BATCH_ENCODED_LEN)
            ) {
                batches.add(current)
                current = ArrayList()
                currentEncodedLen = 0
            }
            current.add(index)
            currentEncodedLen += estimatedLen
        }
        if (current.isNotEmpty()) batches.add(current)
        return batches
    }

    private fun fetchBatchTranslation(batchTexts: List<String>, targetLang: String): List<String>? {
        val joined = batchTexts.joinToString("\n")
        val encodedQuery = URLEncoder.encode(joined, "UTF-8")
        val encodedLang = URLEncoder.encode(targetLang, "UTF-8")
        val endpoint =
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$encodedLang&dt=t&q=$encodedQuery"

        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", "Mozilla/5.0")
            setRequestProperty("Accept", "application/json")
        }

        val body = try {
            if (connection.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(connection.inputStream, StandardCharsets.UTF_8)).use {
                it.readText()
            }
        } finally {
            connection.disconnect()
        }

        val root = JSONArray(body)
        val segments = root.optJSONArray(0) ?: return null
        val translatedJoined = StringBuilder()
        for (i in 0 until segments.length()) {
            val seg = segments.optJSONArray(i) ?: continue
            if (!seg.isNull(0)) {
                translatedJoined.append(seg.optString(0))
            }
        }

        val split = translatedJoined.toString().split('\n')
        return if (split.size == batchTexts.size) {
            split
        } else if (batchTexts.size == 1) {
            listOf(translatedJoined.toString().replace('\n', ' ').trim())
        } else {
            null
        }
    }

    private fun lookupKana(text: String, index: Int): Pair<String, Int>? {
        val c1 = toHiragana(text[index])
        if (index + 1 < text.length) {
            val c2 = toHiragana(text[index + 1])
            val digraph = KANA_DIGRAPHS["$c1$c2"]
            if (digraph != null) return digraph to 2
        }
        val single = KANA_SINGLE[c1]
        return if (single != null) single to 1 else null
    }

    private fun toHiragana(ch: Char): Char = when (ch) {
        in '\u30A1'..'\u30F6' -> (ch.code - 0x60).toChar()
        else -> ch
    }

    private fun isHangulSyllable(ch: Char): Boolean = ch in '\uAC00'..'\uD7A3'

    private fun isHangul(ch: Char): Boolean =
        ch in '\uAC00'..'\uD7A3' || ch in '\u1100'..'\u11FF' || ch in '\u3130'..'\u318F'

    private fun isHiragana(ch: Char): Boolean = ch in '\u3040'..'\u309F'

    private fun isKatakana(ch: Char): Boolean = ch in '\u30A0'..'\u30FF'

    private fun isCjk(ch: Char): Boolean = ch in '\u4E00'..'\u9FFF'

    private fun isCyrillic(ch: Char): Boolean = ch in '\u0400'..'\u04FF'

    private fun isGreek(ch: Char): Boolean = ch in '\u0370'..'\u03FF'

    private fun isThai(ch: Char): Boolean = ch in '\u0E00'..'\u0E7F'

    private fun isArabic(ch: Char): Boolean = ch in '\u0600'..'\u06FF'

    private const val HANGUL_BASE = 0xAC00
    private const val V_COUNT = 21
    private const val T_COUNT = 28

    private val VOWELS = charArrayOf('a', 'e', 'i', 'o', 'u')

    private val HANGUL_INITIALS = arrayOf(
        "g", "kk", "n", "d", "tt", "r", "m", "b", "pp",
        "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h"
    )

    private val HANGUL_MEDIALS = arrayOf(
        "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae",
        "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i"
    )

    private val HANGUL_FINALS = arrayOf(
        "", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "l", "l", "l",
        "p", "l", "m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t"
    )

    private val HANGUL_FINALS_LIAISON = arrayOf(
        "", "g", "kk", "ks", "n", "nj", "n", "d", "r", "lg", "lm", "lb", "ls", "lt",
        "lp", "r", "m", "b", "ps", "s", "ss", "ng", "j", "ch", "k", "t", "p", ""
    )

    private val HANGUL_COMPAT_JAMO = mapOf(
        'ㄱ' to "g", 'ㄲ' to "kk", 'ㄳ' to "ks", 'ㄴ' to "n", 'ㄵ' to "nj", 'ㄶ' to "nh",
        'ㄷ' to "d", 'ㄸ' to "tt", 'ㄹ' to "r", 'ㄺ' to "lg", 'ㄻ' to "lm", 'ㄼ' to "lb",
        'ㄽ' to "ls", 'ㄾ' to "lt", 'ㄿ' to "lp", 'ㅀ' to "lh", 'ㅁ' to "m", 'ㅂ' to "b",
        'ㅃ' to "pp", 'ㅄ' to "ps", 'ㅅ' to "s", 'ㅆ' to "ss", 'ㅇ' to "", 'ㅈ' to "j",
        'ㅉ' to "jj", 'ㅊ' to "ch", 'ㅋ' to "k", 'ㅌ' to "t", 'ㅍ' to "p", 'ㅎ' to "h",
        'ㅏ' to "a", 'ㅐ' to "ae", 'ㅑ' to "ya", 'ㅒ' to "yae", 'ㅓ' to "eo", 'ㅔ' to "e",
        'ㅕ' to "yeo", 'ㅖ' to "ye", 'ㅗ' to "o", 'ㅘ' to "wa", 'ㅙ' to "wae", 'ㅚ' to "oe",
        'ㅛ' to "yo", 'ㅜ' to "u", 'ㅝ' to "wo", 'ㅞ' to "we", 'ㅟ' to "wi", 'ㅠ' to "yu",
        'ㅡ' to "eu", 'ㅢ' to "ui", 'ㅣ' to "i"
    )

    private val KANA_DIGRAPHS = mapOf(
        // Standard yoon (hiragana & normalized katakana)
        "きゃ" to "kya", "きゅ" to "kyu", "きょ" to "kyo",
        "しゃ" to "sha", "しゅ" to "shu", "しょ" to "sho",
        "ちゃ" to "cha", "ちゅ" to "chu", "ちょ" to "cho",
        "にゃ" to "nya", "にゅ" to "nyu", "にょ" to "nyo",
        "ひゃ" to "hya", "ひゅ" to "hyu", "ひょ" to "hyo",
        "みゃ" to "mya", "みゅ" to "myu", "みょ" to "myo",
        "りゃ" to "rya", "りゅ" to "ryu", "りょ" to "ryo",
        "ぎゃ" to "gya", "ぎゅ" to "gyu", "ぎょ" to "gyo",
        "じゃ" to "ja", "じゅ" to "ju", "じょ" to "jo",
        "ぢゃ" to "ja", "ぢゅ" to "ju", "ぢょ" to "jo",
        "びゃ" to "bya", "びゅ" to "byu", "びょ" to "byo",
        "ぴゃ" to "pya", "ぴゅ" to "pyu", "ぴょ" to "pyo",
        // Extended loanword digraphs (katakana normalized to hiragana)
        "ふぁ" to "fa", "ふぃ" to "fi", "ふぇ" to "fe", "ふぉ" to "fo", "ふゅ" to "fyu",
        "てぃ" to "ti", "でぃ" to "di", "てゅ" to "tyu", "でゅ" to "dyu",
        "とぅ" to "tu", "どぅ" to "du",
        "うぃ" to "wi", "うぇ" to "we", "うぉ" to "wo",
        "しぇ" to "she", "じぇ" to "je", "ちぇ" to "che",
        "つぁ" to "tsa", "つぃ" to "tsi", "つぇ" to "tse", "つぉ" to "tso",
        "ゔぁ" to "va", "ゔぃ" to "vi", "ゔぇ" to "ve", "ゔぉ" to "vo", "ゔゅ" to "vyu"
    )

    private val KANA_SINGLE = mapOf(
        'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
        'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
        'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
        'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
        'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
        'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
        'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
        'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
        'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
        'ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo",
        'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
        'わ' to "wa", 'ゐ' to "wi", 'ゑ' to "we", 'を' to "o",
        'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
        'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
        'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
        'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
        'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
        'ゔ' to "vu", 'ゎ' to "wa", 'ゕ' to "ka", 'ゖ' to "ke"
    )

    private val CYRILLIC_MAP = mapOf(
        'А' to "A", 'Б' to "B", 'В' to "V", 'Г' to "G", 'Д' to "D",
        'Е' to "E", 'Ё' to "Yo", 'Ж' to "Zh", 'З' to "Z", 'И' to "I",
        'Й' to "Y", 'К' to "K", 'Л' to "L", 'М' to "M", 'Н' to "N",
        'О' to "O", 'П' to "P", 'Р' to "R", 'С' to "S", 'Т' to "T",
        'У' to "U", 'Ф' to "F", 'Х' to "Kh", 'Ц' to "Ts", 'Ч' to "Ch",
        'Ш' to "Sh", 'Щ' to "Shch", 'Ъ' to "", 'Ы' to "Y", 'Ь' to "",
        'Э' to "E", 'Ю' to "Yu", 'Я' to "Ya",
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d",
        'е' to "e", 'ё' to "yo", 'ж' to "zh", 'з' to "z", 'и' to "i",
        'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n",
        'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
        'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch",
        'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "",
        'э' to "e", 'ю' to "yu", 'я' to "ya",
        // Common Slavic extensions (Ukrainian / Belarusian)
        'І' to "I", 'і' to "i", 'Ї' to "Yi", 'ї' to "yi",
        'Є' to "Ye", 'є' to "ye", 'Ґ' to "G", 'ґ' to "g",
        'Ў' to "U", 'ў' to "u"
    )
}
