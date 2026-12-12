package app.lumiere.core.admin

import app.lumiere.core.api.ApiResult
import app.lumiere.core.api.LumiereApi
import app.lumiere.core.api.required
import app.lumiere.core.media.int
import app.lumiere.core.media.list
import app.lumiere.core.media.strings
import app.lumiere.core.media.text
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.OffsetDateTime

private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

/** Rows a list asks for at a time; the audit log's pages are larger, as on the web. */
const val PAGE = 25
const val AUDIT_PAGE = 50

suspend fun LumiereApi.adminStats(fresh: Boolean = false): ApiResult<AdminStats> =
    admin("GET", "admin/stats", query = if (fresh) mapOf("fresh" to "true") else emptyMap(), read = ::statsOf)

suspend fun LumiereApi.adminSystem(): ApiResult<SystemInfo> = admin("GET", "admin/system", read = ::systemOf)

suspend fun LumiereApi.adminUsers(
    query: UserQuery,
    offset: Int = 0,
): ApiResult<Paged<AdminUser>> {
    val asked = linkedMapOf<String, String>()
    query.text
        .trim()
        .takeIf { it.isNotEmpty() }
        ?.let { asked["q"] = it }
    query.role?.let { asked["role"] = it.wire }
    query.status?.let { asked["status"] = it.wire }
    asked["sort"] = query.sort.wire
    return admin("GET", "admin/users", query = asked + paging(PAGE, offset)) { pagedOf(it, "users", ::userOf) }
}

/** One person's page. A missing person is the server's own "User not found", not a lack of access. */
suspend fun LumiereApi.adminUser(id: String): ApiResult<UserDetail> = call("GET", "admin/users/$id", read = ::detailOf)

suspend fun LumiereApi.adminSetRole(
    id: String,
    role: Role,
): ApiResult<AdminUser> = call("PATCH", "admin/users/$id", buildJsonObject { put("role", role.wire) }.body(), read = ::userOf)

suspend fun LumiereApi.adminSetSuspended(
    id: String,
    suspended: Boolean,
): ApiResult<AdminUser> = call("PATCH", "admin/users/$id", buildJsonObject { put("disabled", suspended) }.body(), read = ::userOf)

suspend fun LumiereApi.adminRevokeSessions(id: String): ApiResult<Unit> = call("POST", "admin/users/$id/revoke-sessions", emptyBody()) {}

/** Deletes a person and everything they own; the server checks [email] against theirs. */
suspend fun LumiereApi.adminDeleteUser(
    id: String,
    email: String,
): ApiResult<Unit> = call("DELETE", "admin/users/$id", buildJsonObject { put("confirmEmail", email.trim()) }.body()) {}

suspend fun LumiereApi.adminShareLinks(
    text: String,
    offset: Int = 0,
): ApiResult<Paged<AdminLink>> {
    val asked = linkedMapOf<String, String>()
    text.trim().takeIf { it.isNotEmpty() }?.let { asked["q"] = it }
    return admin("GET", "admin/share-links", query = asked + paging(PAGE, offset)) { pagedOf(it, "links", ::linkOf) }
}

suspend fun LumiereApi.adminRevokeShareLink(id: String): ApiResult<Unit> = call("DELETE", "admin/share-links/$id", emptyBody()) {}

suspend fun LumiereApi.adminMediaCache(
    text: String,
    kind: MediaKind?,
    offset: Int = 0,
): ApiResult<Paged<CacheEntry>> {
    val asked = linkedMapOf<String, String>()
    text.trim().takeIf { it.isNotEmpty() }?.let { asked["q"] = it }
    kind?.let { asked["mediaType"] = it.wire }
    return admin("GET", "admin/media-cache", query = asked + paging(PAGE, offset)) { pagedOf(it, "entries", ::cacheOf) }
}

suspend fun LumiereApi.adminDeleteCacheEntry(id: String): ApiResult<Unit> = call("DELETE", "admin/media-cache/$id", emptyBody()) {}

/** Flushes [scope]; says how many keys went. */
suspend fun LumiereApi.adminFlushCache(scope: FlushScope): ApiResult<Int> =
    call("POST", "admin/cache/flush", buildJsonObject { put("scope", scope.wire) }.body()) { it.required("deleted").toInt() }

suspend fun LumiereApi.adminAudit(
    action: String = "",
    targetId: String = "",
    offset: Int = 0,
): ApiResult<Paged<AuditEntry>> {
    val asked = linkedMapOf<String, String>()
    action.trim().takeIf { it.isNotEmpty() }?.let { asked["action"] = it }
    targetId.trim().takeIf { it.isNotEmpty() }?.let { asked["targetId"] = it }
    return admin("GET", "admin/audit-log", query = asked + paging(AUDIT_PAGE, offset)) { pagedOf(it, "entries", ::auditOf) }
}

// The admin section answers 404 to everyone else, so there a 404 means "not an admin".
private suspend fun <T> LumiereApi.admin(
    method: String,
    path: String,
    query: Map<String, String> = emptyMap(),
    read: (JsonElement) -> T,
): ApiResult<T> {
    val answer = call(method, path, null, query, read = read)
    return if (answer is ApiResult.Failure && answer.status == 404) answer.copy(message = NOT_ADMIN) else answer
}

private fun paging(
    limit: Int,
    offset: Int,
) = mapOf("limit" to "$limit", "offset" to "$offset")

private fun emptyBody(): RequestBody = buildJsonObject {}.body()

private fun JsonElement.body(): RequestBody = toString().toRequestBody(JSON_TYPE)

private fun <T> pagedOf(
    json: JsonElement,
    key: String,
    read: (JsonElement) -> T,
) = Paged(
    json.list(key).map(read),
    json.required("total").toInt(),
    json.jsonObject
        .getValue("has_more")
        .jsonPrimitive.boolean,
)

private fun instant(time: String): Long = OffsetDateTime.parse(time).toInstant().toEpochMilli()

private fun millis(time: String?): Long? = time?.let(::instant)

private fun flag(
    json: JsonElement,
    name: String,
) = json.jsonObject
    .getValue(name)
    .jsonPrimitive.boolean

private fun counted(json: JsonElement) = Counted(json.required("key"), json.required("count").toInt())

private fun day(json: JsonElement) = Day(json.required("day"), json.required("count").toInt())

private fun count(
    json: JsonElement,
    name: String,
) = json.required(name).toInt()

private fun statsOf(json: JsonElement): AdminStats {
    val users = json.jsonObject.getValue("users")
    val items = json.jsonObject.getValue("items")
    val social = json.jsonObject.getValue("social")
    return AdminStats(
        users =
            UserStats(
                count(users, "total"),
                count(users, "admins"),
                count(users, "suspended"),
                count(users, "new7d"),
                count(users, "new30d"),
                count(users, "active7d"),
                count(users, "withHandle"),
            ),
        items =
            ItemStats(
                count(items, "total"),
                items.list("byMediaType").map(::counted),
                items.list("byStatus").map(::counted),
                count(items, "new7d"),
            ),
        social =
            SocialStats(
                count(social, "friendships"),
                count(social, "pendingRequests"),
                count(social, "messages"),
                count(social, "messages7d"),
            ),
        shareLinks = count(json, "shareLinks"),
        mediaCache = count(json, "mediaCache"),
        signups30d = json.list("signups30d").map(::day),
        items30d = json.list("items30d").map(::day),
        topGenres = json.list("topGenres").map(::counted),
    )
}

private fun userOf(json: JsonElement) =
    AdminUser(
        id = json.required("id"),
        email = json.required("email"),
        name = json.text("name"),
        image = json.text("image"),
        handle = json.text("handle"),
        admin = json.text("role") == "admin",
        createdAt = millis(json.text("createdAt")),
        disabledAt = millis(json.text("disabledAt")),
        lastLoginAt = millis(json.text("lastLoginAt")),
        itemCount = count(json, "itemCount"),
    )

private fun detailOf(json: JsonElement): UserDetail {
    fun numbers(name: String) =
        json.jsonObject
            .getValue(name)
            .jsonObject
            .mapValues { it.value.jsonPrimitive.int }
    return UserDetail(
        user = userOf(json.jsonObject.getValue("user")),
        counts = numbers("counts"),
        byType = numbers("itemsByMediaType"),
        links =
            json.list("shareLinks").map {
                UserLink(
                    it.required("id"),
                    it.required("slug"),
                    it.text("label"),
                    it.strings("statuses"),
                    it.strings("mediaTypes"),
                    flag(it, "favoritesOnly"),
                    millis(it.text("createdAt")),
                )
            },
        recent =
            json.list("recentItems").map {
                RecentTitle(
                    it.required("id"),
                    it.required("title"),
                    it.required("mediaType"),
                    it.required("status"),
                    it.int("year"),
                    flag(it, "favorite"),
                )
            },
    )
}

private fun linkOf(json: JsonElement): AdminLink {
    val owner = json.jsonObject.getValue("owner")
    return AdminLink(
        id = json.required("id"),
        slug = json.required("slug"),
        label = json.text("label"),
        statuses = json.strings("statuses"),
        mediaTypes = json.strings("mediaTypes"),
        favoritesOnly = flag(json, "favoritesOnly"),
        createdAt = millis(json.text("createdAt")),
        owner =
            LinkOwner(
                owner.required("id"),
                owner.required("email"),
                owner.text("handle"),
                owner.text("name"),
                flag(owner, "suspended"),
            ),
    )
}

private fun cacheOf(json: JsonElement) =
    CacheEntry(
        id = json.required("id"),
        title = json.required("title"),
        mediaType = json.required("mediaType"),
        year = json.int("year"),
        genres = json.strings("genres"),
        tmdbId = json.int("tmdbId"),
        updatedAt = millis(json.text("updatedAt")),
        fresh = flag(json, "fresh"),
    )

private fun auditOf(json: JsonElement) =
    AuditEntry(
        id = json.required("id"),
        actorEmail = json.required("actorEmail"),
        action = json.required("action"),
        targetType = json.required("targetType"),
        targetId = json.text("targetId"),
        details =
            json.jsonObject
                .getValue("details")
                .jsonObject
                .mapValues { (_, value) -> if (value is JsonPrimitive) value.content else value.toString() },
        at = instant(json.required("createdAt")),
    )

private fun systemOf(json: JsonElement): SystemInfo {
    val queue = json.jsonObject.getValue("queue")
    val database = json.jsonObject.getValue("database")
    val pool = database.jsonObject.getValue("pool")
    val redis = json.jsonObject.getValue("redis")
    return SystemInfo(
        version = json.required("version"),
        environment = json.required("environment"),
        goVersion = json.required("goVersion"),
        startedAt = instant(json.required("startedAt")),
        uptimeSeconds = count(json, "uptimeSeconds"),
        goroutines = count(json, "goroutines"),
        memoryMb = count(json, "memoryMB"),
        queuePending = count(queue, "pending"),
        queueCapacity = count(queue, "capacity"),
        catalogueConfigured = flag(json.jsonObject.getValue("catalogue"), "configured"),
        mailConfigured = flag(json.jsonObject.getValue("mail"), "configured"),
        databaseOk = flag(database, "ok"),
        databaseVersion = database.required("version"),
        databaseSize = database.required("size"),
        migrations = database.strings("migrations"),
        pool = Pool(count(pool, "total"), count(pool, "idle"), count(pool, "inUse"), count(pool, "max")),
        redisOk = flag(redis, "ok"),
        redisInfo =
            redis.jsonObject
                .getValue("info")
                .jsonObject
                .mapValues { it.value.jsonPrimitive.content },
    )
}
