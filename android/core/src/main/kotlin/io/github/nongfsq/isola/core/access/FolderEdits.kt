package io.github.nongfsq.isola.core.access

import io.github.nongfsq.isola.core.rules.MountDirs
import io.github.nongfsq.isola.core.rules.Template

/** The result of adding or renaming a listed folder by its path (S3). */
public sealed interface PathEdit {
    /** [mount] is the new mount; [replaced] are listed folders inside the new one that it absorbed. */
    public data class Done(
        val mount: MountDirs,
        val path: String,
        val replaced: List<String>,
    ) : PathEdit

    /** Nothing changed; [check] says why. */
    public data class Refused(
        val check: PathCheck.Refused,
    ) : PathEdit
}

/**
 * Adding, renaming and removing custom folders by path, for folders the tree can't reach (one
 * that doesn't exist yet, or one whose name changed). Each goes through
 * [FolderConflicts.checkPath] first, so it never writes a folder and one inside it (B4).
 */
public object FolderEdits {
    public fun add(
        templates: List<Template>,
        mount: MountDirs,
        input: String,
    ): PathEdit = put(templates, mount, input, replacing = null)

    /** Replaces the listed folder [old] with [input], at the place of [old] in the list. */
    public fun rename(
        templates: List<Template>,
        mount: MountDirs,
        old: String,
        input: String,
    ): PathEdit = put(templates, mount, input, replacing = old)

    /** Removes the listed folder [path] (exact text, first occurrence). Unknown paths change nothing. */
    public fun remove(
        mount: MountDirs,
        path: String,
    ): MountDirs {
        val i = mount.customDirs.indexOf(path)
        if (i < 0) return mount
        return mount.copy(customDirs = mount.customDirs.filterIndexed { j, _ -> j != i })
    }

    private fun put(
        templates: List<Template>,
        mount: MountDirs,
        input: String,
        replacing: String?,
    ): PathEdit {
        val check = FolderConflicts.checkPath(templates, mount, input, replacing)
        if (check !is PathCheck.Ok) return PathEdit.Refused(check as PathCheck.Refused)
        val absorbed = check.replaces.toSet()
        val at = replacing?.let { mount.customDirs.indexOf(it) } ?: -1
        val out = ArrayList<String>()
        mount.customDirs.forEachIndexed { i, dir ->
            when {
                i == at -> out += check.path
                dir in absorbed -> Unit
                else -> out += dir
            }
        }
        if (at < 0) out += check.path
        return PathEdit.Done(mount.copy(customDirs = out), check.path, check.replaces)
    }
}
