package app.lumiere.core.library

import org.junit.Assert.assertEquals
import org.junit.Test

class HoldMenuTest {
    // Three rows of 50, from (100, 200) to (300, 350), under a tab from y 150 to 190.
    private val rows = MenuRows(left = 100f, top = 200f, width = 200f, height = 50f, count = 3)

    @Test
    fun findsTheRowUnderTheFinger() {
        assertEquals(0, rows.at(100f, 200f))
        assertEquals(1, rows.at(299f, 251f))
        assertEquals(2, rows.at(150f, 349f))
    }

    @Test
    fun outsideTheRowsIsNoRow() {
        assertEquals(null, rows.at(99f, 210f))
        assertEquals(null, rows.at(300f, 210f))
        assertEquals(null, rows.at(150f, 199f))
        assertEquals(null, rows.at(150f, 350f))
    }

    @Test
    fun liftingOnARowPicksIt() {
        assertEquals(Release.Pick(1), release(row = 1, onTab = false, strayed = true))
    }

    @Test
    fun liftingWithoutHavingLeftTheTabKeepsTheMenuOpen() {
        assertEquals(Release.Keep, release(row = null, onTab = true, strayed = false))
    }

    @Test
    fun liftingAnywhereElseClosesIt() {
        assertEquals(Release.Close, release(row = null, onTab = false, strayed = true))
        // Back on the tab after sliding about means "never mind".
        assertEquals(Release.Close, release(row = null, onTab = true, strayed = true))
        assertEquals(Release.Close, release(row = null, onTab = false, strayed = false))
    }
}
