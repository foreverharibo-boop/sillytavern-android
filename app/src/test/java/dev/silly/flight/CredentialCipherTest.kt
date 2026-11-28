package dev.silly.flight

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.KeyGenerator

class CredentialCipherTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val scope = AuthScope("http://localhost:8000", "SillyTavern")
    private val value = LoginCredentials("사용자🐹", "비밀-\u0000-🔑")
    @Test fun roundTripsUnicodeAndEmptyPasswords() {
        val restored = CredentialCipher.decrypt(key, scope, CredentialCipher.encrypt(key, scope, value))
        assertEquals(value.username, restored.username); assertEquals(value.password, restored.password)
        assertEquals("", CredentialCipher.decrypt(key, scope, CredentialCipher.encrypt(key, scope, LoginCredentials("u", ""))).password)
    }
    @Test fun randomIvProducesDifferentCiphertextsAndNoPlaintext() {
        val a = CredentialCipher.encrypt(key, scope, value)
        val b = CredentialCipher.encrypt(key, scope, value)
        assertFalse(a.contentEquals(b))
        assertFalse(String(a, Charsets.UTF_8).contains(value.password))
    }
    @Test fun cannotMoveCiphertextToAnotherOriginOrRealm() {
        val bytes = CredentialCipher.encrypt(key, scope, value)
        for (other in listOf(AuthScope("http://localhost:8001", scope.realm), AuthScope(scope.origin, "other"))) {
            assertThrows(Exception::class.java) { CredentialCipher.decrypt(key, other, bytes) }
        }
    }
    @Test fun rejectsTamperedDataWrongKeysAndTruncation() {
        val bytes = CredentialCipher.encrypt(key, scope, value)
        val otherKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertThrows(Exception::class.java) { CredentialCipher.decrypt(otherKey, scope, bytes) }
        val modified = bytes.clone(); modified[modified.lastIndex] = (modified.last().toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { CredentialCipher.decrypt(key, scope, modified) }
        assertThrows(Exception::class.java) { CredentialCipher.decrypt(key, scope, byteArrayOf(1)) }
    }
}
