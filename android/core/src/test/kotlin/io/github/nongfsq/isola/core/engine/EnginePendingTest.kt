package io.github.nongfsq.isola.core.engine

import io.github.nongfsq.isola.core.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The `engine` record's `pending` key (CONTROL-API §3, engine 0.2.0) and the version gate. */
class EnginePendingTest {
    private fun snapshot(
        path: String,
        version: String = "0.2.0",
    ): EngineSnapshot {
        val out = Fixtures.goldenOutput(path, version)
        val reply = EngineReply.parse(out.exit, out.stdoutText, out.stderrText)
        return EngineSnapshot.from(reply as EngineReply.Ok)
    }

    @Test
    fun `absent on 0_1_0`() {
        val s = EngineSnapshot.from(Fixtures.engineGolden("14-status") as EngineReply.Ok)
        assertEquals("0.1.0", s.version)
        assertNull(s.engine?.pending)
        assertNull(s.pending)
    }

    @Test
    fun `present but empty on 0_2_0`() {
        val out = Fixtures.goldenOutput("engine/v0.2.0/14-status.txt")
        val reply = EngineReply.parse(out.exit, out.stdoutText, out.stderrText) as EngineReply.Ok
        assertEquals("-", reply.first("engine")?.raw("pending"))
        val s = EngineSnapshot.from(reply)
        assertNull(s.engine?.pending)
        assertNull(s.pending)
    }

    @Test
    fun `disable and remove on 0_2_0`() {
        assertEquals(EnginePending.DISABLE, snapshot("na2/status-pending-disable.txt").pending)
        assertEquals(EnginePending.REMOVE, snapshot("na2/status-pending-remove.txt").pending)
    }

    @Test
    fun `an unknown value still counts as pending, as in sirm_sh`() {
        val reply =
            EngineReply.parse(
                0,
                "isolad api=1 version=0.3.0\nengine state=running pid=7 pending=later\nend\n",
                "",
            ) as EngineReply.Ok
        assertEquals(EnginePending.UNKNOWN, EngineSnapshot.from(reply).pending)
    }

    @Test
    fun `ignored below 0_2_0, even when sent`() {
        val s = snapshot("na2/status-pending-disable.txt", version = "0.1.9")
        assertEquals(EnginePending.DISABLE, s.engine?.pending)
        assertNull(s.pending)
    }

    @Test
    fun `version comparison follows ver_ge`() {
        assertTrue(EngineVersion.atLeast("0.2.0", "0.2.0"))
        assertTrue(EngineVersion.atLeast("0.10.0", "0.2.0"))
        assertTrue(EngineVersion.atLeast("1.0", "0.2.0"))
        assertTrue(EngineVersion.atLeast("0.2.0.1", "0.2.0"))
        assertTrue(EngineVersion.atLeast("0.2.0-rc1", "0.2.0"))
        assertFalse(EngineVersion.atLeast("0.1.0", "0.2.0"))
        assertFalse(EngineVersion.atLeast("0.1.99", "0.2.0"))
        assertFalse(EngineVersion.atLeast("", "0.2.0"))
        assertFalse(EngineVersion.atLeast(null, "0.2.0"))
    }
}
