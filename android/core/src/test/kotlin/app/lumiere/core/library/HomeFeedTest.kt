package app.lumiere.core.library

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HomeFeedTest {
    @get:Rule
    val dir = TemporaryFolder()

    private var time = 1_000L

    private fun library() = LocalLibrary(BundledSQLiteDriver(), File(dir.root, "t.db").path, now = { time++ })

    private suspend fun Library.save(
        title: String,
        status: Status,
        type: MediaType = MediaType.MOVIE,
    ) = add(ItemDraft(title, type, status))

    private suspend fun Library.titles(limit: Int = 8) = homeFeed(limit).let { it.status to it.items.map { item -> item.title } }

    @Test
    fun anEmptyLibraryHasNothingToShow() =
        runTest {
            assertEquals(null to emptyList<String>(), library().titles())
        }

    @Test
    fun whatIsBeingWatchedComesFirstOfEveryKindNewestFirst() =
        runTest {
            val library = library()
            library.save("Heat", Status.WATCHING)
            library.save("Dark", Status.WATCHING, MediaType.TV)
            library.save("Ronin", Status.WISHLIST)
            library.save("Frieren", Status.WATCHING, MediaType.ANIME)
            library.save("Ran", Status.WATCHED)
            assertEquals(Status.WATCHING to listOf("Frieren", "Dark", "Heat"), library.titles())
            assertEquals(Status.WATCHING to listOf("Frieren", "Dark"), library.titles(limit = 2))
        }

    @Test
    fun withNothingInProgressItOffersTheWishlistThenWhatWasWatched() =
        runTest {
            val library = library()
            library.save("Ran", Status.WATCHED)
            assertEquals(Status.WATCHED to listOf("Ran"), library.titles())
            library.save("Ronin", Status.WISHLIST)
            assertEquals(Status.WISHLIST to listOf("Ronin"), library.titles())
        }
}
