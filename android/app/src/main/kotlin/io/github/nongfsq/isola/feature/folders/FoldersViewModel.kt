package io.github.nongfsq.isola.feature.folders

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.access.AccessFile
import io.github.nongfsq.isola.core.access.FolderConflict
import io.github.nongfsq.isola.core.access.FolderConflicts
import io.github.nongfsq.isola.core.access.FolderEdits
import io.github.nongfsq.isola.core.access.FolderPreview
import io.github.nongfsq.isola.core.access.PathCheck
import io.github.nongfsq.isola.core.access.PathEdit
import io.github.nongfsq.isola.core.access.Preview
import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.root.DirEntry
import io.github.nongfsq.isola.core.root.DirListing
import io.github.nongfsq.isola.core.root.RootGateway
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.rules.FolderChange
import io.github.nongfsq.isola.core.rules.FolderRules
import io.github.nongfsq.isola.core.rules.FolderState
import io.github.nongfsq.isola.core.rules.MountDirs
import io.github.nongfsq.isola.core.rules.Rule
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.data.AccessEdits
import io.github.nongfsq.isola.data.PackageSource
import io.github.nongfsq.isola.data.RulesController
import io.github.nongfsq.isola.data.RulesState
import io.github.nongfsq.isola.feature.app.PageStatus
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FoldersTab {
    CHOOSE,
    PREVIEW,
}

/** One folder listing as it loads (addendum G3 states). A missing folder reads as empty. */
sealed interface DirLoad {
    data object Loading : DirLoad

    data class Ready(
        val entries: List<DirEntry>,
    ) : DirLoad

    data object Failed : DirLoad
}

/** A quick-pick tile [B1]: picked is shown by fill alone. */
data class TileUi(
    val id: String,
    val title: String,
    val on: Boolean,
)

/** A folder row of the tree [B2], with its state and whether it has subfolders. */
data class FolderRowUi(
    val path: String,
    val name: String,
    val state: FolderState,
    val hasChildren: Boolean,
)

/** One listed custom folder, with the first conflict (N6) that names it. */
data class CustomRowUi(
    val path: String,
    val conflict: FolderConflict?,
)

/** The tree's group: rows, or one of the addendum's states. */
sealed interface TreeUi {
    data object Loading : TreeUi

    data object Empty : TreeUi

    data object Failed : TreeUi

    data class Rows(
        val rows: List<FolderRowUi>,
    ) : TreeUi
}

sealed interface PreviewUi {
    data object Loading : PreviewUi

    data object Failed : PreviewUi

    data class Ready(
        val preview: Preview,
    ) : PreviewUi
}

/** What S3 and S4 show in one frame (addendum G3, G4). */
data class FoldersUi(
    val appLabel: String,
    val tab: FoldersTab = FoldersTab.CHOOSE,
    /** The folder the tree shows, relative to internal storage; "" is the top. */
    val dir: String = "",
    val tiles: List<TileUi> = emptyList(),
    val tree: TreeUi = TreeUi.Loading,
    val custom: List<CustomRowUi> = emptyList(),
    /** Every conflict in the rule as it is drawn, so an edit's conflicts show before its commit (N6). */
    val conflicts: List<FolderConflict> = emptyList(),
    /** A tidy would drop redundant listed folders. */
    val canTidy: Boolean = false,
    val preview: PreviewUi = PreviewUi.Loading,
    val status: PageStatus = PageStatus(),
) {
    /** The crumbs from the top: ["Pictures", "WeiXin"] for `Pictures/WeiXin`. */
    val crumbs: List<String> get() = if (dir.isEmpty()) emptyList() else dir.split('/')
}

/**
 * S3–S4's state: the folder tree from `listDirs`, the rule's mount, and the checks of N6,
 * computed on the file the screens draw (edits included), so a conflict shows in the frame
 * of the edit, before its commit. Every edit goes through [RulesController].
 */
@Suppress("TooManyFunctions") // One screen's actions; each is a few lines over :core.
class FoldersViewModel(
    private val app: Application,
    private val rules: RulesController,
    private val packages: PackageSource,
    private val root: RootGateway,
    private val pkg: String,
) : ViewModel() {
    private val tab = MutableStateFlow(FoldersTab.CHOOSE)
    private val dir = MutableStateFlow("")
    private val loads = MutableStateFlow<Map<String, DirLoad>>(emptyMap())
    private val privateTop = MutableStateFlow<DirLoad?>(null)
    private val mutableNotices = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Notices that aren't rule changes (a locked folder's reason), for the snackbar, without Undo. */
    val notices: SharedFlow<String> = mutableNotices.asSharedFlow()

    private data class Local(
        val tab: FoldersTab,
        val dir: String,
        val loads: Map<String, DirLoad>,
        val privateTop: DirLoad?,
    )

    private val local = combine(tab, dir, loads, privateTop, ::Local)

    val ui: StateFlow<FoldersUi> =
        combine(rules.state, packages.apps, local) { s, apps, l -> build(s, apps.orEmpty(), l) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, FoldersUi(pkg))

    init {
        load("")
    }

    fun onTab(next: FoldersTab) {
        tab.value = next
        if (next == FoldersTab.PREVIEW) {
            load("")
            if (privateTop.value != DirLoad.Loading && privateTop.value !is DirLoad.Ready) loadPrivate()
        }
    }

    /** Opens [path] in the tree (a chevron, a crumb, or "" for the top). */
    fun onOpen(path: String) {
        dir.value = path
        load(path)
    }

    /** Back inside the tree: one level up. False at the top, so the screen goes back. */
    fun onUp(): Boolean {
        val d = dir.value
        if (d.isEmpty()) return false
        onOpen(d.substringBeforeLast('/', ""))
        return true
    }

    fun onRetry() {
        load(dir.value, force = true)
        if (tab.value == FoldersTab.PREVIEW) {
            load("", force = true)
            loadPrivate()
        }
    }

    private fun load(
        path: String,
        force: Boolean = false,
    ) {
        val current = loads.value[path]
        if (!force && (current == DirLoad.Loading || current is DirLoad.Ready)) return
        loads.update { it + (path to DirLoad.Loading) }
        viewModelScope.launch {
            val result = list(path)
            loads.update { it + (path to result) }
        }
    }

    private suspend fun list(path: String): DirLoad =
        try {
            when (val l = root.listDirs(path, 1)) {
                is DirListing.Ok -> DirLoad.Ready(l.entries)
                DirListing.Missing -> DirLoad.Ready(emptyList())
                is DirListing.Refused -> DirLoad.Failed
            }
        } catch (_: RootUnavailableException) {
            DirLoad.Failed
        }

    /** The app's private storage top: the first of its private roots that exists (2.1 `privDirsNow`). */
    private fun loadPrivate() {
        privateTop.value = DirLoad.Loading
        viewModelScope.launch {
            val file = rules.state.value.file
            val members = members(packages.apps.value.orEmpty())
            val roots = if (file == null) emptyList() else AccessFile.privateRoots(file, ruleName(), members)
            privateTop.value = firstExisting(roots)
        }
    }

    /** The listing of the first of [roots] that exists; empty when none does. */
    private suspend fun firstExisting(roots: List<String>): DirLoad =
        try {
            DirLoad.Ready(roots.firstNotNullOfOrNull { (root.listDirs(it, 1) as? DirListing.Ok)?.entries }.orEmpty())
        } catch (_: RootUnavailableException) {
            DirLoad.Failed
        }

    fun onToggleFolder(path: String) {
        val (file, rule) = current() ?: return
        when (val change = FolderRules.toggleFolder(file.templates, rule.mount, path)) {
            is FolderChange.Refused -> {
                mutableNotices.tryEmit(refusal(path, change.state))
            }

            is FolderChange.Changed -> {
                val message =
                    when {
                        !change.visible -> app.getString(R.string.msg_folder_hidden, path)
                        change.replaced.isEmpty() -> app.getString(R.string.msg_folder_visible, path)
                        else -> app.getString(R.string.msg_folder_replaces, path, join(change.replaced))
                    }
                edit(message) { t, m -> (FolderRules.toggleFolder(t, m, path) as? FolderChange.Changed)?.mount ?: m }
            }
        }
    }

    fun onToggleTemplate(id: String) {
        val (file, rule) = current() ?: return
        val change = FolderRules.toggleTemplate(file.templates, rule.mount, id) ?: return
        val template = file.templates.first { it.id == id }
        val title = FolderText.title(app.resources, template)
        val message =
            when {
                !change.visible -> app.getString(R.string.msg_folder_hidden, title)
                change.replaced.isEmpty() -> app.getString(R.string.msg_folder_visible, title)
                change.replaced.size == 1 -> app.getString(R.string.msg_tpl_absorbs_one, title, change.replaced[0])
                else -> app.getString(R.string.msg_tpl_absorbs_many, title, join(change.replaced))
            }
        edit(message) { t, m -> FolderRules.toggleTemplate(t, m, id)?.mount ?: m }
    }

    /** The hint for a path the user is typing (N6); [replacing] is the folder being renamed. */
    fun check(
        input: String,
        replacing: String?,
    ): PathCheck {
        val (file, rule) = current() ?: return PathCheck.Refused(input, null)
        return FolderConflicts.checkPath(
            file.templates,
            rule.mount,
            input,
            replacing,
            AccessFile.exports(file, ruleName()),
        )
    }

    /** Adds [input] as a listed folder. False when it was refused (the sheet stays open). */
    fun onAdd(input: String): Boolean = put(input, replacing = null)

    fun onRename(
        old: String,
        input: String,
    ): Boolean = put(input, replacing = old)

    private fun put(
        input: String,
        replacing: String?,
    ): Boolean {
        val (file, rule) = current() ?: return false
        val first =
            if (replacing == null) {
                FolderEdits.add(file.templates, rule.mount, input)
            } else {
                FolderEdits.rename(file.templates, rule.mount, replacing, input)
            }
        val done = first as? PathEdit.Done ?: return false
        val message =
            when {
                replacing != null -> app.getString(R.string.msg_folder_renamed, replacing, done.path)
                done.replaced.isEmpty() -> app.getString(R.string.msg_folder_added, done.path)
                else -> app.getString(R.string.msg_folder_replaces, done.path, join(done.replaced))
            }
        edit(message) { t, m ->
            val again =
                if (replacing ==
                    null
                ) {
                    FolderEdits.add(t, m, input)
                } else {
                    FolderEdits.rename(t, m, replacing, input)
                }
            (again as? PathEdit.Done)?.mount ?: m
        }
        return true
    }

    fun onRemove(path: String) {
        edit(app.getString(R.string.msg_folder_removed, path)) { _, m -> FolderEdits.remove(m, path) }
    }

    /** **Fix** on the conflicts banner: drops the redundant listed folders (N6). */
    fun onTidy() {
        edit(app.getString(R.string.msg_tidied)) { t, m -> FolderConflicts.tidy(t, m) }
    }

    fun reload() {
        rules.reloadFromDisk()
    }

    fun startBackend() {
        rules.restartBackend()
    }

    private fun edit(
        message: String,
        change: (List<io.github.nongfsq.isola.core.rules.Template>, MountDirs) -> MountDirs,
    ) {
        rules.edit(AccessEdits.changeMount(ruleName(), message, change))
    }

    private fun refusal(
        path: String,
        state: FolderState,
    ): String =
        when (state) {
            is FolderState.ViaTemplate -> {
                val title = FolderText.title(app.resources, state.template)
                app.getString(R.string.tip_via, path, title)
            }

            is FolderState.Inherited -> {
                app.getString(R.string.tip_inherit, path, state.ancestor)
            }

            else -> {
                app.getString(R.string.tip_locked)
            }
        }

    private fun join(paths: List<String>): String = paths.joinToString(app.getString(R.string.list_join))

    private fun current(): Pair<RuleFile, Rule>? {
        val file = rules.state.value.file ?: return null
        val rule = file.rule(ruleName()) ?: return null
        return file to rule
    }

    private fun ruleName(): String =
        packages.apps.value
            .orEmpty()
            .firstOrNull { it.pkg == pkg }
            ?.ruleName ?: pkg

    private fun members(apps: List<InstalledApp>): List<String> {
        val name = ruleName()
        return apps.filter { it.ruleName == name }.map { it.pkg }.ifEmpty { listOf(pkg) }
    }

    private fun build(
        s: RulesState,
        apps: List<InstalledApp>,
        l: Local,
    ): FoldersUi {
        val name = apps.firstOrNull { it.pkg == pkg }?.ruleName ?: pkg
        val base =
            FoldersUi(
                appLabel = apps.firstOrNull { it.pkg == pkg }?.label ?: AppList.ruleLabel(name, apps),
                tab = l.tab,
                dir = l.dir,
                status = PageStatus.of(s),
            )
        val file = s.file ?: return base
        val mount = file.rule(name)?.mount ?: MountDirs()
        val templates = file.templates
        val conflicts = FolderConflicts.of(file, name)
        return base.copy(
            tiles = templates.map { TileUi(it.id, FolderText.title(app.resources, it), it.id in mount.templateIds) },
            tree = tree(l.loads[l.dir], l.dir) { FolderRules.state(templates, mount, it) },
            custom =
                mount.customDirs.map { d ->
                    CustomRowUi(d, conflicts.firstOrNull { it.path == d && it.isFolder() })
                },
            conflicts = conflicts,
            canTidy = FolderConflicts.tidy(templates, mount) != mount,
            preview = preview(l.loads[""], l.privateTop) { real, own -> FolderPreview.of(templates, mount, real, own) },
        )
    }

    private fun tree(
        load: DirLoad?,
        dir: String,
        state: (String) -> FolderState,
    ): TreeUi =
        when (load) {
            null, DirLoad.Loading -> {
                TreeUi.Loading
            }

            DirLoad.Failed -> {
                TreeUi.Failed
            }

            is DirLoad.Ready -> {
                if (load.entries.isEmpty()) {
                    TreeUi.Empty
                } else {
                    TreeUi.Rows(
                        load.entries.map { e ->
                            val path = if (dir.isEmpty()) e.path else "$dir/${e.path}"
                            FolderRowUi(path, e.path.substringAfterLast('/'), state(path), e.hasChildren)
                        },
                    )
                }
            }
        }

    private fun preview(
        real: DirLoad?,
        own: DirLoad?,
        build: (List<String>, List<String>) -> Preview,
    ): PreviewUi =
        when {
            real == DirLoad.Failed || own == DirLoad.Failed -> PreviewUi.Failed
            real is DirLoad.Ready && own is DirLoad.Ready -> PreviewUi.Ready(build(real.names(), own.names()))
            else -> PreviewUi.Loading
        }

    private fun DirLoad.Ready.names(): List<String> = entries.map { it.path }

    private fun FolderConflict.isFolder(): Boolean =
        this !is FolderConflict.ExportFromVisible && this !is FolderConflict.DuplicateExport
}
