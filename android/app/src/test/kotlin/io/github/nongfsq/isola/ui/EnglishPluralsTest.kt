package io.github.nongfsq.isola.ui

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Pixel 7's case: a Chinese system locale must not turn "1 process" into "1 processes". */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "zh-rCN")
class EnglishPluralsTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun `under a Chinese locale the plain resources pick other for one, which is the bug`() {
        assertEquals("Active in 1 processes", context.resources.getQuantityString(R.plurals.live_active, 1, 1))
    }

    @Test
    fun `english resources pick one for one and other for the rest`() {
        val res = context.englishResources()
        assertEquals("Active in 1 process", res.getQuantityString(R.plurals.live_active, 1, 1))
        assertEquals("Active in 2 processes", res.getQuantityString(R.plurals.live_active, 2, 2))
        assertEquals("Active in 0 processes", res.getQuantityString(R.plurals.live_active, 0, 0))
        assertEquals("1 app", res.getQuantityString(R.plurals.search_count, 1, 1))
    }

    @Test
    fun `englishPlural in compose follows english rules`() {
        compose.setContent { Text(englishPlural(R.plurals.search_count, 1, 1)) }
        compose.onNodeWithText("1 app").assertExists()
    }
}
