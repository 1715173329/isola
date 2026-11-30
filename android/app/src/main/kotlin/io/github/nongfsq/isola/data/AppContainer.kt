package io.github.nongfsq.isola.data

import android.app.Application
import android.os.SystemClock
import io.github.nongfsq.isola.core.snapshot.Snapshot
import io.github.nongfsq.isola.feature.settings.AppRestarter
import io.github.nongfsq.isola.feature.settings.SettingsPrefs
import io.github.nongfsq.isola.root.RootConnection
import io.github.nongfsq.isola.root.RootState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The app's shared objects, built once in [io.github.nongfsq.isola.IsolaApplication].
 * Screens get what they need from here; NA3's view models take the same three:
 * [rules], [packages] and [root].
 *
 * Startup (ADR-0001 data flow 1–3): the snapshot loads off the main thread and fills the
 * first frame ([primed]); PackageManager loads and the root service binds in parallel;
 * then the live read replaces the cached state.
 */
class AppContainer(
    private val app: Application,
    private val scope: CoroutineScope = MainScope(),
) {
    val root = RootConnection(app, scope)
    val packages = PackageSource(app.packageManager, LabelCache(app.filesDir))

    /** S7's own settings (NA3.d); "Show system apps" is S1's filter preference. */
    val settings = SettingsPrefs(app)
    private val restarter =
        AppRestarter(
            enabled = { withContext(Dispatchers.IO) { settings.restartApps } },
            apps = { packages.apps.value.orEmpty() },
            gateway = root,
            scope = scope,
            keep = setOf(app.packageName),
        )
    val rules = RulesController(root, scope, SystemClock::elapsedRealtime, onApplied = restarter)
    val icons = IconLoader(app.packageManager, app.cacheDir, packages)
    private val snapshots = SnapshotStore(app.filesDir)

    /** The page a new-app notification asked for (F4). */
    val requests = OpenRequests()

    /** Completes when the snapshot (if any) is showing; the splash screen waits for it. */
    val primed = CompletableDeferred<Unit>()

    fun start() {
        root.start()
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) { snapshots.load() }
            if (snapshot != null) {
                rules.showCached(snapshot.rules, snapshot.rulesSha, snapshot.backend)
                packages.seed(snapshot.apps)
            }
            primed.complete(Unit)
            launch { packages.load() }
            rules.refresh()
        }
        keepSnapshot()
        // A slow grant (the root manager's prompt) can outlast the first read; read again once root is up.
        scope.launch {
            root.state.collect {
                if (it == RootState.Ready &&
                    rules.state.value.phase is RulesPhase.NoRoot
                ) {
                    rules.refresh()
                }
            }
        }
    }

    /** The app came back to the foreground: read again (skipped while a change applies). */
    fun onForeground() {
        if (!primed.isCompleted) return
        rules.refresh()
        scope.launch { packages.load() }
    }

    /** **Check again** on S8 / S8b. The returned job ends when the new read has answered. */
    fun checkAgain(): Job =
        scope.launch {
            root.retry()
            rules.refresh()?.join()
        }

    /** Writes the snapshot a moment after the live state settles, off the main thread. */
    private fun keepSnapshot() {
        scope.launch {
            combine(rules.state, packages.apps, ::Pair).collectLatest { (s, apps) ->
                if (!s.live || apps == null) return@collectLatest
                val disk = s.disk ?: return@collectLatest
                val sha = s.diskSha ?: return@collectLatest
                delay(SNAPSHOT_DELAY_MILLIS)
                val snapshot = Snapshot(System.currentTimeMillis(), disk.toBytes(), sha, s.backendKind, apps)
                withContext(Dispatchers.IO) { snapshots.save(snapshot) }
            }
        }
    }

    private companion object {
        const val SNAPSHOT_DELAY_MILLIS = 1_000L
    }
}
