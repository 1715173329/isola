package io.github.nongfsq.isola.root

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import com.topjohnwu.superuser.NoShellException
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import io.github.nongfsq.isola.core.root.EngineCommand
import io.github.nongfsq.isola.core.root.ExecOutput
import io.github.nongfsq.isola.core.root.RootGateway
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.root.RulesRead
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
class RootConnection(
    private val context: Context,
    private val scope: CoroutineScope,
) : RootGateway {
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

    /** Waits for the service, then runs [block] on it; see the class comment for the failures. */
    private suspend fun <T> call(block: (IIsolaRoot) -> T): T =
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
            try {
                block(bound)
            } catch (e: RemoteException) {
                // The service died mid-call. Whatever it was doing, the caller re-reads before trusting state.
                throw RootUnavailableException(RootUnavailableException.Reason.FAILED, "the root service died", e)
            }
        }

    override suspend fun readRules(): RulesRead =
        call { root ->
            val blob = root.readRules()
            if (!blob.exists) {
                RulesRead.MISSING
            } else {
                RulesRead(true, blob.bytes ?: ByteArray(0), blob.sha256 ?: RulesRead.NO_FILE_SHA, blob.error)
            }
        }

    override suspend fun backend(): ExecOutput = call { it.backend().toOutput() }

    override suspend fun engine(command: EngineCommand): ExecOutput = call { it.engine(command.wire).toOutput() }

    override suspend fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): ExecOutput = call { it.commit(expectedSha, bytes).toOutput() }

    override suspend fun reload(expectedRules: Int): ExecOutput = call { it.reload(expectedRules).toOutput() }

    private fun ExecResult.toOutput(): ExecOutput =
        ExecOutput(exit, stdout ?: ByteArray(0), stderr ?: ByteArray(0), micros)

    companion object {
        private const val CONNECT_TIMEOUT = 20_000L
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

private fun ExecResult.toOutput(): ExecOutput = ExecOutput(exit, stdout ?: ByteArray(0), stderr ?: ByteArray(0), micros)
