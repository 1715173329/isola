package io.github.nongfsq.isola.core.access

import io.github.nongfsq.isola.core.json.JsonArray
import io.github.nongfsq.isola.core.json.JsonBoolean
import io.github.nongfsq.isola.core.json.JsonNumber
import io.github.nongfsq.isola.core.json.JsonObject
import io.github.nongfsq.isola.core.json.JsonString
import io.github.nongfsq.isola.core.json.JsonValue
import io.github.nongfsq.isola.core.rules.RuleFile

/**
 * The parts of the rule file the app page and the shared-folders screen read beyond
 * [RuleFile]'s own accessors (NA3.b): exports as paths, the private storage location, and
 * the per-app system-providers override. User 0 only, as in 2.x.
 */
public object AccessFile {
    /** Isola 2.x's private storage pattern when neither the rule nor the file sets one. */
    public const val DEFAULT_TARGET: String = "Android/data/%s/sdcard"

    /** [name]'s user-0 exports (`observers[]`), as source and target, in file order. */
    public fun exports(
        file: RuleFile,
        name: String,
    ): List<ExportPaths> =
        array(root(file), "observers").mapNotNull { o ->
            if (!o.user0OrUnset() || o.string("package_name") != name) return@mapNotNull null
            ExportPaths(o.string("source").orEmpty(), o.string("target").orEmpty(), o["enabled"] == JsonBoolean.TRUE)
        }

    /**
     * Where each of [packages] keeps its private storage, relative to internal storage: the
     * rule's `redirect_target`, else the file's `default_target`, else [DEFAULT_TARGET], with
     * `%s` replaced by the package (the 2.1 WebUI's `privRoot`).
     */
    public fun privateRoots(
        file: RuleFile,
        name: String,
        packages: List<String>,
    ): List<String> {
        val r = root(file)
        val rule = array(r, "packages").firstOrNull { it.user0() && it.string("package_name") == name }
        val pattern =
            rule?.string("redirect_target")?.ifEmpty { null }
                ?: r.string("default_target")?.ifEmpty { null }
                ?: DEFAULT_TARGET
        return packages.map { pattern.replace("%s", it) }
    }

    /** [name]'s system-providers setting (F1), from `enhanced_mode.package_override[]`. */
    public fun providers(
        file: RuleFile,
        name: String,
    ): ProviderMode {
        val em = root(file)["enhanced_mode"] as? JsonObject ?: return ProviderMode.DEFAULT
        val entry = array(em, "package_override").firstOrNull { it.overrideFor(name) } ?: return ProviderMode.DEFAULT
        return if (entry["app_interaction_fix"] == JsonBoolean.TRUE) ProviderMode.ISOLATED else ProviderMode.SHARED
    }

    /**
     * Sets [name]'s system-providers override, as the 2.1 WebUI's `setProv` means it:
     * [ProviderMode.DEFAULT] removes the app's entries, the other two set
     * `app_interaction_fix` (true for [ProviderMode.ISOLATED]).
     *
     * Unlike 2.1, an existing entry is edited in place (its other keys and its position
     * stay; repeats of it go), and nothing is created for [ProviderMode.DEFAULT], so an
     * edit that is no change keeps the file's bytes. A new entry is
     * `{"name":…,"app_interaction_fix":…,"user_id":0}`, appended, as in 2.1.
     */
    public fun withProviders(
        file: RuleFile,
        name: String,
        mode: ProviderMode,
    ): RuleFile {
        if (providers(file, name) == mode) return file
        val r = root(file)
        val em = r["enhanced_mode"] as? JsonObject ?: JsonObject.EMPTY
        val list = em["package_override"] as? JsonArray ?: JsonArray.EMPTY
        val next = overrideList(list, name, mode)
        val newEm = em.with("package_override", next)
        return withRoot(file, r.with("enhanced_mode", newEm))
    }

    private fun overrideList(
        list: JsonArray,
        name: String,
        mode: ProviderMode,
    ): JsonArray {
        val matches = list.items.indices.filter { (list[it] as? JsonObject)?.overrideFor(name) == true }
        var out = list
        // Drop every match but the first (all of them for DEFAULT), from the end so indices hold.
        val keepFirst = mode != ProviderMode.DEFAULT && matches.isNotEmpty()
        for (i in matches.asReversed()) {
            if (keepFirst && i == matches.first()) continue
            out = out.removeAt(i)
        }
        if (mode == ProviderMode.DEFAULT) return out
        val fix = JsonBoolean.of(mode == ProviderMode.ISOLATED)
        return if (keepFirst) {
            val i = matches.first()
            out.with(i, (out[i] as JsonObject).with("app_interaction_fix", fix))
        } else {
            out +
                JsonObject.of(
                    "name" to JsonString(name),
                    "app_interaction_fix" to fix,
                    "user_id" to JsonNumber(0),
                )
        }
    }
}

// Tree helpers, private to this file so they never clash with another file's.

private fun root(file: RuleFile): JsonObject = file.document.root as JsonObject

/** The same file with a new root, through the document so its surrounding whitespace stays. */
private fun withRoot(
    file: RuleFile,
    root: JsonValue,
): RuleFile = if (root === file.document.root) file else RuleFile.parse(file.document.withRoot(root).toBytes())

private fun array(
    obj: JsonObject,
    key: String,
): List<JsonObject> = (obj[key] as? JsonArray)?.items.orEmpty().filterIsInstance<JsonObject>()

private fun JsonObject.string(key: String): String? = (this[key] as? JsonString)?.value

private fun JsonObject.user0(): Boolean = (this["user_id"] as? JsonNumber)?.literal == "0"

private fun JsonObject.user0OrUnset(): Boolean = (this["user_id"] as? JsonNumber)?.literal?.let { it == "0" } ?: true

private fun JsonObject.overrideFor(name: String): Boolean = string("name") == name && user0OrUnset()

/** The per-app system-providers setting [F1]: the 2.1 WebUI's `default`, `on` and `off`. */
public enum class ProviderMode {
    /** No override: the global `enhanced_mode.app_interaction_fix` applies. */
    DEFAULT,

    /** `app_interaction_fix: false`: Media Storage and Downloads see the real files. */
    SHARED,

    /** `app_interaction_fix: true`: they see only what the app itself may see. */
    ISOLATED,
}
