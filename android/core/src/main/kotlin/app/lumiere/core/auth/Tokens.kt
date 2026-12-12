package app.lumiere.core.auth

/**
 * A signed-in session: the short-lived [access] token sent on every call, and the [refresh] token that renews it.
 * [server] is the API address that issued them; they are never sent anywhere else.
 */
data class Tokens(
    val access: String,
    val refresh: String,
    val server: String,
)

/** Where the session is kept between launches. The phone seals both under a Keystore key. */
interface TokenStore {
    suspend fun read(): Tokens?

    /** Saves [tokens]; null forgets them. */
    suspend fun write(tokens: Tokens?)

    /** The last account the server described, as its JSON, for showing while offline. */
    suspend fun readProfile(): String?

    suspend fun writeProfile(json: String?)
}
