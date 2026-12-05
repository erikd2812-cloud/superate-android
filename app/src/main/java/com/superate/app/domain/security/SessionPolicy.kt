package com.superate.app.domain.security

const val OFFLINE_LEASE_MAX_AGE_MILLIS: Long = 7L * 24 * 60 * 60 * 1000

enum class AccountRole { USER, ADMIN }

data class SessionCandidate(
    val sessionId: String,
    val deviceId: String,
    val lastSeenAtEpochMillis: Long,
    val revoked: Boolean = false
)

sealed interface SessionAdmission {
    data object Allowed : SessionAdmission
    @Deprecated("Supérate no impone límites ni requiere seleccionar sesiones para desconectar.")
    data class SelectionRequired(val activeSessions: List<SessionCandidate>, val maximum: Int) : SessionAdmission
    @Deprecated("Supérate no solicita seleccionar sesiones para desconectar.")
    data class InvalidSelection(val requestedSessionId: String) : SessionAdmission
}

object SessionPolicy {
    /** Compatibility sentinel only: there is no device quota. */
    @Deprecated("No existe un máximo de dispositivos. No uses este valor como cuota.")
    fun maximumFor(role: AccountRole): Int = Int.MAX_VALUE

    /** Every account role may register any number of active devices/sessions. */
    @Suppress("UNUSED_PARAMETER")
    fun evaluate(
        role: AccountRole,
        activeSessions: List<SessionCandidate>,
        selectedSessionToDisconnect: String? = null
    ): SessionAdmission = SessionAdmission.Allowed
}

data class OfflineLease(
    val issuedAtEpochMillis: Long,
    val expiresAtEpochMillis: Long,
    val userId: String,
    val deviceId: String,
    val appSessionId: String,
    val authorizationVersion: Long,
    val signedPayload: String,
    val signature: String
) {
    fun canonicalPayload(): String {
        require(userId.none { it.isISOControl() } && deviceId.none { it.isISOControl() })
        return listOf(userId, deviceId, appSessionId, issuedAtEpochMillis.toString(), expiresAtEpochMillis.toString(), authorizationVersion.toString())
            .joinToString(separator = "") { "${it.length}:$it" }
    }
}

fun interface OfflineLeaseSignatureVerifier {
    fun verify(signedPayload: String, signature: String): Boolean
}

object OfflineLeasePolicy {
    fun isValid(
        lease: OfflineLease,
        nowEpochMillis: Long,
        expectedUserId: String,
        expectedDeviceId: String,
        expectedAuthorizationVersion: Long,
        signatureVerifier: OfflineLeaseSignatureVerifier
    ): Boolean {
        if (lease.userId != expectedUserId || lease.deviceId != expectedDeviceId) return false
        if (lease.appSessionId.isBlank() || lease.appSessionId.any { it.isISOControl() }) return false
        if (lease.authorizationVersion != expectedAuthorizationVersion) return false
        if (lease.issuedAtEpochMillis <= 0L || lease.expiresAtEpochMillis <= 0L) return false
        if (lease.issuedAtEpochMillis > nowEpochMillis) return false
        if (lease.expiresAtEpochMillis <= nowEpochMillis) return false
        if (lease.expiresAtEpochMillis <= lease.issuedAtEpochMillis) return false
        if (lease.expiresAtEpochMillis - lease.issuedAtEpochMillis > OFFLINE_LEASE_MAX_AGE_MILLIS) return false
        val canonical = runCatching { lease.canonicalPayload() }.getOrNull() ?: return false
        if (lease.signedPayload != canonical || lease.signature.isBlank()) return false
        return signatureVerifier.verify(lease.signedPayload, lease.signature)
    }
}
