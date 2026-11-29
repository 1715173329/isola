package io.github.nongfsq.isola.core.json

/**
 * An immutable JSON value that remembers how it was written.
 *
 * Parsing keeps every token and every run of whitespace, so a value that is not
 * edited serializes back to exactly the text it was parsed from. Edits return new
 * values and touch only the bytes of the edited member. This is the rule file's
 * compatibility contract with the official app (AGENTS.md: every field Isola does
 * not edit is written back unchanged and in the same order).
 *
 * Equality is semantic: it compares keys, order and values, and ignores
 * whitespace and how a string was escaped. To check byte identity, compare
 * [JsonDocument.toBytes].
 */
public sealed class JsonValue {
    internal abstract fun writeTo(out: StringBuilder)

    /** The JSON text of this value, with its original formatting where it has one. */
    public fun toJson(): String = buildString { writeTo(this) }

    override fun toString(): String = toJson()
}

/** A string. [value] is decoded; the original token (with its escapes) is kept for output. */
public class JsonString internal constructor(
    public val value: String,
    private val token: String,
) : JsonValue() {
    public constructor(value: String) : this(value, JsonText.quote(value))

    override fun writeTo(out: StringBuilder) {
        out.append(token)
    }

    override fun equals(other: Any?): Boolean = other is JsonString && other.value == value

    override fun hashCode(): Int = value.hashCode()
}

/**
 * A number, kept as its literal text so `1.0`, `1e2` and `-0` survive unchanged.
 * Two numbers are equal when their literals are equal.
 */
public class JsonNumber internal constructor(
    public val literal: String,
) : JsonValue() {
    public constructor(value: Long) : this(value.toString())

    public constructor(value: Int) : this(value.toString())

    /** The value as an Int when the literal is an integer in range, else null. */
    public fun toIntOrNull(): Int? = literal.toIntOrNull()

    /** The value as a Long when the literal is an integer in range, else null. */
    public fun toLongOrNull(): Long? = literal.toLongOrNull()

    override fun writeTo(out: StringBuilder) {
        out.append(literal)
    }

    override fun equals(other: Any?): Boolean = other is JsonNumber && other.literal == literal

    override fun hashCode(): Int = literal.hashCode()
}

/** `true` or `false`. */
public class JsonBoolean private constructor(
    public val value: Boolean,
) : JsonValue() {
    override fun writeTo(out: StringBuilder) {
        out.append(if (value) "true" else "false")
    }

    public companion object {
        public val TRUE: JsonBoolean = JsonBoolean(true)
        public val FALSE: JsonBoolean = JsonBoolean(false)

        public fun of(value: Boolean): JsonBoolean = if (value) TRUE else FALSE
    }
}

/** `null`. */
public object JsonNull : JsonValue() {
    override fun writeTo(out: StringBuilder) {
        out.append("null")
    }
}
