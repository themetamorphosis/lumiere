package app.lumiere.core.auth

import app.lumiere.core.api.ApiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountFormTest {
    private val server = "http://10.0.2.2:8000/api/v1"
    private val signIn = AccountForm(FormKind.SIGN_IN, "noor@example.com", "pw", server = server)

    @Test
    fun signingInNeedsAnEmailAPasswordAndAServer() {
        assertEquals(emptyMap<AccountField, String>(), signIn.problems())
        assertEquals(
            mapOf(
                AccountField.EMAIL to "Enter your email address",
                AccountField.PASSWORD to "Enter your password",
                AccountField.SERVER to "Enter the server's address, such as https://example.com/api/v1",
            ),
            AccountForm(FormKind.SIGN_IN).problems(),
        )
        assertEquals(setOf(AccountField.EMAIL), signIn.copy(email = "noor at example").problems().keys)
        assertEquals(setOf(AccountField.EMAIL), signIn.copy(email = "noor@example").problems().keys)
        assertEquals(setOf(AccountField.SERVER), signIn.copy(server = "example dot com").problems().keys)
        // Spaces around an email or address do not count.
        assertEquals(emptyMap<AccountField, String>(), signIn.copy(email = " noor@example.com ", server = " $server ").problems())
    }

    @Test
    fun aNewPasswordFollowsTheServersRules() {
        val create = signIn.copy(kind = FormKind.CREATE, password = "longenough")
        assertEquals(emptyMap<AccountField, String>(), create.problems())
        assertEquals("Use at least 8 characters", create.copy(password = "short").problems()[AccountField.PASSWORD])
        assertEquals("Use at most 72 bytes", create.copy(password = "é".repeat(37)).problems()[AccountField.PASSWORD])
        assertEquals("Keep your name to 50 characters", create.copy(name = "n".repeat(51)).problems()[AccountField.NAME])
        assertEquals(emptyMap<AccountField, String>(), create.copy(name = " Noor ").problems())
        // A reset link brings its own server: only the new password is asked for.
        assertEquals(emptyMap<AccountField, String>(), AccountForm(FormKind.RESET, password = "longenough").problems())
        assertEquals(setOf(AccountField.PASSWORD), AccountForm(FormKind.RESET, password = "x").problems().keys)
    }

    @Test
    fun aForgottenPasswordNeedsOnlyTheEmailAndServer() {
        assertEquals(emptyMap<AccountField, String>(), AccountForm(FormKind.FORGOT, "noor@example.com", server = server).problems())
        assertEquals(setOf(AccountField.EMAIL, AccountField.SERVER), AccountForm(FormKind.FORGOT).problems().keys)
    }

    @Test
    fun theServersFieldErrorsLandOnTheirFields() {
        val failure =
            ApiResult.Failure(
                422,
                "x",
                mapOf("email" to "Bad email", "password" to "Too short", "name" to "Too long", "body" to "?"),
            )
        assertEquals(
            mapOf(AccountField.EMAIL to "Bad email", AccountField.PASSWORD to "Too short", AccountField.NAME to "Too long"),
            fieldsOf(failure),
        )
        assertEquals(mapOf(AccountField.EMAIL to "Required"), fieldsOf(ApiResult.Failure(422, "x", mapOf("username" to "Required"))))
    }

    @Test
    fun aHandleAndNameAreCheckedAsTheServerWould() {
        assertEquals(emptyMap<ProfileField, String>(), profileProblems("Noor", "@Noor_1"))
        assertEquals(emptyMap<ProfileField, String>(), profileProblems("", ""))
        assertEquals(
            mapOf(ProfileField.NAME to "Keep your name to 50 characters", ProfileField.HANDLE to "Use 3 to 30 characters"),
            profileProblems("n".repeat(51), "ab"),
        )
        assertEquals("Use 3 to 30 characters", profileProblems("", "a".repeat(31))[ProfileField.HANDLE])
        assertEquals("Use only letters, numbers and _", profileProblems("", "no-or")[ProfileField.HANDLE])
    }

    @Test
    fun anAvatarOnTheServerIsFoundFromItsAddress() {
        assertEquals("http://10.0.2.2:8000/uploads/avatars/u1.png", imageAddress("/uploads/avatars/u1.png", server))
        assertEquals("https://cdn.example.com/a.png", imageAddress("https://cdn.example.com/a.png", server))
        assertNull(imageAddress(null, server))
        assertNull(imageAddress("/uploads/a.png", "not an address"))
        assertNull(imageAddress("http://[bad", server))
    }

    @Test
    fun aResetLinkCarriesItsToken() {
        val token = "a".repeat(43)
        assertEquals(token, resetToken("https://lumiere.example/reset-password#token=$token"))
        assertEquals(token, resetToken("https://lumiere.example/reset-password?token=$token"))
        assertNull(resetToken("https://lumiere.example/reset-password"))
        assertNull(resetToken("https://lumiere.example/share/abc#token=$token"))
        assertNull(resetToken(null))
        assertNull(resetToken("not a link"))
    }
}
