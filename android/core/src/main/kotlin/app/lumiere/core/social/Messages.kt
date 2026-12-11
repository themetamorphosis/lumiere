package app.lumiere.core.social

/** One conversation's messages, oldest first, however its pages arrive. */
class Messages {
    private var held = emptyList<Message>()

    val all: List<Message> get() = held
    val newest: Message? get() = held.lastOrNull()
    val oldest: Message? get() = held.firstOrNull()

    /** Adds [more]; one already held (by id) is replaced by the copy just heard. */
    fun merge(more: List<Message>) {
        val ids = more.map { it.id }.toSet()
        held = (held.filter { it.id !in ids } + more).sortedWith(compareBy({ it.createdAt }, { it.id }))
    }

    /** Whether [friend] has sent something not yet marked read. */
    fun hasUnread(friend: String): Boolean = held.any { it.isFrom(friend) && it.readAt == null }

    /** Stamps what [friend] sent as read at [at]; what you sent is theirs to read. */
    fun markRead(
        friend: String,
        at: Long,
    ) {
        held = held.map { if (it.isFrom(friend) && it.readAt == null) it.copy(readAt = at) else it }
    }
}
