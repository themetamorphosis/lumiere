package app.lumiere.core.admin

import app.lumiere.core.api.ApiResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListingTest {
    private val all = (1..60).toList()
    private val offsets = mutableListOf<Int>()

    private val fetch: suspend (Int) -> ApiResult<Paged<Int>> = { offset ->
        offsets += offset
        ApiResult.Ok(Paged(all.drop(offset).take(25), all.size, offset + 25 < all.size))
    }

    @Test
    fun aFreshListIsNotLoadedYet() {
        val start = ListState<Int>()
        assertFalse(start.loaded)
        assertTrue(start.items.isEmpty())
        assertNull(start.said)
    }

    @Test
    fun reloadingReadsTheFirstPage() =
        runTest {
            val state = ListState<Int>().reload(fetch)
            assertEquals((1..25).toList(), state.items)
            assertEquals(60, state.total)
            assertTrue(state.more)
            assertTrue(state.loaded)
            assertEquals(listOf(0), offsets)
        }

    @Test
    fun moreAppendsFromWhereTheListEnds() =
        runTest {
            val state = ListState<Int>().reload(fetch).next(fetch).next(fetch)
            assertEquals(all, state.items)
            assertFalse(state.more)
            assertEquals(listOf(0, 25, 50), offsets)
        }

    @Test
    fun moreWithNothingMoreDoesNotAsk() =
        runTest {
            val done = ListState(listOf(1), 1, more = false, loaded = true)
            assertEquals(done, done.next(fetch))
            assertTrue(offsets.isEmpty())
        }

    @Test
    fun aFailureKeepsWhatWasShownAndSaysWhy() =
        runTest {
            val shown = ListState<Int>().reload(fetch)
            val failing: suspend (Int) -> ApiResult<Paged<Int>> = { ApiResult.Failure(500, "Down") }
            val after = shown.reload(failing)
            assertEquals(shown.items, after.items)
            assertEquals("Down", after.said)
            assertEquals("Down", shown.next(failing).said)
            assertNull(after.reload(fetch).said)
            assertNull(shown.next(fetch).said)
        }

    @Test
    fun aFirstReadThatFailsIsStillLoadedSoTheScreenCanSayWhy() =
        runTest {
            val state = ListState<Int>().reload { ApiResult.Offline }
            assertTrue(state.loaded)
            assertTrue(state.items.isEmpty())
            assertEquals(ApiResult.Offline.message, state.said)
        }
}
