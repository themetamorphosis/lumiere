package app.lumiere.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import app.lumiere.LumiereApplication
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EnrichWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun run(): Result = runBlocking { TestListenableWorkerBuilder<EnrichWorker>(context).build().doWork() }

    @Test
    fun withNothingWaitingItIsDone() {
        assertEquals(Result.success(), run())
    }

    @Test
    fun whenTheCatalogueCannotBeReachedItAsksToRunAgain() {
        runBlocking {
            (context as LumiereApplication).graph.library.add(ItemDraft("Dark", MediaType.TV, Status.WATCHED))
        }
        assertEquals(Result.retry(), run())
    }

    @Test
    fun onlyOneJobWaitsAndItWaitsForANetwork() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        EnrichWorker.schedule(context)
        EnrichWorker.schedule(context)
        val waiting = WorkManager.getInstance(context).getWorkInfosForUniqueWork("enrich").get()
        assertEquals(NetworkType.CONNECTED, waiting.single().constraints.requiredNetworkType)
    }
}
