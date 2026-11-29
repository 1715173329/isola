package io.github.nongfsq.isola.core.engine

import java.io.ByteArrayOutputStream

/**
 * One line of isolad output: `<kind> <key>=<value> …` (CONTROL-API api=1 §2).
 *
 * Values are kept encoded and decoded on access. Look keys up by name; unknown
 * keys are simply never asked for, which is how the additive-only rule is kept.
 * `-` means empty: [get] returns null for it and [list] an empty list.
 */
public class Record internal constructor(
    public val kind: String,
    private val fields: List<Pair<String, String>>,
) {
    /** Keys in the order they appeared. */
    public val keys: List<String> get() = fields.map { it.first }

    public fun has(key: String): Boolean = fields.any { it.first == key }

    /** The encoded value, or null when the key is absent. */
    public fun raw(key: String): String? = fields.firstOrNull { it.first == key }?.second

    /** The decoded value; null when the key is absent or the value is `-`. */
    public operator fun get(key: String): String? = raw(key)?.takeIf { it != EMPTY }?.let(Percent::decode)

    /** A comma-separated list, each item decoded; empty when absent or `-`. */
    public fun list(key: String): List<String> =
        raw(key)
            ?.takeIf { it != EMPTY }
            ?.split(',')
            ?.map(Percent::decode)
            .orEmpty()

    public fun int(key: String): Int? = get(key)?.toIntOrNull()

    public fun long(key: String): Long? = get(key)?.toLongOrNull()

    /** `1` → true, `0` → false, anything else → null. */
    public fun flag(key: String): Boolean? =
        when (raw(key)) {
            "1" -> true
            "0" -> false
            else -> null
        }

    override fun toString(): String = (listOf(kind) + fields.map { "${it.first}=${it.second}" }).joinToString(" ")

    public companion object {
        private const val EMPTY = "-"
        private val NAME = Regex("[a-z_]+")

        /**
         * Parses one line; a trailing `\r` is ignored. Returns null for a blank line
         * or a line whose kind is not `[a-z_]+`. Words without `=` and keys that are
         * not `[a-z_]+` are skipped, so a malformed word never hides the rest.
         */
        public fun parse(line: String): Record? {
            val words = line.removeSuffix("\r").split(' ').filter { it.isNotEmpty() }
            val kind = words.firstOrNull()?.takeIf { NAME.matches(it) } ?: return null
            val fields =
                words.drop(1).mapNotNull { word ->
                    val eq = word.indexOf('=')
                    if (eq <= 0) return@mapNotNull null
                    val key = word.substring(0, eq)
                    if (!NAME.matches(key)) null else key to word.substring(eq + 1)
                }
            return Record(kind, fields)
        }
    }
}

/** CONTROL-API percent-encoding: `%XX` bytes, UTF-8 text. */
public object Percent {
    private const val HEX = 16
    private const val ENCODED_LENGTH = 3
    private const val BYTE_MASK = 0xFF
    private const val PERCENT_SIGN = '%'.code.toByte()
    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789._~/:+@-"

    /** Decodes `%XX` sequences; a `%` not followed by two hex digits stays literal. */
    public fun decode(value: String): String {
        if ('%' !in value) return value
        val bytes = value.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream(bytes.size)
        var i = 0
        while (i < bytes.size) {
            val hi = if (bytes[i] == PERCENT_SIGN && i + 2 < bytes.size) hexValue(bytes[i + 1]) else -1
            val lo = if (hi >= 0) hexValue(bytes[i + 2]) else -1
            if (lo >= 0) {
                out.write(hi * HEX + lo)
                i += ENCODED_LENGTH
            } else {
                out.write(bytes[i].toInt())
                i++
            }
        }
        return out.toString(Charsets.UTF_8)
    }

    /**
     * Encodes one value as isolad does: every byte outside the unreserved set becomes
     * `%XX`; an empty value is `-`, and a value that is exactly `-` is `%2D`.
     */
    public fun encode(value: String): String =
        when (value) {
            "" -> "-"
            "-" -> "%2D"
            else -> encodeBytes(value)
        }

    private fun encodeBytes(value: String): String =
        buildString {
            for (b in value.toByteArray(Charsets.UTF_8)) {
                val c = (b.toInt() and BYTE_MASK).toChar()
                if (b >= 0 && c in UNRESERVED) append(c) else append("%%%02X".format(b.toInt() and BYTE_MASK))
            }
        }

    private fun hexValue(b: Byte): Int = Character.digit((b.toInt() and BYTE_MASK).toChar(), HEX)
}
