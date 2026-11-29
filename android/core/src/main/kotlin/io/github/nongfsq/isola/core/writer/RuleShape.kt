package io.github.nongfsq.isola.core.writer

/**
 * The size and shape checks of `sirm.sh`'s `install_checked` and `check_json_shape`
 * (sirm-contract §4 steps 1 and 2), with the same messages. These are cheap guards
 * against a cut-off or wrong stream, not a JSON parse.
 */
public object RuleShape {
    private val PACKAGES = "\"packages\"".toByteArray(Charsets.US_ASCII)
    private val TEMPLATES = "\"mount_dirs_templates\"".toByteArray(Charsets.US_ASCII)

    /**
     * Step 1. [declared] is the byte count as the caller passed it. `sirm.sh` compares
     * it as a string with the length, so `"007"` does not match 7.
     */
    public fun sizeError(
        bytes: ByteArray,
        declared: String,
    ): String? = if (bytes.size.toString() == declared) null else "size mismatch: got ${bytes.size}, expected $declared"

    /**
     * Step 2: not empty; the first byte is `{`; the last byte that is not a space, tab,
     * CR or LF is `}`; `"packages"` and `"mount_dirs_templates"` appear somewhere.
     */
    public fun shapeError(bytes: ByteArray): String? =
        when {
            bytes.isEmpty() -> {
                "staged file is empty"
            }

            bytes[0] != '{'.code.toByte() || lastNonBlank(bytes) != '}'.code.toByte() -> {
                "staged file is not a JSON object"
            }

            !contains(bytes, PACKAGES) -> {
                "staged file has no packages field"
            }

            !contains(bytes, TEMPLATES) -> {
                "staged file has no mount_dirs_templates field"
            }

            else -> {
                null
            }
        }

    // `tr -d ' \t\r\n' | tail -c 1`: only these four bytes are skipped.
    private fun lastNonBlank(bytes: ByteArray): Byte? {
        for (i in bytes.indices.reversed()) {
            when (bytes[i].toInt().toChar()) {
                ' ', '\t', '\r', '\n' -> continue
                else -> return bytes[i]
            }
        }
        return null
    }

    // `grep -q`: the patterns hold no newline or NUL, so a plain byte search finds the same.
    internal fun contains(
        haystack: ByteArray,
        needle: ByteArray,
    ): Boolean {
        val last = haystack.size - needle.size
        var i = 0
        while (i <= last) {
            if (matchesAt(haystack, needle, i)) return true
            i++
        }
        return false
    }

    private fun matchesAt(
        haystack: ByteArray,
        needle: ByteArray,
        at: Int,
    ): Boolean {
        for (j in needle.indices) {
            if (haystack[at + j] != needle[j]) return false
        }
        return true
    }
}
