package io.github.nongfsq.isola.core.writer

/**
 * What one write printed and how it ended, in the shape of `sirm.sh commit`'s reply
 * (sirm-contract §2 and §5): `KEY=value` [lines] in output order and an [exit] code,
 * 0 for done and 1 after `ERROR=`. A caller that reads `sirm.sh`'s reply reads this one
 * the same way, and the differential test compares the two as text.
 */
public class WriteReply(
    public val exit: Int,
    public val lines: List<String>,
) {
    /** The reply as `sirm.sh` prints it on stdout: each line ends with `\n`. */
    public val stdout: String get() = lines.joinToString("") { "$it\n" }

    /** `OK=1` and exit 0. */
    public val ok: Boolean get() = exit == 0 && "OK=1" in lines

    /** `CONFLICT=1`: the file changed since it was read; nothing was backed up or written. */
    public val conflict: Boolean get() = "CONFLICT=1" in lines

    /** `NEW_SHA=`: the file on disk is the new bytes. */
    public val newSha: String? get() = value("NEW_SHA")

    /** `BACKUP=`: the copy of the previous file. */
    public val backup: String? get() = value("BACKUP")

    /** The `ERROR=` message, which is for people. */
    public val error: String? get() = value("ERROR")

    /** The first value of [key], or null. */
    public fun value(key: String): String? = lines.firstOrNull { it.startsWith("$key=") }?.substring(key.length + 1)

    override fun toString(): String = "WriteReply(exit=$exit, ${lines.joinToString(", ")})"
}
