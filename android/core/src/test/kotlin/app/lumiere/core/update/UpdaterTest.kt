package app.lumiere.core.update

import app.lumiere.core.api.OFFLINE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class UpdaterTest {
    @get:Rule val tmp = TemporaryFolder()

    private val server = MockWebServer().apply { start() }
    private val apk = "not really an apk, but bytes all the same".repeat(200).toByteArray()
    private val sum = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }

    @After fun close() = server.close()

    private fun updater(current: Int = 4) =
        Updater(server.url("/releases/"), OkHttpClient(), current, tmp.root.resolve("updates"), CoroutineScopeFor.test(), Dispatchers.IO)

    private fun latest(
        code: Int = 5,
        url: String = server.url("/releases/download/v1/lumiere-$code.apk").toString(),
        hash: String = sum,
    ) = """{"versionCode":$code,"versionName":"1.0.5","sha256":"$hash","url":"$url"}"""

    private fun reply(
        code: Int,
        body: String,
    ) = server.enqueue(
        MockResponse
            .Builder()
            .code(code)
            .body(body)
            .build(),
    )

    private fun replyApk(bytes: ByteArray = apk) = server.enqueue(MockResponse.Builder().body(Buffer().write(bytes)).build())

    private suspend fun Updater.until(test: (Update) -> Boolean): Update = withTimeout(5_000) { state.first(test) }

    @Test fun `a newer version is offered`() =
        runBlocking<Unit> {
            reply(200, latest())
            val u = updater()
            u.check()
            val s = u.until { it is Update.Available } as Update.Available
            assertEquals(5, s.latest.versionCode)
            assertEquals("1.0.5", s.latest.versionName)
            assertFalse(s.dismissed)
            assertEquals("/releases/latest/download/latest.json", server.takeRequest().url.encodedPath)
        }

    @Test fun `the same or an older version is not offered`() =
        runBlocking<Unit> {
            reply(200, latest(code = 4))
            val u = updater()
            u.check()
            assertNull(u.awaitCheck())
            assertEquals(Update.Idle, u.state.value)
        }

    @Test fun `anything wrong with the check stays quiet`() =
        runBlocking<Unit> {
            val bad =
                listOf(
                    404 to latest(),
                    200 to "not json",
                    200 to
                        latest(
                            url =
                                server
                                    .url("/releases/download/v1/a.apk")
                                    .newBuilder()
                                    .host("elsewhere.example")
                                    .build()
                                    .toString(),
                        ),
                    200 to
                        latest(
                            url =
                                server
                                    .url("/releases/download/v1/a.apk")
                                    .newBuilder()
                                    .port(server.port + 1)
                                    .build()
                                    .toString(),
                        ),
                    200 to latest(url = server.url("/elsewhere/lumiere-5.apk").toString()),
                    200 to latest(url = server.url("/releases/download/v1/lumiere-5.apk").toString().replace("http:", "https:")),
                    200 to latest(url = "not a url"),
                    200 to latest(hash = "ABC"),
                )
            for ((code, body) in bad) {
                reply(code, body)
                val u = updater()
                u.check()
                assertNull(body, u.awaitCheck())
                assertEquals(body, Update.Idle, u.state.value)
            }
            server.close()
            val u = updater()
            u.check()
            assertNull(u.awaitCheck())
        }

    @Test fun `later hides the offer and show brings it back`() =
        runBlocking<Unit> {
            reply(200, latest())
            val u = updater()
            u.check()
            u.until { it is Update.Available }
            u.later()
            assertTrue((u.state.value as Update.Available).dismissed)
            u.show()
            assertFalse((u.state.value as Update.Available).dismissed)
            // A second check while an offer stands asks again and keeps it.
            reply(200, latest(code = 6))
            u.check()
            assertEquals(6, (u.awaitCheck() as Update.Available).latest.versionCode)
        }

    @Test fun `later and show do nothing without an offer`() {
        val u = updater()
        u.later()
        u.show()
        u.download()
        u.cancel()
        u.installFailed()
        assertEquals(Update.Idle, u.state.value)
    }

    @Test fun `a download checks its sum and is ready to install`() =
        runBlocking<Unit> {
            reply(200, latest())
            replyApk()
            val u = updater()
            tmp.root.resolve("updates").mkdirs()
            tmp.root.resolve("updates/old.apk").writeText("left over")
            u.check()
            u.until { it is Update.Available }
            u.download()
            val ready = u.until { it is Update.Ready } as Update.Ready
            assertTrue(apk.contentEquals(ready.file.readBytes()))
            assertEquals("lumiere-5.apk", ready.file.name)
            assertFalse(tmp.root.resolve("updates/old.apk").exists())
            server.takeRequest()
            assertEquals("/releases/download/v1/lumiere-5.apk", server.takeRequest().url.encodedPath)
            // Nothing else starts while it is ready.
            u.download()
            u.check()
            assertTrue(u.state.value is Update.Ready)
        }

    @Test fun `progress is shown while the size is known`() =
        runBlocking<Unit> {
            reply(200, latest())
            val big = ByteArray(600_000) { it.toByte() }
            val bigSum = MessageDigest.getInstance("SHA-256").digest(big).joinToString("") { "%02x".format(it) }
            server.close()
            val slow = MockWebServer().apply { start() }
            try {
                slow.enqueue(
                    MockResponse.Builder().body(latest(url = slow.url("/releases/download/v1/a.apk").toString(), hash = bigSum)).build(),
                )
                slow.enqueue(
                    MockResponse
                        .Builder()
                        .body(Buffer().write(big))
                        .throttleBody(100_000, 50, TimeUnit.MILLISECONDS)
                        .build(),
                )
                val u = Updater(slow.url("/releases/"), OkHttpClient(), 4, tmp.root.resolve("u"), CoroutineScopeFor.test(), Dispatchers.IO)
                u.check()
                u.until { it is Update.Available }
                u.download()
                val mid = u.until { it is Update.Downloading && (it.progress ?: 0f) > 0f } as Update.Downloading
                assertTrue(mid.progress!! < 1f)
                u.until { it is Update.Ready }
            } finally {
                slow.close()
            }
        }

    @Test fun `a chunked download has no progress`() =
        runBlocking<Unit> {
            reply(200, latest())
            server.enqueue(MockResponse.Builder().chunkedBody(Buffer().write(apk), 512).build())
            val u = updater()
            u.check()
            u.until { it is Update.Available }
            u.download()
            u.until { it is Update.Ready }
        }

    @Test fun `a damaged download is refused and can be tried again`() =
        runBlocking<Unit> {
            reply(200, latest())
            replyApk("something else".toByteArray())
            val u = updater()
            u.check()
            u.until { it is Update.Available }
            u.download()
            val failed = u.until { it is Update.Failed } as Update.Failed
            assertEquals(DAMAGED, failed.message)
            assertTrue(
                tmp.root
                    .resolve("updates")
                    .listFiles()
                    .orEmpty()
                    .isEmpty(),
            )
            replyApk()
            u.download()
            u.until { it is Update.Ready }
        }

    @Test fun `a failed or lost download says so`() =
        runBlocking<Unit> {
            reply(200, latest())
            reply(404, "gone")
            val u = updater()
            u.check()
            u.until { it is Update.Available }
            u.download()
            assertEquals(NOT_DOWNLOADED, (u.until { it is Update.Failed } as Update.Failed).message)
            server.close()
            u.download()
            assertEquals(OFFLINE, (u.until { it is Update.Failed && it.message == OFFLINE } as Update.Failed).message)
        }

    @Test fun `a download can be cancelled`() =
        runBlocking<Unit> {
            reply(200, latest())
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(Buffer().write(apk))
                    .headersDelay(10, TimeUnit.SECONDS)
                    .build(),
            )
            val u = updater()
            u.check()
            u.until { it is Update.Available }
            u.download()
            u.until { it is Update.Downloading }
            u.download()
            u.cancel()
            val s = u.state.value as Update.Available
            assertTrue(s.dismissed)
            u.until { it is Update.Available }
        }

    @Test fun `an install that did not happen can be tried again`() =
        runBlocking<Unit> {
            reply(200, latest())
            replyApk()
            val u = updater()
            u.check()
            u.until { it is Update.Available }
            u.download()
            u.until { it is Update.Ready }
            u.installFailed()
            assertEquals(NOT_INSTALLED, (u.state.value as Update.Failed).message)
            u.later()
            assertTrue((u.state.value as Update.Available).dismissed)
            replyApk()
            u.download()
            u.until { it is Update.Ready }
            u.later()
            assertEquals(
                Update.Available(Latest(5, "1.0.5", sum, server.url("/releases/download/v1/lumiere-5.apk").toString()), true),
                u.state.value,
            )
        }

    @Test fun `a release file missing any field is ignored`() =
        runBlocking<Unit> {
            val whole = latest()
            for (field in listOf("versionCode", "versionName", "sha256", "url")) {
                reply(200, whole.replace("\"$field\"", "\"other\""))
                val u = updater()
                u.check()
                assertNull(field, u.awaitCheck())
            }
        }
}

/** Waits for the check started last to finish, and gives what it offers. */
private suspend fun Updater.awaitCheck(): Update.Available? {
    checking?.join()
    return state.value as? Update.Available
}

private object CoroutineScopeFor {
    fun test() = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)
}
