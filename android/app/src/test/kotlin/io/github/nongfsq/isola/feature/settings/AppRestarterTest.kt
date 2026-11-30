package io.github.nongfsq.isola.feature.settings

import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.root.ExecOutput
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.root.SettingsGateway
import io.github.nongfsq.isola.data.ApplyStatus
import io.github.nongfsq.isola.data.Edits
import io.github.nongfsq.isola.data.FakeRoot
import io.github.nongfsq.isola.data.RulesController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Restart apps after a change" through the real apply pipeline ([RulesController] on
 * [FakeRoot]): `forceStop` gets exactly the changed rule's installed packages, only while the
 * preference is on, and never after a failed write. Fictional apps only.
 */
class AppRestarterTest {
    private val original =
        """{"packages":[{"mount_dirs":{"flags":0},"package_name":"com.example.notes","enabled":false,"user_id":0},""" +
            """{"mount_dirs":{"flags":0},"package_name":"shared-com.example.suite","enabled":false,"user_id":0},""" +
            """{"mount_dirs":{"flags":0},"package_name":"com.example.reader","enabled":true,"user_id":0}],""" +
            """"mount_dirs_templates":[]}""" + "\n"

    private fun app(
        pkg: String,
        shared: String? = null,
    ) = InstalledApp(
        pkg,
        pkg,
        10_000,
        shared,
        system = false,
        targetSdk = 35,
        grants = emptySet(),
        firstInstall = 0,
        lastUpdate = 0,
    )

    private val apps =
        listOf(
            app("com.example.notes"),
            app("com.example.reader"),
            app("com.example.mail", shared = "com.example.suite"),
            app("com.example.calendar", shared = "com.example.suite"),
            app("io.github.nongfsq.isola"),
        )

    private class FakeSettings : SettingsGateway {
        val stopped = mutableListOf<List<String>>()
        var dead = false

        override suspend fun setNotify(on: Boolean): ExecOutput = ExecOutput.of(0, "NOTIFY=${if (on) 1 else 0}\n")

        override suspend fun forceStop(pkgs: List<String>): ExecOutput {
            if (dead) throw RootUnavailableException(RootUnavailableException.Reason.FAILED, "the root service died")
            stopped += pkgs
            return ExecOutput.of(0, pkgs.joinToString("") { "STOPPED=$it\n" })
        }
    }

    private class Harness(
        val root: FakeRoot,
        val settings: FakeSettings,
        val restarter: AppRestarter,
        val rules: RulesController,
    ) {
        var on = true

        suspend fun settle() {
            repeat(SETTLE_YIELDS) { yield() }
            while (rules.applying) yield()
            restarter.last?.join()
            repeat(SETTLE_YIELDS) { yield() }
        }

        suspend fun isolate(
            name: String,
            on: Boolean = true,
        ) {
            rules.edit(Edits.setIsolated(name, on, name))
            settle()
        }
    }

    private fun run(body: suspend Harness.() -> Unit) =
        runBlocking {
            val scope = CoroutineScope(coroutineContext + Job())
            try {
                val settings = FakeSettings()
                lateinit var harness: Harness
                val restarter =
                    AppRestarter({ harness.on }, { apps }, settings, scope, keep = setOf("io.github.nongfsq.isola"))
                val root = FakeRoot(original)
                val rules =
                    RulesController(
                        root,
                        scope,
                        { 0L },
                        appliedHoldMillis = 60_000,
                        batchMillis = 0,
                        onApplied = restarter,
                    )
                harness = Harness(root, settings, restarter, rules)
                rules.refresh()
                harness.settle()
                harness.body()
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `after an applied change only the changed rule's packages are stopped`() =
        run {
            isolate("com.example.notes")
            assertEquals(ApplyStatus.Applied, rules.state.value.apply)
            assertEquals(listOf(listOf("com.example.notes")), settings.stopped)
        }

    @Test
    fun `a shared-UID rule stops every member`() =
        run {
            isolate("shared-com.example.suite")
            assertEquals(listOf(listOf("com.example.mail", "com.example.calendar")), settings.stopped)
        }

    @Test
    fun `with the preference off nothing is stopped`() =
        run {
            on = false
            isolate("com.example.notes")
            isolate("com.example.reader", on = false)
            assertEquals(2, root.commits.size)
            assertTrue(settings.stopped.isEmpty())
        }

    @Test
    fun `a failed write stops nothing`() =
        run {
            root.failNextCommit = "disk full"
            isolate("com.example.notes")
            assertTrue(rules.state.value.apply is ApplyStatus.NotApplied)
            assertTrue(settings.stopped.isEmpty())
        }

    @Test
    fun `a failed load stops nothing`() =
        run {
            root.notActive["com.example.notes"] = "error"
            isolate("com.example.notes")
            assertTrue(rules.state.value.apply is ApplyStatus.NotApplied)
            assertTrue(settings.stopped.isEmpty())
        }

    @Test
    fun `with the engine stopped a saved change still stops the app, as in 2_1`() =
        run {
            root.engineRunning = false
            rules.refresh()
            settle()
            isolate("com.example.notes")
            assertEquals(ApplyStatus.Saved, rules.state.value.apply)
            assertEquals(listOf(listOf("com.example.notes")), settings.stopped)
        }

    @Test
    fun `a lost root process during force-stop is not an error`() =
        run {
            settings.dead = true
            isolate("com.example.notes")
            assertEquals(ApplyStatus.Applied, rules.state.value.apply)
        }

    @Test
    fun `Undo is a change too, and stops the app again`() =
        run {
            isolate("com.example.notes")
            rules.undo()
            settle()
            assertEquals(listOf(listOf("com.example.notes"), listOf("com.example.notes")), settings.stopped)
        }

    private companion object {
        const val SETTLE_YIELDS = 20
    }
}
