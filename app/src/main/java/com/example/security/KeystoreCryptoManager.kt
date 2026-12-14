package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Abstraction for authenticated AES-GCM encryption so production uses Android Keystore
 * while JVM unit tests can swap in an in-memory SecretKey provider if Keystore is unavailable.
 */
interface CryptoEngine {
  fun encrypt(plaintext: String): EncryptedPayload
  fun decrypt(payload: EncryptedPayload): String
}

data class EncryptedPayload(
  val ivBase64: String,
  val cipherTextBase64: String,
) {
  fun serialize(): String = "$ivBase64:$cipherTextBase64"

  companion object {
    fun deserialize(raw: String): EncryptedPayload? {
      val parts = raw.split(":")
      if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
      return EncryptedPayload(ivBase64 = parts[0], cipherTextBase64 = parts[1])
    }
  }
}

class AndroidKeystoreCryptoEngine(
  private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : CryptoEngine {

  private fun getOrCreateSecretKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val existing = keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
    if (existing != null) {
      return existing.secretKey
    }

    val keyGenerator =
      KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec =
      KeyGenParameterSpec.Builder(
          keyAlias,
          KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setRandomizedEncryptionRequired(true)
        .build()
    keyGenerator.init(spec)
    return keyGenerator.generateKey()
  }

  override fun encrypt(plaintext: String): EncryptedPayload {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
    val iv = cipher.iv
    val cipherBytes = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
    return EncryptedPayload(
      ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
      cipherTextBase64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP),
    )
  }

  override fun decrypt(payload: EncryptedPayload): String {
    val iv = Base64.decode(payload.ivBase64, Base64.NO_WRAP)
    val cipherBytes = Base64.decode(payload.cipherTextBase64, Base64.NO_WRAP)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
    cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), spec)
    val plainBytes = cipher.doFinal(cipherBytes)
    return String(plainBytes, StandardCharsets.UTF_8)
  }

  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val DEFAULT_KEY_ALIAS = "nebula_ide_master_aes_gcm_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH_BITS = 128
  }
}
