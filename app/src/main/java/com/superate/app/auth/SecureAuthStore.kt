package com.superate.app.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.superate.app.domain.security.OfflineLease
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StoredAuthSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSeconds: Long,
    val sessionId: String,
    val userId: String
)

class SecureAuthStore(private val context: Context) {
    private val offlineClock = OfflineLeaseClock(context)
    private val preferences = context.getSharedPreferences("superate_auth_secure", Context.MODE_PRIVATE)
    private val alias = "superate_auth_aes_gcm_v1"

    fun setDeviceId(deviceId: String) {
        require(deviceId.isNotBlank() && deviceId.none { it.isISOControl() })
        preferences.edit().putString("device_id", deviceId).apply()
    }

    fun deviceId(): String {
        val current = preferences.getString("device_id", null)
        if (current != null) return current
        val created = java.util.UUID.randomUUID().toString()
        preferences.edit().putString("device_id", created).apply()
        return created
    }

    fun save(session: StoredAuthSession) {
        val json = JSONObject()
            .put("access_token", session.accessToken)
            .put("refresh_token", session.refreshToken)
            .put("expires_at", session.expiresAtEpochSeconds)
            .put("session_id", session.sessionId)
            .put("user_id", session.userId)
            .toString()
        preferences.edit().putString("session_blob", encrypt(json)).apply()
    }

    fun read(): StoredAuthSession? = runCatching {
        val json = JSONObject(decrypt("session_blob") ?: return null)
        val accessToken = json.getString("access_token")
        val userId = json.optString("user_id").ifBlank { subjectFromJwt(accessToken) ?: return null }
        StoredAuthSession(
            accessToken = accessToken,
            refreshToken = json.getString("refresh_token"),
            expiresAtEpochSeconds = json.getLong("expires_at"),
            sessionId = json.getString("session_id"),
            userId = userId
        )
    }.getOrNull()

    fun saveOfflineLease(lease: OfflineLease, serverEpochMillis: Long): Boolean {
        val anchor = offlineClock.newAnchor(serverEpochMillis) ?: return false
        val leaseJson = JSONObject()
            .put("issued_at", lease.issuedAtEpochMillis)
            .put("expires_at", lease.expiresAtEpochMillis)
            .put("user_id", lease.userId)
            .put("device_id", lease.deviceId)
            .put("app_session_id", lease.appSessionId)
            .put("authorization_version", lease.authorizationVersion)
            .put("signed_payload", lease.signedPayload)
            .put("signature", lease.signature)
            .toString()
        val anchorJson = JSONObject()
            .put("server_epoch", anchor.serverEpochMillis)
            .put("elapsed_realtime", anchor.elapsedRealtimeMillis)
            .put("boot_count", anchor.bootCount)
            .toString()
        preferences.edit()
            .putString("offline_lease_blob", encrypt(leaseJson))
            .putString("trusted_time_blob", encrypt(anchorJson))
            .putBoolean("offline_mode", false)
            .apply()
        return true
    }

    fun trustedNowEpochMillis(): Long? = readTrustedTimeAnchor()?.let(offlineClock::trustedNow)

    fun readOfflineLease(): OfflineLease? = runCatching {
        val json = JSONObject(decrypt("offline_lease_blob") ?: return null)
        OfflineLease(
            issuedAtEpochMillis = json.getLong("issued_at"),
            expiresAtEpochMillis = json.getLong("expires_at"),
            userId = json.getString("user_id"),
            deviceId = json.getString("device_id"),
            appSessionId = json.getString("app_session_id"),
            authorizationVersion = json.getLong("authorization_version"),
            signedPayload = json.getString("signed_payload"),
            signature = json.getString("signature")
        )
    }.getOrNull()

    fun readTrustedTimeAnchor(): TrustedTimeAnchor? = runCatching {
        val json = JSONObject(decrypt("trusted_time_blob") ?: return null)
        TrustedTimeAnchor(
            serverEpochMillis = json.getLong("server_epoch"),
            elapsedRealtimeMillis = json.getLong("elapsed_realtime"),
            bootCount = json.getInt("boot_count")
        )
    }.getOrNull()

    fun clearOfflineLease() {
        preferences.edit().remove("offline_lease_blob").remove("trusted_time_blob").remove("offline_mode").apply()
    }

    fun setOfflineMode(value: Boolean) {
        preferences.edit().putBoolean("offline_mode", value).apply()
    }

    fun isOfflineMode(): Boolean = preferences.getBoolean("offline_mode", false)

    fun clear() {
        preferences.edit()
            .remove("session_blob")
            .remove("offline_lease_blob")
            .remove("trusted_time_blob")
            .remove("offline_mode")
            .apply()
    }

    private fun subjectFromJwt(token: String): String? = runCatching {
        val payload = token.split(".").getOrNull(1) ?: return null
        val decoded = Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        JSONObject(String(decoded, Charsets.UTF_8)).optString("sub").takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(preferenceKey: String): String? {
        val encoded = preferences.getString(preferenceKey, null) ?: return null
        val packed = Base64.decode(encoded, Base64.NO_WRAP)
        require(packed.size > 12)
        val iv = packed.copyOfRange(0, 12)
        val ciphertext = packed.copyOfRange(12, packed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
