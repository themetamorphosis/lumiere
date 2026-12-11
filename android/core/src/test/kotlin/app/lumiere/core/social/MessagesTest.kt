package app.lumiere.core.social

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun msg(
    id: String,
    at: Long,
    from: String = "u2",
    read: Long? = null,
    body: String? = id,
) = Message(id, from, if (from == "me") "u2" else "me", body, null, read, at)

class MessagesTest {
    @Test
    fun messagesStayOldestFirstWhateverOrderTheyArriveIn() {
        val thread = Messages()
        thread.merge(listOf(msg("m3", 30), msg("m1", 10)))
        thread.merge(listOf(msg("m2", 20)))
        assertEquals(listOf("m1", "m2", "m3"), thread.all.map { it.id })
        assertEquals("m3", thread.newest?.id)
        assertEquals("m1", thread.oldest?.id)
    }

    @Test
    fun messagesAtTheSameInstantKeepAStableOrderByTheirId() {
        val thread = Messages()
        thread.merge(listOf(msg("b", 10), msg("a", 10)))
        assertEquals(listOf("a", "b"), thread.all.map { it.id })
    }

    @Test
    fun aMessageSeenAgainIsNotDuplicatedAndTheNewerCopyWins() {
        val thread = Messages()
        thread.merge(listOf(msg("m1", 10)))
        thread.merge(listOf(msg("m1", 10, read = 99)))
        assertEquals(1, thread.all.size)
        assertEquals(99L, thread.all.single().readAt)
    }

    @Test
    fun anEmptyThreadHasNeitherEnd() {
        val thread = Messages()
        assertNull(thread.newest)
        assertNull(thread.oldest)
        assertFalse(thread.hasUnread("u2"))
    }

    @Test
    fun onlyTheirUnreadMessagesNeedMarking() {
        val thread = Messages()
        thread.merge(listOf(msg("m1", 10, from = "me"), msg("m2", 20, read = 25)))
        assertFalse(thread.hasUnread("u2"))
        thread.merge(listOf(msg("m3", 30)))
        assertTrue(thread.hasUnread("u2"))
    }

    @Test
    fun markingReadStampsTheirMessagesAndLeavesMine() {
        val thread = Messages()
        thread.merge(listOf(msg("m1", 10, from = "me"), msg("m2", 20), msg("m3", 30, read = 5)))
        thread.markRead("u2", 100)
        assertEquals(listOf(null, 100L, 5L), thread.all.map { it.readAt })
    }
}
