package io.github.chinmay28.countroster.core.backup

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * JSON byte-identical to JavaScript's JSON.stringify / JSON.parse — a port of
 * server/internal/jsjson. The backup manifest's checksum is SHA-256 over
 * JSON.stringify(tables), so a bundle only moves between the phone, the Go
 * server and the original TS core if this reproduces ECMAScript exactly:
 * insertion-ordered keys, Number::toString formatting, minimal escaping.
 *
 * Values: null, Boolean, String, Double (Int/Long are widened), [JsObj],
 * List<Any?>.
 */
class JsObj {
    private val map = LinkedHashMap<String, Any?>()

    operator fun set(key: String, value: Any?) {
        map[key] = value
    }

    operator fun get(key: String): Any? = map[key]
    fun has(key: String) = map.containsKey(key)
    val keys: List<String> get() = map.keys.toList()
    val size: Int get() = map.size
}

object JsJson {
    fun stringify(v: Any?): String = StringBuilder().also { write(it, v, -1, 0) }.toString()
    fun stringifyIndent(v: Any?, indent: Int): String = StringBuilder().also { write(it, v, indent, 0) }.toString()

    private fun write(b: StringBuilder, v: Any?, indent: Int, depth: Int) {
        when (v) {
            null -> b.append("null")
            is Boolean -> b.append(if (v) "true" else "false")
            is String -> writeString(b, v)
            is Double -> b.append(numberString(v))
            is Number -> b.append(numberString(v.toDouble()))
            is JsObj -> {
                if (v.size == 0) { b.append("{}"); return }
                b.append('{')
                v.keys.forEachIndexed { i, k ->
                    if (i > 0) b.append(',')
                    newline(b, indent, depth + 1)
                    writeString(b, k)
                    b.append(':')
                    if (indent >= 0) b.append(' ')
                    write(b, v[k], indent, depth + 1)
                }
                newline(b, indent, depth)
                b.append('}')
            }
            is List<*> -> {
                if (v.isEmpty()) { b.append("[]"); return }
                b.append('[')
                v.forEachIndexed { i, item ->
                    if (i > 0) b.append(',')
                    newline(b, indent, depth + 1)
                    write(b, item, indent, depth + 1)
                }
                newline(b, indent, depth)
                b.append(']')
            }
            else -> throw IllegalArgumentException("jsjson: unsupported type ${v::class}")
        }
    }

    private fun newline(b: StringBuilder, indent: Int, depth: Int) {
        if (indent < 0) return
        b.append('\n')
        repeat(indent * depth) { b.append(' ') }
    }

    private const val HEX = "0123456789abcdef"

    /** ECMA-262 QuoteJSONString: two-char escapes, \u00xx for other controls, the rest literal. */
    private fun writeString(b: StringBuilder, s: String) {
        b.append('"')
        for (c in s) {
            when (c) {
                '"' -> b.append("\\\"")
                '\\' -> b.append("\\\\")
                '\b' -> b.append("\\b")
                '\u000C' -> b.append("\\f")
                '\n' -> b.append("\\n")
                '\r' -> b.append("\\r")
                '\t' -> b.append("\\t")
                else -> if (c < ' ') {
                    b.append("\\u00").append(HEX[c.code shr 4]).append(HEX[c.code and 0xf])
                } else {
                    b.append(c)
                }
            }
        }
        b.append('"')
    }

    /**
     * ECMAScript Number::toString(10). The shortest digit string that
     * round-trips is found by rounding the double's exact decimal value to
     * 1, 2, … 17 significant digits and keeping the first that parses back to
     * the same double — the closest such string, which is what the spec picks.
     * Done with BigDecimal so it never depends on a platform's Double.toString.
     */
    fun numberString(f: Double): String {
        if (f == 0.0) return "0" // -0 too
        if (f.isNaN() || f.isInfinite()) return "null"
        val neg = if (f < 0) "-" else ""
        val x = Math.abs(f)
        val exact = BigDecimal(x)
        var digits = ""
        var n = 0
        for (p in 1..17) {
            val r = exact.round(MathContext(p, RoundingMode.HALF_EVEN))
            if (r.toDouble() == x) {
                val stripped = r.stripTrailingZeros()
                digits = stripped.unscaledValue().toString()
                // value = digits × 10^(-scale) = 0.digits × 10^n
                n = digits.length - stripped.scale()
                break
            }
        }
        val k = digits.length
        return neg + when {
            k <= n && n <= 21 -> digits + "0".repeat(n - k)
            0 < n && n <= 21 -> digits.substring(0, n) + "." + digits.substring(n)
            -6 < n && n <= 0 -> "0." + "0".repeat(-n) + digits
            else -> {
                val e = n - 1
                val exp = if (e >= 0) "+$e" else "$e"
                if (k == 1) "${digits}e$exp" else "${digits[0]}.${digits.substring(1)}e$exp"
            }
        }
    }

    /** JSON.parse: objects keep key order ([JsObj]), every number is a Double. */
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.ws()
        val v = p.value()
        p.ws()
        if (p.i != text.length) throw IllegalArgumentException("jsjson: trailing data after JSON value")
        return v
    }

    private class Parser(val s: String) {
        var i = 0

        fun ws() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\t' || s[i] == '\n' || s[i] == '\r')) i++
        }

        fun fail(msg: String): Nothing = throw IllegalArgumentException("jsjson: $msg at $i")

        fun value(): Any? {
            if (i >= s.length) fail("unexpected end")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else fail("unexpected '$c'")
            }
        }

        fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) fail("bad literal")
            i += word.length
            return v
        }

        fun obj(): JsObj {
            val o = JsObj()
            i++
            ws()
            if (i < s.length && s[i] == '}') { i++; return o }
            while (true) {
                ws()
                if (i >= s.length || s[i] != '"') fail("object key is not a string")
                val k = str()
                ws()
                if (i >= s.length || s[i] != ':') fail("expected ':'")
                i++
                ws()
                o[k] = value()
                ws()
                if (i >= s.length) fail("unexpected end")
                when (s[i]) {
                    ',' -> i++
                    '}' -> { i++; return o }
                    else -> fail("expected ',' or '}'")
                }
            }
        }

        fun arr(): List<Any?> {
            val a = mutableListOf<Any?>()
            i++
            ws()
            if (i < s.length && s[i] == ']') { i++; return a }
            while (true) {
                ws()
                a += value()
                ws()
                if (i >= s.length) fail("unexpected end")
                when (s[i]) {
                    ',' -> i++
                    ']' -> { i++; return a }
                    else -> fail("expected ',' or ']'")
                }
            }
        }

        fun str(): String {
            i++
            val b = StringBuilder()
            while (true) {
                if (i >= s.length) fail("unterminated string")
                val c = s[i++]
                when {
                    c == '"' -> return b.toString()
                    c == '\\' -> {
                        if (i >= s.length) fail("bad escape")
                        when (val e = s[i++]) {
                            '"' -> b.append('"')
                            '\\' -> b.append('\\')
                            '/' -> b.append('/')
                            'b' -> b.append('\b')
                            'f' -> b.append('\u000C')
                            'n' -> b.append('\n')
                            'r' -> b.append('\r')
                            't' -> b.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) fail("bad \\u escape")
                                b.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> fail("bad escape '\\$e'")
                        }
                    }
                    c < ' ' -> fail("control character in string")
                    else -> b.append(c)
                }
            }
        }

        fun num(): Double {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            return s.substring(start, i).toDoubleOrNull() ?: fail("bad number")
        }
    }
}
