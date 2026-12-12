package app.lumiere.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker.Result
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import app.lumiere.LumiereApplication
import app.lumiere.core.backup.BackupEvery
import app.lumiere.fakeDocuments
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class AutoBackupWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val graph = (context as LumiereApplication).graph

    private fun run(): Result = runBlocking { TestListenableWorkerBuilder<AutoBackupWorker>(context).build().doWork() }

    private fun jobs() = WorkManager.getInstance(context).getWorkInfosForUniqueWork("backup").get()

    @Test
    fun itBacksUpToTheChosenFolderAndTriesAgainIfItCannot() {
        val documents = fakeDocuments()
        // The test app's graph does not schedule anything itself.
        runBlocking { graph.prefs.setBackupFolder(documents.tree.toString()) }
        assertEquals(Result.success(), run())
        assertEquals(1, documents.names().size)

        documents.broken = true
        assertEquals(Result.retry(), run())
    }

    @Test
    fun oneJobRepeatsAsOftenAsChosenAndOffStopsIt() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        AutoBackupWorker.schedule(context, BackupEvery.DAILY)
        assertEquals(TimeUnit.DAYS.toMillis(1), jobs().single().periodicityInfo!!.repeatIntervalMillis)
        AutoBackupWorker.schedule(context, BackupEvery.WEEKLY)
        assertEquals(TimeUnit.DAYS.toMillis(7), jobs().single().periodicityInfo!!.repeatIntervalMillis)
        AutoBackupWorker.schedule(context, BackupEvery.OFF)
        assertEquals(WorkInfo.State.CANCELLED, jobs().single().state)
    }
}
