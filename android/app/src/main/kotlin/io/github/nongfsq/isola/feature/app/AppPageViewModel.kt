package io.github.nongfsq.isola.feature.app

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.access.AccessFile
import io.github.nongfsq.isola.core.access.FilterNote
import io.github.nongfsq.isola.core.access.ProviderMode
import io.github.nongfsq.isola.core.access.ProvidersSupport
import io.github.nongfsq.isola.core.access.SystemProviders
import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.apps.StorageKind
import io.github.nongfsq.isola.core.root.ManageMode
import io.github.nongfsq.isola.core.root.RootGateway
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.data.AccessEdits
import io.github.nongfsq.isola.data.ApplyStatus
import io.github.nongfsq.isola.data.Edits
import io.github.nongfsq.isola.data.PackageSource
import io.github.nongfsq.isola.data.RulesController
import io.github.nongfsq.isola.data.RulesPhase
import io.github.nongfsq.isola.data.RulesState
import io.github.nongfsq.isola.feature.folders.FolderText
import io.github.nongfsq.isola.ui.englishResources
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** An A6 warning on S2: one banner each, above the isolation card. */
enum class PageWarning {
    NO_PERMISSION,
    CORE_SYSTEM_APP,
}

/** The isolation card's one status line [G1]. */
sealed interface LiveLine {
    data object Checking : LiveLine

    data object Failed : LiveLine

    data object NextStart : LiveLine

    data class Active(
        val processes: Int,
    ) : LiveLine

    data object Unisolated : LiveLine
}

/** The running processes of a rule's apps and how many of them are isolated (the mount check). */
data class ProcessCount(
    val processes: Int,
    val isolated: Int,
) {
    val line: LiveLine
        get() =
            when {
                processes == 0 -> LiveLine.NextStart
                isolated == processes -> LiveLine.Active(processes)
                else -> LiveLine.Unisolated
            }
}

/**
 * The mount check behind the status line. It comes with NA3.c's `mounts(pkgs)` root call; the
 * control centre passes it in when the two merge. Null means the check failed.
 */
fun interface MountCheck {
    suspend fun check(packages: List<String>): ProcessCount?
}

/** What S2 shows in one frame (addendum G2). */
data class AppPageUi(
    val pkg: String,
    val name: String,
    /** The rule's name for messages and the switch: the app, or every shared-UID member. */
    val ruleLabel: String,
    val installed: Boolean,
    /** The rule file is showing (cached or live); before that the card has no switch state yet. */
    val ready: Boolean = true,
    val isolated: Boolean = false,
    /** The permission label; null when the app isn't installed. */
    val permission: StorageKind? = null,
    val targetSdk: Int = 0,
    val warnings: List<PageWarning> = emptyList(),
    /** Labels of the shared-UID members, when the rule covers more than one app [A3]. */
    val members: List<String> = emptyList(),
    val live: LiveLine? = null,
    /** "Photos + Books", or empty for none. */
    val sees: String = "",
    val exports: List<String> = emptyList(),
    val providers: ProviderMode = ProviderMode.DEFAULT,
    val providersSupport: ProvidersSupport = ProvidersSupport.STORAGE_ISOLATION,
    /** On the engine: why its MediaStore filter doesn't apply [providers] yet (CONTROL-API §3a). */
    val providersNote: FilterNote = FilterNote.NONE,
    val status: PageStatus = PageStatus(),
)

/**
 * S2's state from the rule file, PackageManager and two root reads: the All-files app-op of
 * the rule's apps (`manageStorageOps`) and, once wired, the mount check. Edits go through
 * [RulesController].
 */
@Suppress("LongParameterList") // The shared objects, the page's app, and its two optional hooks.
class AppPageViewModel(
    private val app: Application,
    private val rules: RulesController,
    private val packages: PackageSource,
    private val root: RootGateway,
    private val pkg: String,
    private val mounts: MountCheck? = null,
    /** A new-app notification's **Isolate** for this page (F4): true once, when there is one. */
    private val isolateOnOpen: () -> Boolean = { false },
) : ViewModel() {
    private val modes = MutableStateFlow<Map<String, ManageMode>>(emptyMap())
    private val live = MutableStateFlow<LiveLine?>(null)

    /** "Photos + 3 folders" counts by English rules in every locale. */
    private val englishRes by lazy { app.englishResources() }

    val ui: StateFlow<AppPageUi> =
        combine(rules.state, packages.apps, modes, live) { s, apps, m, l -> build(s, apps.orEmpty(), m, l) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, AppPageUi(pkg, pkg, pkg, installed = false, ready = false))

    init {
        // The All-files app-op, once PackageManager has named the rule's apps (and again if they change).
        packages.apps
            .map { memberPackages() }
            .filter { it.isNotEmpty() }
            .distinctUntilChanged()
            .onEach { loadModes(it) }
            .launchIn(viewModelScope)
        // Check the mounts when isolation is on, and again after each change applies.
        combine(ui.map { it.isolated }, rules.state.map { it.apply == ApplyStatus.Applied }) { on, applied ->
            on to
                applied
        }.distinctUntilChanged()
            .filter { (on, applied) -> on && (applied || live.value == null) }
            .onEach { checkMounts() }
            .launchIn(viewModelScope)
        isolateWhenLive()
    }

    /**
     * **Isolate** from the notification: once the live file shows and PackageManager knows the
     * app (a missing app's switch would remove its rule), the switch goes on as if tapped, with
     * its snackbar and Undo. An app that is already isolated stays as it is.
     */
    private fun isolateWhenLive() {
        viewModelScope.launch {
            val u =
                withTimeoutOrNull(ISOLATE_WAIT_MILLIS) {
                    ui.first { it.installed && rules.state.value.phase == RulesPhase.Live }
                }
            if (isolateOnOpen() && u != null && !u.isolated) onToggle(true)
        }
    }

    private suspend fun loadModes(members: List<String>) {
        modes.value =
            try {
                root.manageStorageOps(members)
            } catch (_: RootUnavailableException) {
                emptyMap()
            }
    }

    private suspend fun checkMounts() {
        val check = mounts ?: return
        live.value = LiveLine.Checking
        live.value =
            try {
                check.check(memberPackages())?.line ?: LiveLine.Failed
            } catch (_: RootUnavailableException) {
                LiveLine.Failed
            }
    }

    private fun memberPackages(): List<String> {
        val apps = packages.apps.value.orEmpty()
        val name = apps.firstOrNull { it.pkg == pkg }?.ruleName ?: return emptyList()
        return apps.filter { it.ruleName == name }.map { it.pkg }
    }

    fun onToggle(on: Boolean) {
        val u = ui.value
        val apps = packages.apps.value.orEmpty()
        val ruleName = ruleName(apps)
        val edit =
            if (!u.installed) {
                Edits.removeRule(ruleName, app.getString(R.string.msg_rule_removed, ruleName))
            } else {
                val message = if (on) R.string.msg_isolated else R.string.msg_unisolated
                Edits.setIsolated(ruleName, on, app.getString(message, u.ruleLabel))
            }
        rules.edit(edit)
    }

    fun onProviders(mode: ProviderMode) {
        val label = app.getString(providerTitle(mode))
        rules.edit(
            AccessEdits.setProviders(
                ruleName(packages.apps.value.orEmpty()),
                mode,
                app.getString(R.string.msg_providers, label),
            ),
        )
    }

    fun reload() {
        rules.reloadFromDisk()
    }

    fun startBackend() {
        rules.restartBackend()
    }

    private fun ruleName(apps: List<InstalledApp>): String = apps.firstOrNull { it.pkg == pkg }?.ruleName ?: pkg

    private fun build(
        s: RulesState,
        apps: List<InstalledApp>,
        m: Map<String, ManageMode>,
        l: LiveLine?,
    ): AppPageUi {
        val installed = apps.firstOrNull { it.pkg == pkg }
        val ruleName = installed?.ruleName ?: pkg
        val members = apps.filter { it.ruleName == ruleName }
        val file = s.file
        val rule = file?.rule(ruleName)
        val on = rule?.enabled == true
        val permission = installed?.let { permissionOf(it, m) }
        val providers = file?.let { AccessFile.providers(it, ruleName) } ?: ProviderMode.DEFAULT
        val support = SystemProviders.support(s.backend?.kind ?: s.backendKind, s.engine)
        return AppPageUi(
            pkg = pkg,
            name = installed?.label ?: pkg,
            ruleLabel = AppList.ruleLabel(ruleName, apps),
            installed = installed != null,
            ready = s.phase == RulesPhase.Live || s.phase == RulesPhase.Cached,
            isolated = on,
            permission = permission,
            targetSdk = installed?.targetSdk ?: 0,
            warnings = warnings(installed, permission),
            members = if (members.size > 1) members.map { it.label } else emptyList(),
            live = l.takeIf { on },
            sees = if (rule != null) FolderText.sees(englishRes, file.templates, rule.mount) else "",
            exports = file?.let { f -> AccessFile.exports(f, ruleName).map { it.source } }.orEmpty(),
            providers = providers,
            providersSupport = support,
            providersNote =
                if (support ==
                    ProvidersSupport.ENGINE
                ) {
                    SystemProviders.note(s.engine?.mediastore, providers)
                } else {
                    FilterNote.NONE
                },
            status = PageStatus.of(s),
        )
    }

    companion object {
        fun providerTitle(mode: ProviderMode): Int =
            when (mode) {
                ProviderMode.DEFAULT -> R.string.prov_default
                ProviderMode.SHARED -> R.string.prov_shared
                ProviderMode.ISOLATED -> R.string.prov_isolated
            }
    }
}

/** All files access comes from the app-op ([ManageMode.ALLOW]); the rest from the granted permissions. */
private fun permissionOf(
    installed: InstalledApp,
    modes: Map<String, ManageMode>,
): StorageKind = if (modes[installed.pkg] == ManageMode.ALLOW) StorageKind.ALL else installed.storageKind

private fun warnings(
    installed: InstalledApp?,
    permission: StorageKind?,
): List<PageWarning> =
    buildList {
        if (permission == StorageKind.NONE) add(PageWarning.NO_PERMISSION)
        if (installed?.critical == true) add(PageWarning.CORE_SYSTEM_APP)
    }

/** How long a notification's **Isolate** waits for the live file and the app list. */
private const val ISOLATE_WAIT_MILLIS = 30_000L
