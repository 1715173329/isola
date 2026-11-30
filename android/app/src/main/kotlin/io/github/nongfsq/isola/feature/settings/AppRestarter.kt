package io.github.nongfsq.isola.feature.settings

import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.restart.RestartApps
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.root.SettingsGateway
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.sirm.BackendStatus
import io.github.nongfsq.isola.data.AppliedHook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Restart apps after a change" (G7 item 3, 2.1's `restartApps`): after the pump saved an edit,
 * force-stops the installed apps whose rules changed ([RestartApps]), user 0, when [enabled]
 * says the preference is on. Never Isola itself ([keep]) or a root manager. It runs after the
 * pill shows the outcome; a lost root process only means nothing was stopped.
 */
class AppRestarter(
    private val enabled: suspend () -> Boolean,
    private val apps: () -> List<InstalledApp>,
    private val gateway: SettingsGateway,
    private val scope: CoroutineScope,
    private val keep: Set<String> = emptySet(),
) : AppliedHook {
    /** The last force-stop started, for tests. */
    var last: Job? = null
        private set

    override fun applied(
        before: RuleFile,
        after: RuleFile,
        loaded: Boolean,
        backend: BackendStatus?,
    ) {
        if (!RestartApps.applies(loaded, backend)) return
        val installed = apps()
        last =
            scope.launch {
                if (!enabled()) return@launch
                val pkgs =
                    withContext(Dispatchers.Default) {
                        RestartApps.targets(RestartApps.changedNames(before, after), installed, keep)
                    }
                if (pkgs.isEmpty()) return@launch
                try {
                    gateway.forceStop(pkgs)
                } catch (_: RootUnavailableException) {
                    // Nothing was stopped; the apps pick up the rules on their next cold start.
                }
            }
    }
}
