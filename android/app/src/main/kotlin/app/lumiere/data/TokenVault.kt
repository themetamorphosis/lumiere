package app.lumiere.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.lumiere.core.auth.TokenStore
import app.lumiere.core.auth.Tokens
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The AES key that seals the session, made once inside the Android Keystore:
 * it never leaves the phone's secure hardware, so a copy of the app's files is
 * no use without the phone.
 */
class KeystoreKey(
    private val alias: String = "lumiere.session",
    private val provider: String = "AndroidKeyStore",
) : () -> SecretKey {
    override fun invoke(): SecretKey {
        val store = KeyStore.getInstance(provider).apply { load(null) }
        (store.getKey(alias, null) as SecretKey?)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, provider)
        generator.init(
            KeyGenParameterSpec
                .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}

/** AES-GCM with a fresh IV each time: `base64(iv ‖ ciphertext)`. */
class AesGcmCipher(
    private val key: () -> SecretKey,
) {
    fun seal(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    /** The plain text, or null if [sealed] was not sealed by this key (a reinstall, say). */
    fun open(sealed: String): String? =
        try {
            val bytes = Base64.decode(sealed, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

/** The session's two tokens and the last account, each sealed by [cipher] before it is written. */
class TokenVault(
    private val store: DataStore<Preferences>,
    private val cipher: AesGcmCipher,
) : TokenStore {
    override suspend fun read(): Tokens? {
        val lines =
            store.data
                .first()[SESSION]
                ?.let(cipher::open)
                ?.lines() ?: return null
        return if (lines.size == 3) Tokens(lines[0], lines[1], lines[2]) else null
    }

    // Tokens are JWTs and the server an address, so none holds a line break.
    override suspend fun write(tokens: Tokens?) {
        store.edit {
            if (tokens ==
                null
            ) {
                it.remove(SESSION)
            } else {
                it[SESSION] =
                    cipher.seal(listOf(tokens.access, tokens.refresh, tokens.server).joinToString("\n"))
            }
        }
    }

    override suspend fun readProfile(): String? = store.data.first()[PROFILE]?.let(cipher::open)

    override suspend fun writeProfile(json: String?) {
        store.edit { if (json == null) it.remove(PROFILE) else it[PROFILE] = cipher.seal(json) }
    }

    /** Another secret kept sealed, by [name]. */
    suspend fun readSecret(name: String): String? = store.data.first()[stringPreferencesKey(name)]?.let(cipher::open)

    suspend fun writeSecret(
        name: String,
        value: String?,
    ) {
        val key = stringPreferencesKey(name)
        store.edit { if (value == null) it.remove(key) else it[key] = cipher.seal(value) }
    }

    /** Whether there is a secret called [name]. */
    fun holdsSecret(name: String): Flow<Boolean> = store.data.map { stringPreferencesKey(name) in it }

    private companion object {
        val SESSION = stringPreferencesKey("session")
        val PROFILE = stringPreferencesKey("profile")
    }
}
