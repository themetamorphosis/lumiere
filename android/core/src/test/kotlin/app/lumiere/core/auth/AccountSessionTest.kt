package app.lumiere.core.auth

import app.lumiere.core.api.Account
import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.FakeServer
import app.lumiere.core.api.ProfileChange
import app.lumiere.core.api.detail
import app.lumiere.core.api.json
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val PAIR = """{"access_token":"a1","refresh_token":"r1","token_type":"bearer"}"""
private const val NOOR = """{"id":"u1","email":"noor@example.com","name":"Noor","image":null,"handle":"noor","role":"user"}"""

class AccountSessionTest {
    @get:Rule
    val server = FakeServer()

    private val session by lazy { AccountSession(server.api(), server.tokens) }
    private val noor = Account("u1", "noor@example.com", "Noor", null, "noor", admin = false)

    @Test
    fun signingInFetchesTheAccountAndKeepsIt() =
        runTest {
            assertFalse(session.signedIn())
            server.answer = { seen -> if (seen.path == "/auth/login") json(PAIR) else json(NOOR) }
            assertEquals(ApiResult.Ok(noor), session.signIn("noor@example.com", "pw"))
            assertEquals(noor, session.account.value)
            assertTrue(session.signedIn())
            // Kept for the next launch, when there may be no network.
            val later = AccountSession(server.api("http://127.0.0.1:1/api/v1"), server.tokens)
            assertNull(later.account.value)
            later.restore()
            assertEquals(noor, later.account.value)
        }

    @Test
    fun aRefusedSignInKeepsNothing() =
        runTest {
            server.answer = { detail(400, "Incorrect email or password") }
            assertEquals("Incorrect email or password", (session.signIn("noor@example.com", "pw") as ApiResult.Failure).message)
            assertNull(session.account.value)
            // Signed in, but the account could not be read: it does not count.
            server.answer = { seen -> if (seen.path == "/auth/login") json(PAIR) else detail(500, "Internal server error") }
            assertTrue(session.signIn("noor@example.com", "pw") is ApiResult.Failure)
            assertFalse(session.signedIn())
        }

    @Test
    fun aNewAccountIsKeptStraightAway() =
        runTest {
            server.answer = { json("""{"user":$NOOR,"session":$PAIR}""") }
            assertEquals(ApiResult.Ok(noor), session.register("noor@example.com", "longenough", "Noor"))
            assertEquals(noor, session.account.value)
            server.answer = { detail(400, "An account with this email already exists.") }
            assertTrue(session.register("noor@example.com", "longenough", "Noor") is ApiResult.Failure)
            assertEquals(noor, session.account.value)
        }

    @Test
    fun theProfileAndAvatarChangeOnTheServerAndHere() =
        runTest {
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.answer = { seen ->
                when (seen.path) {
                    "/upload" -> json("""{"imageUrl":"/uploads/avatars/u1-2.png"}""")
                    else -> json(NOOR.replace("\"Noor\"", "\"Noor R\""))
                }
            }
            assertEquals("Noor R", (session.saveProfile(ProfileChange("Noor R", "noor")) as ApiResult.Ok).value.name)
            assertEquals("Noor R", session.account.value!!.name)
            assertEquals("/uploads/avatars/u1-2.png", (session.uploadAvatar(byteArrayOf(1), "image/png") as ApiResult.Ok).value.image)
            assertEquals("/uploads/avatars/u1-2.png", session.account.value!!.image)
            server.answer = { detail(409, "That handle is already taken") }
            assertTrue(session.saveProfile(ProfileChange("N", "taken")) is ApiResult.Failure)
            assertTrue(session.uploadAvatar(byteArrayOf(1), "image/png") is ApiResult.Failure)
            assertEquals("/uploads/avatars/u1-2.png", session.account.value!!.image)
            // Refreshing reads the account again.
            server.answer = { json(NOOR) }
            assertEquals(ApiResult.Ok(noor), session.refresh())
            assertEquals(noor, session.account.value)
        }

    @Test
    fun signingOutForgetsTheAccount() =
        runTest {
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.answer = { json(NOOR) }
            session.refresh()
            session.signOut()
            assertNull(session.account.value)
            assertFalse(session.signedIn())
            // So does a session that ended on the server's side.
            session.refresh()
            server.tokens.held = Tokens("a1", "r1", server.address)
            session.refresh()
            session.ended()
            assertNull(session.account.value)
        }

    @Test
    fun anAdminIsKeptAsOne() =
        runTest {
            session.restore()
            assertNull(session.account.value)
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.answer = { json(NOOR.replace("\"user\"", "\"admin\"")) }
            session.refresh()
            val later = AccountSession(server.api(), server.tokens)
            later.restore()
            assertTrue(later.account.value!!.admin)
        }

    @Test
    fun aKeptAccountThatCannotBeReadIsNone() =
        runTest {
            server.tokens.profile = "{not json"
            session.restore()
            assertNull(session.account.value)
        }
}
