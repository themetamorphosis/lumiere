package app.lumiere.core.library

import app.lumiere.core.backup.Archive
import app.lumiere.core.backup.BackupItem
import app.lumiere.core.backup.RestoreCounts
import app.lumiere.core.backup.RestoreMode
import app.lumiere.core.media.PosterStore
import app.lumiere.core.model.MediaType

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
        val ticks = phone.ticks()
        val uploads = phone.everything().map { Upload(it.draft, it.watches, ticks[it.id].orEmpty()) }
        val results = account.upload(uploads) { progress(it, uploads.size) }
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
            val ticks = accountCopy.ticks()
            val incoming =
                items.map {
                    val episodes = ticks[it.id].orEmpty().takeUnless { _ -> it.mediaType == MediaType.MOVIE }
                    BackupItem(it.draft, it.createdAt, it.updatedAt, it.needsEnrich, it.poster, it.backdrop, episodes, it.watches)
                }
            phone.restore(incoming, RestoreMode.MERGE) { phonePosters.file(it) != null }
        }
    }
}
