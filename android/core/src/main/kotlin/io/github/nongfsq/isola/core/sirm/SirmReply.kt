package io.github.nongfsq.isola.core.sirm

import io.github.nongfsq.isola.core.root.ExecOutput

/**
 * The `KEY=value` lines of one `sirm.sh` reply (sirm-contract §2).
 *
 * A key can repeat; [all] keeps them in output order, [get] reads the first. Lines that
 * are not `KEY=value` (records, raw bytes, noise) are ignored. Unknown keys are kept and
 * never an error (§6, additive only).
 */
public class SirmReply private constructor(
    public val exit: Int,
    private val values: Map<String, List<String>>,
) {
    public operator fun get(key: String): String? = values[key]?.firstOrNull()

    public fun all(key: String): List<String> = values[key].orEmpty()

    public fun has(key: String): Boolean = key in values

    /** The `ERROR=` message, which is for people; its wording is not stable. */
    public val error: String? get() = values[ERROR]?.joinToString("; ")

    /** Exit 0 and no `ERROR=` line (§2). Writes also need [ok]. */
    public val succeeded: Boolean get() = exit == 0 && error == null

    /** `OK=1`, which `apply`, `commit`, `restore` and `restart` end with. */
    public val ok: Boolean get() = succeeded && this["OK"] == "1"

    public companion object {
        private const val ERROR = "ERROR"
        private val KEY = Regex("[A-Z_]+")

        public fun parse(
            exit: Int,
            stdout: String,
        ): SirmReply {
            val values = LinkedHashMap<String, MutableList<String>>()
            for (line in stdout.lineSequence()) {
                val key = line.substringBefore('=', missingDelimiterValue = "")
                if (KEY.matches(key)) {
                    values.getOrPut(key) { mutableListOf() } +=
                        line.substringAfter('=').removeSuffix("\r")
                }
            }
            return SirmReply(exit, values)
        }

        public fun of(out: ExecOutput): SirmReply = parse(out.exit, out.stdoutText)
    }
}
