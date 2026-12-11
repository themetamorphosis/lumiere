package app.lumiere.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppModeTest {
    @Test
    fun readsWhatWasStoredAndNothingElse() {
        assertEquals(AppMode.Local, AppMode.of("local"))
        assertEquals(AppMode.Account, AppMode.of("account"))
        // Not chosen yet, or written by a version this one does not know: ask again.
        assertNull(AppMode.of(null))
        assertNull(AppMode.of("cloud"))
        AppMode.entries.forEach { assertEquals(it, AppMode.of(it.stored)) }
    }
}
