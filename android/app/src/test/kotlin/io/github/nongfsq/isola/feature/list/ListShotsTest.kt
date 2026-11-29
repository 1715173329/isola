package io.github.nongfsq.isola.feature.list

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.apps.StorageGrant
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.ui.components.PillState
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders every S1 state (addendum G1 and H) in light and dark at 360 dp, on the host with
 * Robolectric's native graphics, into `app/build/reports/na3a-shots/`. The test checks that
 * each one renders; a person reviews the images (NA-A3, NA-A6). Every app is fictional.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ListShotsTest {
    @get:Rule val compose = createComposeRule()

    private val rw = setOf(StorageGrant.READ, StorageGrant.WRITE)

    private val apps =
        listOf(
            InstalledApp("com.example.reader", "Reader", 10_100, null, false, 29, rw, 30, 90),
            InstalledApp("com.example.chat", "Chat", 10_101, null, false, 29, rw, 60, 60),
            InstalledApp("com.example.notes", "Notes", 10_102, null, false, 34, emptySet(), 50, 50),
            InstalledApp("com.example.maps", "Maps", 10_103, null, false, 34, setOf(StorageGrant.MEDIA), 20, 20),
            InstalledApp("com.example.suite.mail", "Mail", 10_104, "com.example.suite", false, 29, rw, 70, 70),
            InstalledApp("com.example.suite.cal", "Calendar", 10_104, "com.example.suite", false, 29, rw, 80, 80),
            InstalledApp("com.android.settings", "Settings", 1_000, null, true, 34, rw, 1, 1),
            InstalledApp("com.example.player", "Music player with a long name", 10_105, null, false, 29, rw, 10, 10),
        )

    private val file =
        RuleFile.parse(
            (
                """{"observers":[{"package_name":"com.example.reader","user_id":0}],"packages":[""" +
                    """{"mount_dirs":{"flags":3,"template_ids":["BUILT_IN_PHOTOS"],"custom_dirs":["Books"]},""" +
                    """"package_name":"com.example.reader","enabled":true,"user_id":0},""" +
                    """{"mount_dirs":{"flags":0},"package_name":"shared-com.example.suite",""" +
                    """"enabled":true,"user_id":0},""" +
                    """{"mount_dirs":{"flags":0},"package_name":"com.example.removed","enabled":true,"user_id":0}""" +
                    """],"mount_dirs_templates":[{"id":"BUILT_IN_PHOTOS","list":["DCIM"],"title":""}]}"""
            ).toByteArray(),
        )
    private val empty = RuleFile.parse("""{"packages":[],"mount_dirs_templates":[]}""".toByteArray())

    private fun rows(
        rules: RuleFile = file,
        query: String = "",
        options: ListOptions = ListOptions(systemApps = true),
        fresh: Set<String> = emptySet(),
        pill: PillState? = null,
    ): ListUi {
        val rows = AppList.rows(apps, rules, showSystem = true)
        val settled = ListModels.settle(rows, fresh)
        return ListUi(
            ListContent.Rows(ListModels.build(rows, settled, query, options), settled),
            pill = pill,
            query = query,
            options = options,
        )
    }

    private val states: List<Pair<String, ListUi>> by lazy {
        listOf(
            "cached-first-frame" to rows(pill = PillState.Loading),
            "loading-skeleton" to ListUi(),
            "first-run" to rows(rules = empty),
            "applying" to rows(pill = PillState.Applying),
            "applied" to rows(pill = PillState.Applied),
            "server-stopped" to rows(pill = PillState.Stopped).copy(backend = BackendCondition.STOPPED),
            "engine-stopped" to rows(pill = PillState.Stopped).copy(backend = BackendCondition.STOPPED, engine = true),
            "changed-elsewhere" to rows().copy(changedElsewhere = true),
            "apply-failed" to rows(pill = PillState.NotApplied),
            "new-apps" to rows(fresh = setOf("com.example.chat", "com.example.maps")),
            "search" to rows(query = "a"),
            "search-none" to rows(query = "xyz"),
            "filtered" to rows(options = ListOptions(sort = SortOrder.INSTALLED, noPermission = false)),
            "filtered-none" to rows(options = ListOptions(isolated = false, notIsolated = false)),
        )
    }

    @Test
    fun everyStateInLightAndDark() {
        var current by mutableStateOf(states.first())
        var dark by mutableStateOf(false)
        var menu by mutableStateOf(false)
        compose.setContent {
            IsolaTheme(dark = dark, dynamic = false, reducedMotion = true) {
                // Keyed per state: the search field owns its text and seeds it only once.
                if (menu) MenuShot() else key(current.first) { ListContentScreen(current.second, ListActions()) }
            }
        }
        val out = File("build/reports/na3a-shots").apply { mkdirs() }
        for (theme in listOf(false, true)) {
            for (state in states) {
                compose.runOnIdle {
                    dark = theme
                    menu = false
                    current = state
                }
                shoot(File(out, "${state.first}-${if (theme) "dark" else "light"}.png"))
            }
            compose.runOnIdle {
                dark = theme
                menu = true
            }
            shoot(File(out, "filter-menu-${if (theme) "dark" else "light"}.png"))
        }
    }

    /** The menu's rows as the popup draws them: one rounded `group` card (a popup isn't in the root's image). */
    @Composable
    private fun MenuShot() {
        Box(
            Modifier.fillMaxSize().background(IsolaTheme.colors.page).padding(16.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Surface(shape = IsolaShapes.Group, color = IsolaTheme.colors.group, modifier = Modifier.width(280.dp)) {
                Box(Modifier.wrapContentSize().padding(vertical = 8.dp)) {
                    FilterItems(ListOptions(systemApps = true, sort = SortOrder.UPDATED), {}, {}, {})
                }
            }
        }
    }

    private fun shoot(file: File) {
        compose.waitForIdle()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.name, file.length() > 0)
    }
}
