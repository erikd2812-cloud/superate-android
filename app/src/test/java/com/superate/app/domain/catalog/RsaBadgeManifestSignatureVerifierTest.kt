package com.superate.app.domain.catalog

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class RsaBadgeManifestSignatureVerifierTest {
    @Test
    fun acceptsManifestSignedByTestKeyPair() {
        val keyPair = newTestKeyPair()
        val manifest = signedManifest(keyPair, "0".repeat(64))
        val verifier = BadgeManifestVerifier(
            RsaBadgeManifestSignatureVerifier(Base64.getEncoder().encodeToString(keyPair.public.encoded))
        )

        assertNotNull(verifier.verify(manifest))
    }

    @Test
    fun rejectsTamperedManifestSignature() {
        val keyPair = newTestKeyPair()
        val signed = signedManifest(keyPair, "0".repeat(64))
        val tampered = signed.copy(entries = listOf(BadgeManifestEntry("AD001", "1".repeat(64))))
        val verifier = BadgeManifestVerifier(
            RsaBadgeManifestSignatureVerifier(Base64.getEncoder().encodeToString(keyPair.public.encoded))
        )

        assertNull(verifier.verify(tampered))
    }

    private fun newTestKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun signedManifest(keyPair: KeyPair, hash: String): SignedBadgeManifest {
        val entries = listOf(BadgeManifestEntry("AD001", hash))
        val canonical = buildString {
            append(123456789L).append('\n')
            entries.sortedBy { it.specialtyCode }.forEach {
                append(it.specialtyCode).append(':').append(it.sha256.lowercase()).append('\n')
            }
        }.toByteArray(Charsets.UTF_8)
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keyPair.private)
            update(canonical)
            sign()
        }
        return SignedBadgeManifest(123456789L, entries, signature)
    }
}
