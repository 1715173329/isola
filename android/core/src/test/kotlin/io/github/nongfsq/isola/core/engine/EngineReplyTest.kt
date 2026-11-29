package io.github.nongfsq.isola.core.engine

import io.github.nongfsq.isola.core.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** CONTROL-API api=1: records, exit codes 0 and 2–7, unknown keys and kinds, missing `end`. */
class EngineReplyTest {
    /** One golden file: `rc=`, `--- stdout`, `--- stderr` (see the fixture README). */
    private fun golden(name: String): EngineReply {
        val lines = Fixtures.resource("engine/$name.txt").toString(Charsets.UTF_8).split("\n")
        val rc = lines.first { it.startsWith("rc=") }.removePrefix("rc=").toInt()
        val out = lines.indexOf("--- stdout")
        val err = lines.indexOf("--- stderr")
        return EngineReply.parse(
            rc,
            lines.subList(out + 1, err).joinToString("\n"),
            lines.drop(err + 1).joinToString("\n"),
        )
    }

    private fun ok(name: String) = assertIs<EngineReply.Ok>(golden(name), name)

    @Test
    fun `every golden reply parses`() {
        for (name in Fixtures.resourceNames("engine").filter { it.endsWith(".txt") }) {
            val reply = golden(name.removeSuffix(".txt"))
            assertTrue(reply is EngineReply.Ok || reply is EngineReply.Failed, "$name: $reply")
        }
    }

    @Test
    fun version() {
        val reply = ok("02-version")
        assertEquals("0.1.0", reply.version)
        assertEquals(listOf("isolad"), reply.records.map { it.kind })
    }

    @Test
    fun status() {
        val snap = EngineSnapshot.from(ok("14-status"))
        assertEquals(EngineState.RUNNING, snap.engine?.state)
        assertNull(snap.engine?.pid, "the golden placeholder <pid> is not a number")
        assertEquals(2L, snap.engine?.generation)
        val rules = requireNotNull(snap.rules)
        assertEquals(RulesState.OK, rules.state)
        assertEquals(2 to 3, rules.active to rules.enabled)
        assertEquals(listOf("enhanced_mode", "simple_mounts", "kill_media_storage_on_start", "misc"), rules.ignored)
        assertNull(rules.error)
        assertEquals(HostInfo("magisk", "magisk", "off"), snap.host)
    }

    @Test
    fun rules() {
        val snap = EngineSnapshot.from(ok("15-rules"))
        assertEquals(
            listOf(RuleState.ACTIVE, RuleState.ACTIVE, RuleState.NOT_INSTALLED, RuleState.DISABLED),
            snap.ruleStatuses.map { it.state },
        )
        val first = snap.ruleStatuses.first()
        assertEquals(listOf("DCIM", "Pictures", "Books/Novels"), first.real)
        assertEquals(true, first.enabled)
        assertEquals("Android/data/%s/cache/sdcard", snap.ruleStatuses[1].target)
        assertEquals(emptyList(), snap.ruleStatuses[2].real)
        assertEquals(listOf(ObserverState.WATCHING, ObserverState.INACTIVE), snap.observers.map { it.state })
        assertEquals("not-installed", snap.observers[1].reason)
    }

    @Test
    fun `golden rules decode percent-encoding and the dash`() {
        val snap = EngineSnapshot.from(ok("33-golden-rules"))
        assertEquals(listOf("DCIM", "Movies", "Pictures", "Books/My Novels"), snap.ruleStatuses[0].real)
        assertEquals(RuleState.SHADOWED, snap.ruleStatuses[1].state)
        assertEquals("protected-app", snap.ruleStatuses[4].reason)
        val dash = snap.observers.single { it.id == "dash" }
        assertEquals("-", dash.source, "%2D is a literal dash, not empty")
        assertEquals("-", dash.mask)
        assertEquals("golden space%", snap.observers[1].id)
        assertEquals("\\.(txt|jpg)$", snap.observers[0].mask)
        assertEquals(4, snap.warnings.size)
        assertEquals("packages[7]: no package_name, skipped", snap.warnings[0])
    }

    @Test
    fun mounts() {
        val mounts = ok("22-mounts").all("mount").map(MountStatus::from)
        assertEquals(MountState.ISOLATED, mounts.first { it.primary && it.pkg == "dev.isola.probe" }.state)
        assertEquals(MountState.NOT_INSTALLED, mounts.single { it.pkg == "com.example.chat" }.state)
        assertTrue(mounts.none { it.needsRestart })
        val notRunning = MountStatus.from(ok("23-mounts-not-running").first("mount")!!)
        assertEquals(MountState.NOT_RUNNING, notRunning.state)
        assertNull(notRunning.pid)
    }

    @Test
    fun plan() {
        val plan = PlanDecision.from(ok("18-plan-isolate").first("plan")!!)
        assertTrue(plan.isolate)
        assertEquals("dev.isola.probe", plan.rule)
    }

    @Test
    fun `usage and permission failures`() {
        val usage = assertIs<EngineReply.Failed>(golden("03-usage-none"))
        assertEquals(EngineError.USAGE, usage.error)
        assertEquals("usage", usage.code)
        assertTrue(usage.message!!.startsWith("isolad status | rules |"))
        val perm = assertIs<EngineReply.Failed>(golden("30-nonroot-status"))
        assertEquals(EngineError.PERMISSION, perm.error)
        assertEquals("the control socket needs root", perm.message)
    }

    @Test
    fun `exit codes 3 to 6 map by number`() {
        val cases =
            mapOf(
                3 to EngineError.NOT_RUNNING,
                4 to EngineError.TIMEOUT_OR_PROTOCOL,
                5 to EngineError.REJECTED,
                6 to EngineError.REFUSED,
                1 to EngineError.UNKNOWN,
                127 to EngineError.UNKNOWN,
            )
        for ((exit, error) in cases) {
            val reply = assertIs<EngineReply.Failed>(EngineReply.parse(exit, "", "error code=x message=a%20b\n"))
            assertEquals(error, reply.error, "exit $exit")
            assertEquals("a b", reply.message)
        }
        val refused =
            assertIs<EngineReply.Failed>(
                EngineReply.parse(6, "", "error code=refused message=module%20zygisk-storage-isolation"),
            )
        assertEquals("refused" to "module zygisk-storage-isolation", refused.code to refused.message)
        val bare = assertIs<EngineReply.Failed>(EngineReply.parse(3, "", "sh: isolad: not found"))
        assertNull(bare.code)
    }

    @Test
    fun `a reply without end is truncated`() {
        val out = "isolad api=1 version=0.1.0\nengine state=running reason=- detail=- pid=5"
        assertEquals(EngineReply.Truncated(2), EngineReply.parse(0, out, ""))
        assertEquals(EngineReply.Truncated(0), EngineReply.parse(0, "", ""))
        assertIs<EngineReply.Truncated>(EngineReply.parse(0, "isolad api=1\nend2\n", ""))
    }

    @Test
    fun `unknown kinds and keys are ignored and records stop at end`() {
        val out =
            "isolad api=1 version=0.2.0 build=xyz\r\n" +
                "engine state=hibernating reason=- pid=7 future_key=1 =bad noequals\n" +
                "rules state=ok active=1 enabled=1 new_key=%41\n" +
                "galaxy brain=yes\n" +
                "\n" +
                "BAD kind=upper\n" +
                "rule pkg=a user=0 enabled=1 state=teleported reason=- extra=1\n" +
                "end\n" +
                "rule pkg=after-end state=active\n"
        val reply = assertIs<EngineReply.Ok>(EngineReply.parse(0, out, ""))
        assertEquals("0.2.0", reply.version)
        assertEquals(listOf("isolad", "engine", "rules", "galaxy", "rule"), reply.records.map { it.kind })
        val snap = EngineSnapshot.from(reply)
        assertEquals(EngineState.UNKNOWN, snap.engine?.state)
        assertEquals(7, snap.engine?.pid)
        assertEquals(listOf("pid", "future_key"), reply.first("engine")!!.keys.drop(2))
        assertEquals(1, snap.rules?.active)
        assertEquals(RuleState.UNKNOWN, snap.ruleStatuses.single().state)
        assertEquals("a", snap.ruleStatuses.single().pkg)
    }

    @Test
    fun `another api version is not parsed further`() {
        assertEquals(
            EngineReply.UnsupportedApi("2", "1.0.0"),
            EngineReply.parse(0, "isolad api=2 version=1.0.0\nengine state=running\nend\n", ""),
        )
        assertIs<EngineReply.UnsupportedApi>(EngineReply.parse(0, "isolad version=1.0.0\nend\n", ""))
        assertIs<EngineReply.Malformed>(EngineReply.parse(0, "engine state=running\nend\n", ""))
    }

    @Test
    fun `percent codec matches the spec examples`() {
        assertEquals("Books/My%20Novels", Percent.encode("Books/My Novels"))
        assertEquals("%25s", Percent.encode("%s"))
        assertEquals("%2D", Percent.encode("-"))
        assertEquals("-", Percent.encode(""))
        assertEquals("Download/-", Percent.encode("Download/-"))
        assertEquals("caf%C3%A9%2C%3D", Percent.encode("café,="))
        for (s in listOf(
            "Books/My Novels",
            "%s",
            "café,=",
            "a\u0001b",
            "😀",
        )) {
            assertEquals(s, Percent.decode(Percent.encode(s)))
        }
        assertEquals("100%", Percent.decode("100%"))
        assertEquals("%zz%4", Percent.decode("%zz%4"))
        assertEquals("ü", Percent.decode("%c3%bc"))
    }
}
