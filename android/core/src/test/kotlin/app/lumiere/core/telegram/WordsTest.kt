package app.lumiere.core.telegram

import app.lumiere.core.library.Activity
import app.lumiere.core.library.ActivityKind
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.Watch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

class WordsTest {
    private val utc = ZoneId.of("UTC")

    private fun item(
        title: String,
        type: MediaType,
        status: Status = Status.WATCHED,
        favorite: Boolean = false,
    ) = Item(title, ItemDraft(title, type, status, favorite), needsEnrich = false, createdAt = 0, updatedAt = 0)

    private val items =
        listOf(
            item("zulu", MediaType.MOVIE),
            item("Alien", MediaType.MOVIE, favorite = true),
            item("Dark", MediaType.TV, Status.WATCHING),
        )

    @Test
    fun theListIsGroupedByKindAndStatusInOrderOfTitle() {
        assertEquals(
            """
            Lumière · 3 titles · updated 1 Jan, 00:00

            MOVIES

            Watched (2)
            • Alien ★
            • zulu

            TV

            Watching (1)
            • Dark

            """.trimIndent(),
            readableList(items, 0, utc).single().let {
                assertEquals("lumiere-list.txt", it.name)
                it.text
            },
        )
    }

    @Test
    fun aShowSaysTheFurthestEpisodeTicked() {
        val ticks = mapOf("Dark" to listOf(Watch(2, 5, lastAt = 1), Watch(1, 9, lastAt = 2), Watch(0, 3, lastAt = 3)))
        val text = readableList(items, 0, utc, ticks = ticks).single().text
        assertEquals("• Dark · S2 · E5", text.lines().first { "Dark" in it })
        val specials = mapOf("Dark" to listOf(Watch(0, 1, lastAt = 1)))
        assertEquals(true, "• Dark\n" in readableList(items, 0, utc, ticks = specials).single().text)
    }

    @Test
    fun aListTooBigForOneFileIsOneForEachKind() {
        val split = readableList(items, 0, utc, biggest = 60)
        assertEquals(listOf("lumiere-list-movie.txt", "lumiere-list-tv.txt"), split.map { it.name })
        assertEquals("Lumière · 3 titles · updated 1 Jan, 00:00\n\nTV\n\nWatching (1)\n• Dark\n", split.last().text)
    }

    @Test
    fun aChangeToATitleSinceDeletedSaysNothing() {
        val gone = listOf(Activity("nobody", ActivityKind.ADDED, 1))
        assertEquals(emptyList<String>(), changeMessages(gone, items))
        val dark = listOf(Activity("Dark", ActivityKind.STARTED, 1))
        assertEquals(listOf("Updated <i>Dark</i> · TV · Watching"), changeMessages(dark, items))
    }

    @Test
    fun aStateReadsBackAsItWasWritten() {
        val bare = TelegramState(chatId = 1, bot = "b", snapshotDay = "2026-12-14", postedUpTo = 5)
        assertEquals(bare, telegramState(bare.text()))
        val full =
            bare.copy(
                library = 2,
                index = ChatIndex(mapOf("a.txt" to 3), listOf(Snapshot("2026-12-14", "f", 1))),
                titles = 1,
                sentAt = 6,
                sent = "abc",
                error = "why",
                stopped = true,
                held = true,
                readableList = false,
                postChanges = true,
            )
        assertEquals(full, telegramState(full.text()))
        assertNull(telegramState("nonsense"))
        assertNull(telegramState("{}"))
    }
}
