package app.lumiere.core.media

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

internal val JPEG = byteArrayOf(-1, -40, -1, -32, 1, 2, 3)
internal val PNG = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 4)
private val WEBP = "RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray()

class PosterStoreTest {
    @get:Rule
    val web = FakeWeb()

    @get:Rule
    val dir = TemporaryFolder()

    private fun store(maxBytes: Long = 100) = PosterStore(File(dir.root, "posters"), OkHttpClient(), maxBytes)

    private fun PosterStore.get(path: String) = runBlocking { fetch("${web.base}$path") }

    @Test
    fun aPictureIsSavedAndStillThereAfterARestart() {
        web.bytes("/a.jpg", JPEG)
        val name = store().get("/a.jpg").value()
        assertArrayEquals(JPEG, store().file(name)!!.readBytes())
        assertEquals(true, store().intact(name))
    }

    @Test
    fun everyKindOfPictureIsTaken() {
        web.bytes("/a", JPEG)
        web.bytes("/b", PNG)
        web.bytes("/c", WEBP)
        val store = store()
        assertEquals(3, listOf("/a", "/b", "/c").map { store.get(it).value() }.distinct().size)
    }

    @Test
    fun aPictureAlreadyHereIsNotFetchedAgain() {
        web.bytes("/a", JPEG)
        val store = store()
        val name = store.get("/a").value()
        assertEquals(name, store.get("/a").value())
        assertEquals(name, store.saved("${web.base}/a"))
        assertNull(store.saved("${web.base}/other"))
        assertEquals(1, web.asked.size)
    }

    @Test
    fun aDamagedFileIsFetchedAgain() {
        web.bytes("/a", JPEG)
        val store = store()
        val name = store.get("/a").value()
        store.file(name)!!.writeBytes(JPEG.copyOf(3))
        assertEquals(false, store.intact(name))
        assertEquals(name, store.get("/a").value())
        assertEquals(true, store.intact(name))
        assertEquals(2, web.asked.size)
    }

    @Test
    fun whatIsNotAPictureOrIsTooBigIsRefused() {
        web.bytes("/page", "<html>".toByteArray())
        web.bytes("/riff", "RIFF\u0000\u0000\u0000\u0000WAVEfmt ".toByteArray())
        web.bytes("/short", "RIFF".toByteArray())
        web.bytes("/huge", JPEG + ByteArray(200))
        val store = store()
        listOf("/page", "/riff", "/short", "/huge").forEach { assertEquals(Problem.MALFORMED, store.get(it).problem()) }
        assertEquals(emptyList<String>(), File(dir.root, "posters").list().orEmpty().toList())
    }

    @Test
    fun failuresAreNamed() {
        web.status("/gone", 404)
        web.stall("/slow")
        val store = PosterStore(File(dir.root, "posters"), OkHttpClient.Builder().readTimeout(java.time.Duration.ofMillis(200)).build())
        assertEquals(Problem.NOT_FOUND, store.get("/gone").problem())
        assertEquals(Problem.OFFLINE, store.get("/slow").problem())
        assertEquals(Problem.NOT_FOUND, runBlocking { store.fetch("not an address") }.problem())
    }

    @Test
    fun sweepingKeepsOnlyWhatIsStillWanted() {
        web.bytes("/a", JPEG)
        web.bytes("/b", PNG)
        val store = store()
        val a = store.get("/a").value()
        val b = store.get("/b").value()
        assertNotEquals(a, b)
        store.sweep(setOf(a))
        assertEquals(listOf(a), File(dir.root, "posters").list()!!.toList())
        assertNull(store.file(b))
        assertEquals(false, store.intact(b))
    }

    @Test
    fun anEmptyStoreHasNothingToSweepOrFind() {
        val store = store()
        store.sweep(emptySet())
        assertNull(store.saved("x"))
        assertNull(store.file("x"))
    }
}
