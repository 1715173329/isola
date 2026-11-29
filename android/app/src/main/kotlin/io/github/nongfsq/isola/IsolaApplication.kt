package io.github.nongfsq.isola

import android.app.Application
import android.os.Process
import io.github.nongfsq.isola.data.AppContainer

/** Builds the shared objects and starts root, PackageManager and the snapshot off the critical path. */
class IsolaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // The RootService runs from the same APK as uid 0. Should an Application ever be
        // created there, it must not bind root or touch the app's files.
        if (Process.myUid() != ROOT_UID) container.start()
    }

    private companion object {
        const val ROOT_UID = 0
    }
}
