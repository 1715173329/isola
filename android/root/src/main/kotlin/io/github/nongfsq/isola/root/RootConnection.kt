package io.github.nongfsq.isola.root

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import com.topjohnwu.superuser.NoShellException
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import io.github.nongfsq.isola.core.backup.BackupList
import io.github.nongfsq.isola.core.root.DirListing
import io.github.nongfsq.isola.core.root.EngineCommand
import io.github.nongfsq.isola.core.root.ExecOutput
import io.github.nongfsq.isola.core.root.ManageMode
import io.github.nongfsq.isola.core.root.RootGateway
import io.github.nongfsq.isola.core.root.RootRead
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.root.ServerGateway
import io.github.nongfsq.isola.core.root.SettingsGateway
import io.github.nongfsq.isola.core.sirm.CommitOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/** Where the root service is. [Unavailable] maps to S8b ("Root access needed"). */
sealed interface RootState {
    data object Connecting : RootState

    data object Ready : RootState

    data class Unavailable(
        val reason: RootUnavailableException.Reason,
        val message: String,
    ) : RootState
}

/**
 * The app side of the root boundary: binds [IsolaRootService] and turns [IIsolaRoot]
 * calls into suspend calls on [Dispatchers.IO] ([RootGateway]).
 *
 * [start] is called once from `Application.onCreate`; it never blocks the caller, so the
 * list renders from PackageManager and the snapshot while root starts (ADR-0001). Calls
 * made before the service is ready wait for it, and fail with [RootUnavailableException]
 * when root is denied or the service doesn't come up.
 */
@Suppress("TooManyFunctions") // One Binder client: one small function per AIDL call, plus binding.
class RootConnection(
    private val context: Context,
    private val scope: CoroutineScope,
) : RootGateway,
    ServerGateway,
    SettingsGateway {
    private val mutableState = MutableStateFlow<RootState>(RootState.Connecting)
    val state: StateFlow<RootState> = mutableState.asStateFlow()

    @Volatile private var service: IIsolaRoot? = null

    private val started = AtomicBoolean(false)

    /** Starts root in the background, once. After a failure only [retry] starts it again. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        mutableState.value = RootState.Connecting
        scope.launch(Dispatchers.IO) { connect() }
    }

    /** "Check again" on S8b: drops a cached non-root shell and asks the root manager again. */
    fun retry() {
        if (mutableState.value !is RootState.Unavailable) return
        Shell.getCachedShell()?.takeIf { !it.isRoot }?.close()
        started.set(false)
        start()
    }

    private suspend fun connect() {
        // Blocks until the root manager answers; libsu caches the shell for later calls.
        val root =
            try {
                Shell.getShell().isRoot
            } catch (_: NoShellException) {
                false
            }
        if (!root) {
            mutableState.value = RootState.Unavailable(RootUnavailableException.Reason.DENIED, "root was denied")
            return
        }
        val conn =
            object : ServiceConnection {
                override fun onServiceConnected(
                    name: ComponentName,
                    binder: IBinder,
                ) {
                    val bound = IIsolaRoot.Stub.asInterface(binder)
                    service = bound
                    mutableState.value = RootState.Ready
                }

                override fun onServiceDisconnected(name: ComponentName) {
                    // The root process died. libsu restarts it on the next bind.
                    service = null
                    started.set(false)
                    start()
                }
            }
        withContext(Dispatchers.Main) { RootService.bind(Intent(context, IsolaRootService::class.java), conn) }
        val ready = withTimeoutOrNull(CONNECT_TIMEOUT) { mutableState.first { it !is RootState.Connecting } }
        if (ready == null) {
            val message = "the root service did not start in ${CONNECT_TIMEOUT / MILLIS} s"
            mutableState.value = RootState.Unavailable(RootUnavailableException.Reason.FAILED, message)
        }
    }

    /**
     * Waits for the service, then runs [block] on it; see the class comment for the failures.
     * Each call's time, in this process and in the root process, goes to logcat under
     * [TIMING_TAG] (the AVD sitting measures the read target from it).
     */
    private suspend fun <T> call(
        name: String,
        rootMicros: (T) -> Long,
        block: (IIsolaRoot) -> T,
    ): T =
        withContext(Dispatchers.IO) {
            start()
            val settled = withTimeoutOrNull(CONNECT_TIMEOUT) { state.first { it !is RootState.Connecting } }
            if (settled is RootState.Unavailable) throw RootUnavailableException(settled.reason, settled.message)
            val bound =
                service.takeIf { settled == RootState.Ready }
                    ?: throw RootUnavailableException(
                        RootUnavailableException.Reason.FAILED,
                        "the root service is not connected",
                    )
            val started = System.nanoTime()
            try {
                block(bound).also { logTiming(name, (System.nanoTime() - started) / NANOS_PER_MICRO, rootMicros(it)) }
            } catch (e: RemoteException) {
                // The service died mid-call. Whatever it was doing, the caller re-reads before trusting state.
                throw RootUnavailableException(RootUnavailableException.Reason.FAILED, "the root service died", e)
            }
        }

    private fun logTiming(
        name: String,
        appMicros: Long,
        rootMicros: Long,
    ) {
        Log.d(TIMING_TAG, "$name app_us=$appMicros root_us=$rootMicros")
    }

    override suspend fun readState(): RootRead = call("readState", { it.micros }) { it.readState().toRead() }

    override suspend fun engine(command: EngineCommand): ExecOutput =
        call("engine.${command.wire}", { it.micros }) { it.engine(command.wire).toOutput() }

    override suspend fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): CommitOutcome = call("commit", { it.micros }) { it.commit(expectedSha, bytes) }.toOutcome()

    override suspend fun reload(expectedRules: Int): ExecOutput =
        call("reload", { it.micros }) { it.reload(expectedRules).toOutput() }

    override suspend fun legacy(): ExecOutput = call("legacy", { it.micros }) { it.legacy().toOutput() }

    override suspend fun backups(): BackupList = call("backups", { it.micros }) { it.backups() }.toList()

    override suspend fun restore(
        path: String,
        expectedSha: String,
    ): CommitOutcome = call("restore", { it.micros }) { it.restore(path, expectedSha) }.toOutcome()

    override suspend fun mounts(pkgs: List<String>): ExecOutput =
        call("mounts", { it.micros }) { it.mounts(pkgs.toTypedArray()).toOutput() }

    override suspend fun diagnostics(): String = call("diagnostics", { 0L }) { it.diagnostics() }

    override suspend fun listDirs(
        path: String,
        depth: Int,
    ): DirListing = call("listDirs", { it.micros }) { it.listDirs(path, depth) }.toListing()

    override suspend fun manageStorageOps(packages: List<String>): Map<String, ManageMode> =
        call("manageStorageOps", { it.micros }) { it.manageStorageOps(packages.toTypedArray()) }.toModes()

    override suspend fun setNotify(on: Boolean): ExecOutput =
        call("setNotify", { it.micros }) { it.setNotify(on).toOutput() }

    override suspend fun forceStop(pkgs: List<String>): ExecOutput =
        call("forceStop", { it.micros }) { it.forceStop(pkgs.toTypedArray()).toOutput() }

    companion object {
        /** Logcat tag of the per-call timings: `<call> app_us=<n> root_us=<n>`. */
        const val TIMING_TAG: String = "IsolaTiming"

        private const val CONNECT_TIMEOUT = 20_000L
        private const val NANOS_PER_MICRO = 1_000L
        private const val MILLIS = 1_000L
        private const val SHELL_TIMEOUT_SECONDS = 20L

        init {
            // Before the first shell: a root shell in the global mount namespace, as probe P1 used.
            Shell.enableVerboseLogging = false
            Shell.setDefaultBuilder(
                Shell.Builder
                    .create()
                    .setFlags(Shell.FLAG_MOUNT_MASTER)
                    .setTimeout(SHELL_TIMEOUT_SECONDS),
            )
        }
    }
}
