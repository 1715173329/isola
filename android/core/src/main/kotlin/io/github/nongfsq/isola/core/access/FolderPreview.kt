package io.github.nongfsq.isola.core.access

import io.github.nongfsq.isola.core.rules.FolderRules
import io.github.nongfsq.isola.core.rules.MountDirs
import io.github.nongfsq.isola.core.rules.Template
import java.text.Collator
import java.util.Locale

/** S4's tags (design "Equal widths": one fixed width for all three). */
public enum class PreviewTag {
    /** The app sees this real folder. */
    REAL,

    /** The app's own folder, in its private storage. */
    PRIVATE,

    /** A real folder the app sees only part of: [PreviewEntry.realInside]. */
    MIXED,
}

/** One top-level folder as the isolated app sees it. */
public data class PreviewEntry(
    val name: String,
    val tag: PreviewTag,
    /** For [PreviewTag.MIXED]: the visible folders inside it, relative to it. */
    val realInside: List<String> = emptyList(),
)

/** S4: the top of storage as the app sees it, and the real top-level folders hidden from it. */
public data class Preview(
    val entries: List<PreviewEntry>,
    val hidden: List<String>,
)

/**
 * The perspective preview [B7] at folder level, as the 2.1 WebUI builds it: each real
 * top-level folder the app sees is *Real* (or *Mixed* when only folders inside it are
 * visible); its own private folders that real storage doesn't already show are *Private*.
 * `Android` is left out on both sides.
 *
 * Better than 2.1: a template folder inside a top-level folder (a user template listing
 * `Pictures/Screenshots`) makes that folder *Mixed*, where 2.1 called it hidden.
 */
public object FolderPreview {
    private const val ANDROID = "Android"

    public fun of(
        templates: List<Template>,
        mount: MountDirs,
        realTop: List<String>,
        privateTop: List<String>,
    ): Preview {
        val visible = FolderRules.visibleFolders(templates, mount)
        val shown = LinkedHashMap<String, PreviewEntry>()
        val hidden = ArrayList<String>()
        for (name in realTop.filterNot { FolderRules.within(it, ANDROID) }) {
            val inside = visible.filter { it.length > name.length && FolderRules.within(it, name) }
            when {
                visible.any { FolderRules.within(name, it) } -> shown[key(name)] = PreviewEntry(name, PreviewTag.REAL)
                inside.isNotEmpty() -> shown[key(name)] = mixed(name, inside)
                else -> hidden += name
            }
        }
        for (name in privateTop.filterNot { FolderRules.within(it, ANDROID) }) {
            shown.getOrPut(key(name)) { PreviewEntry(name, PreviewTag.PRIVATE) }
        }
        val collator = Collator.getInstance(Locale.ROOT).apply { strength = Collator.PRIMARY }
        return Preview(
            shown.values.sortedWith { a, b -> collator.compare(a.name, b.name) },
            hidden.sortedWith(collator),
        )
    }

    private fun mixed(
        name: String,
        inside: List<String>,
    ): PreviewEntry = PreviewEntry(name, PreviewTag.MIXED, inside.map { it.substring(name.length + 1) })

    private fun key(name: String): String = name.lowercase(Locale.ROOT)
}
