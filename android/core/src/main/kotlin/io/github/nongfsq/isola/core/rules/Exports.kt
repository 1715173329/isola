package io.github.nongfsq.isola.core.rules

import io.github.nongfsq.isola.core.json.JsonArray
import io.github.nongfsq.isola.core.json.JsonBoolean
import io.github.nongfsq.isola.core.json.JsonNumber
import io.github.nongfsq.isola.core.json.JsonObject
import io.github.nongfsq.isola.core.json.JsonString
import io.github.nongfsq.isola.core.json.JsonValue

/**
 * One export rule [D1]: an `observers[]` entry that copies an isolated app's new files from
 * [source] (in its private storage) to [target] (in real storage). User 0 only, as in 2.x.
 */
public data class ExportRule(
    val id: String,
    val name: String,
    val source: String,
    val target: String,
    val enabled: Boolean,
)

/**
 * The export edits of S5 and S6, as the 2.1 WebUI makes them (`addExport`, `editExport`).
 * Each changes only the entry it names; every other byte of the file stays.
 */
public object Exports {
    /** [name]'s user-0 export rules, in file order. Entries without an `id` are left out. */
    public fun of(
        file: RuleFile,
        name: String,
    ): List<ExportRule> =
        observers(file).mapNotNull { o ->
            val id = (o["id"] as? JsonString)?.value ?: return@mapNotNull null
            if (!o.isUser0OrUnset() || (o["package_name"] as? JsonString)?.value != name) return@mapNotNull null
            ExportRule(
                id = id,
                name = name,
                source = (o["source"] as? JsonString)?.value.orEmpty(),
                target = (o["target"] as? JsonString)?.value.orEmpty(),
                enabled = o["enabled"] == JsonBoolean.TRUE,
            )
        }

    /** Turns the export [id] on or off. Unknown ids change nothing. */
    public fun withEnabled(
        file: RuleFile,
        id: String,
        enabled: Boolean,
    ): RuleFile =
        editObservers(file) { list ->
            list.indexOfId(id)?.let { i ->
                list.with(i, list.obj(i).with("enabled", JsonBoolean.of(enabled)))
            }
        }

    /** Deletes the export [id]. Unknown ids change nothing. */
    public fun without(
        file: RuleFile,
        id: String,
    ): RuleFile = editObservers(file) { list -> list.indexOfId(id)?.let(list::removeAt) }

    /**
     * Adds an export for [name] from [source] to [target], enabled, with the 2.1 WebUI's
     * fields and defaults. [id] is a new random UUID from the caller. `observers` is created
     * when the file has none.
     */
    public fun withNew(
        file: RuleFile,
        name: String,
        source: String,
        target: String,
        id: String,
    ): RuleFile {
        val entry =
            JsonObject.of(
                "id" to JsonString(id),
                "package_name" to JsonString(name),
                "user_id" to JsonNumber(0),
                "enabled" to JsonBoolean.TRUE,
                "title" to JsonString(""),
                "source" to JsonString(source),
                "target" to JsonString(target),
                "mask" to JsonString(""),
                "allow_child" to JsonBoolean.TRUE,
                "allow_temp" to JsonBoolean.FALSE,
                "call_media_scan" to JsonBoolean.TRUE,
                "add_to_downloads" to JsonBoolean.FALSE,
            )
        val root = file.rootObject()
        val list = root["observers"] as? JsonArray ?: JsonArray.EMPTY
        return file.withRootObject(root.with("observers", list + entry))
    }

    /** [source] already has an export for [name] (S6's "is already exported." hint). */
    public fun isExported(
        file: RuleFile,
        name: String,
        source: String,
    ): Boolean = of(file, name).any { it.source == source }

    private fun observers(file: RuleFile): List<JsonObject> =
        (file.rootObject()["observers"] as? JsonArray)?.items.orEmpty().filterIsInstance<JsonObject>()

    private fun editObservers(
        file: RuleFile,
        edit: (JsonArray) -> JsonArray?,
    ): RuleFile {
        val root = file.rootObject()
        val next = (root["observers"] as? JsonArray)?.let(edit)
        return if (next == null) file else file.withRootObject(root.with("observers", next))
    }

    private fun JsonArray.indexOfId(id: String): Int? =
        items.indexOfFirst { (it as? JsonObject)?.get("id").let { v -> v is JsonString && v.value == id } }.takeIf {
            it >=
                0
        }

    private fun JsonArray.obj(i: Int): JsonObject = this[i] as JsonObject
}

/** S6's rules (addendum G6): where the app's private folders are, the hint line, and Save. */
public object ExportEditor {
    /**
     * Where [name]'s private storage is, relative to `/data/media/0`, one per member package:
     * the rule's `redirect_target`, else the file's `default_target`, else
     * `Android/data/%s/sdcard`, with `%s` the package (the 2.1 WebUI's `privRoot`).
     */
    public fun privateRoots(
        file: RuleFile,
        name: String,
        members: List<String>,
    ): List<String> {
        val root = file.rootObject()
        val rule =
            (root["packages"] as? JsonArray)?.items.orEmpty().filterIsInstance<JsonObject>().firstOrNull {
                it.isUser0() && (it["package_name"] as? JsonString)?.value == name
            }
        val pattern =
            (rule?.get("redirect_target") as? JsonString)?.value?.takeIf { it.isNotEmpty() }
                ?: (root["default_target"] as? JsonString)?.value?.takeIf { it.isNotEmpty() }
                ?: "Android/data/%s/sdcard"
        return members.map { pattern.replace("%s", it) }
    }

    /** The S6 hint line, in `caution` (addendum G6), or null when there is nothing to say. */
    public sealed interface Hint {
        /** "<from> is already exported." Save stays disabled. */
        public data class Duplicate(
            val from: String,
        ) : Hint

        /** "<app> already sees the real <to>. Not needed." Save still works, as in 2.1. */
        public data class AlreadyVisible(
            val to: String,
        ) : Hint
    }

    public fun hint(
        file: RuleFile,
        name: String,
        from: String?,
        to: String?,
    ): Hint? {
        if (from != null && Exports.isExported(file, name, from)) return Hint.Duplicate(from)
        val rule = file.rule(name) ?: return null
        if (to == null) return null
        val visible =
            when (FolderRules.state(file.templates, rule.mount, to)) {
                FolderState.Visible, is FolderState.ViaTemplate, is FolderState.Inherited -> true
                else -> false
            }
        return if (visible) Hint.AlreadyVisible(to) else null
    }

    /** Save is enabled once both folders are chosen and the source isn't exported yet. */
    public fun canSave(
        file: RuleFile,
        name: String,
        from: String?,
        to: String?,
    ): Boolean = from != null && to != null && !Exports.isExported(file, name, from)

    /** Folders offered in S6's pickers: [listed] without anything inside `Android` (2.1). */
    public fun pickable(listed: List<String>): List<String> = listed.filterNot { FolderRules.within(it, "Android") }
}

internal fun RuleFile.rootObject(): JsonObject = document.root as JsonObject

/** The same file with a new root, through the document so its surrounding whitespace stays. */
internal fun RuleFile.withRootObject(root: JsonValue): RuleFile =
    if (root === document.root) this else RuleFile.parse(document.withRoot(root).toBytes())
