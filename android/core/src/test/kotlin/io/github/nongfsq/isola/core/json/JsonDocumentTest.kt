package io.github.nongfsq.isola.core.json

import io.github.nongfsq.isola.core.Fixtures
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class JsonDocumentTest {
    private fun assertRoundTrip(
        bytes: ByteArray,
        name: String,
    ) {
        assertContentEquals(bytes, JsonDocument.parse(bytes).toBytes(), "round trip changed $name")
    }

    @Test
    fun `dev rule files round-trip byte for byte`() {
        val files = Fixtures.devRuleFiles()
        assertTrue(files.isNotEmpty(), "no *.json in ${Fixtures.devDir}")
        for (f in files) {
            val bytes = f.readBytes()
            assertRoundTrip(bytes, f.name)
            assertRoundTrip(bytes + "\n".toByteArray(), "${f.name} with a trailing newline")
            assertRoundTrip(bytes + "\r\n".toByteArray(), "${f.name} with a trailing CRLF")
            assertRoundTrip(" \n".toByteArray() + bytes, "${f.name} with leading whitespace")
        }
    }

    @Test
    fun `fixture rule files round-trip byte for byte`() {
        val names = Fixtures.resourceNames("rulefiles")
        assertTrue(names.size >= 3)
        for (name in names) assertRoundTrip(Fixtures.resource("rulefiles/$name"), name)
    }

    @Test
    fun `a byte order mark is kept`() {
        assertRoundTrip(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "{}".toByteArray(), "BOM")
    }

    @Test
    fun `values decode while tokens stay as written`() {
        val root = JsonDocument.parse(Fixtures.resource("rulefiles/escapes.json")).root as JsonObject
        assertEquals("café = 'ok' / \"q\" \\ \t", (root["note"] as JsonString).value)
        assertEquals("😀 ü 中文", (root["emoji"] as JsonString).value)
        val nums = (root["nums"] as JsonArray).items.map { (it as JsonNumber).literal }
        assertEquals(listOf("0", "-0", "1.0", "1e2", "1E+2", "-3.25e-7", "12345678901234567890"), nums)
        assertEquals(JsonNumber(2), root["dup"], "a duplicate key reads as its last occurrence")
        assertEquals(
            listOf("version", "misc", "note", "emoji", "nums", "empty", "nil", "dup", "dup"),
            root.keys.take(9),
        )
        assertSame(JsonNull, root["nil"])
    }

    @Test
    fun `invalid JSON is rejected`() {
        val bad =
            listOf(
                "",
                " ",
                "{",
                "{\"a\":1,}",
                "[1,]",
                "{'a':1}",
                "{\"a\" 1}",
                "// c\n{}",
                "{} {}",
                "01",
                "1.",
                "-",
                "1e",
                "NaN",
                "tru",
                "\"a\u0001\"",
                "\"\\x\"",
                "\"\\u12\"",
                "\"\\u+123\"",
                "\"open",
                "{\"a\":1}x",
                "[1 2]",
            )
        for (text in bad) assertFailsWith<JsonSyntaxException>("accepted: $text") { JsonDocument.parse(text) }
    }

    @Test
    fun `malformed UTF-8 is rejected, not replaced`() {
        assertFailsWith<JsonSyntaxException> {
            JsonDocument.parse(byteArrayOf('"'.code.toByte(), 0xC3.toByte(), '"'.code.toByte()))
        }
    }

    @Test
    fun `deep nesting is refused instead of overflowing the stack`() {
        assertFailsWith<JsonSyntaxException> { JsonDocument.parse("[".repeat(100_000)) }
        JsonDocument.parse("[".repeat(200) + "]".repeat(200))
    }

    @Test
    fun `editing one member keeps every other byte`() {
        val text = "{\"a\" : 1,\n  \"b\":[ 1 , 2 ],\"c\":\"\\u003d\"}\n"
        val doc = JsonDocument.parse(text)
        val root = doc.root as JsonObject
        val edited = doc.withRoot(root.with("a", JsonNumber(5)))
        assertEquals(text.replace("\"a\" : 1", "\"a\" : 5"), edited.toText())
    }

    @Test
    fun `setting an equal value returns the same instance`() {
        val root = JsonDocument.parse("{\"s\":\"\\u0041\",\"n\":[1, 2]}").root as JsonObject
        assertSame(root, root.with("s", JsonString("A")))
        assertSame(root, root.with("n", JsonArray.of(JsonNumber(1), JsonNumber(2))))
    }

    @Test
    fun `appending follows the siblings' layout`() {
        val pretty = "{\n  \"a\": 1,\n  \"b\": 2\n}"
        val obj = JsonDocument.parse(pretty).root as JsonObject
        assertEquals("{\n  \"a\": 1,\n  \"b\": 2,\n  \"c\":3\n}", obj.with("c", JsonNumber(3)).toJson())
        val one = JsonDocument.parse("[\n  1\n]").root as JsonArray
        assertEquals("[\n  1,\n  2\n]", (one + JsonNumber(2)).toJson())
        assertEquals(
            "{\"x\":true}",
            (JsonDocument.parse("{ }").root as JsonObject).with("x", JsonBoolean.TRUE).toJson(),
        )
    }

    @Test
    fun `removing keeps the remaining layout`() {
        val obj = JsonDocument.parse("{\n  \"a\": 1,\n  \"b\": 2\n}").root as JsonObject
        assertEquals("{\n  \"a\": 1\n}", obj.without("b").toJson())
        assertEquals("{\n  \"b\": 2\n}", obj.without("a").toJson())
        assertEquals("{}", obj.without("a").without("b").toJson())
        assertSame(obj, obj.without("zzz"))
        val dup = JsonDocument.parse("{\"d\":1,\"x\":0,\"d\":2}").root as JsonObject
        assertEquals("{\"x\":0}", dup.without("d").toJson())
        val arr = JsonDocument.parse("[1, 2, 3]").root as JsonArray
        assertEquals("[1, 3]", arr.removeAt(1).toJson())
        assertEquals("[1, 2]", arr.removeAt(2).toJson())
    }

    @Test
    fun `new strings are escaped and parse back`() {
        val tricky = "q\"b\\s/\n\t\u0001é😀"
        val text = JsonString(tricky).toJson()
        assertEquals("\"q\\\"b\\\\s/\\n\\t\\u0001é😀\"", text)
        assertEquals(tricky, (JsonDocument.parse(text).root as JsonString).value)
    }

    @Test
    fun `equality is semantic, bytes are not`() {
        val a = JsonDocument.parse("{\"a\": [1, \"x\"]}")
        val b = JsonDocument.parse("{\"a\":[1,\"\\u0078\"]}")
        assertEquals(a.root, b.root)
        assertEquals(a.root.hashCode(), b.root.hashCode())
        assertTrue(!a.toBytes().contentEquals(b.toBytes()))
    }
}
