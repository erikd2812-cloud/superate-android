package com.superate.app.domain.security

import org.junit.Assert.*
import org.junit.Test

class SessionPolicyTest {
    private fun sessions(count: Int) = (1..count).map {
        SessionCandidate("s$it", "d$it", it.toLong())
    }

    @Test fun standardUsersHaveUnlimitedDevices() {
        assertEquals(Int.MAX_VALUE, SessionPolicy.maximumFor(AccountRole.USER))
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.USER, sessions(0)))
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.USER, sessions(3)))
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.USER, sessions(100)))
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.USER, sessions(10_000)))
    }

    @Test fun administratorsHaveUnlimitedDevices() {
        assertEquals(Int.MAX_VALUE, SessionPolicy.maximumFor(AccountRole.ADMIN))
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.ADMIN, sessions(5)))
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.ADMIN, sessions(100)))
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.ADMIN, sessions(10_000)))
    }

    @Test fun noSessionMustBeSelectedOrDisconnectedWhenAddingAnotherDevice() {
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.USER, sessions(25), "unknown"))
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.ADMIN, sessions(25), "s2"))
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.USER, sessions(25)))
    }

    @Test fun revokedSessionsDoNotAffectUnlimitedAdmission() {
        val list = sessions(3).map { if (it.sessionId == "s1") it.copy(revoked = true) else it }
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.USER, list))
    }

    @Test fun offlineLeaseRequiresBoundedLifetimeAndValidSignature() {
        val now = 1_000_000L
        val unsigned = OfflineLease(now - 100, now + OFFLINE_LEASE_MAX_AGE_MILLIS - 100, "u1", "d1", "s1", 4, "", "signature")
        val lease = unsigned.copy(signedPayload = unsigned.canonicalPayload())
        val verifier = OfflineLeaseSignatureVerifier { payload, signature -> payload == lease.canonicalPayload() && signature == "signature" }
        assertTrue(OfflineLeasePolicy.isValid(lease, now, "u1", "d1", 4, verifier))
        assertFalse(OfflineLeasePolicy.isValid(lease.copy(deviceId = "d2"), now, "u1", "d1", 4, verifier))
        assertFalse(OfflineLeasePolicy.isValid(lease.copy(appSessionId = "s2"), now, "u1", "d1", 4, verifier))
        assertFalse(OfflineLeasePolicy.isValid(lease.copy(issuedAtEpochMillis = now + 1), now, "u1", "d1", 4, verifier))
        assertFalse(OfflineLeasePolicy.isValid(lease.copy(expiresAtEpochMillis = now + OFFLINE_LEASE_MAX_AGE_MILLIS + 1), now, "u1", "d1", 4, verifier))
        assertFalse(OfflineLeasePolicy.isValid(lease, now, "u1", "d1", 5, verifier))
        assertFalse(OfflineLeasePolicy.isValid(lease, now, "u1", "d1", 4, OfflineLeaseSignatureVerifier { _, _ -> false }))
    }
}
