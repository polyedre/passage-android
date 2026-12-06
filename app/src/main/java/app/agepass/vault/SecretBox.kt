package app.agepass.vault

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small at-rest encryption for non-identity secrets (git token, SSH key),
 * using a Keystore key that does not require user authentication.
 */
class SecretBox(context: Context) {
  private val dir = File(context.filesDir, "secrets").apply { mkdirs() }

  fun put(name: String, value: String?) {
    val f = File(dir, name)
    if (value == null) {
      f.delete()
      return
    }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key())
    f.writeBytes(byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + cipher.doFinal(value.encodeToByteArray()))
  }

  fun get(name: String): String? {
    val f = File(dir, name)
    if (!f.exists()) return null
    return runCatching {
      val data = f.readBytes()
      val ivLen = data[0].toInt()
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 1, ivLen))
      cipher.doFinal(data, 1 + ivLen, data.size - 1 - ivLen).decodeToString()
    }.getOrNull()
  }

  private fun key(): SecretKey {
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
      init(
        KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
          .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
          .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
          .setKeySize(256)
          .build()
      )
      generateKey()
    }
  }

  companion object {
    private const val ALIAS = "agepass-secrets"
    const val GIT_PASSWORD = "git-password"
    const val SSH_PRIVATE_KEY = "ssh-private-key"
  }
}
