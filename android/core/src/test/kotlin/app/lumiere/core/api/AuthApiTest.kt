package app.lumiere.core.api

import app.lumiere.core.auth.Tokens
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

private const val PAIR = """{"access_token":"a1","refresh_token":"r1","token_type":"bearer"}"""
private const val NOOR =
    """{"id":"u1","email":"noor@example.com","name":"Noor","image":"/uploads/avatars/u1.png","handle":"noor","role":"user",
    "emailVerified":null,"createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z"}"""

class AuthApiTest {
    @get:Rule
    val server = FakeServer()

    private val noor = Account("u1", "noor@example.com", "Noor", "/uploads/avatars/u1.png", "noor", admin = false)

    @Test
    fun signingInSendsTheFormAndKeepsBothTokens() =
        runTest {
            server.answer = { json(PAIR) }
            assertEquals(Tokens("a1", "r1", server.address), server.api().login(" noor@example.com ", "pass word").value())
            val sent = server.to("/auth/login").single()
            assertEquals("POST", sent.method)
            assertEquals("username=noor%40example.com&password=pass+word", sent.body)
            assertTrue(sent.contentType!!.startsWith("application/x-www-form-urlencoded"))
            assertEquals(Tokens("a1", "r1", server.address), server.tokens.held)
        }

    @Test
    fun aWrongPasswordSaysWhatTheServerSaid() =
        runTest {
            server.answer = { detail(400, "Incorrect email or password") }
            val failed = server.api().login("noor@example.com", "nope").failure()
            assertEquals(400, failed.status)
            assertEquals("Incorrect email or password", failed.message)
            assertNull(server.tokens.held)
        }

    @Test
    fun aSuspendedAccountCannotSignIn() =
        runTest {
            server.answer = { detail(403, "This account has been suspended.") }
            assertEquals(
                "This account has been suspended.",
                server
                    .api()
                    .login("noor@example.com", "pw")
                    .failure()
                    .message,
            )
        }

    @Test
    fun creatingAnAccountOpensASessionAndHandsBackTheAccount() =
        runTest {
            server.answer = { json("""{"user":$NOOR,"session":$PAIR}""") }
            assertEquals(noor, server.api().register("noor@example.com", "longenough", "Noor").value())
            val sent = server.to("/auth/register").single()
            assertEquals("create_session=true", sent.query)
            assertEquals("""{"email":"noor@example.com","password":"longenough","name":"Noor"}""", sent.body)
            assertEquals(Tokens("a1", "r1", server.address), server.tokens.held)
            // Without a name, none is sent.
            server.api().register("sam@example.com", "longenough", " ")
            assertEquals("""{"email":"sam@example.com","password":"longenough"}""", server.to("/auth/register").last().body)
        }

    @Test
    fun fieldErrorsAreNamedByField() =
        runTest {
            server.answer = {
                json(
                    """{"detail":[{"loc":["body","email"],"msg":"value is not a valid email address","type":"value_error"},
                    {"loc":["body","password"],"msg":"String should have at least 8 characters","type":"value_error"}]}""",
                    422,
                )
            }
            val failed = server.api().register("x", "short", null).failure()
            assertEquals(
                mapOf("email" to "value is not a valid email address", "password" to "String should have at least 8 characters"),
                failed.fields,
            )
            assertEquals("value is not a valid email address", failed.message)
        }

    @Test
    fun tooManyTriesSaysWhenToTryAgain() =
        runTest {
            server.answer = {
                MockResponse
                    .Builder()
                    .code(429)
                    .addHeader("Retry-After", "42")
                    .body("""{"detail":"Too many requests. Try again in a minute."}""")
                    .build()
            }
            val failed = server.api().login("noor@example.com", "pw").failure()
            assertEquals(42, failed.retryAfter)
            assertEquals("Too many requests. Try again in a minute.", failed.message)
        }

    @Test
    fun anAnswerThatIsNotTheApisStillSaysSomething() =
        runTest {
            server.answer = { detail(500, "Internal server error") }
            assertEquals(
                SERVER_TROUBLE,
                server
                    .api()
                    .login("a@b.co", "pw")
                    .failure()
                    .message,
            )
            server.answer = { detail(503, "Password recovery is temporarily unavailable") }
            assertEquals(
                "Password recovery is temporarily unavailable",
                server
                    .api()
                    .requestReset("a@b.co")
                    .failure()
                    .message,
            )
            server.answer = { json("<html>oops</html>", 502) }
            assertEquals(
                SERVER_TROUBLE,
                server
                    .api()
                    .login("a@b.co", "pw")
                    .failure()
                    .message,
            )
            server.answer = { json("""{"detail":{"odd":true}}""", 400) }
            assertEquals(
                "The server said no (400).",
                server
                    .api()
                    .login("a@b.co", "pw")
                    .failure()
                    .message,
            )
            server.answer = { json("""{"detail":[]}""", 422) }
            assertEquals(
                "The server said no (422).",
                server
                    .api()
                    .login("a@b.co", "pw")
                    .failure()
                    .message,
            )
            server.answer = { json("""{"detail":[{"loc":[],"msg":"Bad","type":"x"}]}""", 422) }
            assertEquals(
                mapOf("body" to "Bad"),
                server
                    .api()
                    .login("a@b.co", "pw")
                    .failure()
                    .fields,
            )
            server.answer = { json("{}", 400) }
            assertEquals(
                "The server said no (400).",
                server
                    .api()
                    .login("a@b.co", "pw")
                    .failure()
                    .message,
            )
            // A success that is not the shape promised.
            server.answer = { json("""{"access_token":1}""") }
            assertEquals(
                SERVER_TROUBLE,
                server
                    .api()
                    .login("a@b.co", "pw")
                    .failure()
                    .message,
            )
        }

    @Test
    fun noServerAnsweringIsOffline() =
        runTest {
            val api = server.api(DEAD)
            assertEquals(ApiResult.Offline, api.login("a@b.co", "pw"))
            assertEquals(OFFLINE, ApiResult.Offline.message)
            server.answer = { MockResponse.Builder().headersDelay(2, TimeUnit.SECONDS).build() }
            assertEquals(ApiResult.Offline, withContext(Dispatchers.IO) { server.api().login("a@b.co", "pw") })
            // Signed in, too.
            server.tokens.held = Tokens("a1", "r1", DEAD)
            assertEquals(ApiResult.Offline, api.me())
            // And when the connection drops just after the token is renewed.
            server.tokens.held = Tokens("old", "r0", server.address)
            server.answer = { seen ->
                when {
                    seen.path == "/auth/refresh" -> json(PAIR)
                    seen.bearer == "a1" -> MockResponse.Builder().headersDelay(2, TimeUnit.SECONDS).build()
                    else -> detail(401, "No")
                }
            }
            assertEquals(ApiResult.Offline, withContext(Dispatchers.IO) { server.api().me() })
        }

    @Test
    fun withoutAnAddressNothingIsAsked() =
        runTest {
            assertEquals(
                NO_SERVER,
                server
                    .api("")
                    .login("a@b.co", "pw")
                    .failure()
                    .message,
            )
            assertEquals(
                NO_SERVER,
                server
                    .api("not an address")
                    .me()
                    .failure()
                    .message,
            )
            assertTrue(server.seen.isEmpty())
        }

    @Test
    fun theAccountIsAskedForWithTheAccessToken() =
        runTest {
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.answer = { json(NOOR) }
            assertEquals(noor, server.api().me().value())
            assertEquals("a1", server.to("/auth/me").single().bearer)
            // An admin is told apart, and missing parts are nothing.
            server.answer = { json("""{"id":"u2","email":"a@b.co","name":null,"image":null,"handle":null,"role":"admin"}""") }
            assertEquals(Account("u2", "a@b.co", null, null, null, admin = true), server.api().me().value())
        }

    @Test
    fun anExpiredAccessTokenIsRenewedOnceAndTheCallRepeated() =
        runTest {
            server.tokens.held = Tokens("old", "r0", server.address)
            server.answer = { seen ->
                when {
                    seen.path == "/auth/refresh" -> json(PAIR)
                    seen.bearer == "a1" -> json(NOOR)
                    else -> detail(401, "Could not validate credentials")
                }
            }
            assertEquals(noor, server.api().me().value())
            assertEquals("""{"refresh_token":"r0"}""", server.to("/auth/refresh").single().body)
            assertEquals(listOf("old", "a1"), server.to("/auth/me").map { it.bearer })
            // The new pair replaces the old: refresh tokens rotate.
            assertEquals(Tokens("a1", "r1", server.address), server.tokens.held)
        }

    @Test
    fun twoCallsThatFindTheTokenExpiredRenewItOnlyOnce() =
        runBlocking {
            server.tokens.held = Tokens("old", "r0", server.address)
            server.answer = { seen ->
                when {
                    seen.path == "/auth/refresh" -> json(PAIR)
                    seen.bearer == "a1" -> json(NOOR)
                    else -> detail(401, "Could not validate credentials")
                }
            }
            val api = server.api()
            val answers = withContext(Dispatchers.IO) { (1..4).map { async { api.me() } }.awaitAll() }
            assertTrue(answers.all { it == ApiResult.Ok(noor) })
            assertEquals(1, server.to("/auth/refresh").size)
        }

    @Test
    fun aRefusedRenewalSignsOut() =
        runTest {
            server.tokens.held = Tokens("old", "r0", server.address)
            server.answer = { seen ->
                if (seen.path ==
                    "/auth/refresh"
                ) {
                    detail(401, "Refresh token has been revoked")
                } else {
                    detail(401, "Could not validate credentials")
                }
            }
            val api = server.api()
            val ended = async(start = CoroutineStart.UNDISPATCHED) { api.signedOut.first() }
            assertEquals(ApiResult.SignedOut(SESSION_ENDED), api.me())
            assertEquals(SESSION_ENDED, ended.await())
            assertNull(server.tokens.held)
            // A refresh token the server cannot read is as good as revoked.
            server.tokens.held = Tokens("old", "r0", server.address)
            server.answer = { seen -> if (seen.path == "/auth/refresh") detail(400, "refresh_token is required") else detail(401, "No") }
            assertEquals(ApiResult.SignedOut(SESSION_ENDED), api.me())
        }

    @Test
    fun aSessionEndedByAnotherCallIsNotRenewed() =
        runTest {
            // The first read finds the session; by the time it is renewed, another call has signed out.
            val reads = mutableListOf(Tokens("old", "r0", server.address), null)
            val tokens =
                object : app.lumiere.core.auth.TokenStore by server.tokens {
                    override suspend fun read() = reads.removeAt(0)
                }
            server.answer = { detail(401, "No") }
            val api = LumiereApi({ server.address }, tokens)
            assertEquals(ApiResult.SignedOut(SESSION_ENDED), api.me())
            assertTrue(server.to("/auth/refresh").isEmpty())
        }

    @Test
    fun aTokenStillRefusedAfterRenewalSignsOut() =
        runTest {
            server.tokens.held = Tokens("old", "r0", server.address)
            server.answer = { seen -> if (seen.path == "/auth/refresh") json(PAIR) else detail(401, "Could not validate credentials") }
            assertEquals(ApiResult.SignedOut(SESSION_ENDED), server.api().me())
            assertEquals(1, server.to("/auth/refresh").size)
            assertNull(server.tokens.held)
        }

    @Test
    fun aRenewalThatCannotBeMadeNowLeavesTheSessionAlone() =
        runTest {
            server.tokens.held = Tokens("old", "r0", server.address)
            server.answer = { seen ->
                if (seen.path == "/auth/refresh") detail(429, "Too many requests. Try again in a minute.") else detail(401, "No")
            }
            assertEquals(
                "Too many requests. Try again in a minute.",
                server
                    .api()
                    .me()
                    .failure()
                    .message,
            )
            server.answer = { seen -> if (seen.path == "/auth/refresh") json("x", 503) else detail(401, "No") }
            assertEquals(
                SERVER_TROUBLE,
                server
                    .api()
                    .me()
                    .failure()
                    .message,
            )
            server.answer = { seen ->
                if (seen.path == "/auth/refresh") MockResponse.Builder().headersDelay(2, TimeUnit.SECONDS).build() else detail(401, "No")
            }
            assertEquals(ApiResult.Offline, withContext(Dispatchers.IO) { server.api().me() })
            server.answer = { seen -> if (seen.path == "/auth/refresh") json("""{"nope":1}""") else detail(401, "No") }
            assertEquals(
                SERVER_TROUBLE,
                server
                    .api()
                    .me()
                    .failure()
                    .message,
            )
            assertEquals(Tokens("old", "r0", server.address), server.tokens.held)
        }

    @Test
    fun aSuspendedAccountIsSignedOutWithTheServersWords() =
        runTest {
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.answer = { detail(403, "This account has been suspended.") }
            assertEquals(ApiResult.SignedOut("This account has been suspended."), server.api().me())
            assertNull(server.tokens.held)
            // With no words, it still says why.
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.answer = { json("{}", 403) }
            assertEquals(ApiResult.SignedOut(SUSPENDED), server.api().me())
        }

    @Test
    fun withNoSessionAnAccountCallIsSignedOut() =
        runTest {
            assertEquals(ApiResult.SignedOut(SESSION_ENDED), server.api().me())
            assertTrue(server.seen.isEmpty())
        }

    @Test
    fun signingOutRevokesTheSessionAndForgetsItEvenOffline() =
        runTest {
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.tokens.profile = "{}"
            server.answer = { json("""{"ok":true}""") }
            server.api().logout()
            val sent = server.to("/auth/logout").single()
            assertEquals("a1", sent.bearer)
            assertEquals("""{"refresh_token":"r1"}""", sent.body)
            assertNull(server.tokens.held)
            assertNull(server.tokens.profile)
            server.tokens.held = Tokens("a1", "r1", DEAD)
            server.api(DEAD).logout()
            assertNull(server.tokens.held)
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.api("").logout()
            assertNull(server.tokens.held)
            // Signed out already: nothing to tell the server.
            server.api().logout()
            assertEquals(1, server.to("/auth/logout").size)
        }

    @Test
    fun aForgottenPasswordSendsALinkAndTheLinkSetsANewOne() =
        runTest {
            server.answer = { json("""{"ok":true}""", 202) }
            assertEquals(ApiResult.Ok(Unit), server.api().requestReset(" noor@example.com "))
            assertEquals("""{"email":"noor@example.com"}""", server.to("/auth/password-reset/request").single().body)
            server.answer = { json("""{"ok":true}""") }
            assertEquals(ApiResult.Ok(Unit), server.api().confirmReset("t".repeat(43), "a new password"))
            assertEquals(
                """{"token":"${"t".repeat(43)}","password":"a new password"}""",
                server.to("/auth/password-reset/confirm").single().body,
            )
            server.answer = { detail(400, "This reset link is invalid or expired. Request a new link.") }
            assertEquals(
                "This reset link is invalid or expired. Request a new link.",
                server
                    .api()
                    .confirmReset("x", "a new password")
                    .failure()
                    .message,
            )
            assertNull(server.to("/auth/password-reset/confirm").last().bearer)
        }

    @Test
    fun theProfileChangesOnlyWhatIsSent() =
        runTest {
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.answer = { json(NOOR) }
            assertEquals(noor, server.api().updateMe(ProfileChange(name = "Noor", handle = "@Noor")).value())
            val sent = server.to("/auth/me").single()
            assertEquals("PATCH", sent.method)
            assertEquals("""{"name":"Noor","handle":"@Noor"}""", sent.body)
            // Blank clears.
            server.api().updateMe(ProfileChange(name = " ", handle = ""))
            assertEquals("""{"name":null,"handle":null}""", server.to("/auth/me").last().body)
            server.answer = { detail(409, "That handle is already taken") }
            assertEquals(
                "That handle is already taken",
                server
                    .api()
                    .updateMe(ProfileChange("N", "taken"))
                    .failure()
                    .message,
            )
        }

    @Test
    fun anAvatarIsUploadedAsAFile() =
        runTest {
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.answer = { json("""{"success":true,"imageUrl":"/uploads/avatars/u1-1.png"}""") }
            assertEquals("/uploads/avatars/u1-1.png", server.api().uploadAvatar(byteArrayOf(1, 2, 3), "image/png").value())
            val sent = server.to("/upload").single()
            assertTrue(sent.contentType!!.startsWith("multipart/form-data"))
            assertTrue(sent.body.contains("name=\"file\""))
            assertTrue(sent.body.contains("Content-Type: image/png"))
        }

    @Test
    fun aSessionIsOnlyEverSentToTheServerThatIssuedIt() =
        runTest {
            server.tokens.held = Tokens("a1", "r1", "https://elsewhere.test/api/v1")
            server.answer = { json(NOOR) }
            // The address was changed while signed in: nothing is sent, and the session is kept for the old server.
            assertEquals(ApiResult.Failure(0, OTHER_SERVER), server.api().me())
            assertTrue(server.seen.isEmpty())
            assertEquals(Tokens("a1", "r1", "https://elsewhere.test/api/v1"), server.tokens.held)
            // Signing out must not hand the refresh token to the new address either.
            server.api().logout()
            assertTrue(server.seen.isEmpty())
            assertNull(server.tokens.held)
        }

    @Test
    fun signingInOrUpWithNoServerAddressSaysSo() =
        runTest {
            assertEquals(ApiResult.Failure(0, NO_SERVER), server.api("").login("noor@example.com", "pw"))
            assertEquals(ApiResult.Failure(0, NO_SERVER), server.api("").register("noor@example.com", "longenough", null))
            assertTrue(server.seen.isEmpty())
        }

    @Test
    fun aRenewedSessionStaysWithItsServer() =
        runTest {
            server.tokens.held = Tokens("a1", "r1", server.address)
            server.answer = { if (it.path == "/auth/refresh") json(PAIR.replace("a1", "a2").replace("r1", "r2")) else json(NOOR) }
            server.api().me()
            assertEquals(Tokens("a1", "r1", server.address), server.tokens.held)
            server.answer = {
                when {
                    it.path == "/auth/refresh" -> json(PAIR.replace("a1", "a2").replace("r1", "r2"))
                    it.bearer == "a2" -> json(NOOR)
                    else -> detail(401, "expired")
                }
            }
            server.api().me()
            assertEquals(Tokens("a2", "r2", server.address), server.tokens.held)
        }
}
