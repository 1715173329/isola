package io.github.nongfsq.isola.core.sirm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `sirm.sh status` on both backends (sirm-contract §3, §5). Values are fictional. */
class BackendStatusTest {
    private fun status(text: String) = BackendStatus.from(SirmReply.parse(0, text.trimIndent()))

    @Test
    fun `engine running`() {
        val s =
            status(
                """
                CONFIG_EXISTS=1
                CONFIG_SHA=0123
                BACKEND=engine
                ENGINE_API=1
                ENGINE_VERSION=0.1.0
                ENGINE_STATE=running
                SERVER_PID=658
                RULES_STATE=ok
                """,
            )
        assertEquals(BackendKind.ENGINE, s.kind)
        assertEquals(BackendCondition.RUNNING, s.condition)
        assertEquals(658, s.pid)
        assertEquals("0.1.0", s.version)
        assertEquals("0123", s.configSha)
        assertEquals(true, s.configExists)
    }

    @Test
    fun `engine states map to conditions, and unknown ones are not running`() {
        val cases =
            mapOf(
                "stopped" to BackendCondition.STOPPED,
                "refused" to BackendCondition.REFUSED,
                "unsupported" to BackendCondition.UNSUPPORTED,
                "error" to BackendCondition.NOT_RESPONDING,
                "melting" to BackendCondition.NOT_RESPONDING,
            )
        for ((state, condition) in cases) {
            val s = status("BACKEND=engine\nENGINE_STATE=$state\nSERVER_PID=\nENGINE_DETAIL=why")
            assertEquals(condition, s.condition, state)
            assertNull(s.pid)
            assertEquals("why", s.detail)
        }
        // "running" with no PID is not believable.
        assertEquals(
            BackendCondition.NOT_RESPONDING,
            status("BACKEND=engine\nENGINE_STATE=running\nSERVER_PID=").condition,
        )
    }

    @Test
    fun `storage isolation runs exactly when it has a PID`() {
        val running = status("CONFIG_EXISTS=1\nSERVER_PID=1234\nSERVER_VERSION=355")
        assertEquals(BackendKind.STORAGE_ISOLATION, running.kind)
        assertEquals(BackendCondition.RUNNING, running.condition)
        assertEquals("355", running.version)
        assertEquals(BackendCondition.STOPPED, status("CONFIG_EXISTS=0\nCONFIG_SHA=none\nSERVER_PID=").condition)
    }

    @Test
    fun `SI_SERVER_PID on the engine path, and P8 standby`() {
        val both = status("BACKEND=engine\nENGINE_STATE=running\nSERVER_PID=658\nSI_SERVER_PID=900")
        assertEquals(900, both.siServerPid)
        assertTrue(both.bothRunning)
        val alone = status("BACKEND=engine\nENGINE_STATE=running\nSERVER_PID=658\nSI_SERVER_PID=")
        assertNull(alone.siServerPid)
        assertFalse(alone.bothRunning)
        val standby =
            status(
                "BACKEND=engine\nENGINE_STATE=standby\nENGINE_REASON=storage-isolation-running\n" +
                    "ENGINE_DETAIL=server pid 900\n" +
                    "SERVER_PID=658\nSI_SERVER_PID=900",
            )
        assertEquals(BackendCondition.STANDBY, standby.condition)
        assertEquals("server pid 900", standby.detail)
        assertFalse(standby.bothRunning, "standby already stepped aside: no second warning")
        // The Storage Isolation path ignores the key: there the server is the backend.
        assertNull(status("SERVER_PID=1234\nSI_SERVER_PID=1234").siServerPid)
    }
}
