package io.github.nongfsq.isola.core.sirm

import io.github.nongfsq.isola.core.Fixtures
import io.github.nongfsq.isola.core.engine.EngineReply
import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.engine.RuleState
import io.github.nongfsq.isola.core.engine.RulesState
import io.github.nongfsq.isola.core.rules.RuleFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The *Applied* gate (design A2) on both backends, as 2.1's `verify` and `verifyEngine`. */
class LoadCheckTest {
    /** The rule file behind the engine golden `15-rules`: two active, one not installed, one disabled. */
    private val goldenFile = RuleFile.parse(Fixtures.resource("na2/golden-15-rules.json"))

    private fun engineRules(): EngineSnapshot =
        EngineSnapshot.from(assertIs<EngineReply.Ok>(Fixtures.engineGolden("15-rules")))

    @Test
    fun `engine - active and not-installed rules are applied`() {
        val result = LoadCheck.engine(engineRules(), goldenFile)
        assertTrue(result.applied, result.toString())
        assertEquals(2, result.loaded)
        assertEquals(3, result.total)
        assertEquals(1, result.absent)
        assertNull(result.reason())
    }

    @Test
    fun `engine - a rule the engine does not report, or reports with another enabled flag, is missing`() {
        val toggled = goldenFile.withEnabled("com.example.social", true)
        val result = LoadCheck.engine(engineRules(), toggled)
        assertFalse(result.applied)
        assertEquals(listOf("com.example.social"), result.missing)
        assertEquals("Not active: com.example.social", result.reason())
        val added = goldenFile.withEnabled("com.example.new", true)
        assertEquals(listOf("com.example.new"), LoadCheck.engine(engineRules(), added).missing)
    }

    @Test
    fun `engine - an enabled rule in another state is missing with its reason, and an unloaded file fails`() {
        val snapshot = engineRules()
        val shadowed =
            snapshot.copy(
                ruleStatuses =
                    snapshot.ruleStatuses.map {
                        if (it.pkg ==
                            "dev.isola.probe"
                        ) {
                            it.copy(state = io.github.nongfsq.isola.core.engine.RuleState.UNKNOWN)
                        } else {
                            it
                        }
                    },
            )
        assertEquals(listOf("dev.isola.probe (unknown)"), LoadCheck.engine(shadowed, goldenFile).missing)
        val stale =
            snapshot.copy(
                rules = snapshot.rules?.copy(state = RulesState.STALE),
            )
        val result = LoadCheck.engine(stale, goldenFile)
        assertFalse(result.applied)
        assertEquals("Rule file not loaded", result.reason())
    }

    @Test
    fun `storage isolation - every rule logged with its enabled flag`() {
        val reply =
            SirmReply.parse(
                0,
                "OK=1\nADDED=0:dev.isola.probe true\nADDED=0:shared-dev.isola.shared true\n" +
                    "ADDED=0:com.example.chat true\nADDED=0:com.example.social false\n",
            )
        val result = LoadCheck.storageIsolation(reply, goldenFile)
        assertTrue(result.applied)
        assertEquals(4, result.loaded)
        assertEquals(4, result.total)
        val wrongFlag = SirmReply.parse(0, "ADDED=0:dev.isola.probe true\nADDED=0:com.example.social true\n")
        val missing = LoadCheck.storageIsolation(wrongFlag, goldenFile).missing
        assertEquals(listOf("shared-dev.isola.shared", "com.example.chat", "com.example.social"), missing)
        assertEquals(
            "Not active: shared-dev.isola.shared, com.example.chat, com.example.social",
            LoadCheck.storageIsolation(wrongFlag, goldenFile).reason(),
        )
    }
}
