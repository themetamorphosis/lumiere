package app.lumiere.core.social

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

private const val EVERY = 15_000L
private const val IDLE = 30 * 60_000L

@OptIn(ExperimentalCoroutinesApi::class)
class PollerTest {
    private fun TestScope.poller() = Poller(now = { currentTime })

    @Test
    fun itChecksAtOnceAndThenEveryFifteenSeconds() =
        runTest {
            val ticks = mutableListOf<Long>()
            val job = launch { poller().poll { ticks += currentTime } }
            runCurrent()
            advanceTimeBy(EVERY * 3)
            runCurrent()
            assertEquals(listOf(0L, EVERY, EVERY * 2, EVERY * 3), ticks)
            job.cancel()
        }

    @Test
    fun goingToTheBackgroundStopsTheChecks() =
        runTest {
            var ticks = 0
            val job = launch { poller().poll { ticks++ } }
            advanceTimeBy(EVERY + 1)
            val seen = ticks
            job.cancel()
            advanceTimeBy(EVERY * 10)
            assertEquals(seen, ticks)
        }

    @Test
    fun itPausesAfterThirtyMinutesWithoutTouchAndWakesOnTheNext() =
        runTest {
            var ticks = 0
            val poller = poller()
            val job = launch { poller.poll { ticks++ } }
            advanceTimeBy(IDLE + EVERY * 4)
            val atPause = ticks
            assertEquals(IDLE / EVERY, atPause.toLong())
            advanceTimeBy(EVERY * 20)
            assertEquals(atPause, ticks)
            poller.touch()
            runCurrent()
            assertEquals(atPause + 1, ticks)
            advanceTimeBy(EVERY + 1)
            assertEquals(atPause + 2, ticks)
            job.cancel()
        }

    @Test
    fun touchingKeepsItFromPausing() =
        runTest {
            var ticks = 0
            val poller = poller()
            val job = launch { poller.poll { ticks++ } }
            repeat(6) {
                advanceTimeBy(IDLE / 2)
                poller.touch()
            }
            val before = ticks
            advanceTimeBy(EVERY * 2 - 1)
            assertEquals(before + 2, ticks)
            job.cancel()
        }

    @Test
    fun comingBackToTheFrontStartsTheCountAgain() =
        runTest {
            var ticks = 0
            val poller = poller()
            val first = launch { poller.poll { ticks++ } }
            advanceTimeBy(IDLE + EVERY * 2)
            first.cancel()
            val paused = ticks
            val second = launch { poller.poll { ticks++ } }
            runCurrent()
            assertEquals(paused + 1, ticks)
            second.cancel()
        }

    @Test
    fun theGapCanBeChosenAndASecondPollerKeepsIt() =
        runTest {
            val ticks = mutableListOf<Long>()
            val second = Poller(now = { currentTime }, every = 1_000).another()
            val job = launch { second.poll { ticks += currentTime } }
            advanceTimeBy(2_500)
            assertEquals(listOf(0L, 1_000L, 2_000L), ticks)
            job.cancel()
        }
}
