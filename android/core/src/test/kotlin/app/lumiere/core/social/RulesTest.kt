package app.lumiere.core.social

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.library.SaveResult
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RulesTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun eachRelationshipOffersOnlyWhatIsAllowed() {
        assertEquals(listOf(PersonAction.Add), Relationship.None.actions)
        assertEquals(listOf(PersonAction.Message, PersonAction.Remove), Relationship.Friends.actions)
        assertEquals(listOf(PersonAction.Accept, PersonAction.Decline), Relationship.Incoming.actions)
        assertEquals(listOf(PersonAction.Cancel), Relationship.Outgoing.actions)
        assertEquals(emptyList<PersonAction>(), Relationship.Self.actions)
    }

    @Test
    fun aHandleIsSearchedFromTwoCharactersWithoutTheAt() {
        assertEquals("gr", searchTerm(" @Gr "))
        assertEquals(null, searchTerm("@g"))
        assertEquals(null, searchTerm("   "))
        assertEquals("a".repeat(31), searchTerm("a".repeat(31)))
        assertEquals(null, searchTerm("a".repeat(32)))
    }

    @Test
    fun aSentTitleCanBeKeptOnOneTap() {
        val sent = Attachment("Dune", MediaType.MOVIE, 2021, "https://image.tmdb.org/d.jpg")
        assertEquals(
            ItemDraft("Dune", MediaType.MOVIE, Status.WISHLIST, year = 2021, coverUrl = "https://image.tmdb.org/d.jpg"),
            sent.draft(),
        )
    }

    @Test
    fun aLibraryTitleBecomesAnAttachment() =
        runTest {
            val library = LocalLibrary(BundledSQLiteDriver(), File(dir.root, "t.db").path)
            val item =
                (
                    library.add(
                        ItemDraft("Heat", MediaType.MOVIE, Status.WATCHED, year = 1995, coverUrl = "c"),
                    ) as SaveResult.Saved
                ).item
            assertEquals(Attachment("Heat", MediaType.MOVIE, 1995, "c"), item.attachment())
        }

    @Test
    fun thePickerSearchesEveryShelfAndPutsTheNewestFirst() =
        runTest {
            var clock = 1L
            val library = LocalLibrary(BundledSQLiteDriver(), File(dir.root, "p.db").path, now = { clock++ })
            library.add(ItemDraft("Heat", MediaType.MOVIE, Status.WATCHED))
            library.add(ItemDraft("Heated Rivalry", MediaType.TV, Status.WISHLIST))
            library.add(ItemDraft("Heat Vision", MediaType.ANIME, Status.WATCHING))
            library.add(ItemDraft("Dune", MediaType.MOVIE, Status.WATCHED))
            assertEquals(listOf("Heat Vision", "Heated Rivalry", "Heat"), library.picks("heat", 10).map { it.title })
            assertEquals(listOf("Heat Vision", "Heated Rivalry"), library.picks("heat", 2).map { it.title })
            assertEquals(listOf("Dune", "Heat Vision", "Heated Rivalry", "Heat"), library.picks("", 10).map { it.title })
            assertTrue(library.picks("nothing", 10).isEmpty())
        }

    @Test
    fun aMessageIsMineWhenIWroteIt() {
        val message = Message("m", "me", "u2", "hi", null, null, 1)
        assertTrue(message.isFrom("me"))
        assertFalse(message.isFrom("u2"))
    }

    @Test
    fun aChatRowShowsTheTextOrTheTitleSent() {
        val dune = Attachment("Dune", MediaType.MOVIE, null, null)
        assertEquals("hi", Message("m", "u2", "me", "hi", dune, null, 1).preview())
        assertEquals("Sent Dune", Message("m", "u2", "me", null, dune, null, 1).preview())
        assertEquals("", Message("m", "u2", "me", null, null, null, 1).preview())
    }
}
