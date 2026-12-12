package app.lumiere.core.auth

import app.lumiere.core.api.Account
import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.LumiereApi
import app.lumiere.core.api.ProfileChange
import app.lumiere.core.api.accountOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Who is signed in, if anyone. The account the server last described is kept
 * sealed beside the session, so it shows at once on the next launch, even
 * offline.
 */
class AccountSession(
    private val api: LumiereApi,
    private val tokens: TokenStore,
) {
    private val current = MutableStateFlow<Account?>(null)

    /** The signed-in account, as last heard; null when signed out. */
    val account: StateFlow<Account?> = current.asStateFlow()

    /** Reads the account kept on the phone. */
    suspend fun restore() {
        current.value = tokens.readProfile()?.let { runCatching { accountOf(Json.parseToJsonElement(it)) }.getOrNull() }
    }

    suspend fun signedIn(): Boolean = tokens.read() != null

    /** Signs in, then reads the account; if that cannot be read, the sign-in does not count. */
    suspend fun signIn(
        email: String,
        password: String,
    ): ApiResult<Account> {
        val login = api.login(email, password)
        if (login !is ApiResult.Ok) return login as ApiResult.Problem
        val me = refresh()
        if (me !is ApiResult.Ok) api.logout()
        return me
    }

    suspend fun register(
        email: String,
        password: String,
        name: String,
    ): ApiResult<Account> = kept(api.register(email, password, name))

    /** Reads the account again. */
    suspend fun refresh(): ApiResult<Account> = kept(api.me())

    suspend fun saveProfile(change: ProfileChange): ApiResult<Account> = kept(api.updateMe(change))

    /** Replaces the avatar with a picture of type [mime]. */
    suspend fun uploadAvatar(
        bytes: ByteArray,
        mime: String,
    ): ApiResult<Account> {
        val uploaded = api.uploadAvatar(bytes, mime)
        if (uploaded !is ApiResult.Ok) return uploaded as ApiResult.Problem
        return ApiResult.Ok(keep(current.value!!.copy(image = uploaded.value)))
    }

    /** Ends the session on the server if it can be reached, and forgets it here. */
    suspend fun signOut() {
        api.logout()
        current.value = null
    }

    /** The server ended the session (the API has already forgotten it). */
    fun ended() {
        current.value = null
    }

    private suspend fun kept(answer: ApiResult<Account>): ApiResult<Account> {
        if (answer is ApiResult.Ok) keep(answer.value)
        return answer
    }

    private suspend fun keep(account: Account): Account {
        val json =
            buildJsonObject {
                put("id", account.id)
                put("email", account.email)
                put("name", account.name)
                put("image", account.image)
                put("handle", account.handle)
                put("role", if (account.admin) "admin" else "user")
            }
        tokens.writeProfile(json.toString())
        current.value = account
        return account
    }
}
