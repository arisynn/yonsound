package com.yonsound.engine.cipher

import com.yonsound.engine.core.PlayerScriptException
/** Potongan JS mandiri: [source] bila dievaluasi mendefinisikan fungsi global bernama [entry]. */
internal data class JsSnippet(val entry: String, val source: String)

/**
 * Pemindai JS minimal: mencari kurung penutup yang berpasangan sambil melewati string, template
 * literal, komentar, dan regex literal. Cukup untuk base.js hasil minify; bukan parser JS lengkap.
 */
internal object JsScanner {
    private val REGEX_PRECEDING_WORDS = setOf(
        "return", "typeof", "instanceof", "in", "of", "new", "delete", "void",
        "throw", "case", "do", "else", "yield", "await"
    )

    /** Indeks kurung penutup untuk kurung pembuka di [open] (`{`, `[`, atau `(`); -1 bila tak seimbang. */
    fun matchClosing(src: String, open: Int): Int {
        if (open !in src.indices || src[open] !in "{[(") return -1
        val n = src.length
        val expected = ArrayList<Char>()
        // prev: 'a' = identifier/angka, '"' = literal (string/regex/template), selain itu karakter tanda baca terakhir.
        var prev = '\u0000'
        var prevWord = ""
        var i = open
        while (i < n) {
            val c = src[i]
            if (c.isWhitespace()) { i++; continue }
            if (c == '/' && i + 1 < n && src[i + 1] == '/') {
                val e = src.indexOf('\n', i)
                i = if (e < 0) n else e
                continue
            }
            if (c == '/' && i + 1 < n && src[i + 1] == '*') {
                val e = src.indexOf("*/", i + 2)
                if (e < 0) return -1
                i = e + 2
                continue
            }
            when {
                c == '"' || c == '\'' -> {
                    i = skipString(src, i)
                    if (i < 0) return -1
                    prev = '"'; prevWord = ""
                }
                c == '`' -> {
                    i = skipTemplate(src, i)
                    if (i < 0) return -1
                    prev = '"'; prevWord = ""
                }
                c == '/' -> {
                    val end = if (regexAllowed(prev, prevWord)) skipRegex(src, i) else -1
                    if (end < 0) {
                        prev = '/'; prevWord = ""; i++
                    } else {
                        i = end; prev = '"'; prevWord = ""
                    }
                }
                isIdentChar(c) -> {
                    var j = i
                    while (j < n && isIdentChar(src[j])) j++
                    prevWord = src.substring(i, j)
                    prev = 'a'
                    i = j
                }
                c == '{' || c == '[' || c == '(' -> {
                    expected.add(closerOf(c)); prev = c; prevWord = ""; i++
                }
                c == '}' || c == ']' || c == ')' -> {
                    if (expected.isEmpty() || expected.removeAt(expected.lastIndex) != c) return -1
                    if (expected.isEmpty()) return i
                    prev = c; prevWord = ""; i++
                }
                else -> { prev = c; prevWord = ""; i++ }
            }
        }
        return -1
    }

    private fun closerOf(open: Char) = when (open) { '{' -> '}'; '[' -> ']'; else -> ')' }

    private fun isIdentChar(c: Char) = c == '_' || c == '$' || c.isLetterOrDigit()

    private fun regexAllowed(prev: Char, prevWord: String): Boolean = when (prev) {
        '\u0000' -> true
        'a' -> prevWord in REGEX_PRECEDING_WORDS
        '"', ')', ']', '}' -> false
        else -> true
    }

    /** Indeks tepat setelah penutup string, atau -1. */
    private fun skipString(src: String, start: Int): Int {
        val quote = src[start]
        var j = start + 1
        while (j < src.length) {
            when (src[j]) {
                '\\' -> j += 2
                quote -> return j + 1
                '\n' -> return -1
                else -> j++
            }
        }
        return -1
    }

    private fun skipTemplate(src: String, start: Int): Int {
        var j = start + 1
        while (j < src.length) {
            val c = src[j]
            when {
                c == '\\' -> j += 2
                c == '`' -> return j + 1
                c == '$' && j + 1 < src.length && src[j + 1] == '{' -> {
                    val close = matchClosing(src, j + 1)
                    if (close < 0) return -1
                    j = close + 1
                }
                else -> j++
            }
        }
        return -1
    }

    /** Indeks tepat setelah regex literal beserta flag-nya, atau -1 bila ini bukan regex. */
    private fun skipRegex(src: String, start: Int): Int {
        var j = start + 1
        var inClass = false
        while (j < src.length) {
            val c = src[j]
            when {
                c == '\\' -> j += 2
                c == '\n' -> return -1
                c == '[' -> { inClass = true; j++ }
                c == ']' -> { inClass = false; j++ }
                c == '/' && !inClass -> {
                    j++
                    while (j < src.length && src[j].isLetter()) j++
                    return j
                }
                else -> j++
            }
        }
        return -1
    }
}

/**
 * Menemukan dan memotong fungsi-fungsi yang dibutuhkan dari `base.js`: timestamp signature,
 * dekoder `signatureCipher`, dan transformasi parameter `n`.
 *
 * Tidak bergantung pada nama fungsi (yang diacak di tiap versi player), melainkan pada bentuknya:
 *  - dekoder signature: `X=function(a){a=a.split("");H.f(a,N);...;return a.join("")}` + objek helper `H`.
 *  - fungsi `n`: dirujuk dari `...get("n"))&&(b=Z[0](b)` atau dikenali dari penanda gagal
 *    `enhanced_except_` / `_w8_` di badan fungsinya.
 */
internal object YonsoundScriptParser {
    private const val ID = "[A-Za-z_\$][\\w\$]*"

    private val SIGNATURE_TIMESTAMP = Regex("""["']?(?:signatureTimestamp|sts)["']?\s*:\s*(\d{4,6})""")

    private val SIGNATURE_FUNCTIONS = listOf(
        // X=function(a){a=a.split("");H.f(a,N);...}
        Regex("""(?<![\w$.])($ID)\s*=\s*function\s*\(\s*($ID)\s*\)\s*\{\s*\2\s*=\s*\2\.split\(\s*(?:"{2}|'{2})\s*\)\s*;"""),
        // function X(a){a=a.split("");H.f(a,N);...}
        Regex("""function\s+($ID)\s*\(\s*($ID)\s*\)\s*\{\s*\2\s*=\s*\2\.split\(\s*(?:"{2}|'{2})\s*\)\s*;"""),
        // X=function(a){var b=a.split("");H.f(b,N);...}
        Regex("""(?<![\w$.])($ID)\s*=\s*function\s*\(\s*($ID)\s*\)\s*\{\s*(?:var|let)\s+($ID)\s*=\s*\2\.split\(\s*(?:"{2}|'{2})\s*\)\s*;""")
    )

    private val N_CALL_SITES = listOf(
        // (b=a.get("n"))&&(b=Z[0](b)   atau   ...get("n"))&&(b=Zfn(b)
        Regex("""\.get\(\s*["']n["']\s*\)\s*\)\s*&&\s*\(\s*($ID)\s*=\s*($ID)(?:\[(\d+)\])?\(\s*\1\s*\)"""),
        // (b=String.fromCharCode(110),c=a.get(b))&&(c=Z[0](c)
        Regex("""String\.fromCharCode\(\s*110\s*\)\s*,\s*($ID)\s*=\s*[\w$.]+\.get\(\s*$ID\s*\)\s*\)\s*&&\s*\(\s*\1\s*=\s*($ID)(?:\[(\d+)\])?\(\s*\1\s*\)"""),
        // a.set("n",Z[0](b)) atau a.set("n",Zfn(b))
        Regex("""\.set\(\s*["']n["']\s*,\s*($ID)(?:\[(\d+)\])?\(\s*($ID)\s*\)\s*\)""")
    )

    private val N_BODY_STARTS = listOf(
        Regex("""(?<![\w$.])($ID)\s*=\s*function\s*\(\s*($ID)\s*\)\s*\{\s*(?:var|let)\s+$ID\s*=\s*\2\.split\("""),
        Regex("""function\s+($ID)\s*\(\s*($ID)\s*\)\s*\{\s*(?:var|let)\s+$ID\s*=\s*\2\.split\("""),
        // Pola alternatif tanpa deklarasi var di baris pertama (mis. a=a.split(""))
        Regex("""(?<![\w$.])($ID)\s*=\s*function\s*\(\s*($ID)\s*\)\s*\{\s*\2\s*=\s*\2\.split\(""")
    )

    private val N_FAILURE_MARKERS = listOf("enhanced_except_", "_w8_")
    private val IDENT_ONLY = Regex(ID)

    fun signatureTimestamp(js: String): Int? =
        SIGNATURE_TIMESTAMP.find(js)?.groupValues?.get(1)?.toIntOrNull()

    fun extractSignature(js: String): JsSnippet {
        for ((patternIndex, regex) in SIGNATURE_FUNCTIONS.withIndex()) {
            for (m in regex.findAll(js)) {
                val name = m.groupValues[1]
                val arg = m.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() } ?: m.groupValues[2]
                val fnStart = if (patternIndex == 1) {
                    m.range.first
                } else {
                    js.indexOf("function", m.groups[1]!!.range.last + 1)
                }
                val fnOpen = js.indexOf('{', fnStart)
                val fnEnd = JsScanner.matchClosing(js, fnOpen)
                if (fnStart < 0 || fnEnd < 0) continue
                val fn = js.substring(fnStart, fnEnd + 1)
                if (!fn.contains(".join(")) continue
                val helpers = helperObjects(fn, arg)
                // Pola var b=a.split("") hanya dipakai untuk signature bila memang memanggil objek helper.
                if (patternIndex == 2 && helpers.isEmpty()) continue

                val out = StringBuilder()
                for (helper in helpers) {
                    val literal = objectLiteral(js, helper)
                        ?: throw PlayerScriptException("Signature helper object '$helper' not found in player script")
                    out.append("var ").append(helper).append('=').append(literal).append(";\n")
                }
                if (patternIndex == 1) {
                    out.append(fn)
                } else {
                    out.append("var ").append(name).append('=').append(fn).append(';')
                }
                return JsSnippet(name, out.toString())
            }
        }
        extractGlobalStringTable(js)?.let { tbl ->
            extractSignatureFromGlobalTable(js, tbl)?.let { return it }
        }
        throw PlayerScriptException("Signature decipher function not found in player script")
    }

    fun extractThrottling(js: String): JsSnippet {
        byCallSite(js)?.let { return it }
        byBodyMarker(js)?.let { return it }
        extractGlobalStringTable(js)?.let { tbl ->
            extractThrottlingFromGlobalTable(js, tbl)?.let { return it }
        }
        throw PlayerScriptException("Throttling (n) function not found in player script")
    }

    private fun helperObjects(fn: String, arg: String): List<String> {
        val call = Regex("""(?<![\w$.])($ID)\.$ID\(\s*${Regex.escape(arg)}(?![\w$])""")
        return call.findAll(fn).map { it.groupValues[1] }.filter { it != arg }.distinct().toList()
    }

    private fun objectLiteral(js: String, name: String): String? {
        val def = Regex("""(?<![\w$.])${Regex.escape(name)}\s*=\s*\{""")
        for (m in def.findAll(js)) {
            val open = m.range.last
            val close = JsScanner.matchClosing(js, open)
            if (close < 0) continue
            val literal = js.substring(open, close + 1)
            if (literal.contains("function")) return literal
        }
        return null
    }

    private fun byCallSite(js: String): JsSnippet? {
        for ((siteIndex, re) in N_CALL_SITES.withIndex()) {
            val m = re.find(js) ?: continue
            val (direct, index) = if (siteIndex == 2) {
                m.groupValues[1] to m.groupValues[2].toIntOrNull()
            } else {
                m.groupValues[2] to m.groupValues[3].toIntOrNull()
            }
            val name = if (index == null) direct else arrayElement(js, direct, index) ?: continue
            functionSnippet(js, name)?.let { return it }
        }
        return null
    }

    private fun arrayElement(js: String, array: String, index: Int): String? {
        val def = Regex("""(?<![\w$.])${Regex.escape(array)}\s*=\s*\[""")
        for (m in def.findAll(js)) {
            val open = m.range.last
            val close = JsScanner.matchClosing(js, open)
            if (close < 0) continue
            val item = js.substring(open + 1, close).split(',').getOrNull(index)?.trim() ?: continue
            if (IDENT_ONLY.matches(item)) return item
        }
        return null
    }

    private fun functionSnippet(js: String, name: String): JsSnippet? {
        val esc = Regex.escape(name)
        val assigned = Regex("""(?<![\w$.])$esc\s*=\s*function\s*\([^)]*\)\s*\{""")
        for (m in assigned.findAll(js)) {
            val end = JsScanner.matchClosing(js, m.range.last)
            if (end < 0) continue
            val fn = js.substring(js.indexOf("function", m.range.first), end + 1)
            if (looksLikeThrottlingFunction(fn)) return JsSnippet(name, "var $name=$fn;")
        }
        val declared = Regex("""function\s+$esc\s*\([^)]*\)\s*\{""")
        for (m in declared.findAll(js)) {
            val end = JsScanner.matchClosing(js, m.range.last)
            if (end < 0) continue
            val fn = js.substring(m.range.first, end + 1)
            if (looksLikeThrottlingFunction(fn)) return JsSnippet(name, fn)
        }
        return null
    }

    private fun byBodyMarker(js: String): JsSnippet? {
        for ((variant, re) in N_BODY_STARTS.withIndex()) {
            for (m in re.findAll(js)) {
                val open = js.indexOf('{', m.range.first)
                val end = JsScanner.matchClosing(js, open)
                if (end < 0) continue
                val fn = js.substring(js.indexOf("function", m.range.first), end + 1)
                if (N_FAILURE_MARKERS.none { fn.contains(it) } || !looksLikeThrottlingFunction(fn)) continue
                val name = m.groupValues[1]
                return if (variant == 1) JsSnippet(name, fn) else JsSnippet(name, "var $name=$fn;")
            }
        }
        return null
    }

    private fun looksLikeThrottlingFunction(fn: String) = fn.contains(".split(") && fn.contains(".join(")

    // ---- Format Global String Table + XOR Dispatcher (YouTube player 2026+) -----------------

    private data class GlobalStringTable(
        val name: String,
        val declaration: String,
        val splitIdx: Int,
        val joinIdx: Int,
        val emptyIdx: Int
    )

    private val GLOBAL_TABLE_REGEX = Regex(
        """(?<![\w$.])($ID)\s*=\s*(["'])((?:\\.|(?!\2).)*?signatureCipher(?:\\.|(?!\2).)*?)\2\.split\(\s*(["'])(.*?)\4\s*\)"""
    )

    private val JS_RESERVED = setOf(
        "var", "let", "const", "if", "else", "for", "while", "do", "switch", "case", "default",
        "break", "continue", "return", "try", "catch", "finally", "throw", "new", "typeof",
        "void", "delete", "in", "of", "instanceof", "function", "this", "null", "true", "false",
        "undefined", "NaN", "Infinity", "String", "Array", "Object", "Math", "Date", "RegExp",
        "Number", "Boolean", "Error", "TypeError", "RangeError", "JSON", "parseInt", "parseFloat",
        "decodeURIComponent", "encodeURIComponent", "isNaN", "isFinite", "arguments", "a", "g"
    )

    private fun extractGlobalStringTable(js: String): GlobalStringTable? {
        val m = GLOBAL_TABLE_REGEX.find(js) ?: return null
        val name = m.groupValues[1]
        val raw = m.groupValues[3]
            .replace("\\\"", "\"")
            .replace("\\'", "'")
            .replace("\\\\", "\\")
        val delim = m.groupValues[5]
        if (delim.isEmpty()) return null
        val items = raw.split(delim)
        val splitIdx = items.indexOf("split")
        val joinIdx = items.indexOf("join")
        val emptyIdx = items.indexOf("")
        if (splitIdx < 0 || joinIdx < 0 || emptyIdx < 0) return null
        return GlobalStringTable(
            name = name,
            declaration = m.value,
            splitIdx = splitIdx,
            joinIdx = joinIdx,
            emptyIdx = emptyIdx
        )
    }

    private fun extractSignatureFromGlobalTable(js: String, tbl: GlobalStringTable): JsSnippet? {
        val arr = Regex.escape(tbl.name)
        val startRe = Regex(
            """\{\s*(?:var|let)\s+($ID)\s*=\s*($ID)\[$arr\[${tbl.splitIdx}\]\]\($arr\[${tbl.emptyIdx}\]\)\s*;"""
        )
        for (m in startRe.findAll(js)) {
            val arrVar = m.groupValues[1]
            val inputVar = m.groupValues[2]
            val openBrace = m.range.first
            val closeBrace = JsScanner.matchClosing(js, openBrace)
            if (closeBrace < 0 || closeBrace - openBrace > 2_000) continue
            val block = js.substring(openBrace, closeBrace + 1)

            val joinRe = Regex(
                """(?:var|let)?\s*($ID)\s*=\s*${Regex.escape(arrVar)}\[$arr\[($ID)\^(\d+)\]\]\($arr\[${tbl.emptyIdx}\]\)"""
            )
            val jm = joinRe.find(block) ?: continue
            val outVar = jm.groupValues[1]
            val eVar = jm.groupValues[2]
            val eVal = (jm.groupValues[3].toIntOrNull() ?: continue) xor tbl.joinIdx

            val helperRe = Regex("""(?<![\w$.])($ID)\[$arr\[$eVar\^\d+\]\]\(\s*${Regex.escape(arrVar)}(?![\w$])""")
            val helpers = helperRe.findAll(block).map { it.groupValues[1] }
                .filter { it != arrVar && it != inputVar && it != tbl.name }
                .distinct()
                .toList()
            if (helpers.isEmpty()) continue

            val out = StringBuilder()
            out.append("var ").append(tbl.declaration).append(";\n")
            for (h in helpers) {
                val lit = objectLiteral(js, h) ?: return null
                out.append("var ").append(h).append('=').append(lit).append(";\n")
            }
            val inner = block.substring(1, block.length - 1)
            out.append("function __ys_sig(").append(inputVar).append("){var ")
                .append(eVar).append('=').append(eVal).append(';')
                .append(inner).append(";return ").append(outVar).append(";}")
            return JsSnippet("__ys_sig", out.toString())
        }
        return null
    }

    private fun extractThrottlingFromGlobalTable(js: String, tbl: GlobalStringTable): JsSnippet? {
        val arr = Regex.escape(tbl.name)
        val startRe = Regex(
            """($ID)\s*=\s*($ID)\[$arr\[${tbl.splitIdx}\]\]\($arr\[${tbl.emptyIdx}\]\)\s*;\s*($ID)\s*=\s*\[\1,"""
        )
        for (m in startRe.findAll(js)) {
            val arrVar = m.groupValues[1]
            val inputVar = m.groupValues[2]
            val openBrace = js.lastIndexOf('{', m.range.first)
            if (openBrace < 0) continue
            val closeBrace = JsScanner.matchClosing(js, openBrace)
            if (closeBrace < 0 || closeBrace - openBrace > MAX_THROTTLING_BLOCK_BYTES) continue
            val block = js.substring(openBrace, closeBrace + 1)

            val joinRe = Regex(
                """($ID)\s*=\s*${Regex.escape(arrVar)}\[$arr\[($ID)\^(\d+)\]\]\($arr\[${tbl.emptyIdx}\]\)"""
            )
            val jm = joinRe.find(block) ?: continue
            val outVar = jm.groupValues[1]
            val eVar = jm.groupValues[2]
            val eVal = (jm.groupValues[3].toIntOrNull() ?: continue) xor tbl.joinIdx

            // Deteksi label sebelum blok (mis. `a:{...break a...}`)
            val labelPrefix = js.substring(maxOf(0, openBrace - 8), openBrace)
            val label = Regex("""($ID)\s*:\s*$""").find(labelPrefix)?.groupValues?.get(1)

            // Kumpulkan seluruh closure helper lewat BFS
            val closureDefs = collectClosureDefinitions(
                js = js,
                rootCode = block,
                exclude = setOf(tbl.name, arrVar, inputVar, outVar, eVar, m.groupValues[3]) +
                    listOfNotNull(label)
            )

            val out = StringBuilder()
            out.append("var g={};\n")
            out.append("var ").append(tbl.declaration).append(";\n")
            for (def in closureDefs) {
                out.append(def).append('\n')
            }
            out.append("function __ys_n(").append(inputVar).append("){var ")
                .append(eVar).append('=').append(eVal).append(";var ")
                .append(arrVar).append(";var ").append(m.groupValues[3]).append(";var ")
                .append(outVar).append(';')
            if (label != null) out.append(label).append(':')
            out.append(block).append("return ").append(outVar).append(";}")
            return JsSnippet("__ys_n", out.toString())
        }
        return null
    }

    private fun collectClosureDefinitions(
        js: String,
        rootCode: String,
        exclude: Set<String>
    ): List<String> {
        val identRe = Regex("""(?<![.\w$])($ID)(?![\w$])""")
        val seen = HashSet<String>(exclude)
        val queue = ArrayDeque<String>()
        val defs = LinkedHashMap<String, String>()

        fun enqueueFrom(code: String) {
            for (m in identRe.findAll(code)) {
                val name = m.groupValues[1]
                if (name.length < 2 || name in JS_RESERVED || name in seen) continue
                seen += name
                queue.addLast(name)
            }
        }

        enqueueFrom(rootCode)

        while (queue.isNotEmpty() && defs.size < MAX_CLOSURE_DEFS) {
            val name = queue.removeFirst()
            val def = findTopLevelDefinition(js, name) ?: continue
            defs[name] = def
            enqueueFrom(def)
        }
        return defs.values.toList()
    }

    private fun findTopLevelDefinition(js: String, name: String): String? {
        val esc = Regex.escape(name)

        // 1. Assigned function: `name=function(...){...}`
        val fnRe = Regex("""(?<=[\n;,{}]|^)(?:var\s+)?$esc\s*=\s*function\s*\([^)]*\)\s*\{""")
        for (m in fnRe.findAll(js)) {
            val close = JsScanner.matchClosing(js, m.range.last)
            if (close < 0 || close - m.range.first > MAX_DEF_BYTES) continue
            val fnBody = js.substring(js.indexOf("function", m.range.first), close + 1)
            return "var $name=$fnBody;"
        }

        // 2. Object literal helper: `name={...}`
        objectLiteral(js, name)?.takeIf { it.length <= MAX_DEF_BYTES }?.let { lit ->
            return "var $name=$lit;"
        }

        // 3. Simple primitive constant: `var name=-12345;` (mis. `var wmb=-2096666670;`)
        val numRe = Regex("""(?<=[\n;,{}]|^)(?:var|let|const)\s+$esc\s*=\s*(-?\d+|"(?:\\.|[^"\\]){0,200}"|'(?:\\.|[^'\\]){0,200}')\s*[;,]""")
        numRe.find(js)?.let { m ->
            return "var $name=${m.groupValues[1]};"
        }

        return null
    }

    private const val MAX_THROTTLING_BLOCK_BYTES = 32_000
    private const val MAX_CLOSURE_DEFS = 160
    private const val MAX_DEF_BYTES = 32_000
}
