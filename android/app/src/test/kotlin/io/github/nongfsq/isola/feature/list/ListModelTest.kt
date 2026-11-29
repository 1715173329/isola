package io.github.nongfsq.isola.feature.list

import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.core.apps.AppRow
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.apps.StorageGrant
import io.github.nongfsq.isola.core.rules.RuleFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** S1's filters, sort orders, frozen groups and new-app flags (A5, N1). Every app is fictional. */
class ListModelTest {
    private val rw = setOf(StorageGrant.READ, StorageGrant.WRITE)

    /** A user app targeting API 29 with read and write; tests change fields with `copy`. */
    private fun app(
        pkg: String,
        label: String,
        shared: String? = null,
    ) = InstalledApp(pkg, label, 10_100, shared, false, 29, rw, 1, 1)

    private fun InstalledApp.at(
        installed: Long,
        updated: Long = installed,
    ) = copy(firstInstall = installed, lastUpdate = updated)

    private val apps =
        listOf(
            app("com.example.reader", "Reader").at(30, 90),
            app("com.example.notes", "Notes").at(50, 60),
            app("com.example.camera", "Camera").copy(grants = emptySet()).at(10),
            app("com.example.maps", "Maps").copy(targetSdk = 34).at(20),
            app("com.example.old", "Old game").copy(enabled = false).at(5),
            app("com.example.tool", "System tool").copy(system = true),
            app("com.example.files", "Files").copy(targetSdk = 34, grants = setOf(StorageGrant.ALL_FILES)),
        )

    private val file =
        RuleFile.parse(
            (
                """{"packages":[""" +
                    """{"mount_dirs":{"flags":0},"package_name":"com.example.reader","enabled":true,"user_id":0},""" +
                    """{"mount_dirs":{"flags":0},"package_name":"com.example.old","enabled":true,"user_id":0},""" +
                    """{"mount_dirs":{"flags":0},"package_name":"com.example.gone","enabled":true,"user_id":0}""" +
                    """],"mount_dirs_templates":[]}"""
            ).toByteArray(),
        )

    private val rows = AppList.rows(apps, file, showSystem = true)
    private val settled = ListModels.settle(rows, emptySet())

    private fun model(
        options: ListOptions = ListOptions(),
        query: String = "",
        on: Settled = settled,
        from: List<AppRow> = rows,
    ) = ListModels.build(from, on, query, options)

    private fun List<AppRow>.keys() = map { it.key.removePrefix("com.example.") }

    @Test
    fun `the defaults are 2_1's list - user apps by name, rules without an app last, no system apps`() {
        val m = model()
        assertEquals(listOf("old", "reader", "gone"), m.isolated.keys())
        assertEquals(listOf("camera", "files", "maps", "notes"), m.apps.keys())
        assertEquals(3, m.isolatedCount)
        assertFalse(ListOptions().changed)
    }

    @Test
    fun `system apps show only when asked, and user apps can be hidden`() {
        assertTrue("tool" in model(ListOptions(systemApps = true)).apps.keys())
        val systemOnly = model(ListOptions(userApps = false, systemApps = true))
        assertEquals(listOf("tool"), systemOnly.apps.keys())
        // The Isolated group never loses a rule to a kind filter.
        assertEquals(listOf("old", "reader", "gone"), systemOnly.isolated.keys())
    }

    @Test
    fun `isolated and not isolated hide whole groups`() {
        val onlyIsolated = model(ListOptions(notIsolated = false))
        assertTrue(onlyIsolated.apps.isEmpty())
        assertEquals(3, onlyIsolated.isolated.size)
        val onlyOthers = model(ListOptions(isolated = false))
        assertTrue(onlyOthers.isolated.isEmpty())
        assertEquals(listOf("camera", "files", "maps", "notes"), onlyOthers.apps.keys())
        assertTrue(ListOptions(isolated = false).changed)
    }

    @Test
    fun `disabled, no-permission and scoped-storage apps can each be hidden`() {
        val unruled = rows.filter { it.key != "com.example.old" && it.key != "com.example.reader" }
        val none = ListModels.settle(unruled, emptySet())
        val disabled =
            ListModels.build(
                AppList.rows(apps, null, showSystem = true),
                Settled(emptySet(), emptySet()),
                "",
                ListOptions(disabledApps = false),
            )
        assertTrue("old" !in disabled.apps.keys())
        assertTrue("camera" !in model(ListOptions(noPermission = false), on = none, from = unruled).apps.keys())
        val scoped = model(ListOptions(scopedApps = false), on = none, from = unruled).apps.keys()
        // Maps targets API 34 without All-files access; Files has All-files access, so it can still scatter files.
        assertTrue("maps" !in scoped)
        assertTrue("files" in scoped)
        assertTrue(ListModels.scoped(apps.single { it.pkg == "com.example.maps" }))
        assertFalse(ListModels.scoped(apps.single { it.pkg == "com.example.reader" }))
    }

    @Test
    fun `sort orders - newest install, newest update, isolated first`() {
        assertEquals(
            listOf("notes", "maps", "camera", "files"),
            model(ListOptions(sort = SortOrder.INSTALLED)).apps.keys(),
        )
        assertEquals(
            listOf("notes", "maps", "camera", "files"),
            model(ListOptions(sort = SortOrder.UPDATED)).apps.keys(),
        )
        assertEquals(listOf("reader", "old", "gone"), model(ListOptions(sort = SortOrder.UPDATED)).isolated.keys())
        // In the flat search list, isolated first puts the settled Isolated rows on top.
        val search = model(ListOptions(sort = SortOrder.ISOLATED_FIRST), query = "example").search!!
        assertEquals(listOf("old", "reader", "camera", "files", "maps", "notes", "gone"), search.keys())
        val byName = model(query = "example").search!!
        assertEquals(listOf("camera", "files", "maps", "notes", "old", "reader", "gone"), byName.keys())
    }

    @Test
    fun `a search is one flat list over label and package, filtered like the groups`() {
        val m = model(query = "  MAPS ")
        assertEquals(listOf("maps"), m.search?.keys())
        assertTrue(m.isolated.isEmpty() && m.apps.isEmpty() && m.fresh.isEmpty())
        assertEquals(emptyList(), model(ListOptions(notIsolated = false), query = "maps").search)
        assertNull(model(query = " ").search)
    }

    @Test
    fun `frozen order - a flipped row stays in its group until the next settle`() {
        val flipped = AppList.rows(apps, file.withEnabled("com.example.notes", true), showSystem = true)
        val frozen = model(on = settled, from = flipped)
        assertTrue(frozen.apps.any { it.key == "com.example.notes" && it.isolated })
        assertEquals(4, frozen.isolatedCount)
        // Hiding the Isolated group keeps the flipped row, which froze in Apps.
        val onlyOthers = model(ListOptions(isolated = false), on = settled, from = flipped)
        assertTrue(onlyOthers.apps.any { it.key == "com.example.notes" })
        val resorted = model(on = ListModels.settle(flipped, emptySet()), from = flipped)
        assertTrue(resorted.isolated.any { it.key == "com.example.notes" })
    }

    @Test
    fun `new apps form their own group and freeze like the others`() {
        val fresh = NewApps.fresh(setOf("com.example.notes", "com.example.camera"), apps, setOf("com.example.reader"))
        // Not known and not in the given rule names: maps, files and old.
        assertEquals(setOf("com.example.maps", "com.example.files", "com.example.old"), fresh)
        // Old's rule is on, so it settles in the Isolated group, not the New one.
        val s = ListModels.settle(rows, fresh)
        val m = model(on = s)
        assertEquals(listOf("files", "maps"), m.fresh.keys())
        assertTrue(m.apps.none { it.key in s.fresh })
        // Isolating a new app keeps it in the New group until the re-sort.
        val flipped = AppList.rows(apps, file.withEnabled("com.example.maps", true), showSystem = true)
        assertEquals(listOf("files", "maps"), model(on = s, from = flipped).fresh.keys())
        assertFalse(m.firstRun)
    }

    @Test
    fun `the known set - first record, pruning, rules, dismiss`() {
        assertEquals(emptySet(), NewApps.fresh(null, apps, emptySet()))
        val first = NewApps.next(null, apps, emptySet())
        assertEquals(apps.filter { !it.system }.map { it.pkg }.toSet(), first)
        val later = apps + app("com.example.chat", "Chat")
        assertEquals(setOf("com.example.chat"), NewApps.fresh(first, later, emptySet()))
        assertEquals(emptySet(), NewApps.fresh(first, later, setOf("com.example.chat")))
        val pruned = NewApps.next(first + "com.example.removed", later, setOf("com.example.chat"))
        assertTrue("com.example.removed" !in pruned)
        assertTrue("com.example.chat" in pruned)
        assertTrue("com.example.tool" !in NewApps.fresh(emptySet(), apps, emptySet()))
    }

    @Test
    fun `a shared-UID group is one row that a member's package finds`() {
        val suite =
            listOf(
                app("com.example.suite.mail", "Mail", shared = "com.example.suite").at(70),
                app("com.example.suite.cal", "Calendar", shared = "com.example.suite").at(80),
            )
        val all = AppList.rows(apps + suite, file, showSystem = true)
        val m = ListModels.build(all, ListModels.settle(all, emptySet()), "", ListOptions(sort = SortOrder.INSTALLED))
        val row = m.apps.first()
        assertEquals("Calendar + Mail", row.label)
        assertEquals("com.example.suite.cal", row.key)
        assertEquals(
            listOf("com.example.suite.cal"),
            ListModels
                .build(
                    all,
                    ListModels.settle(all, emptySet()),
                    "suite.mail",
                    ListOptions(),
                ).search
                ?.map { it.key },
        )
    }

    @Test
    fun `first run and the empty-filter case`() {
        val empty = RuleFile.parse("""{"packages":[],"mount_dirs_templates":[]}""".toByteArray())
        val none = AppList.rows(apps, empty, showSystem = true)
        assertTrue(ListModels.build(none, ListModels.settle(none, emptySet()), "", ListOptions()).firstRun)
        val hidden = model(ListOptions(isolated = false, notIsolated = false))
        assertTrue(hidden.isolated.isEmpty() && hidden.apps.isEmpty())
    }

    @Test
    fun `the prefetch order follows the screen and skips rules without an app`() {
        val s = ListModels.settle(rows, setOf("com.example.maps"))
        assertEquals(
            listOf("maps", "old", "reader", "camera", "files", "notes"),
            model(on = s).order.map { it.removePrefix("com.example.") },
        )
    }
}
