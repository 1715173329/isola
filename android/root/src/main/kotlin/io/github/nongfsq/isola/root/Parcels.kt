package io.github.nongfsq.isola.root

import io.github.nongfsq.isola.core.root.BackendProbe
import io.github.nongfsq.isola.core.root.DirEntry
import io.github.nongfsq.isola.core.root.DirListing
import io.github.nongfsq.isola.core.root.ExecOutput
import io.github.nongfsq.isola.core.root.ManageMode
import io.github.nongfsq.isola.core.root.RootRead
import io.github.nongfsq.isola.core.root.RulesRead
import io.github.nongfsq.isola.core.sirm.CommitOutcome

// The AIDL parcelables to and from :core's types, on both sides of the Binder.

internal fun ExecResult.toOutput(): ExecOutput =
    ExecOutput(exit, stdout ?: ByteArray(0), stderr ?: ByteArray(0), micros)

internal fun CommitOutcome.toResult(elapsedMicros: Long): CommitResult =
    CommitResult().also { r ->
        r.micros = elapsedMicros
        when (this) {
            is CommitOutcome.Saved -> {
                r.outcome = CommitResult.SAVED
                r.newSha = newSha
                r.backup = backup
            }

            CommitOutcome.Conflict -> {
                r.outcome = CommitResult.CONFLICT
            }

            is CommitOutcome.Failed -> {
                r.outcome = CommitResult.FAILED
                r.reason = reason
                r.written = written
            }
        }
    }

internal fun CommitResult.toOutcome(): CommitOutcome =
    when (outcome) {
        CommitResult.SAVED -> {
            newSha?.let { CommitOutcome.Saved(it, backup) }
                ?: CommitOutcome.Failed("no new sha", true)
        }

        CommitResult.CONFLICT -> {
            CommitOutcome.Conflict
        }

        else -> {
            CommitOutcome.Failed(reason ?: "the write failed", written)
        }
    }

internal fun StateBlob.toRead(): RootRead {
    val r = rules
    val read =
        if (r == null || !r.exists) {
            RulesRead.MISSING
        } else {
            RulesRead(true, r.bytes ?: ByteArray(0), r.sha256 ?: RulesRead.NO_FILE_SHA, r.error)
        }
    val probe =
        BackendProbe(
            isoladExecutable,
            engineDisableFile,
            engineRemoveFile,
            engineStatus?.toOutput(),
            engineVersion?.toOutput(),
            serverPid.takeIf { it > 0 },
            serverVersion,
            daemonPid.takeIf { it > 0 },
        )
    return RootRead(read, probe, micros)
}

internal fun DirsResult.toListing(): DirListing =
    when (status) {
        DirsResult.OK -> {
            val names = paths ?: emptyArray()
            val kids = children ?: BooleanArray(0)
            DirListing.Ok(names.mapIndexed { i, p -> DirEntry(p, kids.getOrElse(i) { false }) })
        }

        DirsResult.MISSING -> {
            DirListing.Missing
        }

        else -> {
            DirListing.Refused(reason ?: "refused")
        }
    }

internal fun AppOpsResult.toModes(): Map<String, ManageMode> {
    val names = packages ?: emptyArray()
    val words = modes ?: emptyArray()
    return names.indices.associate { names[it] to ManageMode.of(words.getOrNull(it)) }
}
