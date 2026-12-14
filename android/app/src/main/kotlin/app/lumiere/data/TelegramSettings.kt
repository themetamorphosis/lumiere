package app.lumiere.data

import app.lumiere.core.telegram.TelegramState
import app.lumiere.core.telegram.TelegramStore
import app.lumiere.core.telegram.telegramState
import app.lumiere.core.telegram.text
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private const val TOKEN = "telegram_token"
private const val PASSPHRASE = "telegram_passphrase"

/** The Telegram connection: its state in the settings, its token and passphrase sealed in the vault. */
class TelegramSettings(
    private val prefs: Prefs,
    private val vault: TokenVault,
) : TelegramStore {
    /** The connection, or null when there is none. */
    val states: Flow<TelegramState?> = prefs.telegram.map(::telegramState)

    /** Whether what is sent is locked with a passphrase. */
    val locked: Flow<Boolean> = vault.holdsSecret(PASSPHRASE)

    override suspend fun state(): TelegramState? = states.first()

    override suspend fun update(change: (TelegramState?) -> TelegramState?) = prefs.updateTelegram { change(telegramState(it))?.text() }

    override suspend fun token(): String? = vault.readSecret(TOKEN)

    override suspend fun passphrase(): String? = vault.readSecret(PASSPHRASE)

    override suspend fun keep(
        token: String?,
        passphrase: String?,
    ) {
        vault.writeSecret(TOKEN, token)
        vault.writeSecret(PASSPHRASE, passphrase)
    }

    suspend fun setPassphrase(passphrase: String?) = vault.writeSecret(PASSPHRASE, passphrase)
}
