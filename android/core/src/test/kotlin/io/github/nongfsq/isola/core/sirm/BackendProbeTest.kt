package io.github.nongfsq.isola.core.sirm

import io.github.nongfsq.isola.core.Fixtures
import io.github.nongfsq.isola.core.engine.EnginePending
import io.github.nongfsq.isola.core.root.BackendProbe
import io.github.nongfsq.isola.core.root.ExecOutput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The backend from the root side's direct reads (ADR-0002 Amendment 1), by the same rules as
 * `sirm.sh status` on main (`engine_installed`, `engine_status`). Replies are the engine's goldens.
 */
class BackendProbeTest {
    private val running = Fixtures.goldenOutput("engine/v0.2.0/14-status.txt")
    private val version = Fixtures.goldenOutput("engine/v0.2.0/02-version.txt")

    private fun status(probe: BackendProbe) = BackendStatus.from(probe, configExists = true, configSha = "ab12")

    @Test
    fun `engine running`() {
        val s = status(BackendProbe(isoladExecutable = true, engineStatus = running))
        assertEquals(BackendKind.ENGINE, s.kind)
        assertEquals(BackendCondition.RUNNING, s.condition)
        assertEquals(4242, s.pid)
        assertEquals("0.2.0", s.version)
        assertNull(s.pending)
        assertEquals("ab12", s.configSha)
    }

    @Test
    fun `engine stopped and refused`() {
        val stopped =
            status(
                BackendProbe(
                    isoladExecutable = true,
                    engineStatus = Fixtures.goldenOutput("engine/v0.2.0/48-stopped.txt"),
                    engineVersion = version,
                ),
            )
        assertEquals(BackendCondition.STOPPED, stopped.condition)
        assertEquals("0.2.0", stopped.version)
        assertNull(stopped.detail)
        val refused =
            status(
                BackendProbe(
                    isoladExecutable = true,
                    engineStatus = Fixtures.goldenOutput("engine/v0.2.0/52-refused.txt"),
                    engineVersion = version,
                ),
            )
        assertEquals(BackendCondition.REFUSED, refused.condition)
        assertEquals("module zygisk-storage-isolation", refused.detail)
    }

    @Test
    fun `unsupported api, and no answer to version`() {
        val api2 = ExecOutput.of(0, "isolad api=2 version=1.0.0\nend\n")
        assertEquals(BackendCondition.UNSUPPORTED, status(BackendProbe(true, engineStatus = api2)).condition)
        val down = Fixtures.goldenOutput("engine/v0.2.0/48-stopped.txt")
        assertEquals(BackendCondition.UNSUPPORTED, status(BackendProbe(true, engineStatus = down)).condition)
    }

    @Test
    fun `a truncated or failing status is not responding`() {
        val cut = ExecOutput.of(0, "isolad api=1 version=0.2.0\nengine state=running pid=7\n")
        val s = status(BackendProbe(true, engineStatus = cut, engineVersion = version))
        assertEquals(BackendCondition.NOT_RESPONDING, s.condition)
        assertEquals("truncated", s.detail)
        val timeout = ExecOutput.of(4, "", "error code=timeout message=no%20reply\n")
        val t = status(BackendProbe(true, engineStatus = timeout, engineVersion = version))
        assertEquals(BackendCondition.NOT_RESPONDING, t.condition)
        assertEquals("timeout: no reply", t.detail)
    }

    @Test
    fun `a turned-off engine that still runs stays the backend and says pending`() {
        val pending = Fixtures.goldenOutput("na2/status-pending-disable.txt")
        val s = status(BackendProbe(true, engineDisableFile = true, engineStatus = pending, serverPid = 900))
        assertEquals(BackendKind.ENGINE, s.kind)
        assertEquals(BackendCondition.RUNNING, s.condition)
        assertEquals(EnginePending.DISABLE, s.pending)
        val removed = Fixtures.goldenOutput("na2/status-pending-remove.txt")
        assertEquals(
            EnginePending.REMOVE,
            status(BackendProbe(true, engineRemoveFile = true, engineStatus = removed)).pending,
        )
    }

    @Test
    fun `a turned-off engine without pending hands over to Storage Isolation`() {
        // 0.1.0 never sends pending; and a 0.2.0 engine that says `-` has no disable file it knows of.
        val old = Fixtures.goldenOutput("na2/status-pending-disable.txt", version = "0.1.0")
        val s =
            status(
                BackendProbe(
                    true,
                    engineDisableFile = true,
                    engineStatus = old,
                    serverPid = 900,
                    serverVersion = "1.4.2\n",
                ),
            )
        assertEquals(BackendKind.STORAGE_ISOLATION, s.kind)
        assertEquals(BackendCondition.RUNNING, s.condition)
        assertEquals(900, s.pid)
        assertEquals("1.4.2", s.version)
        assertNull(s.pending)
        val stopped = status(BackendProbe(true, engineRemoveFile = true, engineStatus = running))
        assertEquals(BackendKind.STORAGE_ISOLATION, stopped.kind)
        assertEquals(BackendCondition.STOPPED, stopped.condition)
    }

    @Test
    fun `no isolad is Storage Isolation`() {
        val s = status(BackendProbe(serverPid = null))
        assertEquals(BackendKind.STORAGE_ISOLATION, s.kind)
        assertEquals(BackendCondition.STOPPED, s.condition)
    }

    @Test
    fun `sirm_sh ENGINE_PENDING reads the same, gated on the version`() {
        fun reply(ver: String) =
            BackendStatus.from(
                SirmReply.parse(
                    0,
                    "BACKEND=engine\nENGINE_VERSION=$ver\nENGINE_STATE=running\nSERVER_PID=7\nENGINE_PENDING=remove\n",
                ),
            )
        assertEquals(EnginePending.REMOVE, reply("0.2.0").pending)
        assertNull(reply("0.1.0").pending)
    }

    @Test
    fun `Storage Isolation's server next to a running engine, and P8 standby`() {
        val both = status(BackendProbe(true, engineStatus = running, serverPid = 900))
        assertEquals(BackendKind.ENGINE, both.kind)
        assertEquals(900, both.siServerPid)
        assertTrue(both.bothRunning)
        assertFalse(status(BackendProbe(true, engineStatus = running)).bothRunning)
        val text =
            running.stdoutText.replace(
                "engine state=running reason=- detail=-",
                "engine state=standby reason=storage-isolation-running detail=server%20pid%20900",
            )
        val standby =
            status(BackendProbe(true, engineStatus = ExecOutput(0, text.toByteArray(), ByteArray(0)), serverPid = 900))
        assertEquals(BackendCondition.STANDBY, standby.condition)
        assertEquals(4242, standby.pid)
        assertEquals("server pid 900", standby.detail)
        assertFalse(standby.bothRunning)
    }
}
