package app.lumiere.core.media

import app.lumiere.core.model.MediaType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogueTest {
    private val full = Metadata("c", "b", listOf("Drama"), "d", 90)

    @Test
    fun metadataIsCompleteWithEverythingButTheBackdrop() {
        assertTrue(full.copy(backdropUrl = null).complete)
        assertFalse(full.copy(coverUrl = null).complete)
        assertFalse(full.copy(genres = emptyList()).complete)
        assertFalse(full.copy(description = null).complete)
        assertFalse(full.copy(runtime = null).complete)
    }

    @Test
    fun blanksAreFilledAndNothingElseIsTouched() {
        assertEquals(full, Metadata().filledBy(full))
        assertEquals(full, full.filledBy(Metadata("x", "y", listOf("z"), "w", 1)))
    }

    @Test
    fun aSourceAnswersNothingUnlessItSaysItCan() =
        runBlocking {
            val mute = object : MetadataSource() {}
            assertNull(mute.list(ListRequest.Popular(MediaType.MOVIE)))
            assertNull(mute.details(1, MediaType.MOVIE))
            assertNull(mute.metadata(Wanted("a", MediaType.MOVIE, null, null)))
        }
}
