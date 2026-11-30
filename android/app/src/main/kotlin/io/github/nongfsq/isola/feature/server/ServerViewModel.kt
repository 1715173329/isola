package io.github.nongfsq.isola.feature.server

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.core.backup.Backups
import io.github.nongfsq.isola.core.engine.EngineReply
import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.root.EngineCommand
import io.github.nongfsq.isola.core.root.ExecOutput
import io.github.nongfsq.isola.core.root.RootGateway
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.root.ServerGateway
import io.github.nongfsq.isola.core.root.SettingsGateway
import io.github.nongfsq.isola.core.root.notifySetting
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.core.sirm.EngineView
import io.github.nongfsq.isola.core.sirm.ServerFactsBuilder
import io.github.nongfsq.isola.core.sirm.SirmReply
import io.github.nongfsq.isola.data.ApplyStatus
import io.github.nongfsq.isola.data.PackageSource
import io.github.nongfsq.isola.data.RulesController
import io.github.nongfsq.isola.data.RulesState
import io.github.nongfsq.isola.feature.backup.BackupsUi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * S7's data: the [RulesController] state, plus what only the sheet asks for when it opens:
 * `legacy` (Storage Isolation) or `isolad rules` (engine), the backups, and diagnostics.
 * Every write goes through [RulesController] (restart, [restore]), so the pill and the one
 * write in flight stay shared with the rest of the app.
 */
class ServerViewModel(
    private val app: Application,
    private val rules: RulesController,
    private val packages: PackageSource,
    private val root: RootGateway,
    private val server: ServerGateway,
    private val settings: SettingsGateway,
) : ViewModel() {
    private data class Extra(
        val legacy: SirmReply? = null,
        val engineRules: EngineSnapshot? = null,
        val backups: BackupsUi = BackupsUi.Loading,
        val copied: String? = null,
        val collecting: Boolean = false,
        /** The module's notify setting (`NOTIFY=` of `sirm.sh status`); null until read. */
        val notify: Boolean? = null,
        val notifyBusy: Boolean = false,
    )

    private val extra = MutableStateFlow(Extra())
    private var loading: Job? = null

    val ui: StateFlow<ServerUi> =
        combine(rules.state, extra) { s, e -> build(s, e) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, build(rules.state.value, extra.value))

    /** The sheet opened (or a write ended): ask the backend and the backups again. */
    fun load() {
        loading?.cancel()
        loading =
            viewModelScope.launch {
                val s = rules.state.value
                try {
                    if (s.engineBackend) {
                        val out = root.engine(EngineCommand.RULES)
                        val reply = EngineReply.parse(out.exit, out.stdoutText, out.stderrText) as? EngineReply.Ok
                        extra.update { it.copy(engineRules = reply?.let(EngineSnapshot::from)) }
                    }
                    // `sirm.sh status` has NOTIFY= on both backends (NA3.d); the status card uses the rest.
                    val legacy = server.legacy()
                    extra.update {
                        it.copy(
                            legacy = if (s.engineBackend) null else SirmReply.of(legacy),
                            notify = if (it.notifyBusy) it.notify else notifySetting(legacy.stdoutText),
                        )
                    }
                    val list = server.backups()
                    val apps = packages.apps.value.orEmpty()
                    val rows = Backups.rows(list, rules.state.value.disk) { AppList.ruleLabel(it, apps) }
                    extra.update { it.copy(backups = BackupsUi.Rows(rows)) }
                } catch (_: RootUnavailableException) {
                    extra.update { it.copy(backups = BackupsUi.Rows(emptyList())) }
                }
            }
    }

    /** "Ask about new apps" (NA3.d): `sirm.sh notify on|off`; the switch shows the reply's `NOTIFY=`. */
    fun setNotify(on: Boolean) {
        if (extra.value.notifyBusy) return
        val was = extra.value.notify
        extra.update { it.copy(notify = on, notifyBusy = true) }
        viewModelScope.launch {
            val next =
                try {
                    val out = settings.setNotify(on)
                    notifySetting(out.stdoutText).also {
                        if (it == null) rules.notice(app.getString(R.string.msg_notify_failed, failure(out)))
                    } ?: was
                } catch (e: RootUnavailableException) {
                    rules.notice(app.getString(R.string.msg_notify_failed, e.message.orEmpty()))
                    was
                }
            extra.update { it.copy(notify = next, notifyBusy = false) }
        }
    }

    /** The sheet closed: the copied text is not kept for next time. */
    fun closed() {
        extra.update { it.copy(copied = null) }
    }

    /** **Restart server**, **Start server**, **Reload rules** or **Start engine**. */
    fun runAction() {
        val engine = rules.state.value.engineBackend
        val job = rules.restartBackend()
        if (job == null) {
            rules.notice(app.getString(R.string.msg_busy))
            return
        }
        viewModelScope.launch {
            job.join()
            if (rules.state.value.apply == ApplyStatus.Applied) {
                rules.notice(app.getString(if (engine) R.string.msg_rules_reloaded else R.string.msg_server_restarted))
            }
            load()
        }
    }

    /** **Restore** on a backup row: no question asked; the snackbar offers Undo (addendum F4). */
    fun restore(path: String) {
        val job =
            rules.write(
                failText = { app.getString(R.string.msg_restore_failed, it) },
                onSaved = { saved ->
                    rules.notice(
                        app.getString(R.string.msg_restored),
                        app.getString(R.string.action_undo),
                    ) { saved.backup?.let(::undoRestore) }
                },
            ) { sha -> server.restore(path, sha) }
        afterWrite(job)
    }

    /** Undo of a restore: restores the backup the restore made of the rules it replaced. */
    private fun undoRestore(backup: String) {
        val job =
            rules.write(
                failText = { app.getString(R.string.msg_restore_failed, it) },
                onSaved = { rules.notice(app.getString(R.string.msg_undone)) },
            ) { sha -> server.restore(backup, sha) }
        afterWrite(job)
    }

    private fun afterWrite(job: Job?) {
        if (job == null) {
            rules.notice(app.getString(R.string.msg_busy))
            return
        }
        viewModelScope.launch {
            job.join()
            load()
        }
    }

    /**
     * **Copy diagnostics** (N7): the app's header line, then the root process's report, onto
     * the clipboard; the sheet then shows exactly that text.
     */
    fun copyDiagnostics() {
        if (extra.value.collecting) return
        extra.update { it.copy(collecting = true) }
        viewModelScope.launch {
            val body =
                try {
                    server.diagnostics()
                } catch (e: RootUnavailableException) {
                    rules.notice(app.getString(R.string.msg_diagnostics_failed, e.message.orEmpty()))
                    null
                }
            if (body != null) {
                val text = header() + "\n" + body
                app
                    .getSystemService(
                        ClipboardManager::class.java,
                    )?.setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, text))
                rules.notice(app.getString(R.string.msg_diagnostics_copied))
                extra.update { it.copy(copied = text) }
            }
            extra.update { it.copy(collecting = false) }
        }
    }

    private fun header(): String {
        val info = app.packageManager.getPackageInfo(app.packageName, 0)
        return app.getString(
            R.string.diagnostics_header,
            info.versionName.orEmpty(),
            info.longVersionCode.toInt(),
            Build.VERSION.RELEASE,
            Build.VERSION.SDK_INT,
        )
    }

    private fun build(
        s: RulesState,
        e: Extra,
    ): ServerUi {
        val backend = s.backend
        val failure = (s.apply as? ApplyStatus.NotApplied)?.reason
        val facts =
            when {
                backend == null -> {
                    null
                }

                backend.kind == BackendKind.ENGINE -> {
                    ServerFactsBuilder.engine(backend, EngineView(s.engine, e.engineRules), s.disk, failure)
                }

                else -> {
                    ServerFactsBuilder.storageIsolation(backend, e.legacy, s.disk, failure)
                }
            }
        return ServerUi(
            engine = s.engineBackend,
            pill = s.pill,
            facts = facts,
            applying = s.apply == ApplyStatus.Applying || rules.applying,
            backups = e.backups,
            copied = e.copied,
            collecting = e.collecting,
            notify = e.notify,
            notifyBusy = e.notifyBusy,
        )
    }

    private companion object {
        const val CLIP_LABEL = "Isola diagnostics"
    }
}

/** Why a `sirm.sh` call gave no answer: its `ERROR=`, else stderr, else the exit code. */
private fun failure(out: ExecOutput): String =
    SirmReply.of(out).error ?: out.stderrText.trim().ifEmpty { "exit ${out.exit}" }
