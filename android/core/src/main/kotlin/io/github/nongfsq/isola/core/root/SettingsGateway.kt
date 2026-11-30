package io.github.nongfsq.isola.core.root

/**
 * The root calls of S7's settings (NA3.d), next to [RootGateway] and [ServerGateway]; same
 * rules: suspend calls off the main thread, [RootUnavailableException] when the root process
 * can't be reached, anything it ran comes back as a value.
 */
public interface SettingsGateway {
    /**
     * `sirm.sh notify on|off`: the module's "Ask about new apps" setting. The reply has
     * `NOTIFY=1|0` and `WATCH_PID=`, as `sirm.sh status` reports them.
     */
    public suspend fun setNotify(on: Boolean): ExecOutput

    /**
     * `sirm.sh force-stop <pkg>...`: `am force-stop --user 0` for each package, so its next
     * launch picks up the new mounts. `STOPPED=<pkg>` for each one stopped, `SKIP=<pkg>` for a
     * name that is not a package name.
     */
    public suspend fun forceStop(pkgs: List<String>): ExecOutput
}

/** `NOTIFY=` of a `sirm.sh status` or `sirm.sh notify` reply: true, false, or null when absent. */
public fun notifySetting(stdout: String): Boolean? =
    stdout
        .lineSequence()
        .lastOrNull { it.startsWith("NOTIFY=") }
        ?.removePrefix("NOTIFY=")
        ?.trim()
        ?.let { it == "1" }
