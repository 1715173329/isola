package io.github.nongfsq.isola.core.restart

import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.root.notifySetting
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.core.sirm.BackendStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 2.1's `changedNames` and `stopApps`, on fictional rule files and apps. */
class RestartAppsTest {
    private fun file(json: String) = RuleFile.parse(json.toByteArray())

    private fun rule(
        name: String,
        enabled: Boolean,
        user: Int = 0,
    ) = """{"mount_dirs":{"flags":0},"package_name":"$name","enabled":$enabled,"user_id":$user}"""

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

    private fun export(
        id: String,
        pkg: String,
        folder: String,
        enabled: Boolean = true,
    ) = """{"id":"$id","package_name":"$pkg","source":"$folder","target":"$folder","enabled":$enabled}"""

    /** The fictional base file's packages with [other]'s state, then [observers] and [extra] members. */
    private fun with(
        observers: List<String>,
        other: Boolean = true,
        extra: String = "",
    ): RuleFile {
        val rules = listOf(rule(NOTES, false), rule(READER, true), rule("com.example.other", other, user = 10))
        return file("""{"packages":[${rules.joinToString(",")}],"observers":[${observers.joinToString(",")}]$extra}""")
    }

    private val base = with(listOf(export("o1", READER, "Download")))

    @Test
    fun `an unchanged file changes nothing`() {
        assertEquals(emptySet(), RestartApps.changedNames(base, base))
        assertEquals(emptySet(), RestartApps.changedNames(base, base.withEnabled(READER, true)))
    }

    @Test
    fun `a rule turned on, added or removed is changed`() {
        assertEquals(setOf(NOTES), RestartApps.changedNames(base, base.withEnabled(NOTES, true)))
        assertEquals(
            setOf("com.example.chat"),
            RestartApps.changedNames(base, base.withEnabled("com.example.chat", true)),
        )
        val removed = file("""{"packages":[${rule(READER, true)}],"observers":[]}""")
        assertEquals(setOf(NOTES, READER), RestartApps.changedNames(base, removed))
    }

    @Test
    fun `another user's rule is never a change`() {
        assertEquals(
            emptySet(),
            RestartApps.changedNames(base, with(listOf(export("o1", READER, "Download")), other = false)),
        )
    }

    @Test
    fun `an export added, changed or removed changes its app`() {
        val changed = with(listOf(export("o1", READER, "Download", enabled = false), export("o2", NOTES, "Notes")))
        assertEquals(setOf(READER, NOTES), RestartApps.changedNames(base, changed))
        assertEquals(setOf(READER, NOTES), RestartApps.changedNames(changed, base))
    }

    @Test
    fun `a system-providers override changes its rule`() {
        val entry = """{"name":"$READER","user_id":0,"app_interaction_fix":true}"""
        val override = ""","enhanced_mode":{"package_override":[$entry]}"""
        val overridden = with(listOf(export("o1", READER, "Download")), extra = override)
        assertEquals(setOf(READER), RestartApps.changedNames(base, overridden))
    }

    @Test
    fun `targets are each rule's installed packages, shared-UID members too, less managers and kept ones`() {
        val apps =
            listOf(
                app("com.example.reader"),
                app("com.example.mail", shared = "com.example.suite"),
                app("com.example.calendar", shared = "com.example.suite"),
                app("me.weishu.kernelsu"),
                app("io.github.nongfsq.isola"),
            )
        val names =
            listOf(
                "shared-com.example.suite",
                "com.example.reader",
                "com.example.gone",
                "me.weishu.kernelsu",
                "io.github.nongfsq.isola",
            )
        assertEquals(
            listOf("com.example.mail", "com.example.calendar", "com.example.reader"),
            RestartApps.targets(names, apps, keep = setOf("io.github.nongfsq.isola")),
        )
        assertEquals(emptyList(), RestartApps.targets(listOf("com.example.gone"), apps))
    }

    @Test
    fun `apps stop after a load, or after a save while the engine is stopped, never otherwise`() {
        fun status(
            kind: BackendKind,
            condition: BackendCondition,
        ) = BackendStatus(kind, condition, true, null, null, null, null)
        assertTrue(
            RestartApps.applies(
                loaded = true,
                backend = status(BackendKind.STORAGE_ISOLATION, BackendCondition.RUNNING),
            ),
        )
        assertTrue(RestartApps.applies(loaded = false, backend = status(BackendKind.ENGINE, BackendCondition.STOPPED)))
        assertFalse(
            RestartApps.applies(
                loaded = false,
                backend = status(BackendKind.STORAGE_ISOLATION, BackendCondition.STOPPED),
            ),
        )
        assertFalse(RestartApps.applies(loaded = false, backend = status(BackendKind.ENGINE, BackendCondition.REFUSED)))
        assertFalse(RestartApps.applies(loaded = false, backend = null))
    }

    @Test
    fun `NOTIFY is read from a status or notify reply`() {
        assertEquals(true, notifySetting("CONFIG_EXISTS=1\nNOTIFY=1\nWATCH_PID=4242\n"))
        assertEquals(false, notifySetting("NOTIFY=0\nWATCH_PID=\n"))
        assertNull(notifySetting("ERROR=usage: notify on|off\n"))
    }

    private companion object {
        const val NOTES = "com.example.notes"
        const val READER = "com.example.reader"
    }
}
