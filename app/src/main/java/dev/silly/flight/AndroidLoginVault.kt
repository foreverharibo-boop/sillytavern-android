package dev.silly.flight

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** App-private encrypted records, explicitly outside Android backups. No plaintext fallback. */
class AndroidLoginVault(context: Context) : LoginVault {
    private val directory = File(context.noBackupFilesDir, "server-login-v1")
    private val alias = "silly-server-login-v1"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun file(scope: AuthScope): AtomicFile {
        val name = MessageDigest.getInstance("SHA-256").digest(scope.binding.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return AtomicFile(File(directory, name))
    }
    override fun read(scope: AuthScope): LoginCredentials? {
        val file = file(scope)
        if (!file.baseFile.exists()) return null
        return try { CredentialCipher.decrypt(key(), scope, file.readFully()) }
        catch (_: Exception) { file.delete(); null }
    }
    override fun write(scope: AuthScope, credentials: LoginCredentials): Boolean {
        return try {
            val encrypted = CredentialCipher.encrypt(key(), scope, credentials)
            check(directory.isDirectory || directory.mkdirs())
            val file = file(scope)
            val stream = file.startWrite()
            try { stream.write(encrypted); file.finishWrite(stream) }
            catch (e: Exception) { file.failWrite(stream); throw e }
            true
        } catch (_: Exception) { false }
    }
    override fun remove(scope: AuthScope) { file(scope).delete() }
    override fun clear() { directory.listFiles()?.forEach { it.delete() } }
}
