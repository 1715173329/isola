package io.github.nongfsq.isola.core.rules

import io.github.nongfsq.isola.core.Fixtures
import io.github.nongfsq.isola.core.json.JsonSyntaxException
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RuleFileTest {
    private val sampleBytes = File(Fixtures.devDir, "sample-configuration.json").readBytes()
    private val sampleText = sampleBytes.toString(Charsets.UTF_8)
    private val sample = RuleFile.parse(sampleBytes)

    @Test
    fun `an untouched file serializes to its bytes`() {
        assertContentEquals(sampleBytes, sample.toBytes())
        assertEquals(RuleFile.parse(sampleBytes), sample)
    }

    /**
     * The AVD seed (the engine's fictional p2 fixture), as in the NA2 sitting: compact JSON
     * with one trailing newline. Untouched, every byte comes back, the newline included. An
     * appended rule gives 2.1's `JSON.stringify` output plus that newline: the one intended
     * difference from 2.1, whose WebUI drops it.
     */
    @Test
    fun `the AVD seed keeps its trailing newline, untouched and edited`() {
        val bytes = Fixtures.resource("na2/p2-seed.json")
        val text = bytes.toString(Charsets.UTF_8)
        assertTrue(text.endsWith("}\n") && !text.endsWith("\n\n"))
        val seed = RuleFile.parse(bytes)
        assertContentEquals(bytes, seed.toBytes())
        val rule =
            "{\"mount_dirs\":{\"flags\":0},\"package_name\":\"io.github.nongfsq.isola\"," +
                "\"enabled\":true,\"user_id\":0}"
        val last = "\"package_name\":\"com.example.social\",\"enabled\":false,\"user_id\":0}"
        val stringified = text.removeSuffix("\n").replace("$last]", "$last,$rule]")
        val edited = seed.withEnabled("io.github.nongfsq.isola", true).toBytes().toString(Charsets.UTF_8)
        assertEquals(stringified + "\n", edited)
        assertContentEquals(
            bytes,
            RuleFile.parse(edited.toByteArray()).withoutRule("io.github.nongfsq.isola").toBytes(),
        )
    }

    @Test
    fun `reads user-0 rules and templates`() {
        assertEquals(
            listOf(
                "com.tencent.mm",
                "com.quark.clouddrive",
                "shared-com.eusoft",
                "tv.danmaku.bili",
                "com.tencent.mobileqq",
                "com.alicloud.databox",
                "com.example.reader",
            ),
            sample.rules.map { it.name },
        )
        assertEquals(MountDirs(listOf("BUILT_IN_PHOTOS"), listOf("Books")), sample.rule("com.alicloud.databox")?.mount)
        assertEquals(false, sample.rule("com.tencent.mobileqq")?.enabled)
        assertEquals(listOf("BUILT_IN_PHOTOS", "BUILT_IN_MUSIC", "BUILT_IN_DOWNLOADS"), sample.templates.map { it.id })
        assertEquals(listOf("DCIM", "Pictures"), sample.templates.first().folders)
    }

    @Test
    fun `toggling a rule changes only its enabled value`() {
        val on = sample.withEnabled("com.tencent.mobileqq", true)
        val expected =
            sampleText.replace(
                "\"package_name\":\"com.tencent.mobileqq\",\"enabled\":false",
                "\"package_name\":\"com.tencent.mobileqq\",\"enabled\":true",
            )
        assertEquals(expected, on.toBytes().toString(Charsets.UTF_8))
        assertContentEquals(sampleBytes, on.withEnabled("com.tencent.mobileqq", false).toBytes())
    }

    @Test
    fun `a new rule is appended as Isola 2_x writes it`() {
        val added = sample.withEnabled("com.example.new", true).toBytes().toString(Charsets.UTF_8)
        val rule = "{\"mount_dirs\":{\"flags\":0},\"package_name\":\"com.example.new\",\"enabled\":true,\"user_id\":0}"
        val anchor = "\"package_name\":\"com.example.reader\",\"enabled\":true,\"user_id\":0}"
        assertEquals(sampleText.replace(anchor, "$anchor,$rule"), added)
        assertSame(sample, sample.withEnabled("com.example.none", false))
    }

    @Test
    fun `mount edits update flags in place and drop empty lists`() {
        val noPhotos = sample.withMount("com.alicloud.databox", MountDirs(customDirs = listOf("Books")))
        val text = noPhotos.toBytes().toString(Charsets.UTF_8)
        assertTrue(
            "{\"mount_dirs\":{\"flags\":2,\"custom_dirs\":[\"Books\"]},\"package_name\":\"com.alicloud.databox\"" in
                text,
        )
        val back = noPhotos.withMount("com.alicloud.databox", MountDirs(listOf("BUILT_IN_PHOTOS"), listOf("Books")))
        assertTrue(
            "{\"flags\":3,\"custom_dirs\":[\"Books\"],\"template_ids\":[\"BUILT_IN_PHOTOS\"]}" in
                back.toBytes().toString(Charsets.UTF_8),
            "re-added keys go to the end, as in 2.x",
        )
        assertSame(
            sample,
            sample.withMount("com.alicloud.databox", MountDirs(listOf("BUILT_IN_PHOTOS"), listOf("Books"))),
        )
        assertSame(sample, sample.withMount("no.such.rule", MountDirs()))
    }

    @Test
    fun `fields Isola does not know survive edits unchanged`() {
        val bytes = Fixtures.resource("rulefiles/escapes.json")
        val text = bytes.toString(Charsets.UTF_8)
        val edited =
            RuleFile
                .parse(bytes)
                .withEnabled("com.example.reader", false)
                .toBytes()
                .toString(Charsets.UTF_8)
        assertEquals(
            text.replace("\"enabled\":true,\"user_id\":0,\"extra", "\"enabled\":false,\"user_id\":0,\"extra"),
            edited,
        )
    }

    @Test
    fun `pretty files keep their layout when edited`() {
        for (name in listOf("pretty-2space.json", "pretty-crlf-tabs.json")) {
            val bytes = Fixtures.resource("rulefiles/$name")
            val file = RuleFile.parse(bytes)
            val edited = file.withEnabled("com.example.notes", true)
            val before = bytes.toString(Charsets.UTF_8)
            val after = edited.toBytes().toString(Charsets.UTF_8)
            assertEquals(before.length - 1, after.length, name)
            assertEquals(
                before.substringAfter("com.example.notes"),
                after.substringAfter("com.example.notes").replaceFirst("true", "false"),
            )
            assertNotEquals(file, edited)
        }
    }

    @Test
    fun `rules for other users and odd entries are skipped`() {
        val text =
            "{\"packages\":[{\"package_name\":\"a\",\"user_id\":10,\"enabled\":true},1," +
                "{\"package_name\":\"b\",\"enabled\":true},{\"package_name\":\"c\",\"user_id\":0,\"enabled\":true}]}"
        val file = RuleFile.parse(text.toByteArray())
        assertEquals(listOf("c" to 3), file.rules.map { it.name to it.index })
        assertNull(file.rule("a"))
        assertEquals(MountDirs(), file.rule("c")?.mount)
    }

    @Test
    fun `flag bits decide which lists count`() {
        val text =
            "{\"packages\":[{\"package_name\":\"p\",\"user_id\":0,\"enabled\":true," +
                "\"mount_dirs\":{\"flags\":2,\"template_ids\":[\"T\"],\"custom_dirs\":[\"Books\"]}}]}"
        assertEquals(MountDirs(customDirs = listOf("Books")), RuleFile.parse(text.toByteArray()).rule("p")?.mount)
    }

    @Test
    fun `a root that is not an object is rejected`() {
        assertFailsWith<RuleFileException> { RuleFile.parse("[]".toByteArray()) }
        assertFailsWith<JsonSyntaxException> { RuleFile.parse("{".toByteArray()) }
    }
}
