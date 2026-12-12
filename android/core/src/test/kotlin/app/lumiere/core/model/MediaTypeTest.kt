package app.lumiere.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaTypeTest {
    @Test
    fun wireNamesAreTheServersOwn() {
        assertEquals(listOf("movie", "tv", "anime"), MediaType.entries.map { it.wire })
    }

    @Test
    fun readsEachWireName() {
        MediaType.entries.forEach { assertEquals(it, MediaType.fromWire(it.wire)) }
    }

    @Test
    fun refusesAnUnknownName() {
        assertNull(MediaType.fromWire("book"))
    }
}
