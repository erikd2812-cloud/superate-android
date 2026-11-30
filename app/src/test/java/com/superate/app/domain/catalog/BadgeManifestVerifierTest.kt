package com.superate.app.domain.catalog

import org.junit.Assert.*
import org.junit.Test

class BadgeManifestVerifierTest {
    private val entries = listOf(
        BadgeManifestEntry("AA001", "a".repeat(64)),
        BadgeManifestEntry("CB001", "b".repeat(64))
    )

    @Test fun acceptsManifestOnlyWhenSignatureVerifierApprovesCanonicalPayload() {
        val verifier = BadgeManifestVerifier(
            BadgeManifestSignatureVerifier { payload, signature ->
                payload.toString(Charsets.UTF_8) ==
                    "7\nAA001:${"a".repeat(64)}\nCB001:${"b".repeat(64)}\n" &&
                    signature.contentEquals(byteArrayOf(1, 2, 3))
            }
        )
        val verified = verifier.verify(SignedBadgeManifest(7, entries, byteArrayOf(1, 2, 3)))
        assertNotNull(verified)
        assertEquals("a".repeat(64), verified?.expectedSha256("AA001"))
        assertNull(verified?.expectedSha256("ZZ999"))
    }

    @Test fun rejectsInvalidSignature() {
        val verifier = BadgeManifestVerifier(BadgeManifestSignatureVerifier { _, _ -> false })
        assertNull(verifier.verify(SignedBadgeManifest(7, entries, byteArrayOf(0))))
    }

    @Test fun rejectsDuplicateCodesAndMalformedHashes() {
        val verifier = BadgeManifestVerifier(BadgeManifestSignatureVerifier { _, _ -> true })
        val duplicate = listOf(entries[0], entries[0])
        assertNull(verifier.verify(SignedBadgeManifest(7, duplicate, byteArrayOf(1))))
        val malformed = listOf(BadgeManifestEntry("AA001", "not-a-sha256"))
        assertNull(verifier.verify(SignedBadgeManifest(7, malformed, byteArrayOf(1))))
    }
}
