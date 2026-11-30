package io.github.nongfsq.isola.feature.licences

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S9's data as the debug APK ships it: the assets `generateDebugLicences` wrote from the
 * resolved runtime classpath. Every group has a licence text, and the libraries the app is
 * built on are listed. (The build itself fails when a shipped group has no entry.)
 */
@RunWith(AndroidJUnit4::class)
class LicencesAssetsTest {
    @Test
    fun theGeneratedNoticesLoadAndEveryLicenceHasItsText() {
        val ui = Licences.load(ApplicationProvider.getApplicationContext<Context>().assets)
        val groups = ui.groups.map { it.group }
        for (g in listOf("androidx.compose.material3", "com.github.topjohnwu.libsu", "org.jetbrains.kotlin")) {
            assertTrue("$g is listed", g in groups)
        }
        assertTrue(ui.groups.all { it.modules.isNotEmpty() && it.licence in ui.texts })
        assertTrue(ui.texts.getValue("Apache-2.0").contains("Version 2.0, January 2004"))
        assertTrue("no test-only dependency ships", groups.none { it == "org.robolectric" || it.startsWith("junit") })
    }

    @Test
    fun theIndexParsesGroupLicenceAndModules() {
        val parsed = Licences.parse("androidx.example\tApache-2.0\twidgets 1.2.0\twidgets-ktx 1.2.0\n\n")
        assertEquals(
            listOf(LicenceGroup("androidx.example", "Apache-2.0", listOf("widgets 1.2.0", "widgets-ktx 1.2.0"))),
            parsed,
        )
    }
}
