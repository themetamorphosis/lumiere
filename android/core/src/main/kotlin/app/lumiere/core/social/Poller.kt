package app.lumiere.core.social

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

private const val EVERY_MS = 15_000L
private const val IDLE_MS = 30 * 60_000L

/**
 * The checking rule: look every 15 seconds, but only while [poll] runs (the app
 * is in front), and pause once 30 minutes pass with no [touch] until the next.
 * Cancel [poll] when the app goes to the background.
 */
class Poller(
    private val every: Long = EVERY_MS,
    private val now: () -> Long,
) {
    private data class Touched(
        val count: Int,
        val at: Long,
    )

    private val touched = MutableStateFlow(Touched(0, 0))

    /** A poller of its own with the same clock and gap, for one chat. */
    fun another() = Poller(every, now)

    /** Someone used the app. */
    fun touch() = touched.update { Touched(it.count + 1, now()) }

    /** Runs [tick] now and then every 15 seconds, for as long as it is not cancelled. Coming to the front counts as a touch. */
    suspend fun poll(tick: suspend () -> Unit) {
        touch()
        while (true) {
            val last = touched.value
            if (now() - last.at >= IDLE_MS) {
                touched.first { it != last }
            } else {
                tick()
                delay(every)
            }
        }
    }
}
