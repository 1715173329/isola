package io.github.nongfsq.isola.core.diag

import io.github.nongfsq.isola.core.engine.EnginePending
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.core.sirm.BackendStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** N7 Copy diagnostics (requirement G4): the health grep, the server's errors, and the report. */
class DiagnosticsTest {
    @Test
    fun `the engine health pattern is exactly the roadmap S7 grep`() {
        assertEquals("gives up|not isolated|could not isolate|starting unisolated|timed out", EngineHealth.PATTERN)
        assertEquals("IsolaEngine", EngineHealth.TAG)
    }

    @Test
    fun `every LOG-EVENTS keyword matches, and a healthy line does not`() {
        val log =
            """
            11-29 10:00:01.000 W IsolaEngine: pid=100 uid=10224: companion timed out after 5000 ms, starting unisolated
            11-29 10:00:02.000 W IsolaEngine: pid=101 uid=10224: companion could not isolate, starting unisolated
            11-29 10:00:03.000 W IsolaEngine: guardian: pid=102 uid=10225 gives up; storage unblocked, not isolated (x)
            11-29 10:00:04.000 W IsolaEngine: not isolated pid=103 uid=10226 dev.isola.probe: worker failed ms=3
            11-29 10:00:05.000 I IsolaEngine: pid=104 uid=10227: isolated storage ready after 12 ms
            """.trimIndent()
        val hits = EngineHealth.matching(log)
        assertEquals(4, hits.size)
        assertFalse(hits.any { "ready after" in it })
    }

    @Test
    fun `the health grep keeps the newest lines only`() {
        val log = (1..30).joinToString("\n") { "W IsolaEngine: pid=$it timed out" }
        val hits = EngineHealth.matching(log)
        assertEquals(EngineHealth.MAX_LINES, hits.size)
        assertEquals("W IsolaEngine: pid=30 timed out", hits.last())
    }

    @Test
    fun `server errors are the server pid's E lines without noise or stack frames`() {
        val log =
            """
            I/StorageRedirect( 812): config=Configuration{...}
            E/StorageRedirect( 812): failed to bind observer
            E/StorageRedirect( 812): DenyList check failed
            E/StorageRedirect( 812): 	at a.b.C.run(C.java:1)
            E/StorageRedirect( 900): from another pid
            """.trimIndent()
        assertEquals(listOf("E/StorageRedirect( 812): failed to bind observer"), ServerLog.errors(log, 812))
        assertEquals(2, ServerLog.errors(log, null).size)
    }

    private val rules = RuleFileFacts(true, "a".repeat(64), 1609, 0, 0, "600", "u:object_r:adb_data_file:s0")

    @Test
    fun `an engine report names the backend, status, file facts and health, and drops package records`() {
        val backend =
            BackendStatus(
                BackendKind.ENGINE,
                BackendCondition.RUNNING,
                true,
                "a".repeat(64),
                3629,
                "0.2.0",
                null,
                EnginePending.DISABLE,
            )
        val status =
            "isolad api=1 version=0.2.0\nengine state=running pid=3629 pending=disable\n" +
                "rule pkg=com.example.secret user=0\nhost root=magisk zygisk=magisk denylist=off\nend\n"
        val text =
            DiagnosticsReport.build(
                DiagnosticsFacts(
                    backend,
                    rules,
                    engineStatusExit = 0,
                    engineStatus = status,
                    engineVersion = "isolad api=1 version=0.2.0\nend\n",
                    engineHealth = emptyList(),
                    millis = 7,
                ),
            )
        assertTrue(text.startsWith("Backend: Isola Engine (running)\n"), text)
        assertTrue("Engine: v0.2.0 · PID 3629 · turns off at reboot (pending=disable)" in text, text)
        assertTrue("isolad version: isolad api=1 version=0.2.0" in text, text)
        assertTrue("  host root=magisk zygisk=magisk denylist=off" in text, text)
        assertFalse("com.example.secret" in text, text)
        assertTrue(
            "Rule file: sha256 ${"a".repeat(
                64,
            )} · 1609 bytes · owner 0:0 · mode 600 · label u:object_r:adb_data_file:s0" in
                text,
        )
        assertTrue("Engine health (logcat IsolaEngine: ${EngineHealth.PATTERN}):\n  none" in text, text)
        assertTrue(text.endsWith("Collected in 7 ms"))
    }

    @Test
    fun `a Storage Isolation report has the server, daemon, Zygisk module and server errors`() {
        val backend =
            BackendStatus(BackendKind.STORAGE_ISOLATION, BackendCondition.STOPPED, false, "none", null, "355", null)
        val text =
            DiagnosticsReport.build(
                DiagnosticsFacts(
                    backend,
                    RuleFileFacts(false, "none", null, null, null, null, null),
                    daemonPid = 700,
                    zygiskModule = null,
                    serverErrors = listOf("E/StorageRedirect( 812): boom"),
                ),
            )
        assertTrue(text.startsWith("Backend: Storage Isolation (stopped)\n"), text)
        assertTrue("Server: v355 · not running · daemon PID 700" in text, text)
        assertTrue("Zygisk module: not installed" in text, text)
        assertTrue("Rule file: missing" in text, text)
        assertTrue("Server errors (logcat StorageRedirect):\n  E/StorageRedirect( 812): boom" in text, text)
        assertFalse("isolad" in text, text)
    }
}
