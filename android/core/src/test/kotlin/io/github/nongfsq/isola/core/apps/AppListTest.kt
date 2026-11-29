package io.github.nongfsq.isola.core.apps

import io.github.nongfsq.isola.core.Fixtures
import io.github.nongfsq.isola.core.rules.RuleFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** S1's rows, notes, sorting, search and frozen order. Every package is fictional. */
class AppListTest {
    private fun app(
        pkg: String,
        label: String,
        system: Boolean = false,
        grants: Set<StorageGrant> = setOf(StorageGrant.READ, StorageGrant.WRITE),
        shared: String? = null,
    ) = InstalledApp(pkg, label, 10_100, shared, system, targetSdk = 34, grants, firstInstall = 1, lastUpdate = 2)

    private val apps =
        listOf(
            app("com.example.reader", "Reader"),
            app("com.example.notes", "notes"),
            app("com.example.camera", "Camera", grants = emptySet()),
            app("com.example.sys", "System tool", system = true),
            app("com.example.sysiso", "Isolated system", system = true),
            InstalledApp("com.android.settings", "Settings", 1000, null, true, 34, emptySet(), 1, 2),
            app("com.example.suite.a", "Suite A", shared = "com.example.suite"),
            app("com.example.suite.b", "Suite B", shared = "com.example.suite"),
        )

    private val file = RuleFile.parse(Fixtures.resource("na2/app-list.json"))

    private val rows = AppList.rows(apps, file, showSystem = false)

    private fun row(key: String) = rows.single { it.key == key }

    @Test
    fun `system apps show only when their rule is on, and rules without an app come last`() {
        val keys = rows.map { it.key }
        assertTrue("com.example.sys" !in keys)
        assertTrue("com.android.settings" !in keys)
        assertTrue("com.example.sysiso" in keys)
        assertEquals(false, row("com.example.removed").installed)
        assertEquals("com.example.removed", AppList.sorted(rows).last().key)
        assertTrue(AppList.rows(apps, file, showSystem = true).any { it.key == "com.android.settings" })
    }

    @Test
    fun `a shared-UID group is a system row only when every member is a system app`() {
        val mixed =
            listOf(
                app("com.example.kit.core", "Kit core", system = true, shared = "com.example.kit"),
                app("com.example.kit.ui", "Kit", shared = "com.example.kit"),
                app("com.example.os.a", "OS A", system = true, shared = "com.example.os"),
                app("com.example.os.b", "OS B", system = true, shared = "com.example.os"),
            )
        val shown = AppList.rows(mixed, null, showSystem = false)
        assertEquals(listOf("Kit + Kit core"), shown.map { it.label })
        assertEquals(false, shown.single().system)
        assertEquals("com.example.kit.core", shown.single().key)
    }

    @Test
    fun `notes follow the 2_1 rules`() {
        assertEquals(
            RowNote.Sees(listOf("Photos", "Ebooks"), listOf("Books", "Comics"), exports = 1),
            row("com.example.reader").note,
        )
        assertEquals(RowNote.None, row("com.example.notes").note)
        assertEquals(RowNote.NoStoragePermission, row("com.example.camera").note)
        assertEquals(RowNote.Sees(emptyList(), emptyList(), 0), row("com.example.sysiso").note)
        assertEquals(RowNote.NotInstalled, row("com.example.removed").note)
        val all = AppList.rows(apps, file, showSystem = true)
        assertEquals(RowNote.CoreSystemApp, all.single { it.key == "com.android.settings" }.note)
    }

    @Test
    fun `shared-UID apps share one rule, counted once`() {
        val suite = row("com.example.suite.a")
        assertEquals("shared-com.example.suite", suite.ruleName)
        assertTrue(suite.isolated)
        assertEquals("Suite A + Suite B", suite.label)
        assertEquals(listOf("com.example.suite.a", "com.example.suite.b"), suite.apps.map { it.pkg })
        assertTrue(rows.none { it.key == "com.example.suite.b" })
        assertEquals("Suite A + Suite B", AppList.ruleLabel("shared-com.example.suite", apps))
        assertEquals("Reader", AppList.ruleLabel("com.example.reader", apps))
        assertEquals("com.example.removed", AppList.ruleLabel("com.example.removed", apps))
        // reader, sysiso, the shared rule, and the uninstalled rule
        assertEquals(4, AppList.model(rows, AppList.settle(rows), "").isolatedCount)
    }

    @Test
    fun `sorting ignores case and puts installed apps first`() {
        val sorted = AppList.sorted(rows).map { it.label }
        assertEquals(
            listOf("Camera", "Isolated system", "notes", "Reader", "Suite A + Suite B", "com.example.removed"),
            sorted,
        )
    }

    @Test
    fun `the groups come from the last settle, so a flipped row stays where it is`() {
        val base = AppList.settle(rows)
        val flipped = AppList.rows(apps, file.withEnabled("com.example.notes", true), showSystem = false)
        val frozen = AppList.model(flipped, base, "")
        assertTrue(frozen.apps.any { it.key == "com.example.notes" && it.isolated })
        assertTrue(frozen.isolated.none { it.key == "com.example.notes" })
        val resorted = AppList.model(flipped, AppList.settle(flipped), "")
        assertTrue(resorted.isolated.any { it.key == "com.example.notes" })
    }

    @Test
    fun `a search is one flat list over label and package`() {
        val model = AppList.model(rows, AppList.settle(rows), "  SUITE ")
        assertEquals(listOf("Suite A + Suite B"), model.search?.map { it.label })
        // A member's package matches too, though the row's key is the first member's.
        assertEquals(
            listOf("com.example.suite.a"),
            AppList.model(rows, emptySet(), "suite.b").search?.map { it.key },
        )
        assertTrue(model.isolated.isEmpty() && model.apps.isEmpty())
        assertEquals(
            listOf("com.example.camera"),
            AppList.model(rows, emptySet(), "example.cam").search?.map { it.key },
        )
        assertNull(AppList.model(rows, emptySet(), " ").search)
    }

    @Test
    fun `first run is no rule on and nothing in the Isolated group`() {
        val empty = RuleFile.parse("""{"packages":[],"mount_dirs_templates":[]}""".toByteArray())
        val none = AppList.rows(apps, empty, showSystem = false)
        assertTrue(AppList.model(none, AppList.settle(none), "").firstRun)
        assertEquals(false, AppList.model(rows, AppList.settle(rows), "").firstRun)
    }

    @Test
    fun `storage kinds follow 2_1's permKind`() {
        assertEquals(StorageKind.READ_WRITE, app("a", "a").storageKind)
        assertEquals(StorageKind.READ, app("a", "a", grants = setOf(StorageGrant.READ)).storageKind)
        assertEquals(
            StorageKind.READ_WRITE,
            InstalledApp("a", "a", 10_000, null, false, 29, setOf(StorageGrant.READ), 0, 0).storageKind,
        )
        assertEquals(StorageKind.MEDIA, app("a", "a", grants = setOf(StorageGrant.MEDIA)).storageKind)
        assertEquals(StorageKind.ALL, app("a", "a", grants = setOf(StorageGrant.ALL_FILES)).storageKind)
        assertEquals(StorageKind.NONE, app("a", "a", grants = emptySet()).storageKind)
    }
}
