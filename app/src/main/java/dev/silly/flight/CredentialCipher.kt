package dev.silly.flight

import java.io.*
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AES-GCM binds each ciphertext to its exact server origin and auth realm. */
object CredentialCipher {
    fun encrypt(key: SecretKey, scope: AuthScope, value: LoginCredentials): ByteArray {
        val plain = ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).use { it.writeUTF(value.username); it.writeUTF(value.password) }
        }.toByteArray()
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(scope.binding.toByteArray(Charsets.UTF_8))
            return byteArrayOf(1) + cipher.iv + cipher.doFinal(plain)
        } finally { plain.fill(0) }
    }
    fun decrypt(key: SecretKey, scope: AuthScope, encrypted: ByteArray): LoginCredentials {
        require(encrypted.size >= 29 && encrypted[0] == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, encrypted.copyOfRange(1, 13)))
        cipher.updateAAD(scope.binding.toByteArray(Charsets.UTF_8))
        val plain = cipher.doFinal(encrypted.copyOfRange(13, encrypted.size))
        try {
            return DataInputStream(ByteArrayInputStream(plain)).use {
                val value = LoginCredentials(it.readUTF(), it.readUTF())
                require(it.available() == 0)
                value
            }
        } finally { plain.fill(0) }
    }
}
