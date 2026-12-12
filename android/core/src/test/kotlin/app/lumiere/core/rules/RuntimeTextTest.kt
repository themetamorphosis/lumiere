package app.lumiere.core.rules

import org.junit.Assert.assertEquals
import org.junit.Test

class RuntimeTextTest {
    @Test
    fun minutesReadAsHoursAndMinutes() {
        assertEquals("45m", runtimeText(45))
        assertEquals("2h", runtimeText(120))
        assertEquals("2h 46m", runtimeText(166))
    }
}
