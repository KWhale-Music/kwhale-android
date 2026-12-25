package org.dueattendant149.kwhale.network

import kotlinx.serialization.json.Json
import org.dueattendant149.kwhale.network.model.Session
import org.dueattendant149.kwhale.network.model.User
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException
import java.util.Base64

class TokenStoreTest {

    private val json = Json { ignoreUnknownKeys = true }

    private val sampleSession = Session(
        accessToken = "access-token-123",
        refreshToken = "refresh-token-456",
        expiresAtEpochSec = 2_000_000_000L,
        user = User(id = "42", displayName = "Tester", email = "t@example.com"),
    )

    private class FakeStorage(
        var encrypted: String? = null,
        var legacyPlain: String? = null,
    ) : SessionStorage {
        var encryptedReads = 0
        var encryptedWrites = 0
        var legacyDeleted = false

        override fun getEncrypted(): String? {
            encryptedReads += 1
            return encrypted
        }

        override fun putEncrypted(value: String) {
            encryptedWrites += 1
            encrypted = value
        }

        override fun removeEncrypted() {
            encrypted = null
        }

        override fun hasLegacyPlain(): Boolean = legacyPlain != null

        override fun getLegacyPlain(): String? = legacyPlain

        override fun clearAndDeleteLegacy() {
            legacyPlain = null
            legacyDeleted = true
        }
    }

    private class XorCipher : SessionCipher {
        var keyResetCount = 0
        var corruptNextDecrypt = false

        override fun encrypt(plain: ByteArray): ByteArray =
            ByteArray(plain.size) { i -> (plain[i].toInt() xor 0x5A).toByte() }

        override fun decrypt(blob: ByteArray): ByteArray {
            if (corruptNextDecrypt) {
                corruptNextDecrypt = false
                throw GeneralSecurityException("corrupted key")
            }
            return ByteArray(blob.size) { i -> (blob[i].toInt() xor 0x5A).toByte() }
        }

        override fun resetKey() {
            keyResetCount += 1
        }
    }

    @Test
    fun saveAndLoadRoundtripUsesEncryptedStoreAndMemoryCache() {
        val storage = FakeStorage()
        val cipher = XorCipher()
        val store = EncryptedTokenStore(storage, cipher, json)

        store.save(sampleSession)
        assertNotNull(storage.encrypted)
        assertFalse(storage.encrypted!!.contains("access-token-123"))

        val reloaded = EncryptedTokenStore(storage, cipher, json)
        assertEquals(sampleSession, reloaded.load())
        assertEquals(1, storage.encryptedReads)
        // Subsequent loads hit volatile memory cache (zero disk reads).
        assertEquals(sampleSession, reloaded.load())
        assertEquals(sampleSession, reloaded.load())
        assertEquals(1, storage.encryptedReads)
    }

    @Test
    fun loadMigratesLegacyPlaintextOnceAndDeletesIt() {
        val legacyJson = json.encodeToString(Session.serializer(), sampleSession)
        val storage = FakeStorage(encrypted = null, legacyPlain = legacyJson)
        val cipher = XorCipher()
        val store = EncryptedTokenStore(storage, cipher, json)

        val loaded = store.load()
        assertEquals(sampleSession, loaded)
        assertNotNull(storage.encrypted)
        assertNull(storage.legacyPlain)
        assertTrue(storage.legacyDeleted)
    }

    @Test
    fun corruptedCiphertextRecoversCleanlyAndResetsKey() {
        val raw = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4))
        val storage = FakeStorage(encrypted = raw)
        val cipher = XorCipher().apply { corruptNextDecrypt = true }
        val store = EncryptedTokenStore(storage, cipher, json)

        assertNull(store.load())
        assertNull(storage.encrypted)
        assertEquals(1, cipher.keyResetCount)
    }

    @Test
    fun clearRemovesEncryptedAndLegacyAndCache() {
        val storage = FakeStorage(legacyPlain = "stale")
        val cipher = XorCipher()
        val store = EncryptedTokenStore(storage, cipher, json)

        store.save(sampleSession)
        store.clear()

        assertNull(store.load())
        assertNull(storage.encrypted)
        assertNull(storage.legacyPlain)
        assertTrue(storage.legacyDeleted)
    }
}
