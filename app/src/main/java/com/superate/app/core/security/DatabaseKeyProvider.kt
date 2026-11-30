package com.superate.app.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Protects the SQLCipher passphrase with a non-exportable Android Keystore AES key.
 *
 * If the Keystore key or wrapped passphrase is lost, this provider fails closed. It
 * deliberately does not generate a replacement because doing so would make an
 * existing encrypted database unrecoverable and could silently discard user data.
 */
class DatabaseKeyProvider(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun getOrCreatePassphrase(): ByteArray {
        val wrapped = preferences.getString(WRAPPED_PASSPHRASE, null)
        if (wrapped != null) return unwrap(wrapped)

        val passphrase = ByteArray(PASSPHRASE_SIZE).also {
            java.security.SecureRandom().nextBytes(it)
        }
        val encrypted = wrap(passphrase)
        check(preferences.edit().putString(WRAPPED_PASSPHRASE, encrypted).commit()) {
            "No se pudo guardar de forma segura la clave de la base de datos."
        }
        return passphrase
    }

    private fun wrap(value: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKeystoreKey())
        val encrypted = cipher.doFinal(value)
        val combined = cipher.iv + encrypted
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun unwrap(value: String): ByteArray {
        val combined = Base64.decode(value, Base64.NO_WRAP)
        require(combined.size > GCM_IV_SIZE) { "La clave local almacenada está dañada." }
        val iv = combined.copyOfRange(0, GCM_IV_SIZE)
        val ciphertext = combined.copyOfRange(GCM_IV_SIZE, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getExistingKeystoreKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun getExistingKeystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            ?: error("No se encuentra la clave protegida de Supérate. Se bloqueó el acceso para proteger los datos locales.")
    }

    private fun getOrCreateKeystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFERENCES_NAME = "superate_secure_storage"
        const val WRAPPED_PASSPHRASE = "wrapped_room_passphrase"
        const val KEY_ALIAS = "superate_room_key_v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PASSPHRASE_SIZE = 32
        const val GCM_IV_SIZE = 12
        const val GCM_TAG_BITS = 128
    }
}
