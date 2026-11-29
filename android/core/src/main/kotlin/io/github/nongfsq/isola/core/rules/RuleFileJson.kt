package io.github.nongfsq.isola.core.rules

import io.github.nongfsq.isola.core.json.JsonArray
import io.github.nongfsq.isola.core.json.JsonBoolean
import io.github.nongfsq.isola.core.json.JsonNumber
import io.github.nongfsq.isola.core.json.JsonObject
import io.github.nongfsq.isola.core.json.JsonString

// Tree helpers for RuleFile's edits. Each returns the same instance when nothing changes,
// so an edit that is not one keeps the original bytes.

/** A new rule as Isola 2.x writes it: `{"mount_dirs":{"flags":0},"package_name":…,"enabled":true,"user_id":0}`. */
internal fun newRule(name: String): JsonObject =
    JsonObject.of(
        "mount_dirs" to JsonObject.of("flags" to JsonNumber(0)),
        "package_name" to JsonString(name),
        "enabled" to JsonBoolean.TRUE,
        "user_id" to JsonNumber(0),
    )

internal fun JsonObject.isUser0(): Boolean = (this["user_id"] as? JsonNumber)?.literal == "0"

internal fun JsonObject.isUser0OrUnset(): Boolean = (this["user_id"] as? JsonNumber)?.literal?.let { it == "0" } ?: true

/** Drops the objects in the array at [key] that fail [keep]; returns this object when nothing goes. */
internal fun JsonObject.withFiltered(
    key: String,
    keep: (JsonObject) -> Boolean,
): JsonObject {
    var list = this[key] as? JsonArray ?: return this
    val start = list
    for (i in list.size - 1 downTo 0) {
        val item = list[i] as? JsonObject ?: continue
        if (!keep(item)) list = list.removeAt(i)
    }
    return if (list === start) this else with(key, list)
}
