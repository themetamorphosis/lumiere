package app.lumiere.core.telegram

import app.lumiere.core.api.ApiResult
import app.lumiere.core.backup.Backups
import app.lumiere.core.backup.Opened
import app.lumiere.core.backup.isLocked
import app.lumiere.core.backup.titles
import app.lumiere.core.backup.unlocked
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

const val NO_LIBRARY = "There is no library pinned in this chat yet."
const val NOT_CONNECTED = "Connect your bot first."

private val DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.US)

/** A library the chat holds: the pinned one, or a dated copy. */
data class Version(
    val label: String,
    val fileId: String,
)

sealed interface Versions {
    data class Found(
        val versions: List<Version>,
    ) : Versions

    data class Refused(
        val reason: String,
    ) : Versions
}

sealed interface Download {
    /** The backup, unlocked, ready to be restored from. */
    data class Ready(
        val file: File,
    ) : Download

    data class Refused(
        val reason: String,
    ) : Download
}

/** Fetching a library back from the chat. */
class TelegramRestore(
    private val store: TelegramStore,
    private val api: (String) -> TelegramApi,
    private val backups: Backups,
) {
    /** The pinned library, then the dated copies it tells of, newest first. */
    suspend fun versions(): Versions {
        val state = store.state() ?: return Versions.Refused(NOT_CONNECTED)
        val bot = api(store.token() ?: return Versions.Refused(NOT_CONNECTED))
        val pinned =
            when (val answer = bot.pinned(state.chatId)) {
                is ApiResult.Ok -> {
                    answer.value?.takeIf { it.fileName == LIBRARY_FILE } ?: return Versions.Refused(NO_LIBRARY)
                }

                else -> {
                    return Versions.Refused((answer as ApiResult.Problem).message)
                }
            }
        val bytes =
            when (val answer = bot.download(pinned.fileId!!)) {
                is ApiResult.Ok -> answer.value
                else -> return Versions.Refused((answer as ApiResult.Problem).message)
            }
        // A lock this phone cannot open hides the older copies, not the latest.
        val plain = if (isLocked(bytes)) store.passphrase()?.let { unlocked(bytes, it) } else bytes
        val count = countIn(pinned.caption)?.let { " · ${titles(it)}" }.orEmpty()
        val snapshots = if (plain == null) emptyList() else indexIn(plain).snapshots
        val older =
            snapshots.reversed().map {
                Version("${DAY.format(LocalDate.parse(it.day))} · ${titles(it.titles)}", it.fileId)
            }
        return Versions.Found(listOf(Version("Latest$count", pinned.fileId)) + older)
    }

    /** Puts [version] in the file [into], or beside it once unlocked. */
    suspend fun fetch(
        version: Version,
        into: File,
    ): Download {
        val bot = api(store.token() ?: return Download.Refused(NOT_CONNECTED))
        val bytes =
            when (val answer = bot.download(version.fileId)) {
                is ApiResult.Ok -> answer.value
                else -> return Download.Refused((answer as ApiResult.Problem).message)
            }
        into.writeBytes(bytes)
        val opened = backups.open(into, store.passphrase())
        if (opened is Opened.Refused) return Download.Refused(opened.reason)
        return Download.Ready(if (isLocked(bytes)) File(into.path + ".open") else into)
    }
}
