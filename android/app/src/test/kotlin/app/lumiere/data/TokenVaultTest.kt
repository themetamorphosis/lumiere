package app.lumiere.data

import android.security.keystore.KeyGenParameterSpec
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.lumiere.TEST_KEY
import app.lumiere.core.auth.Tokens
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** Robolectric has no Android Keystore; this provider stands in for it, keeping keys in memory. */
class FakeKeystoreProvider : Provider("FakeKeystore", 1.0, "Android Keystore stand-in") {
    init {
        put("KeyStore.FakeKeystore", Store::class.java.name)
        put("KeyGenerator.AES", Generator::class.java.name)
    }

    companion object {
        val keys = mutableMapOf<String, SecretKey>()
    }

    class Generator : KeyGeneratorSpi() {
        private lateinit var alias: String

        override fun engineInit(random: SecureRandom?) = error("needs a KeyGenParameterSpec")

        override fun engineInit(
            params: AlgorithmParameterSpec?,
            random: SecureRandom?,
        ) {
            alias = (params as KeyGenParameterSpec).keystoreAlias
        }

        override fun engineInit(
            keysize: Int,
            random: SecureRandom?,
        ) = error("needs a KeyGenParameterSpec")

        override fun engineGenerateKey(): SecretKey =
            SecretKeySpec(ByteArray(32).also { SecureRandom().nextBytes(it) }, "AES").also { keys[alias] = it }
    }

    class Store : KeyStoreSpi() {
        override fun engineGetKey(
            alias: String,
            password: CharArray?,
        ): Key? = keys[alias]

        override fun engineLoad(
            stream: InputStream?,
            password: CharArray?,
        ) = Unit

        override fun engineGetCertificateChain(alias: String?): Array<Certificate>? = null

        override fun engineGetCertificate(alias: String?): Certificate? = null

        override fun engineGetCreationDate(alias: String?): Date? = null

        override fun engineSetKeyEntry(
            alias: String?,
            key: Key?,
            password: CharArray?,
            chain: Array<out Certificate>?,
        ) = Unit

        override fun engineSetKeyEntry(
            alias: String?,
            key: ByteArray?,
            chain: Array<out Certificate>?,
        ) = Unit

        override fun engineSetCertificateEntry(
            alias: String?,
            cert: Certificate?,
        ) = Unit

        override fun engineDeleteEntry(alias: String?) = Unit

        override fun engineAliases(): Enumeration<String> = Collections.enumeration(keys.keys)

        override fun engineContainsAlias(alias: String?) = keys.containsKey(alias)

        override fun engineSize() = keys.size

        override fun engineIsKeyEntry(alias: String?) = keys.containsKey(alias)

        override fun engineIsCertificateEntry(alias: String?) = false

        override fun engineGetCertificateAlias(cert: Certificate?): String? = null

        override fun engineStore(
            stream: OutputStream?,
            password: CharArray?,
        ) = Unit
    }
}

@RunWith(RobolectricTestRunner::class)
class TokenVaultTest {
    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun theKeystoreKeyIsMadeOnceThenReused() {
        Security.addProvider(FakeKeystoreProvider())
        try {
            val key = KeystoreKey(alias = "test.session", provider = "FakeKeystore")
            val first = key()
            assertSame(first, key())
            assertEquals("AES", first.algorithm)
            val cipher = AesGcmCipher(key)
            assertEquals("tok-1", cipher.open(cipher.seal("tok-1")))
        } finally {
            Security.removeProvider("FakeKeystore")
        }
    }

    @Test
    fun sealingUsesAFreshIvAndOnlyItsOwnKeyOpens() {
        val cipher = AesGcmCipher { TEST_KEY }
        val a = cipher.seal("tok-1")
        assertNotEquals(a, cipher.seal("tok-1"))
        assertEquals("tok-1", cipher.open(a))
        val other = AesGcmCipher { SecretKeySpec(ByteArray(32), "AES") }
        assertNull(other.open(a))
        assertNull(cipher.open("not base64 at all!"))
        assertNull(cipher.open("AAAA"))
    }

    @Test
    fun theVaultKeepsOnlyTheSealedTokens() =
        runTest {
            val file = File(dir.root, "t.preferences_pb")
            val data = PreferenceDataStoreFactory.create { file }
            val vault = TokenVault(data, AesGcmCipher { TEST_KEY })
            assertNull(vault.read())
            vault.write(Tokens("access-secret", "refresh-secret", "https://lumiere.test/api/v1"))
            assertEquals(Tokens("access-secret", "refresh-secret", "https://lumiere.test/api/v1"), vault.read())
            val stored = file.readText(Charsets.ISO_8859_1)
            assertEquals(false, stored.contains("access-secret") || stored.contains("refresh-secret"))
            vault.write(null)
            assertNull(vault.read())
            // Tokens sealed by a lost key (the app was reinstalled) read as none.
            val lost = AesGcmCipher { SecretKeySpec(ByteArray(32), "AES") }
            data.edit { it[stringPreferencesKey("session")] = lost.seal("a\nr") }
            assertNull(vault.read())
            // As do sealed tokens that are not what the vault writes.
            data.edit { it[stringPreferencesKey("session")] = AesGcmCipher { TEST_KEY }.seal("one line") }
            assertNull(vault.read())
            // A session from before tokens knew their server cannot be trusted with one: it reads as none.
            data.edit { it[stringPreferencesKey("session")] = AesGcmCipher { TEST_KEY }.seal("access\nrefresh") }
            assertNull(vault.read())
        }

    @Test
    fun theVaultKeepsTheSealedProfileApartFromTheTokens() =
        runTest {
            val file = File(dir.root, "p.preferences_pb")
            val data = PreferenceDataStoreFactory.create { file }
            val vault = TokenVault(data, AesGcmCipher { TEST_KEY })
            assertNull(vault.readProfile())
            vault.write(Tokens("a", "r", "https://lumiere.test/api/v1"))
            vault.writeProfile("""{"name":"Noor Rahman"}""")
            assertEquals("""{"name":"Noor Rahman"}""", vault.readProfile())
            assertEquals(false, file.readText(Charsets.ISO_8859_1).contains("Noor"))
            vault.write(null)
            assertEquals("""{"name":"Noor Rahman"}""", vault.readProfile())
            vault.writeProfile(null)
            assertNull(vault.readProfile())
        }
}
