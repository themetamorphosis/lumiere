package app.lumiere.core.api

const val OFFLINE = "You're offline. Try again when you're connected."
const val NO_SERVER = "Add your server's address first."
const val SERVER_TROUBLE = "The server had a problem. Try again in a moment."
const val OTHER_SERVER = "You are signed in to a different server. Switch back to it, or sign out first."
const val SESSION_ENDED = "You were signed out. Sign in again to carry on."
const val SUSPENDED = "This account has been suspended."

/** The outcome of one call to a Lumière server. */
sealed interface ApiResult<out T> {
    data class Ok<T>(
        val value: T,
    ) : ApiResult<T>

    /** Any call that failed, with what to show the person. */
    sealed interface Problem : ApiResult<Nothing> {
        val message: String
    }

    /**
     * The server said no. [fields] names what is wrong with each field sent;
     * [retryAfter] is how many seconds to wait, when it said.
     */
    data class Failure(
        val status: Int,
        override val message: String,
        val fields: Map<String, String> = emptyMap(),
        val retryAfter: Int? = null,
    ) : Problem

    /** No answer came back. */
    data object Offline : Problem {
        override val message: String = OFFLINE
    }

    /** The session is over (it was revoked, or the account suspended), and has been forgotten. */
    data class SignedOut(
        override val message: String,
    ) : Problem
}
