package app.lumiere.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import app.lumiere.LumiereApplication
import app.lumiere.core.update.Update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

@RunWith(RobolectricTestRunner::class)
class InstallTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val sessions get() = context.packageManager.packageInstaller.allSessions

    @Test
    fun anApkGoesToAnInstallSessionForThisApp() =
        runBlocking {
            val apk = File(context.cacheDir, "app.apk").apply { writeText("apk bytes") }
            assertTrue(SessionInstaller(context).install(apk))
            assertEquals(1, sessions.size)
            assertEquals(context.packageName, sessions.single().appPackageName)
        }

    @Test
    fun aMissingApkIsNotHandedOver() =
        runBlocking {
            assertFalse(SessionInstaller(context).install(File(context.cacheDir, "gone.apk")))
            assertTrue(sessions.isEmpty())
        }

    @Test
    fun androidsConfirmationOpens() {
        val confirm = Intent("android.content.pm.action.CONFIRM_INSTALL")
        InstallReceiver().onReceive(
            context,
            Intent()
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirm),
        )
        val started = shadowOf(context as android.app.Application).nextStartedActivity
        assertEquals("android.content.pm.action.CONFIRM_INSTALL", started.action)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun aRefusedInstallIsReportedAndASuccessIsNot() {
        val receiver = InstallReceiver()
        // A pending action without Android's screen to show is a failure too.
        receiver.onReceive(context, Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION))
        receiver.onReceive(context, Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED))
        receiver.onReceive(context, Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS))
        assertNull(shadowOf(context as android.app.Application).nextStartedActivity)
        // Nothing was waiting to install in this app, so nothing changes.
        assertEquals(
            Update.Idle,
            (context as LumiereApplication)
                .graph.updater.state.value,
        )
    }
}
