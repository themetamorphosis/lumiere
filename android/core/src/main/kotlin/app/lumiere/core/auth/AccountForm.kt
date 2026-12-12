package app.lumiere.core.auth

import app.lumiere.core.api.ApiResult
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What the account form is for. */
enum class FormKind {
    SIGN_IN,
    CREATE,

    /** Asking for a reset link. */
    FORGOT,

    /** Choosing a new password from a reset link. */
    RESET,
}

enum class AccountField { EMAIL, PASSWORD, NAME, SERVER }

enum class ProfileField { NAME, HANDLE }

// The server's rules (services/api/internal/validate).
private const val PASSWORD_MIN = 8
private const val PASSWORD_MAX_BYTES = 72
private const val NAME_MAX = 50
private val HANDLE_LENGTH = 3..30
private val HANDLE = Regex("[a-z0-9_]+")
private val EMAIL = Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")

/** What is typed into the account form. */
data class AccountForm(
    val kind: FormKind = FormKind.SIGN_IN,
    val email: String = "",
    val password: String = "",
    val name: String = "",
    val server: String = "",
)

/** What is wrong with the form, by field, before anything is sent; empty when it can go. */
fun AccountForm.problems(): Map<AccountField, String> =
    buildMap {
        if (kind != FormKind.RESET) {
            val typed = email.trim()
            if (typed.isEmpty()) {
                put(AccountField.EMAIL, "Enter your email address")
            } else if (!EMAIL.matches(typed)) {
                put(AccountField.EMAIL, "Enter an email address such as you@example.com")
            }
            if (server.trim().toHttpUrlOrNull() == null) {
                put(AccountField.SERVER, "Enter the server's address, such as https://example.com/api/v1")
            }
        }
        if (kind == FormKind.SIGN_IN && password.isEmpty()) put(AccountField.PASSWORD, "Enter your password")
        if (kind == FormKind.CREATE || kind == FormKind.RESET) {
            if (password.codePointCount(0, password.length) < PASSWORD_MIN) {
                put(AccountField.PASSWORD, "Use at least $PASSWORD_MIN characters")
            } else if (password.toByteArray().size > PASSWORD_MAX_BYTES) {
                put(AccountField.PASSWORD, "Use at most $PASSWORD_MAX_BYTES bytes")
            }
        }
        if (kind == FormKind.CREATE && name.tooLong()) put(AccountField.NAME, "Keep your name to $NAME_MAX characters")
    }

/** The server's field errors, put on the form's fields; the login form calls the email "username". */
fun fieldsOf(failure: ApiResult.Failure): Map<AccountField, String> =
    failure.fields
        .mapNotNull { (name, message) ->
            val field =
                when (name) {
                    "email", "username" -> AccountField.EMAIL
                    "password" -> AccountField.PASSWORD
                    "name" -> AccountField.NAME
                    else -> null
                }
            field?.let { it to message }
        }.toMap()

/** What is wrong with a new name or handle; blank clears either, which is fine. */
fun profileProblems(
    name: String,
    handle: String,
): Map<ProfileField, String> =
    buildMap {
        if (name.tooLong()) put(ProfileField.NAME, "Keep your name to $NAME_MAX characters")
        val h = handle.trim().trimStart('@').lowercase()
        if (h.isEmpty()) return@buildMap
        if (h.length !in HANDLE_LENGTH) {
            put(ProfileField.HANDLE, "Use ${HANDLE_LENGTH.first} to ${HANDLE_LENGTH.last} characters")
        } else if (!HANDLE.matches(h)) {
            put(ProfileField.HANDLE, "Use only letters, numbers and _")
        }
    }

/** Where an avatar is: the server names its own as a path ("/uploads/…") on its address. */
fun imageAddress(
    image: String?,
    server: String,
): String? {
    if (image == null) return null
    return server
        .trim()
        .toHttpUrlOrNull()
        ?.resolve(image)
        ?.toString()
}

/** The token in a reset link ("…/reset-password#token=…"), or null if [link] is not one. */
fun resetToken(link: String?): String? {
    val url = link?.toHttpUrlOrNull() ?: return null
    if (url.encodedPath != "/reset-password") return null
    val inFragment =
        url.fragment
            .orEmpty()
            .split('&')
            .firstOrNull { it.startsWith("token=") }
            ?.removePrefix("token=")
    return inFragment ?: url.queryParameter("token")
}

private fun String.tooLong() = trim().let { it.codePointCount(0, it.length) > NAME_MAX }
