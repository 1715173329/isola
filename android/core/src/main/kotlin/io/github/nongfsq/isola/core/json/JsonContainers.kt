package io.github.nongfsq.isola.core.json

/**
 * One member of a container with the whitespace around it: [lead] sits after the
 * opening bracket or the comma before it, [trail] before the comma after it or the
 * closing bracket.
 */
internal class Slot<out T>(
    val lead: String,
    val item: T,
    val trail: String,
)

/** An object member: key token and the whitespace on both sides of the colon. */
internal class Member(
    val key: JsonString,
    val beforeColon: String,
    val afterColon: String,
    val value: JsonValue,
) {
    fun withValue(newValue: JsonValue): Member = Member(key, beforeColon, afterColon, newValue)
}

internal object Layout {
    /**
     * Appends [item] laid out like its siblings: the new last slot takes the old
     * last slot's lead and closing whitespace, and the old last slot takes an inner
     * separator. A container that was empty gets a compact member.
     */
    fun <T> append(
        slots: List<Slot<T>>,
        item: T,
    ): List<Slot<T>> {
        if (slots.isEmpty()) return listOf(Slot("", item, ""))
        val last = slots.last()
        val innerTrail = if (slots.size >= 2) slots[slots.size - 2].trail else ""
        return slots.dropLast(1) + Slot(last.lead, last.item, innerTrail) + Slot(last.lead, item, last.trail)
    }

    /** Removes one slot; its neighbour inherits the opening or closing whitespace it held. */
    fun <T> removeAt(
        slots: List<Slot<T>>,
        index: Int,
    ): List<Slot<T>> {
        val removed = slots[index]
        val out = slots.toMutableList()
        out.removeAt(index)
        if (out.isNotEmpty()) {
            if (index == slots.lastIndex) {
                val prev = out.last()
                out[out.lastIndex] = Slot(prev.lead, prev.item, removed.trail)
            } else if (index == 0) {
                val next = out[0]
                out[0] = Slot(removed.lead, next.item, next.trail)
            }
        }
        return out
    }

    fun <T> replace(
        slots: List<Slot<T>>,
        index: Int,
        item: T,
    ): List<Slot<T>> {
        val old = slots[index]
        return slots.toMutableList().also { it[index] = Slot(old.lead, item, old.trail) }
    }
}

/**
 * A JSON object. Members keep their order and formatting. A key that appears more
 * than once is kept as written; lookups and edits use its last occurrence, as Gson
 * (the official app's parser) does.
 */
public class JsonObject internal constructor(
    internal val slots: List<Slot<Member>>,
    private val emptyInner: String,
) : JsonValue() {
    public val size: Int get() = slots.size

    /** Keys in file order, duplicates included. */
    public val keys: List<String> get() = slots.map { it.item.key.value }

    /** Members in file order, duplicates included. */
    public val entries: List<Pair<String, JsonValue>> get() = slots.map { it.item.key.value to it.item.value }

    public operator fun get(key: String): JsonValue? = slots.lastOrNull { it.item.key.value == key }?.item?.value

    public operator fun contains(key: String): Boolean = slots.any { it.item.key.value == key }

    /**
     * Sets [key] to [value]. An existing member keeps its place and whitespace; a
     * new member goes at the end. Setting a value equal to the current one returns
     * this object unchanged, so its bytes stay as they were.
     */
    public fun with(
        key: String,
        value: JsonValue,
    ): JsonObject {
        val index = slots.indexOfLast { it.item.key.value == key }
        return when {
            index < 0 -> JsonObject(Layout.append(slots, Member(JsonString(key), "", "", value)), "")
            slots[index].item.value == value -> this
            else -> JsonObject(Layout.replace(slots, index, slots[index].item.withValue(value)), emptyInner)
        }
    }

    /** Removes every member named [key]; returns this object when there is none. */
    public fun without(key: String): JsonObject {
        var out = slots
        for (i in slots.indices.reversed()) {
            if (slots[i].item.key.value == key) out = Layout.removeAt(out, i)
        }
        return if (out === slots) this else JsonObject(out, "")
    }

    override fun writeTo(out: StringBuilder) {
        out.append('{')
        if (slots.isEmpty()) out.append(emptyInner)
        slots.forEachIndexed { i, slot ->
            if (i > 0) out.append(',')
            out.append(slot.lead)
            slot.item.key.writeTo(out)
            out.append(slot.item.beforeColon).append(':').append(slot.item.afterColon)
            slot.item.value.writeTo(out)
            out.append(slot.trail)
        }
        out.append('}')
    }

    override fun equals(other: Any?): Boolean = other is JsonObject && other.entries == entries

    override fun hashCode(): Int = entries.hashCode()

    public companion object {
        public val EMPTY: JsonObject = JsonObject(emptyList(), "")

        /** A compact object with these members in order. */
        public fun of(vararg members: Pair<String, JsonValue>): JsonObject =
            members.fold(EMPTY) { obj, (key, value) -> obj.with(key, value) }
    }
}

/** A JSON array. Items keep their order and formatting. */
public class JsonArray internal constructor(
    internal val slots: List<Slot<JsonValue>>,
    private val emptyInner: String,
) : JsonValue() {
    public val size: Int get() = slots.size

    public val items: List<JsonValue> get() = slots.map { it.item }

    public operator fun get(index: Int): JsonValue = slots[index].item

    /** The items as strings, or null when any item is not a string. */
    public fun stringsOrNull(): List<String>? = items.map { (it as? JsonString)?.value ?: return null }

    /** Replaces the item at [index]; an equal value returns this array unchanged. */
    public fun with(
        index: Int,
        value: JsonValue,
    ): JsonArray {
        if (slots[index].item == value) return this
        return JsonArray(Layout.replace(slots, index, value), emptyInner)
    }

    public operator fun plus(value: JsonValue): JsonArray = JsonArray(Layout.append(slots, value), "")

    public fun removeAt(index: Int): JsonArray = JsonArray(Layout.removeAt(slots, index), "")

    override fun writeTo(out: StringBuilder) {
        out.append('[')
        if (slots.isEmpty()) out.append(emptyInner)
        slots.forEachIndexed { i, slot ->
            if (i > 0) out.append(',')
            out.append(slot.lead)
            slot.item.writeTo(out)
            out.append(slot.trail)
        }
        out.append(']')
    }

    override fun equals(other: Any?): Boolean = other is JsonArray && other.items == items

    override fun hashCode(): Int = items.hashCode()

    public companion object {
        public val EMPTY: JsonArray = JsonArray(emptyList(), "")

        public fun of(vararg items: JsonValue): JsonArray = items.fold(EMPTY) { arr, item -> arr + item }

        public fun ofStrings(items: List<String>): JsonArray = items.fold(EMPTY) { arr, s -> arr + JsonString(s) }
    }
}
