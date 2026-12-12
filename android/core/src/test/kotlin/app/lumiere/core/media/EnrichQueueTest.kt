package app.lumiere.core.media

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.lumiere.core.library.LocalLibrary
import app.lumiere.core.library.SaveResult
import app.lumiere.core.model.Item
import app.lumiere.core.model.ItemDraft
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The queue over the real database, real files and a catalogue on this machine. */
class EnrichQueueTest {
    @get:Rule
    val web = FakeWeb()

    @get:Rule
    val dir = TemporaryFolder()

    private var answer: (Wanted) -> Fetched<Metadata>? = { Fetched.Ok(found()) }
    private val asked = mutableListOf<String>()

    private val library by lazy { LocalLibrary(BundledSQLiteDriver(), File(dir.root, "t.db").path) }
    private val posters by lazy { PosterStore(File(dir.root, "posters"), OkHttpClient()) }
    private val queue by lazy {
        val source =
            object : MetadataSource() {
                override suspend fun metadata(wanted: Wanted) = answer(wanted).also { asked += wanted.title }
            }
        EnrichQueue(library, source, posters)
    }

    private fun found() = Metadata("${web.base}/p.jpg", "${web.base}/b.png", listOf("Crime"), "Cops.", 170)

    private fun failing(problem: Problem) {
        answer = { Fetched.Failed(problem) }
    }

    private val heat = ItemDraft("Heat", MediaType.MOVIE, Status.WATCHED, year = 1995)

    private fun add(draft: ItemDraft = heat): Item = runBlocking { (library.add(draft) as SaveResult.Saved).item }

    private fun read(item: Item) = runBlocking { library.item(item.id)!! }

    private fun drain() = runBlocking { queue.drain() }

    private fun pictures() {
        web.bytes("/p.jpg", JPEG)
        web.bytes("/b.png", PNG)
    }

    @Test
    fun aTitleAddedOfflineGetsEverythingOnceTheNetworkIsBack() {
        pictures()
        val item = add()
        failing(Problem.OFFLINE)
        assertFalse(drain())
        assertTrue(read(item).needsEnrich)

        answer = { Fetched.Ok(found()) }
        val before = library.changes.value
        assertTrue(drain())
        val filled = read(item)
        assertEquals(listOf("Crime"), filled.draft.genres)
        assertEquals("Cops.", filled.draft.description)
        assertEquals(170, filled.draft.runtime)
        assertEquals("${web.base}/p.jpg", filled.draft.coverUrl)
        assertNotNull(posters.file(filled.poster!!))
        assertNotNull(posters.file(filled.backdrop!!))
        assertFalse(filled.needsEnrich)
        // Filling in is not an edit: the shelf keeps its order.
        assertEquals(item.updatedAt, filled.updatedAt)
        assertTrue(library.changes.value > before)

        asked.clear()
        assertTrue(drain())
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun onlyTheBlanksAreFilled() {
        pictures()
        web.bytes("/mine.jpg", JPEG + 9)
        val mine =
            add(heat.copy(genres = listOf("Noir"), description = "Mine.", runtime = 1, coverUrl = "${web.base}/mine.jpg"))
        // Nothing is missing, so nothing is asked; only the cover is brought to the phone.
        assertTrue(drain())
        assertEquals(emptyList<String>(), asked)
        assertEquals(mine.draft, read(mine).draft)
        assertNotNull(read(mine).poster)

        val partly = add(heat.copy(title = "Ronin", genres = listOf("Noir"), runtime = 1))
        drain()
        assertEquals(listOf("Noir"), read(partly).draft.genres)
        assertEquals(1, read(partly).draft.runtime)
        assertEquals("Cops.", read(partly).draft.description)
    }

    @Test
    fun aVeryLongDescriptionIsCutToWhatCanBeSaved() {
        answer = { Fetched.Ok(Metadata(description = "a".repeat(2_500))) }
        val item = add()
        drain()
        assertEquals(2_000, read(item).draft.description!!.length)
    }

    @Test
    fun aCoverChangedWhileItsPictureWasOnTheWayIsNotGivenTheOldPicture() {
        pictures()
        val item = add()
        answer = {
            runBlocking { library.update(item.id, item.draft.copy(coverUrl = "${web.base}/mine.jpg")) }
            Fetched.Ok(found())
        }
        drain()
        assertNull(read(item).poster)
        assertEquals("${web.base}/mine.jpg", read(item).draft.coverUrl)
    }

    @Test
    fun aSourceThatCannotSayCountsAsNone() {
        answer = { null }
        val item = add()
        assertTrue(drain())
        assertTrue(read(item).needsEnrich)
    }

    @Test
    fun aTitleNobodyKnowsIsNotAskedAboutAgain() {
        answer = { Fetched.Ok(Metadata()) }
        val item = add()
        assertTrue(drain())
        assertTrue(drain())
        assertEquals(listOf("Heat"), asked)
        assertFalse(read(item).needsEnrich)
    }

    @Test
    fun itGivesUpOnATitleAfterFiveFailures() {
        add()
        failing(Problem.UNAVAILABLE)
        repeat(5) { assertFalse(drain()) }
        assertTrue(drain())
        assertEquals(5, asked.size)
    }

    @Test
    fun anAnswerThatWillNeverBeBetterCountsButNeedNotBeRushed() {
        add()
        listOf(Problem.NOT_FOUND, Problem.MALFORMED).forEach {
            failing(it)
            assertTrue(drain())
        }
        assertEquals(2, asked.size)
    }

    @Test
    fun beingOfflineOrToldToWaitLeavesTheRestForLaterAndCountsAgainstNobody() {
        add()
        add(heat.copy(title = "Ronin"))
        listOf(Problem.OFFLINE, Problem.BUSY).forEach {
            failing(it)
            asked.clear()
            repeat(6) { assertFalse(drain()) }
            assertEquals(6, asked.size)
        }
    }

    @Test
    fun oneCatalogueBeingDownDoesNotHoldUpTheOthers() {
        pictures()
        val anime = add(heat.copy(title = "Frieren", mediaType = MediaType.ANIME))
        val second = add(heat.copy(title = "Mononoke", mediaType = MediaType.ANIME))
        val film = add()
        answer = { if (it.mediaType == MediaType.ANIME) Fetched.Failed(Problem.OFFLINE) else Fetched.Ok(found()) }
        assertFalse(drain())
        assertNotNull(read(film).poster)
        assertTrue(read(anime).needsEnrich)
        assertTrue(read(second).needsEnrich)
        // The second anime would only have waited as long as the first.
        assertEquals(listOf("Frieren", "Heat"), asked)
    }

    @Test
    fun withNoSourceOrABadKeyATypedCoverStillComesToThePhone() {
        pictures()
        val covered = add(heat.copy(coverUrl = "${web.base}/p.jpg"))
        val bare = add(heat.copy(title = "Ronin"))
        failing(Problem.NO_SOURCE)
        assertTrue(drain())
        assertNotNull(read(covered).poster)
        assertNull(read(bare).poster)
        // Still wanted, for when there is a key.
        assertTrue(read(bare).needsEnrich)
        assertTrue(read(covered).needsEnrich)
        failing(Problem.BAD_KEY)
        assertTrue(drain())
        answer = { Fetched.Ok(found()) }
        drain()
        assertFalse(read(bare).needsEnrich)
    }

    @Test
    fun aPosterThatFailsIsTriedAgainButNotForEver() {
        web.status("/p.jpg", 500)
        web.status("/b.png", 404)
        val item = add()
        assertFalse(drain())
        assertNull(read(item).poster)
        assertEquals(170, read(item).draft.runtime)
        web.status("/p.jpg", 404)
        repeat(4) { drain() }
        asked.clear()
        web.asked.clear()
        assertTrue(drain())
        assertEquals(0, web.asked.size)
    }

    @Test
    fun aCoverThatIsNotAPictureIsNotRushed() {
        web.bytes("/p.jpg", "<html>".toByteArray())
        val item = add()
        assertTrue(drain())
        assertNull(read(item).poster)
    }

    @Test
    fun tidyingASoundLibraryChangesNothing() {
        pictures()
        val item = add()
        drain()
        val before = library.changes.value
        runBlocking { queue.tidy() }
        assertEquals(before, library.changes.value)
        assertNotNull(posters.file(read(item).poster!!))
    }

    @Test
    fun losingTheNetworkWhileDownloadingStopsTheRun() {
        web.stall("/p.jpg")
        val queueWithShortWait =
            EnrichQueue(
                library,
                object : MetadataSource() {
                    override suspend fun metadata(wanted: Wanted) = Fetched.Ok(found())
                },
                PosterStore(File(dir.root, "posters"), OkHttpClient.Builder().readTimeout(java.time.Duration.ofMillis(200)).build()),
            )
        val item = add()
        assertFalse(runBlocking { queueWithShortWait.drain() })
        assertNull(read(item).poster)
    }

    @Test
    fun aTitleRenamedOrDeletedWhileItWasBeingLookedUpIsLeftAlone() {
        pictures()
        val renamed = add()
        val deleted = add(heat.copy(title = "Ronin"))
        val moved = add(heat.copy(title = "Collateral"))
        answer = { wanted ->
            runBlocking {
                when (wanted.title) {
                    "Heat" -> library.update(renamed.id, heat.copy(title = "Heat 2"))
                    "Ronin" -> library.delete(deleted.id)
                    else -> library.update(moved.id, moved.draft.copy(year = 2004))
                }
            }
            Fetched.Ok(found())
        }
        drain()
        assertNull(read(renamed).draft.description)
        assertNull(read(moved).draft.description)
        assertNull(runBlocking { library.item(deleted.id) })
    }

    @Test
    fun aCatalogueTitleKeepsWhatWasFoundEvenIfRenamed() {
        pictures()
        val item = add(heat.copy(tmdbId = 949))
        answer = {
            runBlocking { library.update(item.id, item.draft.copy(title = "Heat (mine)")) }
            Fetched.Ok(found())
        }
        drain()
        assertEquals("Cops.", read(item).draft.description)
    }

    @Test
    fun changingTheCoverBringsTheNewOneAndUndoKeepsTheOldFile() {
        pictures()
        web.bytes("/new.jpg", JPEG + 7)
        val item = add()
        drain()
        val old = read(item).poster

        runBlocking {
            library.restore(library.delete(item.id)!!)
        }
        assertEquals(old, read(item).poster)

        runBlocking { library.update(item.id, read(item).draft.copy(notes = "n")) }
        assertEquals(old, read(item).poster)
        runBlocking { library.update(item.id, read(item).draft.copy(coverUrl = "${web.base}/new.jpg")) }
        assertNull(read(item).poster)
        assertTrue(drain())
        assertTrue(read(item).poster != old)
    }

    @Test
    fun tidyingThrowsOutStrayFilesAndRefetchesDamagedOnes() {
        pictures()
        val kept = add()
        val dropped = add(heat.copy(title = "Ronin", coverUrl = "${web.base}/other.jpg"))
        web.bytes("/other.jpg", JPEG + 5)
        drain()
        val stray = read(dropped).poster!!
        runBlocking { library.delete(dropped.id) }
        posters.file(read(kept).poster!!)!!.writeBytes(byteArrayOf(1))

        runBlocking { queue.tidy() }
        assertNull(posters.file(stray))
        assertNull(read(kept).poster)
        assertNotNull(read(kept).backdrop)
        drain()
        assertNotNull(read(kept).poster)

        posters.file(read(kept).backdrop!!)!!.delete()
        runBlocking { queue.tidy() }
        assertNull(read(kept).backdrop)
    }
}
