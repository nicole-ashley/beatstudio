package kiwi.ashley.nicole.beatstudio.core.project

import kiwi.ashley.nicole.beatstudio.core.hex
import kiwi.ashley.nicole.beatstudio.core.plainNumber

/**
 * A small JSON reader and writer for project files, so `core` needs no JSON library.
 * Objects keep their key order. Numbers are read as [Double].
 */
object Json {
    /** Parses [text]: a map, list, string, double, boolean or null. */
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skipSpace()
        val value = p.value()
        p.skipSpace()
        if (!p.atEnd) p.fail("Unexpected text after the value")
        return value
    }

    /** Writes [value] (maps with string keys, lists, strings, numbers, booleans, null), indented. */
    fun write(value: Any?): String = StringBuilder().also { writeValue(it, value, 0) }.append('\n').toString()

    private fun writeValue(out: StringBuilder, value: Any?, indent: Int) {
        when (value) {
            null -> out.append("null")
            is String -> writeString(out, value)
            is Boolean -> out.append(value)
            is Int, is Long -> out.append(value)
            is Number -> {
                val v = value.toDouble()
                require(!v.isNaN() && !v.isInfinite()) { "JSON has no NaN or infinity" }
                out.append(plainNumber(v))
            }
            is Enum<*> -> writeString(out, value.name)
            is Map<*, *> -> {
                val entries = value.entries.filter { it.value != null }
                if (entries.isEmpty()) { out.append("{}"); return }
                out.append("{\n")
                entries.forEachIndexed { i, (k, v) ->
                    pad(out, indent + 1)
                    writeString(out, k.toString())
                    out.append(": ")
                    writeValue(out, v, indent + 1)
                    if (i < entries.size - 1) out.append(',')
                    out.append('\n')
                }
                pad(out, indent)
                out.append('}')
            }
            is Iterable<*> -> {
                val items = value.toList()
                if (items.isEmpty()) { out.append("[]"); return }
                // Lists of plain values stay on one line; lists of objects get one item per line.
                if (items.none { it is Map<*, *> || it is Iterable<*> }) {
                    out.append('[')
                    items.forEachIndexed { i, v -> if (i > 0) out.append(", "); writeValue(out, v, indent) }
                    out.append(']')
                    return
                }
                out.append("[\n")
                items.forEachIndexed { i, v ->
                    pad(out, indent + 1)
                    writeValue(out, v, indent + 1)
                    if (i < items.size - 1) out.append(',')
                    out.append('\n')
                }
                pad(out, indent)
                out.append(']')
            }
            else -> throw IllegalArgumentException("Cannot write ${value::class.simpleName} as JSON")
        }
    }

    private fun pad(out: StringBuilder, indent: Int) { repeat(indent) { out.append("  ") } }

    /** [s] as a JSON string literal, quotes included. */
    fun quote(s: String): String = StringBuilder().also { writeString(it, s) }.toString()

    private fun writeString(out: StringBuilder, s: String) {
        out.append('"')
        for (c in s) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c < ' ') out.append("\\u").append(hex(c.code, 4)) else out.append(c)
            }
        }
        out.append('"')
    }

    /** Deeper nesting than any project file needs is refused, so a damaged file cannot overflow the stack. */
    private const val MAX_DEPTH = 64

    private class Parser(val s: String) {
        var i = 0
        private var depth = 0
        val atEnd get() = i >= s.length

        fun fail(message: String): Nothing = throw IllegalArgumentException("$message at character $i")

        fun skipSpace() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun value(): Any? {
            if (atEnd) fail("Unexpected end")
            return when (val c = s[i]) {
                '{' -> nested { obj() }
                '[' -> nested { list() }
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) number() else fail("Unexpected '$c'")
            }
        }

        private inline fun <T> nested(read: () -> T): T {
            if (++depth > MAX_DEPTH) fail("Nested too deeply")
            return read().also { depth-- }
        }

        private fun literal(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) fail("Expected $word")
            i += word.length
            return v
        }

        private fun obj(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++
            skipSpace()
            if (s.getOrNull(i) == '}') { i++; return out }
            while (true) {
                skipSpace()
                if (s.getOrNull(i) != '"') fail("Expected a key")
                val key = string()
                skipSpace()
                if (s.getOrNull(i) != ':') fail("Expected ':'")
                i++
                skipSpace()
                out[key] = value()
                skipSpace()
                when (s.getOrNull(i)) {
                    ',' -> i++
                    '}' -> { i++; return out }
                    else -> fail("Expected ',' or '}'")
                }
            }
        }

        private fun list(): List<Any?> {
            val out = ArrayList<Any?>()
            i++
            skipSpace()
            if (s.getOrNull(i) == ']') { i++; return out }
            while (true) {
                skipSpace()
                out += value()
                skipSpace()
                when (s.getOrNull(i)) {
                    ',' -> i++
                    ']' -> { i++; return out }
                    else -> fail("Expected ',' or ']'")
                }
            }
        }

        private fun string(): String {
            val out = StringBuilder()
            i++
            while (true) {
                if (atEnd) fail("Unterminated string")
                val c = s[i++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (atEnd) fail("Unterminated string")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000c')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                val hex = if (i + 4 <= s.length) s.substring(i, i + 4) else ""
                                if (hex.length != 4 || !hex.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) fail("Bad \\u escape")
                                out.append(hex.toInt(16).toChar())
                                i += 4
                            }
                            else -> fail("Bad escape \\$e")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun number(): Double {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            return s.substring(start, i).toDoubleOrNull() ?: fail("Bad number")
        }
    }
}
