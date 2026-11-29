package io.github.nongfsq.isola.kwriter

import io.github.nongfsq.isola.core.writer.KotlinRuleWriter
import io.github.nongfsq.isola.core.writer.RulePaths
import io.github.nongfsq.isola.root.writer.OsWriterFs
import java.io.File
import kotlin.system.exitProcess

/**
 * The Kotlin writer as a command, run as root through `app_process` by tests/kwriter/diff.sh.
 *
 *   commit <root> <sha> <bytes>          like `SIRM_TEST_ROOT=<root> sh sirm.sh commit <sha> <bytes>`:
 *                                        the file on stdin, the reply on stdout, the same exit code
 *   bench <root> <runs> <fileA> <fileB>  <runs> commits in one process, alternating A and B; one line
 *                                        of microseconds per commit (the first is cold)
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "commit" -> commit(args)
        "bench" -> bench(args)
        else -> {
            System.err.println("usage: commit <root> <sha> <bytes> < file | bench <root> <runs> <fileA> <fileB>")
            exitProcess(2)
        }
    }
}

private fun commit(args: Array<String>) {
    val root = args.getOrElse(1) { "" }
    val sha = args.getOrElse(2) { "" }
    val length = args.getOrElse(3) { "" }
    val bytes = System.`in`.readBytes()
    val reply = KotlinRuleWriter(OsWriterFs(), RulePaths(root)).commit(sha, length, bytes)
    System.out.write(reply.stdout.toByteArray())
    System.out.flush()
    exitProcess(reply.exit)
}

private fun bench(args: Array<String>) {
    val paths = RulePaths(args[1])
    val runs = args[2].toInt()
    val inputs = listOf(File(args[3]).readBytes(), File(args[4]).readBytes())
    val writer = KotlinRuleWriter(OsWriterFs(), paths)
    var sha = KotlinRuleWriter.sha256(File(paths.config).readBytes())
    for (i in 0 until runs) {
        val bytes = inputs[i % 2]
        val t = System.nanoTime()
        val reply = writer.commit(sha, bytes)
        val micros = (System.nanoTime() - t) / NANOS_PER_MICRO
        if (!reply.ok) {
            System.err.println("run $i failed: $reply")
            exitProcess(1)
        }
        sha = reply.newSha!!
        println(micros)
    }
}

private const val NANOS_PER_MICRO = 1000
