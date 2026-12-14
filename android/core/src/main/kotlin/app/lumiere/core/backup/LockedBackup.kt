package app.lumiere.core.backup

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

const val LOCKED_BACKUP = "This backup is locked with a passphrase. Restore it from Telegram, where you can type it."
const val WRONG_PASSPHRASE = "That passphrase doesn't open this backup."

// A locked file: this, then the rounds, the salt, the nonce, and the sealed backup.
private val MARK = "LUMLOCK1".toByteArray()
private const val SALT = 16
private const val NONCE = 12
private const val KEY_BITS = 256
private const val TAG_BITS = 128
private val HEADER = MARK.size + Int.SIZE_BYTES + SALT + NONCE

// What OWASP asks of PBKDF2-SHA256, and the most a file may ask of the phone.
private const val ROUNDS = 600_000
private const val MOST_ROUNDS = 5_000_000

/** Whether [bytes] are a backup sealed with a passphrase. */
fun isLocked(bytes: ByteArray): Boolean = bytes.size >= MARK.size && bytes.copyOf(MARK.size).contentEquals(MARK)

/** [plain] sealed with AES-GCM, under a key made from [passphrase] by PBKDF2-SHA256. */
fun locked(
    plain: ByteArray,
    passphrase: String,
    rounds: Int = ROUNDS,
): ByteArray {
    val random = SecureRandom()
    val salt = ByteArray(SALT).also(random::nextBytes)
    val nonce = ByteArray(NONCE).also(random::nextBytes)
    val header =
        ByteBuffer
            .allocate(HEADER)
            .put(MARK)
            .putInt(rounds)
            .put(salt)
            .put(nonce)
            .array()
    return header + cipher(Cipher.ENCRYPT_MODE, passphrase, salt, rounds, nonce, header).doFinal(plain)
}

/** What [sealed] holds, or null if the passphrase is wrong or the file has been changed. */
fun unlocked(
    sealed: ByteArray,
    passphrase: String,
): ByteArray? {
    if (sealed.size < HEADER) return null
    val header = sealed.copyOf(HEADER)
    val read = ByteBuffer.wrap(header, MARK.size, HEADER - MARK.size)
    val rounds = read.getInt()
    if (rounds !in 1..MOST_ROUNDS) return null
    val salt = ByteArray(SALT).also { read.get(it) }
    val nonce = ByteArray(NONCE).also { read.get(it) }
    return try {
        cipher(Cipher.DECRYPT_MODE, passphrase, salt, rounds, nonce, header).doFinal(sealed, HEADER, sealed.size - HEADER)
    } catch (_: GeneralSecurityException) {
        null
    }
}

// The header is sealed along with the backup, so none of it can be changed unnoticed.
private fun cipher(
    mode: Int,
    passphrase: String,
    salt: ByteArray,
    rounds: Int,
    nonce: ByteArray,
    header: ByteArray,
): Cipher {
    val spec = PBEKeySpec(passphrase.toCharArray(), salt, rounds, KEY_BITS)
    val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    return Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        updateAAD(header)
    }
}
