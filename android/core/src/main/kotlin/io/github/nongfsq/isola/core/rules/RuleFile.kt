package io.github.nongfsq.isola.core.rules

import io.github.nongfsq.isola.core.json.JsonArray
import io.github.nongfsq.isola.core.json.JsonBoolean
import io.github.nongfsq.isola.core.json.JsonDocument
import io.github.nongfsq.isola.core.json.JsonNumber
import io.github.nongfsq.isola.core.json.JsonObject
import io.github.nongfsq.isola.core.json.JsonString
import io.github.nongfsq.isola.core.json.JsonSyntaxException
import io.github.nongfsq.isola.core.json.JsonValue

/** The rule file parsed, but its root is not an object. */
public class RuleFileException(
    message: String,
) : IllegalArgumentException(message)

/** A shared-folder template (`mount_dirs_templates[]`). */
public data class Template(
    val id: String,
    val folders: List<String>,
    val title: String,
)

/** One `packages[]` entry for user 0, at [index] in the array. */
public data class Rule(
    val index: Int,
    val name: String,
    val enabled: Boolean,
    val mount: MountDirs,
)

/**
 * One `packages[]` entry of any user, as a backend reports it: `<user>:<name>`.
 * [user] is the `user_id` literal; entries without a number or a name are left out.
 */
public data class RuleKey(
    val user: String,
    val name: String,
    val enabled: Boolean,
) {
    val key: String get() = "$user:$name"
}

/**
 * Storage Isolation's `configuration.json` over an order-preserving tree.
 *
 * Every edit changes only the members it names. A file that is not edited
 * serializes to its original bytes, and two rule files are equal exactly when
 * their bytes are equal, which is what Undo (H2) and the SHA conflict check need.
 * Only user 0 is handled, as in Isola 2.x.
 */
public class RuleFile private constructor(
    public val document: JsonDocument,
) {
    private val root: JsonObject = document.root as? JsonObject ?: throw RuleFileException("the root is not an object")
    private val bytes: ByteArray by lazy { document.toBytes() }

    public fun toBytes(): ByteArray = bytes.copyOf()

    public val templates: List<Template> by lazy {
        (root["mount_dirs_templates"] as? JsonArray)?.items.orEmpty().mapNotNull { item ->
            val t = item as? JsonObject ?: return@mapNotNull null
            val id = (t["id"] as? JsonString)?.value ?: return@mapNotNull null
            val folders = (t["list"] as? JsonArray)?.items.orEmpty().mapNotNull { (it as? JsonString)?.value }
            Template(id, folders, (t["title"] as? JsonString)?.value.orEmpty())
        }
    }

    /** Rules for user 0 (`user_id` exactly 0), in file order. */
    public val rules: List<Rule> by lazy {
        packageList.items.mapIndexedNotNull { index, item ->
            val r = item as? JsonObject ?: return@mapIndexedNotNull null
            if ((r["user_id"] as? JsonNumber)?.literal != "0") return@mapIndexedNotNull null
            val name = (r["package_name"] as? JsonString)?.value ?: return@mapIndexedNotNull null
            Rule(index, name, r["enabled"] == JsonBoolean.TRUE, MountDirs.read(r["mount_dirs"] as? JsonObject))
        }
    }

    /**
     * Every `packages[]` entry with a numeric `user_id` and a `package_name`, in file
     * order. The load check uses these: a backend loads the rules of every user.
     */
    public val allRules: List<RuleKey> by lazy {
        packageList.items.mapNotNull { item ->
            val r = item as? JsonObject ?: return@mapNotNull null
            val user = (r["user_id"] as? JsonNumber)?.literal ?: return@mapNotNull null
            val name = (r["package_name"] as? JsonString)?.value ?: return@mapNotNull null
            RuleKey(user, name, r["enabled"] == JsonBoolean.TRUE)
        }
    }

    /** How many user-0 export rules (`observers[]`) [name] has, enabled or not. */
    public fun exportCount(name: String): Int =
        (root["observers"] as? JsonArray)?.items.orEmpty().count { item ->
            val o = item as? JsonObject ?: return@count false
            val user = (o["user_id"] as? JsonNumber)?.literal ?: "0"
            (o["package_name"] as? JsonString)?.value == name && user == "0"
        }

    /** The first user-0 rule named [name] (a package, or `shared-<sharedUserId>`). */
    public fun rule(name: String): Rule? = rules.firstOrNull { it.name == name }

    /**
     * Turns isolation on or off for [name]. A missing rule is created as Isola 2.x
     * does: `{"mount_dirs":{"flags":0},"package_name":…,"enabled":true,"user_id":0}`,
     * appended to `packages`. Turning off a missing rule changes nothing.
     */
    public fun withEnabled(
        name: String,
        enabled: Boolean,
    ): RuleFile {
        val rule = rule(name)
        return when {
            rule != null -> editRule(rule) { it.with("enabled", JsonBoolean.of(enabled)) }
            !enabled -> this
            else -> withRoot(root.with("packages", packageList + newRule(name)))
        }
    }

    /**
     * Writes [mount] into the rule's `mount_dirs`: `flags` is updated in place, and
     * `template_ids` and `custom_dirs` are set, or removed when empty. Other keys in
     * `mount_dirs` stay. Returns this file when [name] has no rule.
     */
    public fun withMount(
        name: String,
        mount: MountDirs,
    ): RuleFile {
        val rule = rule(name) ?: return this
        return editRule(rule) { r ->
            var md = r["mount_dirs"] as? JsonObject ?: JsonObject.EMPTY
            md = md.with("flags", JsonNumber(mount.flags))
            md =
                if (mount.templateIds.isEmpty()) {
                    md.without(
                        "template_ids",
                    )
                } else {
                    md.with("template_ids", JsonArray.ofStrings(mount.templateIds))
                }
            md =
                if (mount.customDirs.isEmpty()) {
                    md.without(
                        "custom_dirs",
                    )
                } else {
                    md.with("custom_dirs", JsonArray.ofStrings(mount.customDirs))
                }
            r.with("mount_dirs", md)
        }
    }

    /**
     * Removes [name]'s user-0 rule, its export rules (`observers[]`) and its
     * `enhanced_mode.package_override` entries, as the 2.1 WebUI does for a rule whose
     * app isn't installed. Everything else stays byte for byte.
     */
    public fun withoutRule(name: String): RuleFile {
        var r = root
        r = r.withFiltered("packages") { !(it.isUser0() && (it["package_name"] as? JsonString)?.value == name) }
        r = r.withFiltered("observers") { !(it.isUser0OrUnset() && (it["package_name"] as? JsonString)?.value == name) }
        val em = r["enhanced_mode"] as? JsonObject
        if (em != null) {
            val filtered =
                em.withFiltered("package_override") {
                    !(
                        it.isUser0OrUnset() &&
                            (it["name"] as? JsonString)?.value == name
                    )
                }
            if (filtered !== em) r = r.with("enhanced_mode", filtered)
        }
        return withRoot(r)
    }

    private val packageList: JsonArray get() = root["packages"] as? JsonArray ?: JsonArray.EMPTY

    private fun editRule(
        rule: Rule,
        edit: (JsonObject) -> JsonObject,
    ): RuleFile {
        val list = packageList
        return withRoot(root.with("packages", list.with(rule.index, edit(list[rule.index] as JsonObject))))
    }

    private fun withRoot(newRoot: JsonValue): RuleFile =
        if (newRoot ===
            root
        ) {
            this
        } else {
            RuleFile(document.withRoot(newRoot))
        }

    override fun equals(other: Any?): Boolean = other is RuleFile && other.bytes.contentEquals(bytes)

    override fun hashCode(): Int = bytes.contentHashCode()

    public companion object {
        /** Parses the file's bytes. Throws [JsonSyntaxException] or [RuleFileException]. */
        public fun parse(bytes: ByteArray): RuleFile = RuleFile(JsonDocument.parse(bytes))
    }
}
