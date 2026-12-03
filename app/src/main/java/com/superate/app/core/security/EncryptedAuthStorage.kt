package com.superate.app.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.jan.supabase.auth.CodeVerifierCache
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores Supabase refresh/access sessions and PKCE verifiers outside Room.
 *
 * Values are encrypted with AES-256-GCM. The non-exportable key lives in Android Keystore.
 * If an existing encrypted value is present but its Keystore key is missing, reads fail closed;
 * the store never silently creates a replacement key that would hide a lost session.
 */
class EncryptedAuthStorage(context: Context) : SessionManager, CodeVerifierCache {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun saveSession(session: UserSession) {
        writeEncrypted(SESSION_KEY, json.encodeToString(UserSession.serializer(), session))
    }

    override suspend fun loadSession(): UserSession? {
        val stored = readEncrypted(SESSION_KEY) ?: return null
        return json.decodeFromString(UserSession.serializer(), stored)
    }

    override suspend fun deleteSession() {
        preferences.edit().remove(SESSION_KEY).commitChecked()
    }

    override suspend fun saveCodeVerifier(codeVerifier: String) {
        writeEncrypted(CODE_VERIFIER_KEY, codeVerifier)
    }

    override suspend fun loadCodeVerifier(): String? = readEncrypted(CODE_VERIFIER_KEY)

    override suspend fun deleteCodeVerifier() {
        preferences.edit().remove(CODE_VERIFIER_KEY).commitChecked()
    }

    @Synchronized
    private fun writeEncrypted(name: String, value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.iv + cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
        val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        preferences.edit().putString(name, encoded).commitChecked()
    }

    @Synchronized
    private fun readEncrypted(name: String): String? {
        val encoded = preferences.getString(name, null) ?: return null
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > IV_SIZE) { "El almacenamiento seguro de autenticación está dañado." }

        val iv = combined.copyOfRange(0, IV_SIZE)
        val ciphertext = combined.copyOfRange(IV_SIZE, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getExistingKey(), GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }

    private fun getExistingKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            ?: error("Se perdió la clave segura de autenticación. Se bloqueó la lectura de la sesión.")
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        check(preferences.all.isEmpty()) {
            "Se perdió la clave segura de autenticación. No se generará otra para evitar invalidar datos existentes."
        }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun android.content.SharedPreferences.Editor.commitChecked() {
        check(commit()) { "No se pudo guardar el estado seguro de autenticación." }
    }

    private companion object {
        const val PREFERENCES_NAME = "superate_encrypted_auth_v1"
        const val SESSION_KEY = "supabase_session"
        const val CODE_VERIFIER_KEY = "supabase_pkce_verifier"
        const val KEY_ALIAS = "superate_auth_storage_key_v1"
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        const val TAG_BITS = 128
    }
}
