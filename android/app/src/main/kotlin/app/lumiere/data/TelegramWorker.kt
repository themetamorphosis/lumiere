package app.lumiere.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.lumiere.LumiereApplication
import app.lumiere.core.telegram.SyncResult
import kotlinx.coroutines.async
import java.util.concurrent.TimeUnit

// A burst of edits goes as one.
private const val DELAY_SECONDS = 20L
private const val BACKOFF_SECONDS = 30L

/** Sends the library to Telegram once there is a network, even if the app has been closed since. */
class TelegramWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as LumiereApplication).graph
        // In the app's own scope: a newer change replaces this job, and a send cut off midway could send twice.
        val done = graph.scope.async { graph.telegramSync.send() }.await()
        return if (done is SyncResult.Later) Result.retry() else Result.success()
    }

    companion object {
        /** Leaves one job waiting; asking again starts its wait afresh. */
        fun schedule(context: Context) {
            val job =
                OneTimeWorkRequestBuilder<TelegramWorker>()
                    .setInitialDelay(DELAY_SECONDS, TimeUnit.SECONDS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                    .build()
            WorkManager.getInstance(context).enqueueUniqueWork("telegram", ExistingWorkPolicy.REPLACE, job)
        }
    }
}
