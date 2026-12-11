package app.lumiere.core.social

import app.lumiere.core.model.MediaType

/** Another person as the server shows them: never an email. */
data class Person(
    val id: String,
    val handle: String?,
    val name: String?,
    val image: String?,
) {
    /** What to call them: their name, else @handle. */
    val label: String get() = name ?: handle?.let { "@$it" } ?: "Someone"
}

/** How someone searched for stands to you; it decides what you can do with them. */
enum class Relationship(
    val wire: String,
) {
    None("none"),
    Friends("friends"),

    /** They asked you. */
    Incoming("incoming"),

    /** You asked them. */
    Outgoing("outgoing"),
    Self("self"),
}

data class Found(
    val person: Person,
    val relationship: Relationship,
)

data class Friend(
    val person: Person,
    val friendshipId: String,
    val since: Long?,
    val unread: Int,
)

data class FriendRequest(
    val id: String,
    val person: Person,
    val createdAt: Long?,
)

/** Friends (unread first), requests to you and requests from you. */
data class Overview(
    val friends: List<Friend>,
    val incoming: List<FriendRequest>,
    val outgoing: List<FriendRequest>,
)

/** A title sent in a message. */
data class Attachment(
    val title: String,
    val mediaType: MediaType,
    val year: Int?,
    val coverUrl: String?,
)

/** [createdAt] and [readAt] are epoch milliseconds. */
data class Message(
    val id: String,
    val from: String,
    val to: String,
    val body: String?,
    val attachment: Attachment?,
    val readAt: Long?,
    val createdAt: Long,
)

data class Conversation(
    val person: Person,
    val last: Message?,
    val unread: Int,
)

/** A page of a conversation, oldest first; [hasMore] says there is older history. */
data class Thread(
    val messages: List<Message>,
    val hasMore: Boolean,
)
