package io.github.nongfsq.isola.notify

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.NewAppNotifier
import io.github.nongfsq.isola.NewAppReceiver
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.apps.StorageGrant
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.data.FakeRoot
import io.github.nongfsq.isola.data.OpenRequest
import io.github.nongfsq.isola.data.OpenRequests
import io.github.nongfsq.isola.data.PackageSource
import io.github.nongfsq.isola.data.RulesController
import io.github.nongfsq.isola.feature.app.AppPageViewModel
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * F4 (NA4.a): the receiver the module's watcher calls, the notification it posts, and the
 * way **Isolate** reaches S2. Fictional apps only.
 */
@RunWith(AndroidJUnit4::class)
class NewAppNotificationTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val scope = MainScope()
    private val notifications = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun allowNotifications() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun newApp(pkg: String) = Intent(NewAppReceiver.ACTION_NEW_APP).putExtra(NewAppReceiver.EXTRA_PACKAGE, pkg)

    @Test
    fun theReceiverPostsNewAppWithOneIsolateAction() {
        allowNotifications()
        NewAppReceiver().onReceive(app, newApp("com.example.reader"))
        val posted = shadowOf(notifications).allNotifications.single()
        val shadow = shadowOf(posted)
        assertEquals("New app: com.example.reader", shadow.contentTitle)
        assertEquals(NewAppNotifier.CHANNEL, posted.channelId)
        assertEquals(listOf("Isolate"), posted.actions.map { it.title.toString() })
        val open = shadowOf(posted.contentIntent).savedIntent
        val isolate = shadowOf(posted.actions.single().actionIntent).savedIntent
        assertEquals(OpenRequest("com.example.reader", isolate = false), OpenRequest.from(open))
        assertEquals(OpenRequest("com.example.reader", isolate = true), OpenRequest.from(isolate))
    }

    @Test
    fun withoutThePermissionNothingIsPosted() {
        assertFalse(NewAppNotifier.post(app, "com.example.reader"))
        NewAppReceiver().onReceive(app, newApp("com.example.reader"))
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
    }

    @Test
    fun aBadNameOrAnotherActionPostsNothing() {
        allowNotifications()
        NewAppReceiver().onReceive(app, newApp("x;id"))
        NewAppReceiver().onReceive(app, Intent("other").putExtra(NewAppReceiver.EXTRA_PACKAGE, "com.example.reader"))
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
    }

    @Test
    fun onlyTheTwoActionsWithAValidPackageAreRequests() {
        assertNull(OpenRequest.from(null))
        assertNull(OpenRequest.from(Intent(Intent.ACTION_MAIN)))
        val bad = OpenRequest("x;id", isolate = true).intent(app)
        assertNull(OpenRequest.from(bad))
    }

    @Test
    fun theIsolatePartIsTakenOnceAndOnlyForItsApp() {
        val requests = OpenRequests()
        val r = OpenRequest("com.example.reader", isolate = true)
        requests.open(r)
        requests.opened(r)
        assertEquals(r.copy(opened = true), requests.state.value)
        assertFalse(requests.takeIsolate("com.example.chat"))
        assertTrue(requests.takeIsolate("com.example.reader"))
        assertFalse(requests.takeIsolate("com.example.reader"))
        val open = OpenRequest("com.example.reader", isolate = false)
        requests.open(open)
        requests.opened(open)
        assertNull(requests.state.value)
    }

    private val file = """{"packages":[],"mount_dirs_templates":[]}""" + "\n"

    private fun page(isolate: () -> Boolean): Pair<FakeRoot, AppPageViewModel> {
        val root = FakeRoot(file)
        val rules = RulesController(root, scope, { 0L }, batchMillis = 0)
        val packages =
            PackageSource(app.packageManager).apply {
                seed(
                    listOf(
                        InstalledApp(
                            "com.example.reader",
                            "Reader",
                            10_300,
                            null,
                            false,
                            34,
                            setOf(StorageGrant.READ),
                            1,
                            2,
                        ),
                    ),
                )
            }
        rules.refresh()
        idle()
        return root to AppPageViewModel(app, rules, packages, root, "com.example.reader", isolateOnOpen = isolate)
    }

    @Test
    fun isolateFromTheNotificationTurnsTheSwitchOnOnceTheFileIsLive() {
        var asked = 0
        val (root, vm) = page { asked++ == 0 }
        idle()
        assertTrue(vm.ui.value.isolated)
        assertEquals(true, RuleFile.parse(requireNotNull(root.disk)).rule("com.example.reader")?.enabled)
        assertEquals(1, asked)
    }

    @Test
    fun anOrdinaryOpenChangesNothing() {
        val (root, vm) = page { false }
        idle()
        assertFalse(vm.ui.value.isolated)
        assertTrue(root.commits.isEmpty())
    }
}
