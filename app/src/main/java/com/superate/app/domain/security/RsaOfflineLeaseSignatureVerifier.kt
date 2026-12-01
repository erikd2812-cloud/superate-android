package com.superate.app.domain.security

import android.util.Base64
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Dedicated verifier for offline authorization leases.
 * Its public key is intentionally different from the catalog badge-manifest key.
 */
class RsaOfflineLeaseSignatureVerifier : OfflineLeaseSignatureVerifier {
    override fun verify(signedPayload: String, signature: String): Boolean = try {
        val keyBytes = Base64.decode(OFFLINE_LEASE_PUBLIC_KEY_DER_BASE64, Base64.DEFAULT)
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(keyBytes))
        Signature.getInstance("SHA256withRSA").run {
            initVerify(publicKey)
            update(signedPayload.toByteArray(Charsets.UTF_8))
            verify(Base64.decode(signature, Base64.DEFAULT))
        }
    } catch (_: Exception) {
        false
    }

    private companion object {
        // Replaced with the public half of the dedicated OFFLINE_LEASE keypair before release.
        const val OFFLINE_LEASE_PUBLIC_KEY_DER_BASE64 = "OFFLINE_LEASE_PUBLIC_KEY_NOT_CONFIGURED"
    }
}
