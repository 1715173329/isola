package io.github.nongfsq.isola.core.sirm

import io.github.nongfsq.isola.core.Fixtures
import io.github.nongfsq.isola.core.engine.EnginePending
import io.github.nongfsq.isola.core.engine.EngineReply
import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.rules.RuleFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** S7's status card on both backends (addendum G7, the 2.1 WebUI's `viewServer` and `viewEngine`). */
class ServerFactsTest {
    private val file =
        RuleFile.parse(
            (
                "{\"packages\":[{\"mount_dirs\":{\"flags\":0},\"package_name\":\"com.example.reader\"," +
                    "\"enabled\":true,\"user_id\":0}," +
                    "{\"mount_dirs\":{\"flags\":0},\"package_name\":\"com.example.notes\"," +
                    "\"enabled\":false,\"user_id\":0}]," +
                    "\"mount_dirs_templates\":[]}"
            ).toByteArray(),
        )

    private fun si(
        running: Boolean,
        version: String? = "355",
    ) = BackendStatus(
        BackendKind.STORAGE_ISOLATION,
        if (running) BackendCondition.RUNNING else BackendCondition.STOPPED,
        true,
        "a".repeat(64),
        if (running) 812 else null,
        version,
        null,
    )

    private fun reply(text: String) = SirmReply.parse(0, text)

    @Test
    fun `Storage Isolation running, enhanced, all loaded from logcat`() {
        val legacy =
            reply(
                "SERVER_PID=812\nSERVER_VERSION=355\nZYGISK_MODULE=1\nZYGISK_VERSION=v1.4\n" +
                    "SERVER_PID=812\nCONFIG_LOADED=1\n" +
                    "ADDED=0:com.example.reader true\nADDED=0:com.example.notes false\nLOADED_SOURCE=logcat\n",
            )
        val f = ServerFactsBuilder.storageIsolation(si(true), legacy, file, null)
        assertEquals(
            listOf("Mode" to "Enhanced · v1.4", "Core service" to "v355 · PID 812", "Rules" to "2/2 loaded"),
            f.rows,
        )
        assertEquals(ServerAction.RESTART_SERVER, f.action)
        assertEquals("Early start · Remount block · Preemption", f.protections)
        assertNull(f.hint)
    }

    @Test
    fun `Storage Isolation rules line from the S5 cache states`() {
        val unknown = reply("ZYGISK_MODULE=0\nSERVER_PID=812\nCONFIG_LOADED=unknown\nLOADED_SOURCE=none\n")
        val f = ServerFactsBuilder.storageIsolation(si(true), unknown, file, null)
        assertEquals("Limited", f.rows[0].second)
        assertEquals("Unknown · restart to check", f.rows[2].second)
        val cached = reply("SERVER_PID=812\nCONFIG_LOADED=1\nADDED=0:com.example.reader true\nLOADED_SOURCE=cache\n")
        assertEquals(RulesLine.Loaded(1, 2, 0), ServerFactsBuilder.siRules(si(true), cached, file))
        assertEquals(RulesLine.NotChecked, ServerFactsBuilder.siRules(si(true), null, file))
        assertEquals(RulesLine.NotLoaded, ServerFactsBuilder.siRules(si(false), cached, file))
    }

    @Test
    fun `Storage Isolation stopped offers Start server and shows the failure`() {
        val f = ServerFactsBuilder.storageIsolation(si(false, version = null), null, file, "daemon not running")
        assertEquals("? · not running", f.rows[1].second)
        assertEquals("Not loaded", f.rows[2].second)
        assertEquals(ServerAction.START_SERVER, f.action)
        assertEquals("daemon not running", f.hint)
    }

    private fun engine(
        condition: BackendCondition,
        pid: Int? = null,
        pending: EnginePending? = null,
        detail: String? = null,
    ) = BackendStatus(BackendKind.ENGINE, condition, true, "a".repeat(64), pid, "0.2.0", detail, pending)

    private val status =
        EngineSnapshot.from(
            assertIs<EngineReply.Ok>(
                EngineReply.parse(0, Fixtures.goldenOutput("engine/v0.2.0/14-status.txt").stdoutText, ""),
            ),
        )
    private val rulesGolden = EngineSnapshot.from(assertIs<EngineReply.Ok>(Fixtures.engineGolden("15-rules")))
    private val goldenFile = RuleFile.parse(Fixtures.resource("na2/golden-15-rules.json"))

    @Test
    fun `engine running shows version, host and active over enabled`() {
        val f =
            ServerFactsBuilder.engine(
                engine(BackendCondition.RUNNING, 4242),
                EngineView(status, rulesGolden),
                goldenFile,
                null,
            )
        assertEquals(
            listOf(
                "Engine" to "v0.2.0 · PID 4242",
                "Host" to "Magisk · built-in Zygisk",
                "Rules" to "2/3 loaded · 1 not installed",
            ),
            f.rows,
        )
        assertEquals(ServerAction.RELOAD_RULES, f.action)
        assertFalse(f.actionBlocked)
        assertNull(f.hint)
        assertEquals("Isolated at launch · Remount repair · Locked until unlock", f.protections)
    }

    @Test
    fun `engine hints follow the 2_1 order`() {
        val pending =
            ServerFactsBuilder.engine(
                engine(BackendCondition.RUNNING, 4242, EnginePending.REMOVE),
                EngineView(status),
                goldenFile,
                null,
            )
        assertEquals("Engine turns off at reboot.", pending.hint)
        assertEquals("Not checked", pending.rows.last().second)
        val failed =
            ServerFactsBuilder.engine(
                engine(BackendCondition.RUNNING, 4242, EnginePending.REMOVE),
                EngineView(status),
                goldenFile,
                "Not active: x",
            )
        assertEquals("Not active: x", failed.hint)
        val refused =
            ServerFactsBuilder.engine(
                engine(BackendCondition.REFUSED, detail = "module zygisk-storage-isolation"),
                EngineView(),
                goldenFile,
                null,
            )
        assertEquals("Storage Isolation is active: module zygisk-storage-isolation", refused.hint)
        assertEquals("v0.2.0 · refused", refused.rows[0].second)
        assertEquals(ServerAction.START_ENGINE, refused.action)
    }

    @Test
    fun `engine stopped and unsupported`() {
        val stopped = ServerFactsBuilder.engine(engine(BackendCondition.STOPPED), EngineView(), goldenFile, null)
        assertEquals(listOf("Engine" to "v0.2.0 · not running", "Rules" to "Not loaded"), stopped.rows)
        assertEquals(ServerAction.START_ENGINE, stopped.action)
        val unsupported =
            ServerFactsBuilder.engine(
                engine(BackendCondition.UNSUPPORTED),
                EngineView(api = "2"),
                goldenFile,
                null,
            )
        assertEquals("v0.2.0 · unsupported API 2", unsupported.rows[0].second)
        assertTrue(unsupported.actionBlocked)
    }

    @Test
    fun `Storage Isolation's server next to the engine, and P8 standby`() {
        val both =
            ServerFactsBuilder.engine(
                engine(BackendCondition.RUNNING, 4242).copy(siServerPid = 900),
                EngineView(status),
                goldenFile,
                null,
            )
        assertEquals(ServerFactsBuilder.BOTH_RUNNING_HINT, both.hint)
        assertFalse(both.actionBlocked)
        val pendingFirst =
            ServerFactsBuilder.engine(
                engine(BackendCondition.RUNNING, 4242, EnginePending.DISABLE).copy(siServerPid = 900),
                EngineView(status),
                goldenFile,
                null,
            )
        assertEquals("Engine turns off at reboot.", pendingFirst.hint)
        val standby =
            ServerFactsBuilder.engine(
                engine(BackendCondition.STANDBY, 4242).copy(siServerPid = 900),
                EngineView(status),
                goldenFile,
                null,
            )
        assertEquals(ServerFactsBuilder.STANDBY_HINT, standby.hint)
        assertEquals("v0.2.0 · standing by", standby.rows[0].second)
        assertEquals(ServerAction.RELOAD_RULES, standby.action)
        assertFalse(standby.actionBlocked, "reload works in standby")
    }
}
