package app.lumiere.core.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class RunTest {
    @Test
    fun boldMarksSplitTheText() {
        assertEquals(listOf(Run("Try ", false), Run("Dune", true), Run(" next.", false)), runsOf("Try **Dune** next."))
        assertEquals(listOf(Run("plain", false)), runsOf("plain"))
        assertEquals(emptyList<Run>(), runsOf(""))
        assertEquals(listOf(Run("A", true), Run("B", true)), runsOf("**A****B**"))
    }

    @Test
    fun aMarkStillOpenIsBoldFromWhereItBegan() {
        assertEquals(listOf(Run("Try ", false), Run("Du", true)), runsOf("Try **Du"))
    }
}
