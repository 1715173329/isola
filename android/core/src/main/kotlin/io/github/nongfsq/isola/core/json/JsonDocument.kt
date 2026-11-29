package io.github.nongfsq.isola.core.json

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** The text is not valid JSON (RFC 8259) or not valid UTF-8. [offset] is a char index. */
public class JsonSyntaxException(
    public val offset: Int,
    message: String,
    cause: Throwable? = null,
) : IllegalArgumentException("$message at offset $offset", cause)

/**
 * A whole JSON text: the root value plus the whitespace before and after it, so a
 * file that ends with a newline keeps it. A leading UTF-8 byte order mark is kept
 * in [JsonDocument] as well.
 *
 * `parse(bytes).toBytes()` returns the input unchanged for every valid input.
 */
public class JsonDocument internal constructor(
    private val leading: String,
    public val root: JsonValue,
    private val trailing: String,
) {
    /** The same document with a new root; the surrounding whitespace stays. */
    public fun withRoot(newRoot: JsonValue): JsonDocument =
        if (newRoot === root) this else JsonDocument(leading, newRoot, trailing)

    public fun toText(): String =
        buildString {
            append(leading)
            root.writeTo(this)
            append(trailing)
        }

    public fun toBytes(): ByteArray = toText().toByteArray(Charsets.UTF_8)

    public companion object {
        /** Parses UTF-8 bytes. Malformed UTF-8 is rejected, never replaced. */
        public fun parse(bytes: ByteArray): JsonDocument {
            val decoder =
                Charsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
            val text =
                try {
                    decoder.decode(ByteBuffer.wrap(bytes)).toString()
                } catch (e: CharacterCodingException) {
                    throw JsonSyntaxException(0, "not valid UTF-8", e)
                }
            return parse(text)
        }

        public fun parse(text: String): JsonDocument = JsonText.Parser(text).document()
    }
}

/** Parsing and quoting. Strict RFC 8259: no comments, trailing commas, NaN or single quotes. */
internal object JsonText {
    private const val MAX_DEPTH = 256
    private const val BOM = '\uFEFF'
    private const val HEX_DIGITS = "0123456789abcdef"
    private const val FIRST_PRINTABLE = 0x20
    private const val NIBBLE_BITS = 4
    private const val LOW_NIBBLE = 0xF
    private const val WHITESPACE = " \t\n\r"

    fun quote(value: String): String =
        buildString(value.length + 2) {
            append('"')
            for (c in value) {
                when (c) {
                    '"' -> {
                        append("\\\"")
                    }

                    '\\' -> {
                        append("\\\\")
                    }

                    '\n' -> {
                        append("\\n")
                    }

                    '\r' -> {
                        append("\\r")
                    }

                    '\t' -> {
                        append("\\t")
                    }

                    '\b' -> {
                        append("\\b")
                    }

                    '\u000C' -> {
                        append("\\f")
                    }

                    else -> {
                        if (c.code < FIRST_PRINTABLE) {
                            append("\\u00")
                            append(HEX_DIGITS[c.code shr NIBBLE_BITS])
                            append(HEX_DIGITS[c.code and LOW_NIBBLE])
                        } else {
                            append(c)
                        }
                    }
                }
            }
            append('"')
        }

    // A recursive-descent parser has one small function per grammar rule, so the
    // function count follows the grammar, not the class's responsibilities.
    @Suppress("TooManyFunctions")
    class Parser(
        private val s: String,
    ) {
        private var i = 0
        private var depth = 0

        fun document(): JsonDocument {
            val bom = if (s.startsWith(BOM)) BOM.toString() else ""
            i = bom.length
            val leading = bom + whitespace()
            if (i >= s.length) fail("empty document")
            val root = value()
            val trailing = whitespace()
            if (i < s.length) fail("unexpected '${s[i]}' after the root value")
            return JsonDocument(leading, root, trailing)
        }

        private fun fail(message: String): Nothing = throw JsonSyntaxException(i, message)

        private fun whitespace(): String {
            val start = i
            while (i < s.length && s[i] in WHITESPACE) i++
            return s.substring(start, i)
        }

        private fun value(): JsonValue {
            if (i >= s.length) fail("unexpected end of input")
            return when (val c = s[i]) {
                '{' -> nested { obj() }
                '[' -> nested { array() }
                '"' -> string()
                't' -> literal("true", JsonBoolean.TRUE)
                'f' -> literal("false", JsonBoolean.FALSE)
                'n' -> literal("null", JsonNull)
                else -> if (c == '-' || c in '0'..'9') number() else fail("unexpected '$c'")
            }
        }

        private inline fun <T> nested(block: () -> T): T {
            if (++depth > MAX_DEPTH) fail("nested deeper than $MAX_DEPTH levels")
            val result = block()
            depth--
            return result
        }

        private fun literal(
            word: String,
            value: JsonValue,
        ): JsonValue {
            if (!s.startsWith(word, i)) fail("invalid literal")
            i += word.length
            return value
        }

        private fun obj(): JsonObject {
            i++ // '{'
            val first = whitespace()
            if (peek() == '}') {
                i++
                return JsonObject(emptyList(), first)
            }
            val slots = mutableListOf<Slot<Member>>()
            var lead = first
            while (true) {
                if (peek() != '"') fail("expected a string key")
                val key = string()
                val beforeColon = whitespace()
                if (peek() != ':') fail("expected ':'")
                i++
                val afterColon = whitespace()
                val value = value()
                val trail = whitespace()
                slots += Slot(lead, Member(key, beforeColon, afterColon, value), trail)
                when (peek()) {
                    ',' -> {
                        i++
                        lead = whitespace()
                    }

                    '}' -> {
                        i++
                        return JsonObject(slots, "")
                    }

                    else -> {
                        fail("expected ',' or '}'")
                    }
                }
            }
        }

        private fun array(): JsonArray {
            i++ // '['
            val first = whitespace()
            if (peek() == ']') {
                i++
                return JsonArray(emptyList(), first)
            }
            val slots = mutableListOf<Slot<JsonValue>>()
            var lead = first
            while (true) {
                val value = value()
                val trail = whitespace()
                slots += Slot(lead, value, trail)
                when (peek()) {
                    ',' -> {
                        i++
                        lead = whitespace()
                    }

                    ']' -> {
                        i++
                        return JsonArray(slots, "")
                    }

                    else -> {
                        fail("expected ',' or ']'")
                    }
                }
            }
        }

        private fun peek(): Char = if (i < s.length) s[i] else fail("unexpected end of input")

        private fun string(): JsonString {
            val start = i
            i++ // opening quote
            val out = StringBuilder()
            while (true) {
                val c = peek()
                when {
                    c == '"' -> {
                        i++
                        return JsonString(out.toString(), s.substring(start, i))
                    }

                    c == '\\' -> {
                        escape(out)
                    }

                    c.code < FIRST_PRINTABLE -> {
                        fail("control character in a string")
                    }

                    else -> {
                        out.append(c)
                        i++
                    }
                }
            }
        }

        private fun escape(out: StringBuilder) {
            i++ // backslash
            when (val e = peek()) {
                '"', '\\', '/' -> {
                    out.append(e)
                }

                'b' -> {
                    out.append('\b')
                }

                'f' -> {
                    out.append('\u000C')
                }

                'n' -> {
                    out.append('\n')
                }

                'r' -> {
                    out.append('\r')
                }

                't' -> {
                    out.append('\t')
                }

                'u' -> {
                    if (i + HEX_LENGTH >= s.length) fail("short \\u escape")
                    val hex = s.substring(i + 1, i + 1 + HEX_LENGTH)
                    val code = hex.toIntOrNull(radix = 16)
                    if (code == null || hex.any { it == '+' || it == '-' }) fail("invalid \\u escape")
                    out.append(code.toChar())
                    i += HEX_LENGTH
                }

                else -> {
                    fail("invalid escape '\\$e'")
                }
            }
            i++
        }

        private fun number(): JsonNumber {
            val start = i
            skip('-')
            when {
                at('0') -> i++
                i < s.length && s[i] in '1'..'9' -> digits()
                else -> fail("invalid number")
            }
            if (skip('.') && digits() == 0) fail("digit expected after '.'")
            if (skip('e') || skip('E')) {
                if (!skip('+')) skip('-')
                if (digits() == 0) fail("digit expected in exponent")
            }
            return JsonNumber(s.substring(start, i))
        }

        private fun at(c: Char): Boolean = i < s.length && s[i] == c

        /** Consumes [c] when it is next. */
        private fun skip(c: Char): Boolean = at(c).also { if (it) i++ }

        private fun digits(): Int {
            val start = i
            while (i < s.length && s[i] in '0'..'9') i++
            return i - start
        }
    }

    private const val HEX_LENGTH = 4
}
