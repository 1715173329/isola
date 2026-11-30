package io.github.nongfsq.isola.core.restart

import io.github.nongfsq.isola.core.access.AccessFile
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.json.JsonArray
import io.github.nongfsq.isola.core.json.JsonNumber
import io.github.nongfsq.isola.core.json.JsonObject
import io.github.nongfsq.isola.core.json.JsonString
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.core.sirm.BackendStatus

/**
 * "Restart apps after a change" (2.1's `restartApps`): after a saved change, the apps whose
 * rules changed are force-stopped (`sirm.sh force-stop`, user 0), so their next launch picks
 * up the new mounts. The rules here are the 2.1 WebUI's `changedNames` and `stopApps`.
 */
public object RestartApps {
    /** The root managers 2.1 never stops (`MANAGERS`): the WebUI ran inside them. */
    public val MANAGERS: Set<String> = setOf("com.rifsxd.ksunext", "me.weishu.kernelsu")

    /**
     * Whether a saved change stops apps, as 2.1's pump does: after the backend loaded it
     * ([loaded]), or when the file was only saved and the backend is Isola Engine with
     * `isolad` stopped, because the engine isolates at app start even while it is down. Never
     * after a failed load, and never while Storage Isolation's server is stopped.
     */
    public fun applies(
        loaded: Boolean,
        backend: BackendStatus?,
    ): Boolean =
        loaded ||
            (backend?.kind == BackendKind.ENGINE && backend.condition == BackendCondition.STOPPED)

    /**
     * The rule names whose effect changed from [before] to [after] (2.1's `changedNames`): a
     * user-0 `packages[]` entry added, removed or changed; an export (`observers[]`, by `id`)
     * added, removed or changed, for its `package_name`; a rule's system-providers override
     * changed.
     */
    public fun changedNames(
        before: RuleFile,
        after: RuleFile,
    ): Set<String> {
        val names = LinkedHashSet<String>()
        val a = user0Rules(before)
        val b = user0Rules(after)
        for ((name, rule) in b) if (a[name] != rule) names += name
        for (name in a.keys) if (name !in b) names += name
        val oa = observers(before)
        val ob = observers(after)
        for ((id, o) in ob) if (oa[id] != o) o.string("package_name")?.let(names::add)
        for ((id, o) in oa) if (id !in ob) o.string("package_name")?.let(names::add)
        for (name in b.keys) {
            if (AccessFile.providers(before, name) != AccessFile.providers(after, name)) names += name
        }
        return names
    }

    /**
     * The packages to stop for [names] (2.1's `stopApps`): each installed package of a rule (every
     * member of a `shared-<id>` rule), less [keep] and [MANAGERS]. A rule with no installed
     * app stops nothing. In first-seen order, each package once.
     */
    public fun targets(
        names: Collection<String>,
        apps: List<InstalledApp>,
        keep: Set<String> = emptySet(),
    ): List<String> {
        val out = LinkedHashSet<String>()
        for (name in names) {
            apps.filter { it.ruleName == name }.forEach { out += it.pkg }
        }
        out.removeAll(MANAGERS)
        out.removeAll(keep)
        return out.toList()
    }
}

/** User-0 `packages[]` entries by `package_name`, the last one winning as in 2.1's `Map`. */
private fun user0Rules(file: RuleFile): Map<String, JsonObject> =
    array(root(file), "packages")
        .filter { (it["user_id"] as? JsonNumber)?.literal == "0" }
        .mapNotNull { r -> r.string("package_name")?.let { it to r } }
        .toMap()

/** `observers[]` entries by `id`. */
private fun observers(file: RuleFile): Map<String, JsonObject> =
    array(root(file), "observers").mapNotNull { o -> o.idKey()?.let { it to o } }.toMap()

/** 2.1 keys observers by `o.id` whatever its type; the JSON text keeps `1` and `"1"` apart. */
private fun JsonObject.idKey(): String? = this["id"]?.toJson()

private fun root(file: RuleFile): JsonObject = file.document.root as JsonObject

private fun array(
    obj: JsonObject,
    key: String,
): List<JsonObject> = (obj[key] as? JsonArray)?.items.orEmpty().filterIsInstance<JsonObject>()

private fun JsonObject.string(key: String): String? = (this[key] as? JsonString)?.value
