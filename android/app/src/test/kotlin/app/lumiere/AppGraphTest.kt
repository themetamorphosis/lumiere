package app.lumiere

import app.lumiere.core.library.LibraryQuery
import app.lumiere.core.library.SaveResult
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppGraphTest {
    /** The real SQLite, in the app's own database folder. */
    @Test
    fun titlesAreKeptInADatabaseOnThePhone() =
        runBlocking {
            val library = testGraph().library
            assertTrue(library.add(ItemDraft("Heat", MediaType.MOVIE, Status.WATCHED)) is SaveResult.Saved)
            assertEquals(1, library.shelf(LibraryQuery(MediaType.MOVIE, Status.WATCHED), 10).total)
        }
}
