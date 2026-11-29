package io.github.nongfsq.isola.core.rules

import io.github.nongfsq.isola.core.Fixtures
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** The NA2 additions to [RuleFile]: every user's rules, export counts, and removing a rule. */
class RuleFileEditsTest {
    private val bytes = Fixtures.resource("na2/edits.json")
    private val file = RuleFile.parse(bytes)

    @Test
    fun `allRules lists every user's rules in file order`() {
        assertEquals(
            listOf(
                RuleKey("0", "com.example.gone", true),
                RuleKey("0", "com.example.keep", false),
                RuleKey("10", "com.example.gone", true),
            ),
            file.allRules,
        )
        assertEquals("10:com.example.gone", file.allRules.last().key)
    }

    @Test
    fun `exportCount counts user-0 observers, a missing user_id counting as 0`() {
        assertEquals(1, file.exportCount("com.example.gone"))
        assertEquals(1, file.exportCount("com.example.keep"))
        assertEquals(0, file.exportCount("com.example.none"))
    }

    @Test
    fun `withoutRule drops the user-0 rule, its exports and its override, and nothing else`() {
        val expected = Fixtures.resource("na2/edits-without-gone.json").toString(Charsets.UTF_8)
        assertEquals(expected, file.withoutRule("com.example.gone").toBytes().toString(Charsets.UTF_8))
    }

    @Test
    fun `withoutRule of a name with no rule is the same file`() {
        assertSame(file, file.withoutRule("com.example.none"))
        assertContentEquals(bytes, file.withoutRule("com.example.none").toBytes())
    }

    @Test
    fun `pretty-printed files keep their layout around a removed rule`() {
        val pretty =
            "{\n  \"packages\": [\n    {\"package_name\": \"a\", \"user_id\": 0},\n" +
                "    {\"package_name\": \"b\", \"user_id\": 0}\n  ],\n  \"mount_dirs_templates\": []\n}\n"
        val out =
            RuleFile
                .parse(pretty.toByteArray())
                .withoutRule("a")
                .toBytes()
                .toString(Charsets.UTF_8)
        assertEquals(1, RuleFile.parse(out.toByteArray()).rules.size)
        assertEquals(
            "b",
            RuleFile
                .parse(out.toByteArray())
                .rules
                .single()
                .name,
        )
        assertEquals(true, out.endsWith("}\n"))
    }
}
