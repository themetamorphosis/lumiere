package app.lumiere.core.library

import app.lumiere.core.backup.Archive
import app.lumiere.core.backup.BackupItem
import app.lumiere.core.backup.RestoreCounts
import app.lumiere.core.backup.RestoreMode
import app.lumiere.core.media.PosterStore

/** What moving a library to an account did, in titles. */
data class MoveCounts(
    val imported: Int,
    val duplicate: Int,
    /** Sent, but the server could not be heard to take them: try again later. */
    val unconfirmed: Int,
)

/**
 * Moves a library between the phone and an account, either way. Neither side
 * loses anything: the titles are copied.
 */
class ModeSwitch(
    private val phone: Archive,
    private val phonePosters: PosterStore,
    private val account: RemoteLibrary,
    /** The phone's copy of the account's library. */
    private val accountCopy: Archive,
    private val accountPosters: PosterStore,
) {
    /** Sends every title on the phone to the account, telling [progress] how many of how many have gone. */
    suspend fun toAccount(progress: (sent: Int, of: Int) -> Unit = { _, _ -> }): MoveCounts {
        val drafts = phone.everything().map { it.draft }
        val results = account.upload(drafts) { progress(it, drafts.size) }
        val imported = results.count { it is SaveResult.Saved }
        val duplicate = results.count { it is SaveResult.Duplicate }
        return MoveCounts(imported, duplicate, results.size - imported - duplicate)
    }

    /**
     * Copies the account's library onto the phone with its pictures, merging:
     * where both have a title, the one changed last wins. Offline, it copies
     * the last copy the phone has.
     */
    suspend fun toPhone(): RestoreCounts {
        account.sync()
        val items = accountCopy.everything()
        val names = items.flatMap { listOfNotNull(it.poster, it.backdrop) }.toSet()
        return phonePosters.holding(names) {
            names.forEach { name -> accountPosters.file(name)?.let { phonePosters.add(name, it.readBytes()) } }
            val incoming = items.map { BackupItem(it.draft, it.createdAt, it.updatedAt, it.needsEnrich, it.poster, it.backdrop) }
            phone.restore(incoming, RestoreMode.MERGE) { phonePosters.file(it) != null }
        }
    }
}
