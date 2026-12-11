package app.lumiere.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.lumiere.LumiereApplication

/** Fetches what titles are missing once there is a network, even if the app has been closed since. */
class EnrichWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        if ((applicationContext as LumiereApplication).graph.enrich.drain()) Result.success() else Result.retry()

    companion object {
        /** Leaves one job waiting for a network; asking again while it waits changes nothing. */
        fun schedule(context: Context) {
            val job =
                OneTimeWorkRequestBuilder<EnrichWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build()
            WorkManager.getInstance(context).enqueueUniqueWork("enrich", ExistingWorkPolicy.KEEP, job)
        }
    }
}
