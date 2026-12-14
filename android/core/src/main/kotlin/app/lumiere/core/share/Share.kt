package app.lumiere.core.share

import app.lumiere.core.model.Item
import app.lumiere.core.model.MediaType
import app.lumiere.core.model.Status
import app.lumiere.core.progress.EpisodeRef
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The most links one account may have (the server's limit). */
const val MAX_SHARE_LINKS = 20

// The server's rules (services/api/internal/validate).
private val SLUG_LENGTH = 3..32
private const val LABEL_MAX = 80
private val SLUG = Regex("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?")
private val RESERVED =
    setOf(
        "about",
        "admin",
        "ai",
        "api",
        "auth",
        "dashboard",
        "discovery",
        "help",
        "library",
        "login",
        "logout",
        "lumiere",
        "new",
        "null",
        "profile",
        "public",
        "register",
        "settings",
        "share",
        "social",
        "static",
        "support",
        "undefined",
        "watchlist",
        "wishlist",
    )

/**
 * Which titles a link shows. An empty set means no filter on that side, as on
 * the web, so a link with nothing chosen shows the whole library.
 */
data class ShareFilter(
    val statuses: Set<Status> = emptySet(),
    val mediaTypes: Set<MediaType> = emptySet(),
    val favoritesOnly: Boolean = false,
) {
    val everything: Boolean get() = statuses.isEmpty() && mediaTypes.isEmpty() && !favoritesOnly

    fun matches(item: Item): Boolean =
        (statuses.isEmpty() || item.status in statuses) &&
            (mediaTypes.isEmpty() || item.mediaType in mediaTypes) &&
            (!favoritesOnly || item.favorite)

    /** "Watched, Watching · Movies · Favourites", or "Everything". */
    fun describe(): String =
        listOfNotNull(
            statuses.sortedBy { it.ordinal }.joinToString { it.label }.ifEmpty { null },
            mediaTypes.sortedBy { it.ordinal }.joinToString { it.label }.ifEmpty { null },
            "Favourites".takeIf { favoritesOnly },
        ).joinToString(" · ").ifEmpty { "Everything" }
}

/** A link the signed-in person has made. [createdAt] and [updatedAt] are epoch milliseconds. */
data class ShareLink(
    val id: String,
    val slug: String,
    val label: String?,
    val filter: ShareFilter,
    val createdAt: Long,
    val updatedAt: Long,
)

/** What is typed to make or change a link. */
data class ShareDraft(
    val slug: String,
    val label: String,
    val filter: ShareFilter,
)

enum class ShareField { SLUG, LABEL }

/** A handle as the server keeps it: no spaces round it, all lower case. */
fun normalSlug(typed: String): String = typed.trim().lowercase()

/** What is wrong with a handle or label, by field, before anything is sent; empty when it can go. */
fun shareProblems(
    slug: String,
    label: String,
): Map<ShareField, String> =
    buildMap {
        val handle = normalSlug(slug)
        if (handle.codePointCount(0, handle.length) !in SLUG_LENGTH) {
            put(ShareField.SLUG, "Use ${SLUG_LENGTH.first} to ${SLUG_LENGTH.last} characters")
        } else if (!SLUG.matches(handle)) {
            put(ShareField.SLUG, "Use only lowercase letters, numbers and hyphens, starting and ending with a letter or number")
        } else if (handle in RESERVED) {
            put(ShareField.SLUG, "'$handle' is reserved. Choose another handle")
        }
        if (label.trim().codePointCount(0, label.trim().length) >
            LABEL_MAX
        ) {
            put(ShareField.LABEL, "Keep the label to $LABEL_MAX characters")
        }
    }

/** The server's field errors, put on the form's fields. */
fun shareFieldsOf(fields: Map<String, String>): Map<ShareField, String> =
    fields.mapNotNull { (name, message) -> SHARE_FIELDS[name]?.let { it to message } }.toMap()

private val SHARE_FIELDS = mapOf("slug" to ShareField.SLUG, "label" to ShareField.LABEL)

/** The handle in a share link ("https://host/share/heat-fans"), or null if [link] is not one. */
fun shareSlug(link: String?): String? {
    val url = link?.toHttpUrlOrNull() ?: return null
    val segments = url.pathSegments
    val path = if (segments.lastOrNull() == "") segments.dropLast(1) else segments
    if (path.size != 2 || path[0] != "share") return null
    return path[1].lowercase()
}

/** The address to hand out for [slug], on the web app at [webHost]. */
fun shareAddress(
    webHost: String,
    slug: String,
): String = "https://$webHost/share/$slug"

/** A title on a public list. It has no notes: the server never sends them, and there is nowhere here to put them. */
data class PublicItem(
    val id: String,
    val title: String,
    val mediaType: MediaType,
    val status: Status,
    val favorite: Boolean,
    val genres: List<String>,
    val description: String?,
    val year: Int?,
    val endYear: Int?,
    val runtime: Int?,
    val coverUrl: String?,
    /** The furthest episode its owner has ticked. */
    val lastEpisode: EpisodeRef? = null,
)

/** What a share link shows: whose it is, what it filters by, and the titles. [total] counts them all. */
data class PublicList(
    val slug: String,
    val label: String?,
    val ownerName: String?,
    val ownerImage: String?,
    val filter: ShareFilter,
    val items: List<PublicItem>,
    val total: Int,
)
