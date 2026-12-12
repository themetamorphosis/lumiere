package app.lumiere.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatusTest {
    @Test
    fun usesTheServersNamesAndThePeoplesWords() {
        assertEquals(Status.WATCHING, Status.fromWire("pending"))
        assertEquals(Status.WATCHED, Status.fromWire("watched"))
        assertEquals(Status.WISHLIST, Status.fromWire("wishlist"))
        assertNull(Status.fromWire("watching"))
        assertEquals(listOf("Watched", "Watching", "Wishlist"), Status.entries.map { it.label })
    }
}
