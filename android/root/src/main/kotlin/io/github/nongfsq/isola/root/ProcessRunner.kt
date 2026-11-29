package io.github.nongfsq.isola.root

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * Runs one program in the root process with ProcessBuilder (no shell, so no quoting).
 * Root side only. stdin, stdout and stderr each get their own thread, so a program that
 * writes before it has read all of stdin can't deadlock the call.
 */
internal object ProcessRunner {
    /** Exit code for a program that could not start (as a shell reports "not found"). */
    const val EXIT_NOT_STARTED = 127

    /** Exit code for a program killed at its timeout (as `timeout(1)` reports). */
    const val EXIT_TIMED_OUT = 124

    private const val DRAIN_MILLIS = 2_000L
    private const val NANOS_PER_MICRO = 1_000L
    private val SYSTEM_PATH = listOf("/system/bin", "/system/xbin", "/vendor/bin")

    fun run(
        argv: List<String>,
        stdin: ByteArray? = null,
        timeoutMillis: Long,
    ): ExecResult {
        val started = System.nanoTime()
        val process =
            try {
                ProcessBuilder(argv).also { withSystemPath(it.environment()) }.start()
            } catch (e: IOException) {
                return result(EXIT_NOT_STARTED, ByteArray(0), "${argv.first()}: ${e.message}".toByteArray(), started)
            }
        val out = Drain(process.inputStream)
        val err = Drain(process.errorStream)
        val feeder = Thread({ feed(process, stdin) }, "isola-root-stdin").apply { start() }
        val finished = process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
        if (!finished) process.destroyForcibly()
        feeder.join(DRAIN_MILLIS)
        val stdout = out.finish()
        val stderr = err.finish()
        val exit = if (finished) process.exitValue() else EXIT_TIMED_OUT
        return result(exit, stdout, stderr, started)
    }

    private fun feed(
        process: Process,
        stdin: ByteArray?,
    ) {
        try {
            process.outputStream.use { if (stdin != null) it.write(stdin) }
        } catch (_: IOException) {
            // The program closed stdin early (or never reads it); its own reply says what happened.
        }
    }

    private fun withSystemPath(env: MutableMap<String, String>) {
        val path = env["PATH"].orEmpty().split(':').filter { it.isNotEmpty() }
        env["PATH"] = (path + SYSTEM_PATH.filter { it !in path }).joinToString(":")
    }

    private fun result(
        exit: Int,
        stdout: ByteArray,
        stderr: ByteArray,
        started: Long,
    ): ExecResult =
        ExecResult().apply {
            this.exit = exit
            this.stdout = stdout
            this.stderr = stderr
            this.micros = (System.nanoTime() - started) / NANOS_PER_MICRO
        }

    /** Reads one stream to its end on its own thread. */
    private class Drain(
        private val stream: InputStream,
    ) {
        private val bytes = ByteArrayOutputStream()
        private val thread = Thread({ copy() }, "isola-root-drain").apply { start() }

        private fun copy() {
            try {
                stream.use { it.copyTo(bytes) }
            } catch (_: IOException) {
                // The process was killed at its timeout; keep what was read.
            }
        }

        fun finish(): ByteArray {
            thread.join(DRAIN_MILLIS)
            if (thread.isAlive) stream.close()
            // ByteArrayOutputStream is synchronized, so this is safe while a late write lands.
            return bytes.toByteArray()
        }
    }
}
