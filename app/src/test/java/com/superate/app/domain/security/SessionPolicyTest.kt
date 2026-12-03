package com.superate.app.domain.security

import org.junit.Assert.*
import org.junit.Test

class SessionPolicyTest {
    private fun sessions(count: Int) = (1..count).map {
        SessionCandidate("s$it", "d$it", it.toLong())
    }

    @Test fun standardUserLimitIsOne() {
        assertEquals(1, SessionPolicy.maximumFor(AccountRole.USER))
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.USER, emptyList()))
        assertTrue(SessionPolicy.evaluate(AccountRole.USER, sessions(1)) is SessionAdmission.SelectionRequired)
    }

    @Test fun administratorLimitIsThree() {
        assertEquals(3, SessionPolicy.maximumFor(AccountRole.ADMIN))
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.ADMIN, sessions(2)))
        assertTrue(SessionPolicy.evaluate(AccountRole.ADMIN, sessions(3)) is SessionAdmission.SelectionRequired)
    }

    @Test fun explicitSelectionIsRequiredAndValidated() {
        assertTrue(SessionPolicy.evaluate(AccountRole.USER, sessions(1), "unknown") is SessionAdmission.InvalidSelection)
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.USER, sessions(1), "s1"))
    }

    @Test fun aSingleSelectionCannotRepairAnAlreadyOverLimitState() {
        val overLimit = sessions(4)
        assertTrue(
            SessionPolicy.evaluate(AccountRole.ADMIN, overLimit, "s1") is
                SessionAdmission.SelectionRequired
        )
    }

    @Test fun revokedSessionsDoNotConsumeSlots() {
        val list = sessions(1).map { it.copy(revoked = true) }
        assertEquals(SessionAdmission.Allowed, SessionPolicy.evaluate(AccountRole.USER, list))
    }

    @Test fun offlineLeaseRequiresBoundedLifetimeAndValidSignature() {
        val now = 1_000_000L
        val unsigned = OfflineLease(now - 100, now + OFFLINE_LEASE_MAX_AGE_MILLIS - 100, "u1", "d1", "s1", 4, "", "signature")
        val lease = unsigned.copy(signedPayload = unsigned.canonicalPayload())
        val verifier = OfflineLeaseSignatureVerifier { payload, signature -> payload == lease.canonicalPayload() && signature == "signature" }
        assertTrue(OfflineLeasePolicy.isValid(lease, now, "u1", "d1", 4, verifier))
        assertFalse(OfflineLeasePolicy.isValid(lease.copy(deviceId = "d2"), now, "u1", "d1", 4, verifier))
        assertFalse(OfflineLeasePolicy.isValid(lease.copy(expiresAtEpochMillis = now + OFFLINE_LEASE_MAX_AGE_MILLIS + 1), now, "u1", "d1", 4, verifier))
        assertFalse(OfflineLeasePolicy.isValid(lease, now, "u1", "d1", 5, verifier))
        assertFalse(OfflineLeasePolicy.isValid(lease, now, "u1", "d1", 4, OfflineLeaseSignatureVerifier { _, _ -> false }))
    }
}
