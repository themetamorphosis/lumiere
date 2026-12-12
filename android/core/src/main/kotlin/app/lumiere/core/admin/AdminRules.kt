package app.lumiere.core.admin

/** What an admin can do to one person. */
enum class UserAction(
    val label: String,
    val question: String,
    val effect: String,
    val done: String,
    val destructive: Boolean = false,
) {
    MakeAdmin("Make admin", "Make this person an admin?", "They will see and can use everything in the admin panel.", "Role changed"),
    MakeUser("Remove admin", "Remove this person's admin role?", "They will lose access to the admin panel.", "Role changed"),
    Suspend("Suspend", "Suspend this account?", "They are signed out everywhere and cannot sign in until restored.", "Account suspended"),
    Restore("Restore", "Restore this account?", "They can sign in again.", "Account restored"),
    SignOut(
        "Sign out everywhere",
        "Sign this person out everywhere?",
        "Every session they have is ended; they can sign in again.",
        "Signed out everywhere",
    ),
    Delete(
        "Delete",
        "Delete this account?",
        "Their library, links and messages are removed for good.",
        "Account deleted",
        destructive = true,
    ),
}

/**
 * The actions offered on [target] to the admin [actorId]. Nobody acts on themselves from here;
 * that the last admin stays is the server's rule, and its message is shown when it refuses.
 */
fun actionsFor(
    actorId: String,
    target: AdminUser,
): List<UserAction> {
    if (target.id == actorId) return emptyList()
    return listOf(
        if (target.admin) UserAction.MakeUser else UserAction.MakeAdmin,
        if (target.suspended) UserAction.Restore else UserAction.Suspend,
        UserAction.SignOut,
        UserAction.Delete,
    )
}

/** Deleting asks for the person's email, typed; case and spaces around it do not matter. */
fun deleteConfirmed(
    typed: String,
    email: String,
) = typed.trim().equals(email, ignoreCase = true)

private const val MINUTE = 60
private const val HOUR = 3_600
private const val DAY = 86_400

/** How long the server has been up, as its two largest units. */
fun uptimeText(seconds: Int): String =
    when {
        seconds >= DAY -> "${seconds / DAY}d ${seconds % DAY / HOUR}h"
        seconds >= HOUR -> "${seconds / HOUR}h ${seconds % HOUR / MINUTE}m"
        seconds >= MINUTE -> "${seconds / MINUTE}m ${seconds % MINUTE}s"
        else -> "${seconds.coerceAtLeast(0)}s"
    }

private val AUDIT_TITLES =
    mapOf(
        "user.role" to "Changed a role",
        "user.suspend" to "Suspended an account",
        "user.restore" to "Restored an account",
        "user.revoke_sessions" to "Signed someone out everywhere",
        "user.delete" to "Deleted an account",
        "share_link.delete" to "Revoked a share link",
        "media_cache.delete" to "Removed a cache entry",
        "cache.flush" to "Flushed the cache",
    )

/** What happened, in words; an action this app does not know shows as the server names it. */
val AuditEntry.title: String get() = AUDIT_TITLES[action] ?: action

/** The details the server recorded, as one line. */
val AuditEntry.summary: String get() = details.entries.joinToString(" · ") { "${it.key}: ${it.value}" }
