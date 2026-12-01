package com.superate.app.domain.catalog

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class RsaBadgeManifestSignatureVerifierTest {
    private val verifier = BadgeManifestVerifier(RsaBadgeManifestSignatureVerifier())

    @Test
    fun acceptsManifestSignedByPinnedDevPrivateKey() {
        val manifest = SignedBadgeManifest(
            catalogVersion = 123456789L,
            entries = listOf(
                BadgeManifestEntry("AD001", "0".repeat(64))
            ),
            signature = Base64.getDecoder().decode(
                "BuBzu5WG4yFhAho2pqOqV0kLV8dAnPdOIxXPM/DLF/tWbe8sKj9Z5+C1zh2OV1ZUzYpng8pAcx9R1udLjObKiDrKR5lwTkkfhqtqWtbamzietd/tEwVD5uCcyZYL1dYl9YGzQSLlEwFpZXPofMN2M4yjujIhOTAQHUp5/o4BGCwIf3tMYxOAwSlaOSASS2OYBze0EAVoBFuZLAHEFXNvVohM+Q9HBezcyNqnDJ9xzObzc3RYkixYByNiVDLnouD1QF05S27KtYEO2uFH76f5qsuc/iZlmUBhKwka04AOTX0Yybg+2qwbR0zdOfvPMfN6Euupe41qY31tzdjR6OGOqA=="
            )
        )
        assertNotNull(verifier.verify(manifest))
    }

    @Test
    fun rejectsTamperedManifestSignature() {
        val manifest = SignedBadgeManifest(
            catalogVersion = 123456789L,
            entries = listOf(BadgeManifestEntry("AD001", "1".repeat(64))),
            signature = Base64.getDecoder().decode(
                "BuBzu5WG4yFhAho2pqOqV0kLV8dAnPdOIxXPM/DLF/tWbe8sKj9Z5+C1zh2OV1ZUzYpng8pAcx9R1udLjObKiDrKR5lwTkkfhqtqWtbamzietd/tEwVD5uCcyZYL1dYl9YGzQSLlEwFpZXPofMN2M4yjujIhOTAQHUp5/o4BGCwIf3tMYxOAwSlaOSASS2OYBze0EAVoBFuZLAHEFXNvVohM+Q9HBezcyNqnDJ9xzObzc3RYkixYByNiVDLnouD1QF05S27KtYEO2uFH76f5qsuc/iZlmUBhKwka04AOTX0Yybg+2qwbR0zdOfvPMfN6Euupe41qY31tzdjR6OGOqA=="
            )
        )
        assertFalse(verifier.verify(manifest) != null)
    }
}
