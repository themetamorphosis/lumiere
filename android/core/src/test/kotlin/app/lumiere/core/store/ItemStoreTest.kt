package app.lumiere.core.store

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.LibraryQuery
import app.lumiere.core.library.SaveResult
import app.lumiere.core.library.Sort
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.Watch
import app.lumiere.core.rules.Field
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ItemStoreTest {
    @get:Rule
    val dir = TemporaryFolder()

    private var time = 1_000L
    private var ids = 0
    private val db by lazy { Db.open(BundledSQLiteDriver(), File(dir.root, "t.db").path) }
    private val store by lazy { ItemStore(db, now = { time++ }, newId = { "id-${++ids}" }) }

    @After
    fun close() = db.close()

    private fun movie(
        title: String,
        year: Int? = null,
        status: Status = Status.WATCHED,
    ) = ItemDraft(title, MediaType.MOVIE, status, year = year)

    private fun add(draft: ItemDraft): Item = (store.create(draft) as SaveResult.Saved).item

    private fun titles(query: LibraryQuery = LibraryQuery(MediaType.MOVIE, Status.WATCHED)) = store.list(query, 100).map { it.title }

    private val everything =
        ItemDraft(
            title = "Dune: Part Two",
            mediaType = MediaType.MOVIE,
            status = Status.WATCHED,
            favorite = true,
            genres = listOf("Science Fiction", "Adventure"),
            notes = "IMAX \"twice\"",
            description = "Sand.",
            year = 2024,
            endYear = 2025,
            tmdbId = 693134,
            runtime = 166,
            coverUrl = "https://image.tmdb.org/p.jpg",
        )

    @Test
    fun everyFieldIsSavedAndReadBack() {
        val saved = add(everything)
        assertEquals(Item("id-1", everything, needsEnrich = false, createdAt = 1_000, updatedAt = 1_000), saved)
        assertEquals(saved, store.get("id-1"))
        val running = ItemDraft("One Piece", MediaType.ANIME, Status.WATCHING, running = true)
        assertEquals(running, store.get(add(running).id)!!.draft)
        assertNull(store.get("nobody"))
    }

    @Test
    fun theDraftIsTidiedAndATitleWithBlanksWaitsForItsDetails() {
        val item = add(movie("  Arrival  ").copy(notes = " "))
        assertEquals("Arrival", item.title)
        assertNull(item.draft.notes)
        assertTrue(item.needsEnrich)
        assertTrue(store.get(item.id)!!.needsEnrich)
    }

    @Test
    fun aDraftWithProblemsIsNotSaved() {
        val result = store.create(movie("   ", year = 12))
        assertEquals(setOf(Field.TITLE, Field.YEAR), (result as SaveResult.Invalid).problems.keys)
        assertEquals(emptyList<String>(), titles())
    }

    @Test
    fun aCatalogueTitleCannotBeAddedTwice() {
        val first = add(everything)
        val again = store.create(everything.copy(title = "Dune 2", year = null, status = Status.WISHLIST))
        assertEquals(SaveResult.Duplicate(first), again)
        // The same number as a series is another title.
        add(everything.copy(mediaType = MediaType.TV))
    }

    @Test
    fun aTypedTitleIsTheSameWhateverItsCaseButNotItsYear() {
        val first = add(movie("Amélie", 2001))
        assertEquals(SaveResult.Duplicate(first), store.create(movie(" AMÉLIE ", 2001)))
        add(movie("Amélie", 1999))
        // Accents are part of the name.
        add(movie("Amelie", 2001))
        // A catalogue title of the same name is a different entry.
        add(movie("Amélie", 2001).copy(tmdbId = 194))
    }

    @Test
    fun twoTypedTitlesWithNoYearAreTheSame() {
        val first = add(movie("Heat"))
        assertEquals(SaveResult.Duplicate(first), store.create(movie("heat")))
        add(movie("Heat", 1995))
    }

    @Test
    fun anUpdateChangesWhatWasEditedAndMovesTheTimeOn() {
        val item = add(movie("Heat"))
        val edited = item.draft.copy(title = "Heat ", status = Status.WISHLIST, favorite = true, year = 1995, notes = "Again")
        val saved = (store.update(item.id, edited) as SaveResult.Saved).item
        assertEquals(edited.copy(title = "Heat"), saved.draft)
        assertEquals(item.createdAt, saved.createdAt)
        assertTrue(saved.updatedAt > item.updatedAt)
        assertEquals(saved, store.get(item.id))
    }

    @Test
    fun anUpdateNeverChangesTheKindOfTitleOrItsCatalogueId() {
        val item = add(everything)
        val saved = store.update(item.id, everything.copy(mediaType = MediaType.TV, tmdbId = null)) as SaveResult.Saved
        assertEquals(MediaType.MOVIE, saved.item.mediaType)
        assertEquals(693134L, saved.item.draft.tmdbId)
    }

    @Test
    fun filledInDetailsStopTheWaitAndRemovingThemDoesNotStartItAgain() {
        val item = add(movie("Heat"))
        val full = item.draft.copy(coverUrl = "u", genres = listOf("Crime"), runtime = 170, description = "d")
        assertFalse((store.update(item.id, full) as SaveResult.Saved).item.needsEnrich)
        assertFalse((store.update(item.id, full.copy(genres = emptyList())) as SaveResult.Saved).item.needsEnrich)
    }

    @Test
    fun anUpdateIsRefusedForTheSameReasonsAsAnAdd() {
        val heat = add(movie("Heat"))
        val ronin = add(movie("Ronin"))
        assertEquals(SaveResult.Duplicate(heat), store.update(ronin.id, movie("HEAT")))
        assertTrue(store.update(ronin.id, movie("")) is SaveResult.Invalid)
        assertEquals(SaveResult.Missing, store.update("nobody", movie("Ran")))
        assertEquals(ronin, store.get(ronin.id))
        // Its own name in another case is not a clash.
        assertTrue(store.update(ronin.id, movie("RONIN")) is SaveResult.Saved)
    }

    @Test
    fun theHeartIsToggled() {
        val item = add(movie("Heat"))
        val on = store.toggleFavorite(item.id)!!
        assertTrue(on.favorite)
        assertTrue(on.updatedAt > item.updatedAt)
        assertFalse(store.toggleFavorite(item.id)!!.favorite)
        assertNull(store.toggleFavorite("nobody"))
    }

    @Test
    fun aDeletedTitleCanBeBroughtBackExactly() {
        val item = add(everything)
        assertEquals(item, store.delete(item.id))
        assertNull(store.get(item.id))
        assertNull(store.delete(item.id))
        assertEquals(SaveResult.Saved(item), store.restore(item))
        assertEquals(item, store.get(item.id))
    }

    @Test
    fun undoIsRefusedWhenTheTitleWasAddedAgainMeanwhile() {
        val old = add(movie("Heat"))
        store.delete(old.id)
        val new = add(movie("Heat"))
        assertEquals(SaveResult.Duplicate(new), store.restore(old))
    }

    @Test
    fun aShelfHoldsOneKindWithOneStatus() {
        add(movie("Watched film"))
        add(movie("Wanted film", status = Status.WISHLIST))
        add(ItemDraft("Watched series", MediaType.TV, Status.WATCHED))
        assertEquals(listOf("Watched film"), titles())
        assertEquals(listOf("Wanted film"), titles(LibraryQuery(MediaType.MOVIE, Status.WISHLIST)))
        assertEquals(listOf("Watched series"), titles(LibraryQuery(MediaType.TV, Status.WATCHED)))
        assertEquals(1, store.count(LibraryQuery(MediaType.TV, Status.WATCHED)))
    }

    @Test
    fun aWatchedShelfThatTakesTheBegunPutsThemLastInEverySort() {
        val episodes = EpisodeStore(db)

        fun series(
            title: String,
            status: Status,
            year: Int,
            season: Int? = null,
        ) {
            val item = add(ItemDraft(title, MediaType.TV, status, year = year, runtime = year))
            if (season != null) episodes.put(item.id, Watch(season, 1, 1, 0))
        }
        series("Begun", Status.WATCHING, 2024, season = 1)
        series("Finished", Status.WATCHED, 2001)
        series("Opened", Status.WATCHING, 2023)
        series("Only a special", Status.WATCHING, 2022, season = 0)
        series("Wanted", Status.WISHLIST, 2021, season = 1)
        series("Also finished", Status.WATCHED, 2002, season = 1)
        val watched = LibraryQuery(MediaType.TV, Status.WATCHED, begun = true)
        assertEquals(listOf("Also finished", "Finished", "Begun"), titles(watched.copy(sort = Sort.TITLE)))
        for (sort in Sort.entries) assertEquals("Begun", titles(watched.copy(sort = sort)).last())
        assertEquals(3, store.count(watched))
        assertEquals(listOf("Also finished", "Finished"), titles(watched.copy(begun = false, sort = Sort.TITLE)))
    }

    @Test
    fun favouritesCanBeShownAlone() {
        add(movie("Plain"))
        add(movie("Loved").copy(favorite = true))
        val loved = LibraryQuery(MediaType.MOVIE, Status.WATCHED, favoritesOnly = true)
        assertEquals(listOf("Loved"), titles(loved))
        assertEquals(1, store.count(loved))
    }

    @Test
    fun withNoStatusBothLibraryShelvesAreReadAndNotTheWishlist() {
        add(movie("Seen").copy(favorite = true))
        add(movie("Halfway").copy(favorite = true, status = Status.WATCHING))
        add(movie("Someday").copy(favorite = true, status = Status.WISHLIST))
        val loved = LibraryQuery(MediaType.MOVIE, status = null, favoritesOnly = true, sort = Sort.TITLE)
        assertEquals(listOf("Halfway", "Seen"), titles(loved))
        assertEquals(2, store.count(loved))
    }

    @Test
    fun searchLooksAtTheTitleYearGenresAndNotes() {
        add(movie("Amélie", 2001).copy(genres = listOf("Romance"), notes = "Paris trip"))
        add(movie("100% Wolf", 2020))
        add(movie("Heat", 1995))

        fun found(words: String) = titles(LibraryQuery(MediaType.MOVIE, Status.WATCHED, search = words, sort = Sort.TITLE))
        assertEquals(listOf("Amélie"), found("amelie"))
        assertEquals(listOf("Amélie"), found(" ROMAN "))
        assertEquals(listOf("Amélie"), found("paris"))
        assertEquals(listOf("Heat"), found("1995"))
        // Typed characters are only ever text, not wildcards.
        assertEquals(listOf("100% Wolf"), found("%"))
        assertEquals(emptyList<String>(), found("_"))
        assertEquals(3, found("   ").size)
        assertEquals(1, store.count(LibraryQuery(MediaType.MOVIE, Status.WATCHED, search = "heat")))
    }

    @Test
    fun searchFollowsAnEdit() {
        val item = add(movie("Heat"))
        store.update(item.id, movie("Ronin"))
        assertEquals(emptyList<String>(), titles(LibraryQuery(MediaType.MOVIE, Status.WATCHED, search = "heat")))
        assertEquals(listOf("Ronin"), titles(LibraryQuery(MediaType.MOVIE, Status.WATCHED, search = "ronin")))
    }

    @Test
    fun eachSortOrdersTheShelf() {
        add(movie("beta", 1990).copy(runtime = 200))
        add(movie("Álpha", 2020))
        add(movie("gamma").copy(runtime = 90))

        fun by(sort: Sort) = titles(LibraryQuery(MediaType.MOVIE, Status.WATCHED, sort = sort))
        assertEquals(listOf("gamma", "Álpha", "beta"), by(Sort.RECENT))
        assertEquals(listOf("Álpha", "beta", "gamma"), by(Sort.TITLE))
        // Newest and longest first; unknown ones last.
        assertEquals(listOf("Álpha", "beta", "gamma"), by(Sort.YEAR))
        assertEquals(listOf("beta", "gamma", "Álpha"), by(Sort.RUNTIME))
        assertEquals(listOf("Recently updated", "Title", "Year", "Runtime"), Sort.entries.map { it.label })
    }

    @Test
    fun aBigLibraryIsReadAPageAtATime() {
        db.transaction { repeat(5_000) { add(movie("Film %04d".format(it))) } }
        val shelf = LibraryQuery(MediaType.MOVIE, Status.WATCHED, sort = Sort.TITLE)
        assertEquals(5_000, store.count(shelf))
        assertEquals((0 until 60).map { "Film %04d".format(it) }, store.list(shelf, 60).map { it.title })
        assertEquals((4_980 until 5_000).map { "Film %04d".format(it) }, store.list(shelf, 60, 4_980).map { it.title })
        assertEquals(10, store.count(shelf.copy(search = "film 123")))
    }
}
