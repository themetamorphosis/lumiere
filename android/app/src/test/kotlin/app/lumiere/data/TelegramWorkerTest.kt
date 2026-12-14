package app.lumiere.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import app.lumiere.LumiereApplication
import app.lumiere.core.settings.AppMode
import app.lumiere.movie
import app.lumiere.seed
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class TelegramWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val graph = (context as LumiereApplication).graph

    private fun run(): Result = runBlocking { TestListenableWorkerBuilder<TelegramWorker>(context).build().doWork() }

    @Test
    fun withNoChatThereIsNothingToDo() {
        assertEquals(Result.success(), run())
    }

    // The test app's Telegram is nowhere, so a connected one cannot be reached.
    @Test
    fun itTriesAgainWhenTelegramCannotBeReached() {
        runBlocking {
            graph.prefs.setMode(AppMode.Local)
            graph.telegram.keep("1:a", null)
            graph.telegram.update {
                app.lumiere.core.telegram
                    .TelegramState(1, "bot", "2026-12-14", 0)
            }
        }
        graph.seed(movie("Heat"))
        assertEquals(Result.retry(), run())
    }

    @Test
    fun theTokenIsKeptSealed() {
        runBlocking { graph.telegram.keep("123:secret-token", "secret-passphrase") }
        val files = File(context.filesDir, "datastore").listFiles().orEmpty()
        files.forEach { assertFalse(it.readText().contains("secret-")) }
        runBlocking {
            assertEquals("123:secret-token", graph.telegram.token())
            assertEquals("secret-passphrase", graph.telegram.passphrase())
        }
    }

    @Test
    fun aBurstOfChangesLeavesOneJobWaitingForANetwork() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        repeat(10) { TelegramWorker.schedule(context) }
        val waiting =
            WorkManager
                .getInstance(context)
                .getWorkInfosForUniqueWork("telegram")
                .get()
                .single { it.state == WorkInfo.State.ENQUEUED }
        assertEquals(TimeUnit.SECONDS.toMillis(20), waiting.initialDelayMillis)
        assertEquals(NetworkType.CONNECTED, waiting.constraints.requiredNetworkType)
    }
}
