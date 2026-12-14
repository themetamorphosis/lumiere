package app.lumiere.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentCompat
import app.lumiere.LumiereApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Hands a downloaded APK to Android, which asks the person to install it. */
fun interface Installer {
    /** False when the APK could not be handed over. */
    suspend fun install(apk: File): Boolean
}

/**
 * Installs through a [PackageInstaller] session. Android shows its own
 * confirmation, and refuses an APK signed with any key but the app's own.
 */
class SessionInstaller(
    private val context: Context,
) : Installer {
    override suspend fun install(apk: File): Boolean =
        withContext(Dispatchers.IO) {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(context.packageName)
            val id = installer.createSession(params)
            try {
                installer.openSession(id).use { session ->
                    apk.inputStream().use { input -> session.openWrite("base.apk", 0, apk.length()).use { input.copyTo(it) } }
                    val done = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
                    // Android adds the outcome to this intent, so it must stay mutable.
                    val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                    val sender = PendingIntent.getBroadcast(context, id, done, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
                    session.commit(sender.intentSender)
                }
                true
            } catch (_: IOException) {
                installer.abandonSession(id)
                false
            }
        }
}

/** Hears how an install went: shows Android's confirmation, or reports that it did not happen. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && confirm != null) {
            context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            (context.applicationContext as LumiereApplication).graph.updater.installFailed()
        }
    }
}
