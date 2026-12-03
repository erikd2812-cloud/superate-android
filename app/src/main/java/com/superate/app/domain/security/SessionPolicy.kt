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
    data class SelectionRequired(val activeSessions: List<SessionCandidate>, val maximum: Int) : SessionAdmission
    data class InvalidSelection(val requestedSessionId: String) : SessionAdmission
}

object SessionPolicy {
    // Product rule: one active device for a standard account and up to three for the administrator.
    fun maximumFor(role: AccountRole): Int = when (role) {
        AccountRole.USER -> 1
        AccountRole.ADMIN -> 3
    }

    /** Never evicts a device automatically: at capacity, the user must explicitly choose one. */
    fun evaluate(
        role: AccountRole,
        activeSessions: List<SessionCandidate>,
        selectedSessionToDisconnect: String? = null
    ): SessionAdmission {
        val active = activeSessions.filterNot { it.revoked }
        val maximum = maximumFor(role)
        if (active.size < maximum) return SessionAdmission.Allowed
        if (selectedSessionToDisconnect == null) {
            return SessionAdmission.SelectionRequired(active, maximum)
        }
        if (active.none { it.sessionId == selectedSessionToDisconnect }) {
            return SessionAdmission.InvalidSelection(selectedSessionToDisconnect)
        }
        if (active.size - 1 >= maximum) {
            return SessionAdmission.SelectionRequired(active, maximum)
        }
        return SessionAdmission.Allowed
    }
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
        require(appSessionId.isNotBlank() && appSessionId.none { it.isISOControl() })
        return listOf(userId, deviceId, appSessionId, issuedAtEpochMillis.toString(), expiresAtEpochMillis.toString(), authorizationVersion.toString())
            .joinToString(separator = "") { "${it.length}:$it" }
    }
}

fun interface OfflineLeaseSignatureVerifier {
    /** Must verify a server signature using a pinned public key; there is intentionally no permissive default. */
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
        if (lease.signedPayload != lease.canonicalPayload() || lease.signature.isBlank()) return false
        return signatureVerifier.verify(lease.signedPayload, lease.signature)
    }
}
