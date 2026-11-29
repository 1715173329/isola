package io.github.nongfsq.isola.core.rules

import io.github.nongfsq.isola.core.json.JsonArray
import io.github.nongfsq.isola.core.json.JsonNumber
import io.github.nongfsq.isola.core.json.JsonObject

/**
 * What an isolated app may still see in real storage (B1–B3): the templates it
 * uses and its custom folders. [flags] is derived, as the server reads it: bit 1
 * for templates, bit 2 for custom folders.
 */
public data class MountDirs(
    val templateIds: List<String> = emptyList(),
    val customDirs: List<String> = emptyList(),
) {
    val flags: Int get() = (if (templateIds.isEmpty()) 0 else TEMPLATES) or (if (customDirs.isEmpty()) 0 else CUSTOM)

    internal companion object {
        const val TEMPLATES = 1
        const val CUSTOM = 2

        /** Reads `mount_dirs`; a list counts only when its flag bit is set, as on the server. */
        fun read(md: JsonObject?): MountDirs {
            val flags = (md?.get("flags") as? JsonNumber)?.toIntOrNull() ?: 0

            fun list(
                key: String,
                bit: Int,
            ): List<String> =
                if (flags and bit == 0) emptyList() else (md?.get(key) as? JsonArray)?.stringsOrNull().orEmpty()
            return MountDirs(list("template_ids", TEMPLATES), list("custom_dirs", CUSTOM))
        }
    }
}

/** How one folder of real storage looks to an isolated app (design S3, A3). */
public sealed interface FolderState {
    /** `Android` and everything in it: always private, never pickable. */
    public data object Locked : FolderState

    /** Visible because an enabled template lists it or a parent of it. */
    public data class ViaTemplate(
        val template: Template,
    ) : FolderState

    /** Visible because the custom folder [ancestor] contains it. */
    public data class Inherited(
        val ancestor: String,
    ) : FolderState

    /** A custom folder itself. */
    public data object Visible : FolderState

    /** Hidden, but these custom folders inside it are visible. */
    public data class Partial(
        val inside: List<String>,
    ) : FolderState

    public data object Hidden : FolderState
}

/** The result of tapping a folder or a template. */
public sealed interface FolderChange {
    /** [replaced] lists custom folders that the new pick absorbed. */
    public data class Changed(
        val mount: MountDirs,
        val visible: Boolean,
        val replaced: List<String>,
    ) : FolderChange

    /** The pick is not allowed; [state] says why (Locked, ViaTemplate or Inherited). */
    public data class Refused(
        val state: FolderState,
    ) : FolderChange
}

/**
 * Folder rules for the shared-folders screen (B2, B4; design A3).
 *
 * Paths are relative to internal storage, such as `Pictures/WeiXin`. Comparisons
 * ignore ASCII case, because shared storage on Android is case-insensitive: a rule
 * must never hold both `Pictures` and `pictures/WeiXin`, and `android/obb` is as
 * private as `Android/obb`. By construction, [toggleFolder] and [toggleTemplate]
 * never write both a folder and one inside it.
 */
public object FolderRules {
    private const val ANDROID = "Android"

    /** True when [path] is [root] or inside it. */
    public fun within(
        path: String,
        root: String,
    ): Boolean = path.equals(root, ignoreCase = true) || path.startsWith("$root/", ignoreCase = true)

    /** A usable relative folder path: non-empty segments, no `.` or `..`, no leading or trailing `/`. */
    public fun isValidPath(path: String): Boolean =
        path.isNotEmpty() && path.split('/').all { it.isNotEmpty() && it != "." && it != ".." }

    public fun state(
        templates: List<Template>,
        mount: MountDirs,
        path: String,
    ): FolderState {
        val template = templates.firstOrNull { t -> t.id in mount.templateIds && t.folders.any { within(path, it) } }
        val ancestor = mount.customDirs.firstOrNull { insideOf(path, it) }
        val inside = mount.customDirs.filter { insideOf(it, path) }
        return when {
            within(path, ANDROID) -> FolderState.Locked
            template != null -> FolderState.ViaTemplate(template)
            ancestor != null -> FolderState.Inherited(ancestor)
            mount.customDirs.any { it.equals(path, ignoreCase = true) } -> FolderState.Visible
            inside.isNotEmpty() -> FolderState.Partial(inside)
            else -> FolderState.Hidden
        }
    }

    /**
     * Shows or hides one folder. Showing a parent replaces the custom folders inside
     * it. Refused for locked folders and for folders already visible through a
     * template or a visible parent.
     */
    public fun toggleFolder(
        templates: List<Template>,
        mount: MountDirs,
        path: String,
    ): FolderChange {
        require(isValidPath(path)) { "not a relative folder path: $path" }
        return when (val st = state(templates, mount, path)) {
            FolderState.Locked, is FolderState.ViaTemplate, is FolderState.Inherited -> {
                FolderChange.Refused(st)
            }

            FolderState.Visible -> {
                FolderChange.Changed(
                    mount.copy(customDirs = mount.customDirs.filterNot { it.equals(path, ignoreCase = true) }),
                    visible = false,
                    replaced = emptyList(),
                )
            }

            is FolderState.Partial, FolderState.Hidden -> {
                val inside = mount.customDirs.filter { insideOf(it, path) }
                FolderChange.Changed(
                    mount.copy(customDirs = mount.customDirs - inside.toSet() + path),
                    visible = true,
                    replaced = inside,
                )
            }
        }
    }

    /**
     * Turns template [id] on or off. Turning it on drops the custom folders it now
     * covers, and keeps the template ids in the file's template order (ids the file
     * does not define keep their place after the known ones). Returns null for an
     * unknown [id].
     */
    public fun toggleTemplate(
        templates: List<Template>,
        mount: MountDirs,
        id: String,
    ): FolderChange.Changed? {
        val template = templates.firstOrNull { it.id == id } ?: return null
        if (id in mount.templateIds) {
            return FolderChange.Changed(
                mount.copy(templateIds = mount.templateIds - id),
                visible = false,
                replaced = emptyList(),
            )
        }
        val order = templates.map { it.id }
        val ids = (mount.templateIds + id).sortedBy { order.indexOf(it).let { i -> if (i < 0) order.size else i } }
        val covered = mount.customDirs.filter { dir -> template.folders.any { within(dir, it) } }
        return FolderChange.Changed(
            MountDirs(ids, mount.customDirs - covered.toSet()),
            visible = true,
            replaced = covered,
        )
    }

    /**
     * Every real folder the app sees (B7, folder level): template folders, then
     * custom folders, with folders inside another one dropped (the parent wins) and
     * `Android` and invalid paths left out. The engine's `rule real=` is the
     * authority once it answers; this is the app's own preview.
     */
    public fun visibleFolders(
        templates: List<Template>,
        mount: MountDirs,
    ): List<String> {
        val all =
            templates.filter { it.id in mount.templateIds }.flatMap { it.folders } + mount.customDirs
        val usable = all.filter { isValidPath(it) && !within(it, ANDROID) }
        val distinct = usable.distinctBy { it.lowercase() }
        return distinct.filter { p -> distinct.none { other -> insideOf(p, other) } }
    }

    /** True when [path] is strictly inside [parent]. */
    private fun insideOf(
        path: String,
        parent: String,
    ): Boolean = path.length > parent.length && within(path, parent)
}
