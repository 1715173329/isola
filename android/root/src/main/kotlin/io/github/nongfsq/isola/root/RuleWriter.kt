package io.github.nongfsq.isola.root

import io.github.nongfsq.isola.core.root.ExecOutput
import io.github.nongfsq.isola.core.sirm.CommitOutcome
import io.github.nongfsq.isola.core.sirm.SirmReply
import java.io.IOException

/**
 * The one way the root service writes the rule file (ADR-0002 decision 2 and Amendment 1).
 * The service uses the Kotlin writer, `writer.InProcessRuleWriter`, which passed the
 * differential test against `sirm.sh commit` on the AVD (tests/kwriter/). [SirmRuleWriter]
 * is the fallback and RootOps's default. The contract below is what both keep.
 *
 * **Input.** [commit] takes the sha256 the caller read the file with ([expectedSha]: 64
 * lower-case hex digits, or `none` when there was no file) and the complete new file ([bytes],
 * written exactly, no re-encoding). The root service checks [expectedSha]'s shape before it
 * calls; an implementation may assume it, and calls are never concurrent (the service holds
 * one write lock).
 *
 * **Outcome**, never thrown; [commit] blocks until it knows:
 * - [CommitOutcome.Saved]: the file on disk is [bytes]; `newSha` is its sha256, and `backup`
 *   the path of the copy of the previous file (null only when there was no previous file).
 * - [CommitOutcome.Conflict]: the file's sha256 was not [expectedSha]. Nothing was backed up
 *   and nothing was written.
 * - [CommitOutcome.Failed]: anything else, with a one-line `reason`. `written` is false when
 *   the rule file is certainly unchanged, and true when it may have changed (the rename
 *   happened but a later step failed); the caller then re-reads before trusting any state.
 *
 * **Guarantees** on every write, in this order (AGENTS.md): the SHA check; a backup of the
 * current file in `/data/adb/storage_isolation_rule_manager/backups/` with `sirm.sh`'s name
 * scheme and pruning, **before** anything is written; a temp file in the rule file's own
 * directory; owner `root:root`, mode 600 and the original SELinux label on the temp file; then
 * one rename over the rule file. A failure before the rename leaves the file as it was.
 */
interface RuleWriter {
    fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): CommitOutcome
}

/**
 * [RuleWriter] over the verified bundled `sirm.sh`: `sh sirm.sh commit <sha> <n>` with [bytes]
 * on stdin (sirm-contract §4), read with [CommitOutcome.from].
 */
internal class SirmRuleWriter(
    /** The verified bundled script's path; throws [IOException] when it can't be installed. */
    private val script: () -> String,
    private val sh: String = RootOps.SH,
) : RuleWriter {
    override fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): CommitOutcome {
        val path =
            try {
                script()
            } catch (e: IOException) {
                return CommitOutcome.Failed("bundled sirm.sh unavailable: ${e.message}", written = false)
            }
        val r = ProcessRunner.run(listOf(sh, path, "commit", expectedSha, bytes.size.toString()), bytes, TIMEOUT)
        val outcome = CommitOutcome.from(SirmReply.of(ExecOutput(r.exit, r.stdout, r.stderr)))
        // Killed at the timeout: it may have got as far as the rename.
        val cut = r.exit == ProcessRunner.EXIT_TIMED_OUT && outcome is CommitOutcome.Failed
        return if (cut) CommitOutcome.Failed("sirm.sh commit timed out", written = true) else outcome
    }

    private companion object {
        const val TIMEOUT = 20_000L
    }
}
