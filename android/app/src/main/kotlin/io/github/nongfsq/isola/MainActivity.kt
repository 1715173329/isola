package io.github.nongfsq.isola

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import io.github.nongfsq.isola.ui.IsolaApp
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/**
 * The single activity (ADR-0001). The splash screen stays until the cached snapshot is
 * showing, so the first frame has content (addendum B11, G10); the live read follows.
 */
class MainActivity : ComponentActivity() {
    private val reducedMotion = mutableStateOf(false)
    private var resumedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val container = (application as IsolaApplication).container
        installSplashScreen().setKeepOnScreenCondition { !container.primed.isCompleted }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        reducedMotion.value = readReducedMotion()
        setContent {
            IsolaTheme(reducedMotion = reducedMotion.value) { IsolaApp(container) }
        }
    }

    override fun onResume() {
        super.onResume()
        // Addendum I3: Remove animations is read at start and on every resume.
        reducedMotion.value = readReducedMotion()
        if (resumedOnce) (application as IsolaApplication).container.onForeground()
        resumedOnce = true
    }

    private fun readReducedMotion(): Boolean =
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}
