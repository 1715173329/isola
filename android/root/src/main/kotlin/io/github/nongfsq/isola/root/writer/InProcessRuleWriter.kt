package io.github.nongfsq.isola.root.writer

import io.github.nongfsq.isola.core.root.ExecOutput
import io.github.nongfsq.isola.core.sirm.CommitOutcome
import io.github.nongfsq.isola.core.sirm.SirmReply
import io.github.nongfsq.isola.core.writer.KotlinRuleWriter
import io.github.nongfsq.isola.core.writer.RulePaths
import io.github.nongfsq.isola.core.writer.WriteReply
import io.github.nongfsq.isola.core.writer.WriterFs
import io.github.nongfsq.isola.root.RuleWriter

/**
 * The Kotlin [RuleWriter] (ADR-0002 Amendment 1): [KotlinRuleWriter] in the root process, over
 * `android.system.Os`. It passed the differential test against `sirm.sh commit` on the AVD
 * (docs/evidence/na2w-writer-diff-2026-11-29.md), which stays in the suite (tests/kwriter/).
 *
 * The writer prints `sirm.sh commit`'s reply, so this class reads it with the same
 * [CommitOutcome.from] that `SirmRuleWriter` uses: the two can't map an outcome differently.
 */
internal class InProcessRuleWriter(
    private val writer: KotlinRuleWriter = KotlinRuleWriter(OsWriterFs(), RulePaths()),
) : RuleWriter {
    internal constructor(fs: WriterFs, paths: RulePaths) : this(KotlinRuleWriter(fs, paths))

    override fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): CommitOutcome =
        try {
            outcome(writer.commit(expectedSha, bytes))
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            // The contract says never throw. The failed step is unknown, so the file may
            // have changed: the caller re-reads.
            CommitOutcome.Failed("kotlin writer: ${e.javaClass.simpleName}: ${e.message}", written = true)
        }

    internal companion object {
        fun outcome(reply: WriteReply): CommitOutcome =
            CommitOutcome.from(SirmReply.of(ExecOutput(reply.exit, reply.stdout.toByteArray(), ByteArray(0))))
    }
}
