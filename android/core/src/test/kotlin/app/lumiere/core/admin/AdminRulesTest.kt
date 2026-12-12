package app.lumiere.core.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun person(
    id: String = "u2",
    admin: Boolean = false,
    suspended: Boolean = false,
) = AdminUser(id, "bo@example.com", null, null, null, admin, 0L, if (suspended) 1L else null, null, 0)

class AdminRulesTest {
    @Test
    fun youCannotActOnYourself() {
        assertTrue(actionsFor("u1", person("u1")).isEmpty())
        assertTrue(actionsFor("u1", person("u1", admin = true)).isEmpty())
    }

    @Test
    fun anOrdinaryPersonCanBePromotedSuspendedSignedOutAndDeleted() {
        assertEquals(
            listOf(UserAction.MakeAdmin, UserAction.Suspend, UserAction.SignOut, UserAction.Delete),
            actionsFor("u1", person()),
        )
    }

    @Test
    fun anAdminCanBeDemotedAndASuspendedPersonRestored() {
        assertEquals(
            listOf(UserAction.MakeUser, UserAction.Suspend, UserAction.SignOut, UserAction.Delete),
            actionsFor("u1", person(admin = true)),
        )
        assertEquals(
            listOf(UserAction.MakeAdmin, UserAction.Restore, UserAction.SignOut, UserAction.Delete),
            actionsFor("u1", person(suspended = true)),
        )
    }

    @Test
    fun everyActionHasWordsForItsButtonItsQuestionAndItsConsequence() {
        UserAction.entries.forEach {
            assertTrue(it.label.isNotBlank())
            assertTrue(it.question.endsWith("?"))
            assertTrue(it.effect.endsWith("."))
        }
        assertTrue(UserAction.Delete.destructive)
        assertFalse(UserAction.Suspend.destructive)
        assertEquals("Make admin", UserAction.MakeAdmin.label)
    }

    @Test
    fun deletionNeedsTheEmailTypedUpToCaseAndSpaces() {
        assertTrue(deleteConfirmed("  BO@example.com ", "bo@example.com"))
        assertFalse(deleteConfirmed("bo@example", "bo@example.com"))
        assertFalse(deleteConfirmed("", "bo@example.com"))
    }

    @Test
    fun uptimeReadsAsTheTwoLargestUnits() {
        assertEquals("45s", uptimeText(45))
        assertEquals("5m 3s", uptimeText(303))
        assertEquals("2h 0m", uptimeText(7_200))
        assertEquals("1d 2h", uptimeText(93_784))
        assertEquals("0s", uptimeText(-5))
    }

    @Test
    fun anAuditEntryReadsAsAWhatAndAWho() {
        fun entry(
            action: String,
            details: Map<String, String> = emptyMap(),
        ) = AuditEntry("a", "root@example.com", action, "user", "u1", details, 0)
        assertEquals("Changed a role", entry("user.role").title)
        assertEquals("Suspended an account", entry("user.suspend").title)
        assertEquals("Restored an account", entry("user.restore").title)
        assertEquals("Signed someone out everywhere", entry("user.revoke_sessions").title)
        assertEquals("Deleted an account", entry("user.delete").title)
        assertEquals("Revoked a share link", entry("share_link.delete").title)
        assertEquals("Removed a cache entry", entry("media_cache.delete").title)
        assertEquals("Flushed the cache", entry("cache.flush").title)
        assertEquals("something.new", entry("something.new").title)
        assertEquals("email: bo@example.com · to: admin", entry("user.role", linkedMapOf("email" to "bo@example.com", "to" to "admin")).summary)
        assertEquals("", entry("cache.flush").summary)
    }

    @Test
    fun morePagesAreAppendedAndKnowTheirEnd() {
        val first = Paged(listOf(1, 2), total = 3, more = true)
        val all = first + Paged(listOf(3), total = 3, more = false)
        assertEquals(listOf(1, 2, 3), all.items)
        assertEquals(3, all.total)
        assertFalse(all.more)
    }

    @Test
    fun filtersHaveLabelsAndTheServersWords() {
        assertEquals(listOf("Anyone", "Admins", "Members"), listOf(null, Role.Admin, Role.User).map { Role.label(it) })
        assertEquals(listOf("Any status", "Active", "Suspended"), listOf(null, Standing.Active, Standing.Suspended).map { Standing.label(it) })
        assertEquals(listOf("All kinds", "Movies", "TV", "Anime"), listOf(null, MediaKind.Movie, MediaKind.Tv, MediaKind.Anime).map { MediaKind.label(it) })
        assertEquals(listOf("newest", "oldest", "email", "lastLogin"), UserSort.entries.map { it.wire })
        assertEquals(listOf("Newest", "Oldest", "Email", "Last sign-in"), UserSort.entries.map { it.label })
        assertEquals(listOf("catalogue", "stats", "all"), FlushScope.entries.map { it.wire })
        assertTrue(FlushScope.entries.all { it.label.isNotBlank() && it.effect.isNotBlank() })
    }
}
