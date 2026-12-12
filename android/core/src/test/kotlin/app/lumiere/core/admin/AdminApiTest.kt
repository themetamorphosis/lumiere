package app.lumiere.core.admin

import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.FakeServer
import app.lumiere.core.api.detail
import app.lumiere.core.api.failure
import app.lumiere.core.api.json
import app.lumiere.core.api.value
import app.lumiere.core.auth.Tokens
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private fun userJson(
    id: String = "u1",
    email: String = "ada@example.com",
    role: String = "user",
    disabled: String? = null,
) = """{"id":"$id","email":"$email","name":"Ada","image":null,"handle":"ada","role":"$role",
    "createdAt":"2026-12-01T10:00:00Z","updatedAt":"2026-12-02T10:00:00Z","disabledAt":${disabled?.let { "\"$it\"" }},
    "lastLoginAt":"2026-12-10T08:30:00.5Z","itemCount":7}"""

private fun page(
    key: String,
    rows: String,
    total: Int,
    more: Boolean = false,
) = """{"$key":[$rows],"total":$total,"limit":25,"offset":0,"has_more":$more}"""

class AdminApiTest {
    @get:Rule
    val server = FakeServer()

    @Before
    fun signIn() {
        server.tokens.held = Tokens("a1", "r1")
    }

    private fun mine(request: String): String =
        server.seen
            .single()
            .let { "${it.method} ${it.path}" }
            .also { assertEquals(request, it) }

    @Test
    fun theOverviewIsReadWithItsCountsAndSeries() =
        runTest {
            server.answer = {
                json(
                    """{"users":{"total":10,"admins":2,"suspended":1,"new7d":3,"new30d":5,"active7d":6,"withHandle":4},
                    "items":{"total":90,"byMediaType":[{"key":"movie","count":60}],"byStatus":[{"key":"watched","count":70}],"new7d":9},
                    "social":{"friendships":4,"pendingRequests":1,"messages":30,"messages7d":8},
                    "shareLinks":3,"mediaCache":120,
                    "signups30d":[{"day":"2026-12-10","count":2},{"day":"2026-12-11","count":0}],
                    "items30d":[{"day":"2026-12-10","count":5}],
                    "topGenres":[{"key":"Drama","count":12}],"generatedAt":"2026-12-11T10:00:00Z"}""",
                )
            }
            val stats = server.api().adminStats().value()
            assertEquals(10, stats.users.total)
            assertEquals(2, stats.users.admins)
            assertEquals(1, stats.users.suspended)
            assertEquals(3, stats.users.new7d)
            assertEquals(5, stats.users.new30d)
            assertEquals(6, stats.users.active7d)
            assertEquals(4, stats.users.withHandle)
            assertEquals(90, stats.items.total)
            assertEquals(listOf(Counted("movie", 60)), stats.items.byMediaType)
            assertEquals(listOf(Counted("watched", 70)), stats.items.byStatus)
            assertEquals(9, stats.items.new7d)
            assertEquals(SocialStats(4, 1, 30, 8), stats.social)
            assertEquals(3, stats.shareLinks)
            assertEquals(120, stats.mediaCache)
            assertEquals(listOf(Day("2026-12-10", 2), Day("2026-12-11", 0)), stats.signups30d)
            assertEquals(listOf(Day("2026-12-10", 5)), stats.items30d)
            assertEquals(listOf(Counted("Drama", 12)), stats.topGenres)
            mine("GET /admin/stats")
            assertNull(server.seen.single().query)
        }

    @Test
    fun aFreshOverviewBypassesTheServersCache() =
        runTest {
            server.answer = { detail(404, "Not Found") }
            server.api().adminStats(fresh = true)
            assertEquals("fresh=true", server.seen.single().query)
        }

    @Test
    fun anotherPersonIsToldTheyHaveNoAccessBecauseTheServerAnswers404() =
        runTest {
            server.answer = { detail(404, "Not Found") }
            val failed = server.api().adminStats().failure()
            assertEquals(404, failed.status)
            assertEquals(NOT_ADMIN, failed.message)
            assertEquals(
                NOT_ADMIN,
                server
                    .api()
                    .adminSystem()
                    .failure()
                    .message,
            )
            assertEquals(
                NOT_ADMIN,
                server
                    .api()
                    .adminUsers(UserQuery())
                    .failure()
                    .message,
            )
            assertEquals(
                NOT_ADMIN,
                server
                    .api()
                    .adminShareLinks("")
                    .failure()
                    .message,
            )
            assertEquals(
                NOT_ADMIN,
                server
                    .api()
                    .adminMediaCache("", null)
                    .failure()
                    .message,
            )
            assertEquals(
                NOT_ADMIN,
                server
                    .api()
                    .adminAudit()
                    .failure()
                    .message,
            )
        }

    @Test
    fun otherFailuresKeepTheServersWords() =
        runTest {
            server.answer = { detail(500, "boom") }
            assertEquals(
                500,
                server
                    .api()
                    .adminStats()
                    .failure()
                    .status,
            )
            assertFalse(
                server
                    .api()
                    .adminStats()
                    .failure()
                    .message == NOT_ADMIN,
            )
        }

    @Test
    fun usersAreListedWithTheirFiltersAndPaged() =
        runTest {
            server.answer =
                {
                    json(
                        page("users", "${userJson()},${userJson("u2", "bo@example.com", "admin", "2026-12-05T10:00:00Z")}", 40, true),
                    )
                }
            val query = UserQuery(text = " @ada ", role = Role.Admin, status = Standing.Suspended, sort = UserSort.LastLogin)
            val users = server.api().adminUsers(query, offset = 25).value()
            assertEquals(40, users.total)
            assertTrue(users.more)
            assertEquals(2, users.items.size)
            val ada = users.items[0]
            assertEquals("u1", ada.id)
            assertEquals("ada@example.com", ada.email)
            assertEquals("Ada", ada.name)
            assertNull(ada.image)
            assertEquals("ada", ada.handle)
            assertFalse(ada.admin)
            assertFalse(ada.suspended)
            assertEquals(1_796_119_200_000, ada.createdAt)
            assertEquals(1_796_891_400_500, ada.lastLoginAt)
            assertEquals(7, ada.itemCount)
            assertTrue(users.items[1].admin)
            assertTrue(users.items[1].suspended)
            val seen = server.seen.single()
            assertEquals("/admin/users", seen.path)
            assertEquals("q=%40ada&role=admin&status=suspended&sort=lastLogin&limit=25&offset=25", seen.query)
        }

    @Test
    fun anUnfilteredListAsksOnlyForAPage() =
        runTest {
            server.answer = { json(page("users", "", 0)) }
            val users = server.api().adminUsers(UserQuery()).value()
            assertTrue(users.items.isEmpty())
            assertFalse(users.more)
            assertEquals("sort=newest&limit=25&offset=0", server.seen.single().query)
        }

    @Test
    fun aPersonsPageHasCountsLinksAndRecentTitles() =
        runTest {
            server.answer = {
                json(
                    """{"user":${userJson()},
                    "counts":{"items":7,"favorites":2,"friends":3,"pendingRequests":1,"messagesSent":10,"messagesReceived":12,"shareLinks":1},
                    "itemsByMediaType":{"movie":5,"tv":2},
                    "shareLinks":[{"id":"l1","slug":"heat","label":null,"statuses":["watched"],"mediaTypes":[],"favoritesOnly":true,
                        "createdAt":"2026-12-01T10:00:00Z"}],
                    "recentItems":[{"id":"w1","title":"Heat","mediaType":"movie","status":"watched","year":1995,"coverUrl":null,
                        "favorite":true,"updatedAt":"2026-12-02T10:00:00Z"}]}""",
                )
            }
            val detail = server.api().adminUser("u 1").value()
            assertEquals("ada@example.com", detail.user.email)
            assertEquals(7, detail.counts.getValue("items"))
            assertEquals(12, detail.counts.getValue("messagesReceived"))
            assertEquals(mapOf("movie" to 5, "tv" to 2), detail.byType)
            assertEquals(
                listOf(UserLink("l1", "heat", null, listOf("watched"), emptyList(), true, 1_796_119_200_000)),
                detail.links,
            )
            assertEquals(
                listOf(RecentTitle("w1", "Heat", "movie", "watched", 1995, true)),
                detail.recent,
            )
            mine("GET /admin/users/u%201")
        }

    @Test
    fun aMissingPersonIsNotMistakenForNoAccess() =
        runTest {
            server.answer = { detail(404, "User not found") }
            assertEquals(
                "User not found",
                server
                    .api()
                    .adminUser("nobody")
                    .failure()
                    .message,
            )
        }

    @Test
    fun aRoleAndASuspensionAreEachOneRequestAndAnswerWithTheUpdatedPerson() =
        runTest {
            server.answer = { json(userJson(role = "admin")) }
            assertTrue(
                server
                    .api()
                    .adminSetRole("u1", Role.Admin)
                    .value()
                    .admin,
            )
            assertEquals("""{"role":"admin"}""", server.seen.last().body)
            assertEquals("PATCH", server.seen.last().method)
            assertEquals("/admin/users/u1", server.seen.last().path)
            server.api().adminSetRole("u1", Role.User)
            assertEquals("""{"role":"user"}""", server.seen.last().body)
            server.api().adminSetSuspended("u1", true)
            assertEquals("""{"disabled":true}""", server.seen.last().body)
            server.api().adminSetSuspended("u1", false)
            assertEquals("""{"disabled":false}""", server.seen.last().body)
        }

    @Test
    fun theServersRefusalsAreShownAsItSaidThem() =
        runTest {
            server.answer = { detail(400, "At least one active admin must remain") }
            assertEquals(
                "At least one active admin must remain",
                server
                    .api()
                    .adminSetRole("u1", Role.User)
                    .failure()
                    .message,
            )
            server.answer = { detail(400, "You cannot change your own role or suspend yourself") }
            assertEquals(
                "You cannot change your own role or suspend yourself",
                server
                    .api()
                    .adminSetSuspended("u1", true)
                    .failure()
                    .message,
            )
        }

    @Test
    fun sessionsAreRevokedWithAPost() =
        runTest {
            server.answer = { json("""{"ok":true}""") }
            assertEquals(Unit, server.api().adminRevokeSessions("u1").value())
            assertEquals("POST /admin/users/u1/revoke-sessions", server.seen.single().let { "${it.method} ${it.path}" })
        }

    @Test
    fun deletingAPersonSendsTheTypedEmail() =
        runTest {
            server.answer = { json("""{"ok":true}""") }
            assertEquals(Unit, server.api().adminDeleteUser("u1", " ada@example.com ").value())
            val seen = server.seen.single()
            assertEquals("DELETE /admin/users/u1", "${seen.method} ${seen.path}")
            assertEquals("""{"confirmEmail":"ada@example.com"}""", seen.body)
            server.answer = { detail(400, "Type the account's email address to confirm deletion") }
            assertEquals(
                "Type the account's email address to confirm deletion",
                server
                    .api()
                    .adminDeleteUser("u1", "x")
                    .failure()
                    .message,
            )
        }

    @Test
    fun everyonesShareLinksAreListedWithTheirOwners() =
        runTest {
            server.answer = {
                json(
                    page(
                        "links",
                        """{"id":"l1","slug":"heat","label":"Heat","statuses":[],"mediaTypes":["movie"],"favoritesOnly":false,
                        "createdAt":"2026-12-01T10:00:00Z",
                        "owner":{"id":"u1","email":"ada@example.com","handle":null,"name":null,"suspended":true}}""",
                        1,
                    ),
                )
            }
            val links = server.api().adminShareLinks(" heat ", offset = 50).value()
            assertEquals(1, links.total)
            val link = links.items.single()
            assertEquals("l1", link.id)
            assertEquals("heat", link.slug)
            assertEquals("Heat", link.label)
            assertEquals(emptyList<String>(), link.statuses)
            assertEquals(listOf("movie"), link.mediaTypes)
            assertFalse(link.favoritesOnly)
            assertEquals(1_796_119_200_000, link.createdAt)
            assertEquals(LinkOwner("u1", "ada@example.com", null, null, true), link.owner)
            assertEquals("q=heat&limit=25&offset=50", server.seen.single().query)
        }

    @Test
    fun aLinkIsRevokedByIdAndAMissingOneSaysSo() =
        runTest {
            server.answer = { json("""{"ok":true}""") }
            assertEquals(Unit, server.api().adminRevokeShareLink("l1").value())
            assertEquals("DELETE /admin/share-links/l1", server.seen.single().let { "${it.method} ${it.path}" })
            server.answer = { detail(404, "Share link not found") }
            assertEquals(
                "Share link not found",
                server
                    .api()
                    .adminRevokeShareLink("l1")
                    .failure()
                    .message,
            )
        }

    @Test
    fun theMediaCacheIsListedWithItsFreshness() =
        runTest {
            server.answer = {
                json(
                    page(
                        "entries",
                        """{"id":"m1","title":"Heat","mediaType":"movie","year":1995,"coverUrl":"https://x/h.jpg","genres":["Crime"],
                        "description":"d","runtime":170,"tmdbId":949,"updatedAt":"2026-12-02T10:00:00Z","fresh":true},
                        {"id":"m2","title":"Odd","mediaType":"tv","year":null,"coverUrl":null,"genres":[],"description":null,
                        "runtime":null,"tmdbId":null,"updatedAt":null,"fresh":false}""",
                        2,
                    ),
                )
            }
            val entries =
                server
                    .api()
                    .adminMediaCache("heat", MediaKind.Movie)
                    .value()
                    .items
            assertEquals(
                CacheEntry("m1", "Heat", "movie", 1995, listOf("Crime"), 949, 1_796_205_600_000, true),
                entries[0],
            )
            assertEquals(CacheEntry("m2", "Odd", "tv", null, emptyList(), null, null, false), entries[1])
            assertEquals("q=heat&mediaType=movie&limit=25&offset=0", server.seen.single().query)
        }

    @Test
    fun aCacheEntryIsDeletedAndTheCacheFlushedByScope() =
        runTest {
            server.answer = { json("""{"ok":true,"deleted":4}""") }
            assertEquals(Unit, server.api().adminDeleteCacheEntry("m1").value())
            assertEquals("DELETE /admin/media-cache/m1", server.seen.last().let { "${it.method} ${it.path}" })
            assertEquals(4, server.api().adminFlushCache(FlushScope.Catalogue).value())
            assertEquals("POST /admin/cache/flush", server.seen.last().let { "${it.method} ${it.path}" })
            assertEquals("""{"scope":"catalogue"}""", server.seen.last().body)
            server.api().adminFlushCache(FlushScope.Stats)
            assertEquals("""{"scope":"stats"}""", server.seen.last().body)
            server.api().adminFlushCache(FlushScope.All)
            assertEquals("""{"scope":"all"}""", server.seen.last().body)
            server.answer = { detail(503, "Redis is unavailable") }
            assertEquals(
                "Redis is unavailable",
                server
                    .api()
                    .adminFlushCache(FlushScope.All)
                    .failure()
                    .message,
            )
        }

    @Test
    fun theAuditLogIsReadNewestFirstWithDetailsAsText() =
        runTest {
            server.answer = {
                json(
                    page(
                        "entries",
                        """{"id":"a1","actorId":"u9","actorEmail":"root@example.com","action":"user.role","targetType":"user",
                        "targetId":"u1","details":{"email":"ada@example.com","from":"user","to":"admin","n":3,"nested":{"a":1}},
                        "createdAt":"2026-12-11T10:00:00Z"},
                        {"id":"a2","actorId":null,"actorEmail":"gone@example.com","action":"cache.flush","targetType":"cache",
                        "targetId":null,"details":{},"createdAt":"2026-12-10T10:00:00Z"}""",
                        2,
                    ),
                )
            }
            val log = server.api().adminAudit(action = "user", targetId = "u1", offset = 50).value()
            val first = log.items[0]
            assertEquals("a1", first.id)
            assertEquals("root@example.com", first.actorEmail)
            assertEquals("user.role", first.action)
            assertEquals("user", first.targetType)
            assertEquals("u1", first.targetId)
            assertEquals(
                mapOf("email" to "ada@example.com", "from" to "user", "to" to "admin", "n" to "3", "nested" to """{"a":1}"""),
                first.details,
            )
            assertEquals(1_796_983_200_000, first.at)
            assertNull(log.items[1].targetId)
            assertTrue(log.items[1].details.isEmpty())
            assertEquals("action=user&targetId=u1&limit=50&offset=50", server.seen.single().query)
        }

    @Test
    fun anAuditLogWithNoFiltersAsksForAPage() =
        runTest {
            server.answer = { json(page("entries", "", 0)) }
            server.api().adminAudit()
            assertEquals("limit=50&offset=0", server.seen.single().query)
        }

    @Test
    fun theSystemPageReadsServerHealth() =
        runTest {
            server.answer = {
                json(
                    """{"version":"1.4.0","environment":"production","goVersion":"go1.25","startedAt":"2026-12-10T10:00:00Z",
                    "uptimeSeconds":93784,"goroutines":18,"memoryMB":42,"queue":{"pending":1,"capacity":64},
                    "catalogue":{"configured":true},"mail":{"configured":false},
                    "database":{"ok":true,"version":"17.2","size":"12 MB","migrations":["0001","0002"],
                        "pool":{"total":4,"idle":3,"inUse":1,"max":10}},
                    "redis":{"ok":false,"info":{"redis_version":"8.0","used_memory_human":"1M"}}}""",
                )
            }
            val system = server.api().adminSystem().value()
            assertEquals("1.4.0", system.version)
            assertEquals("production", system.environment)
            assertEquals("go1.25", system.goVersion)
            assertEquals(1_796_896_800_000, system.startedAt)
            assertEquals(93_784, system.uptimeSeconds)
            assertEquals(18, system.goroutines)
            assertEquals(42, system.memoryMb)
            assertEquals(1, system.queuePending)
            assertEquals(64, system.queueCapacity)
            assertTrue(system.catalogueConfigured)
            assertFalse(system.mailConfigured)
            assertTrue(system.databaseOk)
            assertEquals("17.2", system.databaseVersion)
            assertEquals("12 MB", system.databaseSize)
            assertEquals(listOf("0001", "0002"), system.migrations)
            assertEquals(Pool(4, 3, 1, 10), system.pool)
            assertFalse(system.redisOk)
            assertEquals(mapOf("redis_version" to "8.0", "used_memory_human" to "1M"), system.redisInfo)
        }

    @Test
    fun aSystemWithNoMigrationsRecordedIsStillRead() =
        runTest {
            server.answer = {
                json(
                    """{"version":"1","environment":"dev","goVersion":"g","startedAt":"2026-12-10T10:00:00Z","uptimeSeconds":1,
                    "goroutines":1,"memoryMB":1,"queue":{"pending":0,"capacity":1},"catalogue":{"configured":false},
                    "mail":{"configured":false},
                    "database":{"ok":false,"version":"","size":"","migrations":null,"pool":{"total":0,"idle":0,"inUse":0,"max":0}},
                    "redis":{"ok":false,"info":{}}}""",
                )
            }
            assertTrue(
                server
                    .api()
                    .adminSystem()
                    .value()
                    .migrations
                    .isEmpty(),
            )
        }

    @Test
    fun offlineIsSaidPlainly() =
        runTest {
            val api = server.api(address = "http://127.0.0.1:1/api/v1")
            assertEquals(ApiResult.Offline, api.adminStats())
            assertEquals(ApiResult.Offline, api.adminUsers(UserQuery()))
        }
}
