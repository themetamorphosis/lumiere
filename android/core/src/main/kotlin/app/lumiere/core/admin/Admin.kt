package app.lumiere.core.admin

/** What every admin call says to someone who is not an admin: the server answers 404, so the section is not there. */
const val NOT_ADMIN = "You do not have access to the admin panel."

data class Counted(
    val key: String,
    val count: Int,
)

data class Day(
    val day: String,
    val count: Int,
)

data class UserStats(
    val total: Int,
    val admins: Int,
    val suspended: Int,
    val new7d: Int,
    val new30d: Int,
    val active7d: Int,
    val withHandle: Int,
)

data class ItemStats(
    val total: Int,
    val byMediaType: List<Counted>,
    val byStatus: List<Counted>,
    val new7d: Int,
)

data class SocialStats(
    val friendships: Int,
    val pendingRequests: Int,
    val messages: Int,
    val messages7d: Int,
)

/** The Overview page: counts, and the last 30 days of signups and new titles. */
data class AdminStats(
    val users: UserStats,
    val items: ItemStats,
    val social: SocialStats,
    val shareLinks: Int,
    val mediaCache: Int,
    val signups30d: List<Day>,
    val items30d: List<Day>,
    val topGenres: List<Counted>,
)

data class AdminUser(
    val id: String,
    val email: String,
    val name: String?,
    val image: String?,
    val handle: String?,
    val admin: Boolean,
    val createdAt: Long?,
    val disabledAt: Long?,
    val lastLoginAt: Long?,
    val itemCount: Int,
) {
    val suspended: Boolean get() = disabledAt != null
}

/** A link one person made, as their page lists it. */
data class UserLink(
    val id: String,
    val slug: String,
    val label: String?,
    val statuses: List<String>,
    val mediaTypes: List<String>,
    val favoritesOnly: Boolean,
    val createdAt: Long?,
)

data class RecentTitle(
    val id: String,
    val title: String,
    val mediaType: String,
    val status: String,
    val year: Int?,
    val favorite: Boolean,
)

/** One person's page: their counts, links and latest titles. */
data class UserDetail(
    val user: AdminUser,
    val counts: Map<String, Int>,
    val byType: Map<String, Int>,
    val links: List<UserLink>,
    val recent: List<RecentTitle>,
)

data class LinkOwner(
    val id: String,
    val email: String,
    val handle: String?,
    val name: String?,
    val suspended: Boolean,
)

/** A share link of anyone, with who owns it. */
data class AdminLink(
    val id: String,
    val slug: String,
    val label: String?,
    val statuses: List<String>,
    val mediaTypes: List<String>,
    val favoritesOnly: Boolean,
    val createdAt: Long?,
    val owner: LinkOwner,
)

data class CacheEntry(
    val id: String,
    val title: String,
    val mediaType: String,
    val year: Int?,
    val genres: List<String>,
    val tmdbId: Int?,
    val updatedAt: Long?,
    val fresh: Boolean,
)

data class AuditEntry(
    val id: String,
    val actorEmail: String,
    val action: String,
    val targetType: String,
    val targetId: String?,
    val details: Map<String, String>,
    val at: Long,
)

data class Pool(
    val total: Int,
    val idle: Int,
    val inUse: Int,
    val max: Int,
)

/** The System page: how the server is doing. */
data class SystemInfo(
    val version: String,
    val environment: String,
    val goVersion: String,
    val startedAt: Long,
    val uptimeSeconds: Int,
    val goroutines: Int,
    val memoryMb: Int,
    val queuePending: Int,
    val queueCapacity: Int,
    val catalogueConfigured: Boolean,
    val mailConfigured: Boolean,
    val databaseOk: Boolean,
    val databaseVersion: String,
    val databaseSize: String,
    val migrations: List<String>,
    val pool: Pool,
    val redisOk: Boolean,
    val redisInfo: Map<String, String>,
)

/** One page of a list, and whether the server has more after it. */
data class Paged<T>(
    val items: List<T>,
    val total: Int,
    val more: Boolean,
) {
    operator fun plus(next: Paged<T>) = Paged(items + next.items, next.total, next.more)
}

/** A role to filter by, or to give. */
enum class Role(
    val wire: String,
    val label: String,
) {
    User("user", "Members"),
    Admin("admin", "Admins"),
    ;

    companion object {
        fun label(role: Role?) = role?.label ?: "Anyone"
    }
}

enum class Standing(
    val wire: String,
    val label: String,
) {
    Active("active", "Active"),
    Suspended("suspended", "Suspended"),
    ;

    companion object {
        fun label(standing: Standing?) = standing?.label ?: "Any status"
    }
}

enum class MediaKind(
    val wire: String,
    val label: String,
) {
    Movie("movie", "Movies"),
    Tv("tv", "TV"),
    Anime("anime", "Anime"),
    ;

    companion object {
        fun label(kind: MediaKind?) = kind?.label ?: "All kinds"
    }
}

enum class UserSort(
    val wire: String,
    val label: String,
) {
    Newest("newest", "Newest"),
    Oldest("oldest", "Oldest"),
    Email("email", "Email"),
    LastLogin("lastLogin", "Last sign-in"),
}

/** How the Users list is searched, filtered and ordered. */
data class UserQuery(
    val text: String = "",
    val role: Role? = null,
    val status: Standing? = null,
    val sort: UserSort = UserSort.Newest,
)

/** What a cache flush clears. */
enum class FlushScope(
    val wire: String,
    val label: String,
    val effect: String,
) {
    Catalogue("catalogue", "Catalogue", "Cached lookups from TMDB are dropped and fetched again when needed."),
    Stats("stats", "Overview", "The cached overview numbers are recalculated on the next look."),
    All("all", "Everything", "Catalogue lookups, overview numbers and unread counts are all dropped."),
}
