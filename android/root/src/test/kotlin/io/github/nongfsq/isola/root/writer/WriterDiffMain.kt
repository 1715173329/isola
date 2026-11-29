package io.github.nongfsq.isola.root.writer

import io.github.nongfsq.isola.core.root.ExecOutput
import io.github.nongfsq.isola.core.sirm.CommitOutcome
import io.github.nongfsq.isola.core.sirm.SirmReply
import io.github.nongfsq.isola.core.writer.KotlinRuleWriter
import io.github.nongfsq.isola.core.writer.RulePaths
import java.io.File
import kotlin.system.exitProcess

/**
 * The shipping Kotlin writer as a command, for the differential test (tests/kwriter/diff.sh),
 * run as root through `app_process` from `:root:kwriterDexJar`. It is a test source, so it
 * never ships, but it calls [InProcessRuleWriter] from `:root`'s own release classes.
 *
 *   commit <root> <sha> <bytes> <outcome file>
 *       like `SIRM_TEST_ROOT=<root> sh sirm.sh commit <sha> <bytes>`: the file on stdin, the
 *       reply on stdout, the same exit code; the [CommitOutcome] goes to <outcome file>
 *   outcome <exit>
 *       a `sirm.sh` reply on stdin, read as `SirmRuleWriter` reads it; prints the outcome
 *   bench <root> <runs> <fileA> <fileB>
 *       <runs> RuleWriter.commit calls in one process, alternating A and B; microseconds
 *       per call, one per line (the first is cold)
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "commit" -> {
            commit(args)
        }

        "outcome" -> {
            println(sirmOutcome(args[1].toInt(), System.`in`.readBytes()))
        }

        "bench" -> {
            bench(args)
        }

        else -> {
            System.err.println("usage: commit <root> <sha> <bytes> <outcome file> | outcome <exit> | bench …")
            exitProcess(2)
        }
    }
}

private fun commit(args: Array<String>) {
    val writer = InProcessRuleWriter(OsWriterFs(), RulePaths(args[1]))
    val (reply, outcome) = writer.commitWithReply(args[2], args[3], System.`in`.readBytes())
    File(args[4]).writeText("$outcome\n")
    if (reply == null) exitProcess(EXIT_THREW)
    System.out.write(reply.stdout.toByteArray())
    System.out.flush()
    exitProcess(reply.exit)
}

private fun sirmOutcome(
    exit: Int,
    stdout: ByteArray,
): CommitOutcome = CommitOutcome.from(SirmReply.of(ExecOutput(exit, stdout, ByteArray(0))))

private fun bench(args: Array<String>) {
    val paths = RulePaths(args[1])
    val runs = args[2].toInt()
    val inputs = listOf(File(args[3]).readBytes(), File(args[4]).readBytes())
    val writer = InProcessRuleWriter(OsWriterFs(), paths)
    var sha = KotlinRuleWriter.sha256(File(paths.config).readBytes())
    for (i in 0 until runs) {
        val t = System.nanoTime()
        val outcome = writer.commit(sha, inputs[i % 2])
        val micros = (System.nanoTime() - t) / NANOS_PER_MICRO
        if (outcome !is CommitOutcome.Saved) {
            System.err.println("run $i failed: $outcome")
            exitProcess(1)
        }
        sha = outcome.newSha
        println(micros)
    }
}

private const val NANOS_PER_MICRO = 1000
private const val EXIT_THREW = 70
