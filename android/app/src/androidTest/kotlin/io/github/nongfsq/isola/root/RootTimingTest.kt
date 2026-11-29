package io.github.nongfsq.isola.root

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nongfsq.isola.core.root.EngineCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The read target of ADR-0002 Amendment 1 (under 5 ms per read on the AVD), measured through
 * the real root service: `readState` and `engine(rules)`, and NA3.b's `listDirs` (the top of
 * internal storage, and one level down at depth 2) and `manageStorageOps` (this app, and five
 * system packages), each [RUNS] times after [WARM_UP] calls. It logs one summary line per
 * call under [RootConnection.TIMING_TAG] and fails no build on time: the AVD sitting reads
 * the numbers. Without root it is skipped.
 */
@RunWith(AndroidJUnit4::class)
class RootTimingTest {
    @Test
    fun readTimings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            runBlocking {
                val root = RootConnection(context, scope)
                root.start()
                val state = withTimeout(CONNECT_WAIT) { root.state.first { it !is RootState.Connecting } }
                assumeTrue("root is not available: $state", state == RootState.Ready)
                measure("readState") { root.readState().micros }
                measure("engine.rules") { root.engine(EngineCommand.RULES).micros }
                // The app side only gets the typed reply, so these log the round trip twice.
                measure("listDirs.top") { timed { root.listDirs("", 1) } }
                measure("listDirs.depth2") { timed { root.listDirs("", 2) } }
                measure("manageStorageOps.1") { timed { root.manageStorageOps(listOf(context.packageName)) } }
                measure("manageStorageOps.6") { timed { root.manageStorageOps(listOf(context.packageName) + SYSTEM) } }
            }
        } finally {
            scope.cancel()
        }
    }

    private inline fun timed(call: () -> Unit): Long {
        val started = System.nanoTime()
        call()
        return (System.nanoTime() - started) / NANOS_PER_MICRO
    }

    private suspend fun measure(
        name: String,
        call: suspend () -> Long,
    ) {
        repeat(WARM_UP) { call() }
        val app = LongArray(RUNS)
        val root = LongArray(RUNS)
        for (i in 0 until RUNS) {
            val started = System.nanoTime()
            root[i] = call()
            app[i] = (System.nanoTime() - started) / NANOS_PER_MICRO
        }
        app.sort()
        root.sort()
        Log.i(
            RootConnection.TIMING_TAG,
            "summary $name n=$RUNS app_p50_us=${app[RUNS / 2]} app_p95_us=${app[RUNS * P95 / 100]} " +
                "app_max_us=${app.last()} root_p50_us=${root[RUNS / 2]} root_p95_us=${root[RUNS * P95 / 100]}",
        )
    }

    private companion object {
        const val WARM_UP = 5
        const val RUNS = 50
        const val P95 = 95
        const val NANOS_PER_MICRO = 1_000L
        const val CONNECT_WAIT = 30_000L
        val SYSTEM =
            listOf(
                "com.android.settings",
                "com.android.shell",
                "com.android.providers.media.module",
                "com.android.documentsui",
                "com.android.systemui",
            )
    }
}
