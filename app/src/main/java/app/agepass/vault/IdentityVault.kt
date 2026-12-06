package app.agepass.vault

import android.app.KeyguardManager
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
 * Stores the age identity encrypted with a non-exportable Android Keystore key.
 *
 * When the device has a secure lock screen, the Keystore key requires user
 * authentication (biometric or device credential) within the last
 * [AUTH_VALIDITY_SECONDS]; the app shows a BiometricPrompt before [load].
 */
class IdentityVault(private val context: Context) {
  private val file = File(context.filesDir, "identity.age-key.enc")
  private val meta = File(context.filesDir, "identity.auth")

  val exists: Boolean get() = file.exists()

  /** Whether unlocking requires a biometric / device-credential prompt. */
  val requiresAuth: Boolean get() = meta.exists() && meta.readText() == "1"

  /**
   * Encrypts and stores [identity]. With [newKey], a fresh Keystore key is created first.
   * On a secure device the new key needs a user authentication before its first use:
   * this throws [android.security.keystore.UserNotAuthenticatedException]; prompt, then
   * call again with `newKey = false`.
   */
  fun save(identity: String, newKey: Boolean = true) {
    val secure = context.getSystemService(KeyguardManager::class.java).isDeviceSecure
    val key = if (newKey) createKey(secure) else existingKey()
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, key)
    val ct = cipher.doFinal(identity.encodeToByteArray())
    file.writeBytes(byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + ct)
    meta.writeText(if (secure) "1" else "0")
  }

  fun load(): String {
    val data = file.readBytes()
    val ivLen = data[0].toInt()
    val iv = data.copyOfRange(1, 1 + ivLen)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, existingKey(), GCMParameterSpec(128, iv))
    return cipher.doFinal(data, 1 + ivLen, data.size - 1 - ivLen).decodeToString()
  }

  fun delete() {
    file.delete()
    meta.delete()
    keyStore().deleteEntry(ALIAS)
  }

  private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

  private fun existingKey(): SecretKey = (keyStore().getEntry(ALIAS, null) as KeyStore.SecretKeyEntry).secretKey

  private fun createKey(requireAuth: Boolean): SecretKey {
    keyStore().deleteEntry(ALIAS)
    val spec =
      KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .apply {
          if (requireAuth) {
            setUserAuthenticationRequired(true)
            setUserAuthenticationParameters(
              AUTH_VALIDITY_SECONDS,
              KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
            )
          }
        }
        .build()
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
      init(spec)
      generateKey()
    }
  }

  companion object {
    private const val ALIAS = "agepass-identity"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val AUTH_VALIDITY_SECONDS = 30
  }
}
