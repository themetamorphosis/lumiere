package app.lumiere.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.lumiere.LumiereApplication
import app.lumiere.core.backup.BackupEvery
import java.util.concurrent.TimeUnit

private const val JOB = "backup"

/** Backs the library up to the chosen folder, even if the app has not been opened. */
class AutoBackupWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        if ((applicationContext as LumiereApplication).graph.files.backUpToFolder()) Result.success() else Result.retry()

    companion object {
        /** One repeating job, as often as [every] says; off cancels it. */
        fun schedule(
            context: Context,
            every: BackupEvery,
        ) {
            val jobs = WorkManager.getInstance(context)
            if (every == BackupEvery.OFF) {
                jobs.cancelUniqueWork(JOB)
            } else {
                val job = PeriodicWorkRequestBuilder<AutoBackupWorker>(every.days, TimeUnit.DAYS).build()
                jobs.enqueueUniquePeriodicWork(JOB, ExistingPeriodicWorkPolicy.UPDATE, job)
            }
        }
    }
}
