package org.dueattendant149.kwhale.network

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.json.Json
import org.dueattendant149.kwhale.network.model.Session
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface TokenStore {
    fun load(): Session?
    fun save(session: Session)
    fun clear()
}

class InMemoryTokenStore(initial: Session? = null) : TokenStore {
    @Volatile
    private var session: Session? = initial

    override fun load(): Session? = session
    override fun save(session: Session) { this.session = session }
    override fun clear() { session = null }
}

internal interface SessionCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(blob: ByteArray): ByteArray
    fun resetKey() {}
}

internal interface SessionStorage {
    fun getEncrypted(): String?
    fun putEncrypted(value: String)
    fun removeEncrypted()
    fun getLegacyPlain(): String?
    fun hasLegacyPlain(): Boolean
    fun clearAndDeleteLegacy()
}

internal class AndroidKeystoreSessionCipher(
    private val alias: String = KEY_ALIAS,
) : SessionCipher {

    private fun loadKeyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun getOrCreateKey(): SecretKey {
        val ks = loadKeyStore()
        val existing = runCatching { ks.getKey(alias, null) as? SecretKey }.getOrNull()
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain)
        return ByteArray(1 + iv.size + ciphertext.size).also { out ->
            out[0] = iv.size.toByte()
            System.arraycopy(iv, 0, out, 1, iv.size)
            System.arraycopy(ciphertext, 0, out, 1 + iv.size, ciphertext.size)
        }
    }

    override fun decrypt(blob: ByteArray): ByteArray {
        if (blob.size < 2) throw GeneralSecurityException("Ciphertext too short")
        val ivLen = blob[0].toInt() and 0xFF
        if (ivLen !in 12..16 || blob.size <= 1 + ivLen) {
            throw GeneralSecurityException("Invalid IV length: $ivLen")
        }
        val iv = blob.copyOfRange(1, 1 + ivLen)
        val ciphertext = blob.copyOfRange(1 + ivLen, blob.size)
        val ks = loadKeyStore()
        val key = ks.getKey(alias, null) as? SecretKey
            ?: throw GeneralSecurityException("Missing Keystore key for $alias")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    override fun resetKey() {
        runCatching { loadKeyStore().deleteEntry(alias) }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "kwhale_session_aes_gcm_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}

private class SharedPreferencesSessionStorage(context: Context) : SessionStorage {
    private val appContext = context.applicationContext

    private val v2Prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_V2, Context.MODE_PRIVATE)

    private fun legacyPlainFileExists(): Boolean =
        appContext.getSharedPreferencesFile(PREFS_LEGACY_PLAIN).exists()

    private fun Context.getSharedPreferencesFile(name: String): java.io.File =
        java.io.File(applicationInfo.dataDir, "shared_prefs/$name.xml")

    override fun getEncrypted(): String? =
        runCatching { v2Prefs.getString(KEY_SESSION_ENC, null) }.getOrNull()

    override fun putEncrypted(value: String) {
        v2Prefs.edit().putString(KEY_SESSION_ENC, value).apply()
    }

    override fun removeEncrypted() {
        v2Prefs.edit().remove(KEY_SESSION_ENC).apply()
    }

    override fun hasLegacyPlain(): Boolean = legacyPlainFileExists()

    override fun getLegacyPlain(): String? {
        if (!legacyPlainFileExists()) return null
        return runCatching {
            appContext.getSharedPreferences(PREFS_LEGACY_PLAIN, Context.MODE_PRIVATE)
                .getString(KEY_LEGACY_SESSION, null)
        }.getOrNull()
    }

    override fun clearAndDeleteLegacy() {
        runCatching {
            if (legacyPlainFileExists()) {
                appContext.getSharedPreferences(PREFS_LEGACY_PLAIN, Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .commit()
                appContext.deleteSharedPreferences(PREFS_LEGACY_PLAIN)
            }
        }
        runCatching {
            if (appContext.getSharedPreferencesFile(PREFS_LEGACY_ENC).exists()) {
                appContext.deleteSharedPreferences(PREFS_LEGACY_ENC)
            }
        }
    }

    private companion object {
        const val PREFS_V2 = "kwhale_session_v2"
        const val KEY_SESSION_ENC = "session_enc"
        const val PREFS_LEGACY_PLAIN = "kwhale_session_plain"
        const val PREFS_LEGACY_ENC = "kwhale_session"
        const val KEY_LEGACY_SESSION = "session"
    }
}

/**
 * Session store backed by Android Keystore AES-256-GCM encryption with an
 * in-memory volatile cache so hot-path OkHttp requests perform zero disk I/O
 * and zero JSON decoding. Performs a one-way migration from the legacy
 * plaintext `kwhale_session_plain` file and removes legacy files afterwards.
 */
class EncryptedTokenStore internal constructor(
    private val storage: SessionStorage,
    private val cipher: SessionCipher,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : TokenStore {

    constructor(
        context: Context,
        json: Json = Json { ignoreUnknownKeys = true },
    ) : this(
        storage = SharedPreferencesSessionStorage(context.applicationContext),
        cipher = AndroidKeystoreSessionCipher(),
        json = json,
    )

    private val lock = Any()

    @Volatile
    private var cached: Session? = null

    @Volatile
    private var loadedFromDisk = false

    override fun load(): Session? {
        if (loadedFromDisk) return cached
        synchronized(lock) {
            if (loadedFromDisk) return cached
            val session = readFromEncryptedStore() ?: migrateFromLegacyPlain()
            cached = session
            loadedFromDisk = true
            return session
        }
    }

    override fun save(session: Session) {
        synchronized(lock) {
            val raw = json.encodeToString(Session.serializer(), session).toByteArray(Charsets.UTF_8)
            val encrypted = try {
                cipher.encrypt(raw)
            } catch (_: GeneralSecurityException) {
                cipher.resetKey()
                runCatching { cipher.encrypt(raw) }.getOrNull()
            } ?: throw IllegalStateException("Failed to encrypt session")
            storage.putEncrypted(Base64.getEncoder().encodeToString(encrypted))
            if (storage.hasLegacyPlain()) {
                storage.clearAndDeleteLegacy()
            }
            cached = session
            loadedFromDisk = true
        }
    }

    override fun clear() {
        synchronized(lock) {
            cached = null
            loadedFromDisk = true
            storage.removeEncrypted()
            storage.clearAndDeleteLegacy()
        }
    }

    private fun readFromEncryptedStore(): Session? {
        val encoded = storage.getEncrypted() ?: return null
        return try {
            val blob = Base64.getDecoder().decode(encoded)
            val plain = cipher.decrypt(blob)
            json.decodeFromString(Session.serializer(), plain.toString(Charsets.UTF_8))
        } catch (_: Exception) {
            // Corrupted blob or invalidated Keystore key: clear cleanly and recover on next login.
            storage.removeEncrypted()
            cipher.resetKey()
            null
        }
    }

    private fun migrateFromLegacyPlain(): Session? {
        val legacyRaw = storage.getLegacyPlain() ?: return null
        val session = runCatching {
            json.decodeFromString(Session.serializer(), legacyRaw)
        }.getOrNull()
        if (session == null) {
            storage.clearAndDeleteLegacy()
            return null
        }
        val raw = json.encodeToString(Session.serializer(), session).toByteArray(Charsets.UTF_8)
        val encrypted = runCatching { cipher.encrypt(raw) }.getOrElse {
            cipher.resetKey()
            runCatching { cipher.encrypt(raw) }.getOrNull()
        }
        if (encrypted != null) {
            storage.putEncrypted(Base64.getEncoder().encodeToString(encrypted))
            storage.clearAndDeleteLegacy()
        }
        return session
    }
}
