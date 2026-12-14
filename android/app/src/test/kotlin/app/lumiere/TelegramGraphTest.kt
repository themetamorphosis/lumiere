package app.lumiere

import app.lumiere.core.settings.AppMode
import app.lumiere.core.telegram.FakeTelegram
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

/** When the app asks for the library to be sent. */
@RunWith(RobolectricTestRunner::class)
class TelegramGraphTest {
    @get:Rule
    val telegram = FakeTelegram()

    @get:Rule
    val lumiere = FakeLumiere()

    private val asked = AtomicInteger()

    private fun graph(
        mode: AppMode,
        server: String? = null,
    ) = testGraph(mode, server = server, telegram = telegram.base, scheduleTelegram = { asked.incrementAndGet() })

    private fun until(done: () -> Boolean) = runBlocking { withTimeout(10_000) { while (!done()) kotlinx.coroutines.delay(20) } }

    @Test
    fun onlyAConnectedPhoneAsksAndThenForEveryChange() {
        val graph = graph(AppMode.Local)
        graph.seed(movie("Before"))
        assertEquals(0, asked.get())
        runBlocking { graph.telegramLink.connect(telegram.token) }
        until { asked.get() == 1 }
        graph.seed(movie("Heat"))
        until { asked.get() == 2 }
        // Refused by Telegram, it asks no more.
        runBlocking { graph.telegram.update { it?.copy(stopped = true) } }
        Thread.sleep(200)
        val then = asked.get()
        graph.seed(movie("Dune"))
        Thread.sleep(200)
        assertEquals(then, asked.get())
    }

    @Test
    fun anAccountsCopyIsSentAndSigningOutLetsTheChatGo() {
        lumiere.seed("Heat")
        val graph = graph(AppMode.Account, lumiere.address)
        graph.signInTo(lumiere)
        runBlocking {
            graph.telegramLink.connect(telegram.token)
            graph.telegramSync.send(manual = true)
        }
        assertEquals(
            "Lumière · 1 title",
            telegram
                .documents("lumiere-library")
                .single()
                .text
                .substringBeforeLast(" · "),
        )
        until { asked.get() > 0 }
        runBlocking {
            graph.signOut()
            withTimeout(10_000) { graph.telegram.states.first { it == null } }
            assertNull(graph.telegram.token())
        }
    }

    @Test
    fun withNoModeChosenNothingIsSent() {
        val graph = testGraph(telegram = telegram.base)
        runBlocking {
            graph.telegramLink.connect(telegram.token)
            graph.telegramSync.send(manual = true)
        }
        assertEquals(0, telegram.messages.size)
    }
}
