package io.github.nongfsq.isola.root

import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.ByteArrayOutputStream
import java.io.IOException

/** One request over isolad's control socket (CONTROL-API §1). */
internal fun interface EngineSocket {
    /** The daemon's whole reply, or null when it could not be asked (no socket, refused, I/O error, timeout). */
    fun request(command: String): ByteArray?
}

/**
 * The daemon's Unix socket, `/data/adb/isola-engine/isolad.sock`: one request line, then the
 * reply until the daemon closes. No process is started, which is what keeps a read under 5 ms.
 */
internal class LocalEngineSocket(
    private val path: String = PATH,
) : EngineSocket {
    override fun request(command: String): ByteArray? =
        try {
            LocalSocket().use { socket ->
                socket.connect(LocalSocketAddress(path, LocalSocketAddress.Namespace.FILESYSTEM))
                socket.soTimeout = READ_TIMEOUT_MILLIS
                socket.outputStream.write("$command\n".toByteArray())
                socket.outputStream.flush()
                readCapped(socket)
            }
        } catch (_: IOException) {
            null
        }

    private fun readCapped(socket: LocalSocket): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(BUFFER)
        val input = socket.inputStream
        while (true) {
            val n = input.read(buf)
            if (n < 0) return out.toByteArray()
            out.write(buf, 0, n)
            if (out.size() > MAX_REPLY) return null
        }
    }

    companion object {
        const val PATH: String = "/data/adb/isola-engine/isolad.sock"
        private const val READ_TIMEOUT_MILLIS = 2_000
        private const val BUFFER = 16 * 1024
        private const val MAX_REPLY = 8 * 1024 * 1024
    }
}

/**
 * `isolad <command>`, the read-only ones. `status` and `rules` go to the [socket] first; any
 * reply but a complete `isolad … end` one (an `error` record, no daemon, a cut reply) falls
 * back to the CLI, the supported interface, so its exit code and error record are what the
 * app sees on every failure. `version` always runs the CLI: it works without the daemon.
 */
internal class EngineClient(
    private val isolad: String,
    private val socket: EngineSocket?,
) {
    fun run(command: String): ExecResult {
        val started = System.nanoTime()
        if (command in SOCKET_COMMANDS) {
            val reply = socket?.request(command)
            if (reply != null && complete(reply)) {
                return ExecResult().apply {
                    exit = 0
                    stdout = reply
                    stderr = ByteArray(0)
                    micros = (System.nanoTime() - started) / NANOS_PER_MICRO
                }
            }
        }
        return ProcessRunner.run(listOf(isolad, command), timeoutMillis = TIMEOUT)
    }

    companion object {
        private val SOCKET_COMMANDS = setOf("status", "rules")
        private const val TIMEOUT = 15_000L
        private const val NANOS_PER_MICRO = 1_000L

        /** Starts with an `isolad` record and has an `end` line (CONTROL-API §2). */
        fun complete(reply: ByteArray): Boolean {
            val lines = reply.toString(Charsets.UTF_8).split('\n').map { it.removeSuffix("\r") }
            return lines.first().startsWith("isolad ") && "end" in lines
        }
    }
}
