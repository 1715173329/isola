package io.github.nongfsq.isola.feature.folders

import android.content.res.Resources
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.access.FolderConflict
import io.github.nongfsq.isola.core.access.PathCheck
import io.github.nongfsq.isola.core.rules.FolderState
import io.github.nongfsq.isola.core.rules.MountDirs
import io.github.nongfsq.isola.core.rules.Template

/** The 2.1 words for folders, templates and conflicts, in one place for S2–S4. */
object FolderText {
    private val builtIn =
        mapOf(
            "BUILT_IN_PHOTOS" to R.string.tpl_photos,
            "BUILT_IN_MUSIC" to R.string.tpl_music,
            "BUILT_IN_DOWNLOADS" to R.string.tpl_downloads,
        )

    /** A template's title: the built-in name, else the file's title, else its id (2.1). */
    fun title(
        res: Resources,
        template: Template,
    ): String = builtIn[template.id]?.let(res::getString) ?: template.title.ifEmpty { template.id }

    /** What the app sees, as S1 and S2 say it: "Photos, Music + Books", or "" for nothing (2.1 `seesText`). */
    fun sees(
        res: Resources,
        templates: List<Template>,
        mount: MountDirs,
    ): String {
        val titles = templates.filter { it.id in mount.templateIds }.map { title(res, it) }
        val t = titles.joinToString(res.getString(R.string.sees_join))
        val c = mount.customDirs
        val custom =
            when (c.size) {
                0 -> return t
                1 -> c[0]
                else -> res.getQuantityString(R.plurals.note_folders, c.size, c.size)
            }
        return if (t.isEmpty()) custom else res.getString(R.string.note_sees_plus, t, custom)
    }

    /** A folder row's subtitle, only where the state needs a reason (design "Folder rows"). */
    fun reason(
        res: Resources,
        path: String,
        state: FolderState,
    ): String? =
        when (state) {
            FolderState.Locked -> {
                res.getString(R.string.folder_private)
            }

            is FolderState.ViaTemplate -> {
                res.getString(R.string.folder_via, title(res, state.template))
            }

            is FolderState.Inherited -> {
                res.getString(R.string.folder_with, state.ancestor)
            }

            is FolderState.Partial -> {
                if (state.inside.size == 1) {
                    res.getString(R.string.folder_inside_one, state.inside[0].substring(path.length + 1))
                } else {
                    res.getQuantityString(R.plurals.folder_inside_many, state.inside.size, state.inside.size)
                }
            }

            FolderState.Visible, FolderState.Hidden -> {
                null
            }
        }

    /** The spoken state of a folder row: "WeiXin: Visible via Photos". */
    fun spoken(
        res: Resources,
        name: String,
        path: String,
        state: FolderState,
    ): String {
        val word =
            reason(res, path, state)
                ?: res.getString(if (state == FolderState.Visible) R.string.folder_visible else R.string.folder_hidden)
        return res.getString(R.string.folder_state_cd, name, word)
    }

    /** One line for a conflict (N6), for the banner and the custom-folder rows. */
    fun conflict(
        res: Resources,
        c: FolderConflict,
    ): String =
        when (c) {
            is FolderConflict.Duplicate -> {
                res.getString(R.string.conflict_duplicate, c.path)
            }

            is FolderConflict.Nested -> {
                res.getString(R.string.conflict_nested, c.path, c.parent)
            }

            is FolderConflict.CoveredByTemplate -> {
                res.getString(
                    R.string.conflict_covered,
                    c.path,
                    title(res, c.template),
                )
            }

            is FolderConflict.AlwaysPrivate -> {
                res.getString(R.string.conflict_private, c.path)
            }

            is FolderConflict.InvalidPath -> {
                res.getString(R.string.conflict_invalid, c.path)
            }

            is FolderConflict.ExportFromVisible -> {
                res.getString(R.string.conflict_export, c.path, c.visibleAs)
            }

            is FolderConflict.DuplicateExport -> {
                res.getString(R.string.conflict_export_twice, c.path)
            }
        }

    /** The hint under the path field while the user types (N6): why it can't be saved, or what it will do. */
    fun check(
        res: Resources,
        check: PathCheck,
    ): String? =
        when (check) {
            is PathCheck.Refused -> {
                when (val r = check.reason) {
                    null -> null
                    is FolderConflict.Duplicate -> res.getString(R.string.path_duplicate)
                    is FolderConflict.Nested -> res.getString(R.string.path_nested, r.parent)
                    is FolderConflict.CoveredByTemplate -> res.getString(R.string.path_covered, title(res, r.template))
                    is FolderConflict.AlwaysPrivate -> res.getString(R.string.path_private)
                    else -> res.getString(R.string.path_invalid)
                }
            }

            is PathCheck.Ok -> {
                val parts =
                    buildList {
                        if (check.replaces.isNotEmpty()) {
                            add(
                                res.getString(
                                    R.string.path_replaces,
                                    check.replaces.joinToString(res.getString(R.string.list_join)),
                                ),
                            )
                        }
                        check.stopsExports.forEach { add(res.getString(R.string.path_stops_export, it)) }
                    }
                parts.joinToString(" ").ifEmpty { null }
            }
        }
}
