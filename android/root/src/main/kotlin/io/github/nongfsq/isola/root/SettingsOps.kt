package io.github.nongfsq.isola.root

import java.io.File
import java.io.IOException

/**
 * The version 2 calls of NA3.d: S7's "Ask about new apps" setting and the force-stop behind
 * "Restart apps after a change", both through the bundled, verified `sirm.sh` (its `notify`
 * and `force-stop` commands). Neither touches the rule file. Arguments are checked here, so a
 * bad name reaches no program.
 */
internal class SettingsOps(
    /** The verified bundled script's path; throws [IOException] when it can't be installed. */
    private val script: () -> String,
    private val sh: String = RootOps.SH,
    /** Isola's module, whose `service.sh` starts the new-app watcher at boot. */
    private val moduleDir: File = File(MODULE_DIR),
) {
    /**
     * `sirm.sh notify on|off`: turning it on also starts the new-app watcher. While the module
     * is active, its own script runs it, so the watcher is the one `service.sh` starts at boot
     * and the app's copy can be replaced under it (NA4.a); otherwise the bundled copy.
     */
    fun setNotify(on: Boolean): ExecResult =
        sirm(listOf("notify", if (on) "on" else "off"), SETTING_TIMEOUT, moduleScript())

    private fun moduleScript(): String? =
        File(moduleDir, "bin/sirm.sh")
            .takeIf { it.isFile && !File(moduleDir, "disable").exists() && !File(moduleDir, "remove").exists() }
            ?.path

    /**
     * `sirm.sh force-stop`, user 0, each package once. Names that aren't `[A-Za-z0-9._]+` get
     * `SKIP=` here and never reach the script; with none left, nothing runs.
     */
    fun forceStop(pkgs: List<String>): ExecResult {
        val valid = pkgs.filter { PACKAGE.matches(it) }.distinct()
        val skipped = pkgs.filterNot { PACKAGE.matches(it) }.joinToString("") { "SKIP=$it\n" }.toByteArray()
        if (valid.isEmpty()) {
            return ExecResult().apply {
                exit = 0
                stdout = skipped
                stderr = ByteArray(0)
            }
        }
        return sirm(listOf("force-stop") + valid, FORCE_STOP_TIMEOUT).apply { stdout = skipped + stdout }
    }

    private fun sirm(
        args: List<String>,
        timeoutMillis: Long,
        preferred: String? = null,
    ): ExecResult {
        val path =
            try {
                preferred ?: script()
            } catch (e: IOException) {
                return ExecResult().apply {
                    exit = ProcessRunner.EXIT_NOT_STARTED
                    stdout = "ERROR=bundled sirm.sh unavailable: ${e.message}\n".toByteArray()
                    stderr = ByteArray(0)
                }
            }
        return ProcessRunner.run(listOf(sh, path) + args, timeoutMillis = timeoutMillis)
    }

    private companion object {
        const val MODULE_DIR = "/data/adb/modules/storage_isolation_rule_manager"
        val PACKAGE = Regex("[A-Za-z0-9._]+")

        /** `notify on` waits 1 s for the watcher to start. */
        const val SETTING_TIMEOUT = 20_000L

        /** `am force-stop` takes well under a second per package. */
        const val FORCE_STOP_TIMEOUT = 60_000L
    }
}
