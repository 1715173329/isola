package io.github.nongfsq.isola.core.access

import io.github.nongfsq.isola.core.rules.FolderRules
import io.github.nongfsq.isola.core.rules.MountDirs
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.rules.Template

/**
 * One overlapping or contradictory folder rule of an app (N6, requirement E2). The folder
 * tree can't make one (B4), but a file edited elsewhere can hold them, and a new folder or
 * export can contradict another rule.
 */
public sealed interface FolderConflict {
    /** The custom folder, or the export source, the conflict is about. */
    public val path: String

    /** [path] is listed again as [first] (shared storage ignores case). */
    public data class Duplicate(
        override val path: String,
        val first: String,
    ) : FolderConflict

    /** [path] is inside the listed folder [parent], which already shows it. */
    public data class Nested(
        override val path: String,
        val parent: String,
    ) : FolderConflict

    /** [path] is already visible through the template [template]. */
    public data class CoveredByTemplate(
        override val path: String,
        val template: Template,
    ) : FolderConflict

    /** [path] is in `Android`, which stays private whatever the rule says. */
    public data class AlwaysPrivate(
        override val path: String,
    ) : FolderConflict

    /** [path] isn't a relative folder path (empty, `..`, a leading `/`). */
    public data class InvalidPath(
        override val path: String,
    ) : FolderConflict

    /**
     * The export from [path] can't copy anything: the app sees that folder of real storage
     * (through [visibleAs], a listed folder or a template folder), so its files go there
     * directly and never reach its private storage.
     */
    public data class ExportFromVisible(
        override val path: String,
        val visibleAs: String,
    ) : FolderConflict

    /** Two exports of this app copy [path] to [target]. */
    public data class DuplicateExport(
        override val path: String,
        val target: String,
    ) : FolderConflict
}

/** One export of the app, for the checks: its source in private storage and its target. */
public data class ExportPaths(
    val source: String,
    val target: String,
    val enabled: Boolean = true,
)

/** What a typed folder path (add or rename on S3) would do, checked before it is saved (N6). */
public sealed interface PathCheck {
    /** The path, cleaned up (see [FolderConflicts.normalize]). */
    public val path: String

    /** Fine to save. [replaces] are listed folders inside it that it absorbs (B4). */
    public data class Ok(
        override val path: String,
        val replaces: List<String> = emptyList(),
        /** Exports whose source this makes visible, so they would stop copying. */
        val stopsExports: List<String> = emptyList(),
    ) : PathCheck

    /** Can't be saved; [reason] says why. */
    public data class Refused(
        override val path: String,
        val reason: FolderConflict?,
    ) : PathCheck
}

/**
 * The inline checks of N6 (requirement E2) as pure functions. Paths compare without ASCII
 * case, as [FolderRules] does. They never change the file; [tidy] returns a new mount the
 * caller may write.
 */
public object FolderConflicts {
    private const val ANDROID = "Android"
    private val STORAGE_PREFIXES = listOf("storage/emulated/0/", "sdcard/", "data/media/0/")

    /**
     * Every conflict in [ruleName]'s rule: its custom folders in file order, then its exports.
     * An app without a rule has none.
     */
    public fun of(
        file: RuleFile,
        ruleName: String,
    ): List<FolderConflict> {
        val rule = file.rule(ruleName) ?: return emptyList()
        return of(file.templates, rule.mount, AccessFile.exports(file, ruleName))
    }

    /** The conflicts of one mount and its exports; see [FolderConflict] for each kind. */
    public fun of(
        templates: List<Template>,
        mount: MountDirs,
        exports: List<ExportPaths> = emptyList(),
    ): List<FolderConflict> {
        val out = ArrayList<FolderConflict>()
        val seen = ArrayList<String>()
        for (dir in mount.customDirs) {
            out += folderConflict(templates, mount, dir, seen) ?: continue
        }
        val visible = FolderRules.visibleFolders(templates, mount)
        val pairs = HashSet<String>()
        for (e in exports.filter { it.enabled }) {
            val via = visible.firstOrNull { FolderRules.within(e.source, it) }
            if (via != null) out += FolderConflict.ExportFromVisible(e.source, via)
            if (!pairs.add("${e.source.lowercase()}\u0000${e.target.lowercase()}")) {
                out += FolderConflict.DuplicateExport(e.source, e.target)
            }
        }
        return out
    }

    private fun folderConflict(
        templates: List<Template>,
        mount: MountDirs,
        dir: String,
        seen: MutableList<String>,
    ): FolderConflict? {
        val first = seen.firstOrNull { it.equals(dir, ignoreCase = true) }
        seen += dir
        val parent = mount.customDirs.firstOrNull { insideOf(dir, it) }
        val template =
            templates.firstOrNull { t -> t.id in mount.templateIds && t.folders.any { FolderRules.within(dir, it) } }
        return when {
            !FolderRules.isValidPath(dir) -> FolderConflict.InvalidPath(dir)
            FolderRules.within(dir, ANDROID) -> FolderConflict.AlwaysPrivate(dir)
            first != null -> FolderConflict.Duplicate(dir, first)
            parent != null -> FolderConflict.Nested(dir, parent)
            template != null -> FolderConflict.CoveredByTemplate(dir, template)
            else -> null
        }
    }

    /** The conflicts in [after] that [before] didn't have: what the last edit brought in. */
    public fun introduced(
        before: List<FolderConflict>,
        after: List<FolderConflict>,
    ): List<FolderConflict> = after - before.toSet()

    /**
     * Cleans up a typed path: spaces and slashes at the ends go, and a leading
     * `/storage/emulated/0/`, `/sdcard/` or `/data/media/0/` is dropped, so a path copied
     * from a file manager works.
     */
    public fun normalize(input: String): String {
        var p = input.trim().trim('/')
        for (prefix in STORAGE_PREFIXES) {
            if (p.startsWith(prefix, ignoreCase = true)) p = p.substring(prefix.length).trim('/')
        }
        return p
    }

    /**
     * Checks a folder the user is typing, against [mount] without [replacing] (the folder
     * being renamed). Refused: empty or invalid, in `Android`, already listed, inside a
     * listed folder, or already visible through a template. Allowed with a note: it absorbs
     * listed folders inside it, or it makes an export's source visible.
     */
    public fun checkPath(
        templates: List<Template>,
        mount: MountDirs,
        input: String,
        replacing: String? = null,
        exports: List<ExportPaths> = emptyList(),
    ): PathCheck {
        val path = normalize(input)
        val others = mount.customDirs.filterNot { replacing != null && it == replacing }
        val base = mount.copy(customDirs = others)
        val refusal = refusal(templates, base, path)
        if (refusal != null || path.isEmpty()) return PathCheck.Refused(path, refusal)
        val after = base.copy(customDirs = others.filterNot { insideOf(it, path) } + path)
        val visible = FolderRules.visibleFolders(templates, after)
        val before = FolderRules.visibleFolders(templates, base)
        val stops =
            exports
                .filter { e -> e.enabled && before.none { FolderRules.within(e.source, it) } }
                .filter { e -> visible.any { FolderRules.within(e.source, it) } }
                .map { it.source }
        return PathCheck.Ok(path, others.filter { insideOf(it, path) }, stops)
    }

    private fun refusal(
        templates: List<Template>,
        mount: MountDirs,
        path: String,
    ): FolderConflict? {
        val listed = mount.customDirs.firstOrNull { it.equals(path, ignoreCase = true) }
        val parent = mount.customDirs.firstOrNull { insideOf(path, it) }
        val template =
            templates.firstOrNull { t -> t.id in mount.templateIds && t.folders.any { FolderRules.within(path, it) } }
        return when {
            path.isEmpty() -> null
            !FolderRules.isValidPath(path) || path.any { it.isISOControl() } -> FolderConflict.InvalidPath(path)
            FolderRules.within(path, ANDROID) -> FolderConflict.AlwaysPrivate(path)
            listed != null -> FolderConflict.Duplicate(path, listed)
            parent != null -> FolderConflict.Nested(path, parent)
            template != null -> FolderConflict.CoveredByTemplate(path, template)
            else -> null
        }
    }

    /**
     * [mount] with the redundant custom folders dropped: invalid ones, ones in `Android`,
     * repeats, ones inside another listed folder, and ones a template already shows. What
     * the app sees doesn't change, except that invalid and `Android` entries never applied.
     */
    public fun tidy(
        templates: List<Template>,
        mount: MountDirs,
    ): MountDirs {
        val drop =
            of(templates, mount)
                .filterNot { it is FolderConflict.ExportFromVisible || it is FolderConflict.DuplicateExport }
        if (drop.isEmpty()) return mount
        val kept = ArrayList(mount.customDirs)
        // Remove one occurrence per conflict, from the end, so the first of a repeat stays.
        for (c in drop.asReversed()) {
            val i = kept.lastIndexOf(c.path)
            if (i >= 0) kept.removeAt(i)
        }
        return mount.copy(customDirs = kept)
    }

    /** True when [path] is strictly inside [parent]. */
    private fun insideOf(
        path: String,
        parent: String,
    ): Boolean = path.length > parent.length && FolderRules.within(path, parent)
}
