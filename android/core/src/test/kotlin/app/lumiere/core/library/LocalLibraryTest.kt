package app.lumiere.core.library

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalLibraryTest {
    @get:Rule
    val dir = TemporaryFolder()

    private var time = 1_000L

    private fun library(path: String = File(dir.root, "t.db").path) = LocalLibrary(BundledSQLiteDriver(), path, now = { time++ })

    private val heat = ItemDraft("Heat", MediaType.MOVIE, Status.WISHLIST)
    private val shelf = LibraryQuery(MediaType.MOVIE, Status.WISHLIST)

    private suspend fun LocalLibrary.saved(draft: ItemDraft): Item = (add(draft) as SaveResult.Saved).item

    private suspend fun LocalLibrary.log() = recentActivity(50).map { it.kind }.reversed()

    @Test
    fun aShelfSaysWhatMatchesAndHowMuchItHoldsAltogether() =
        runTest {
            val library = library()
            assertEquals(Shelf(emptyList(), matching = 0, total = 0), library.shelf(shelf, 60))
            val item = library.saved(heat)
            library.saved(heat.copy(title = "Ronin", favorite = true))
            assertEquals(Shelf(listOf(item), matching = 1, total = 2), library.shelf(shelf.copy(search = "heat"), 60))
            assertEquals(1, library.shelf(shelf, 1).items.size)
            assertEquals(2, library.shelf(shelf, 1).matching)
            assertEquals(1, library.shelf(shelf.copy(favoritesOnly = true), 60).matching)
            assertEquals(item, library.item(item.id))
        }

    @Test
    fun whatWasSavedIsThereWhenTheAppOpensAgain() =
        runTest {
            val item = library().saved(heat)
            assertEquals(item, library().item(item.id))
        }

    @Test
    fun itCreatesTheFolderTheDatabaseLivesIn() =
        runTest {
            val library = library(File(dir.root, "databases/deeper/lumiere.db").path)
            library.saved(heat)
        }

    @Test
    fun everyChangeIsAnnouncedAndNothingElseIs() =
        runTest {
            val library = library()
            var seen = library.changes.value

            fun changed() =
                (library.changes.value != seen).also {
                    seen = library.changes.value
                }
            val item = library.saved(heat)
            assertTrue(changed())
            library.add(heat)
            library.add(heat.copy(title = ""))
            library.shelf(shelf, 60)
            library.toggleFavorite("nobody")
            library.delete("nobody")
            library.update("nobody", heat)
            assertTrue(library.update(item.id, heat.copy(title = "")) is SaveResult.Invalid)
            assertTrue(!changed())
            library.update(item.id, heat.copy(notes = "n"))
            assertTrue(changed())
            library.toggleFavorite(item.id)
            assertTrue(changed())
            val gone = library.delete(item.id)!!
            assertTrue(changed())
            library.restore(gone)
            assertTrue(changed())
            library.restore(gone)
            assertTrue(!changed())
        }

    @Test
    fun theLogRemembersWhatHappenedAndWhen() =
        runTest {
            val library = library()
            val item = library.saved(heat)
            library.update(item.id, heat.copy(status = Status.WATCHING))
            library.update(item.id, heat.copy(status = Status.WATCHED))
            library.update(item.id, heat.copy(status = Status.WISHLIST))
            library.update(item.id, heat.copy(notes = "Again"))
            library.toggleFavorite(item.id)
            // Taking the heart off is not news.
            library.toggleFavorite(item.id)
            assertEquals(
                listOf(
                    ActivityKind.ADDED,
                    ActivityKind.STARTED,
                    ActivityKind.WATCHED,
                    ActivityKind.WISHLISTED,
                    ActivityKind.EDITED,
                    ActivityKind.FAVOURITED,
                ),
                library.log(),
            )
            val latest = library.recentActivity(1).single()
            assertEquals(item.id, latest.itemId)
            assertNotEquals(0L, latest.at)
        }

    @Test
    fun aStatusCanBeSetOnItsOwn() =
        runTest {
            val library = library()
            val item = library.saved(heat.copy(notes = "n"))
            val moved = (library.setStatus(item.id, Status.WATCHING) as SaveResult.Saved).item
            assertEquals(item.draft.copy(status = Status.WATCHING), moved.draft)
            assertEquals(ActivityKind.STARTED, library.recentActivity(1).single().kind)
            assertEquals(SaveResult.Missing, library.setStatus("nobody", Status.WATCHED))
        }

    @Test
    fun aDeletedTitleKeepsItsHistoryForTheUndo() =
        runTest {
            val library = library()
            val item = library.saved(heat)
            val gone = library.delete(item.id)!!
            assertNull(library.item(item.id))
            assertEquals(SaveResult.Saved(item), library.restore(gone))
            assertEquals(listOf(ActivityKind.ADDED), library.log())
        }

    @Test
    fun manyAtOnceAreAllSaved() =
        runTest {
            val library = LocalLibrary(BundledSQLiteDriver(), File(dir.root, "t.db").path, io = Dispatchers.IO)
            (1..50).map { async(Dispatchers.Default) { library.add(heat.copy(title = "Film $it")) } }.awaitAll()
            assertEquals(50, library.shelf(shelf, 100).total)
        }
}
