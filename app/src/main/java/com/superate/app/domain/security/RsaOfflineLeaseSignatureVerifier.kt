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
        const val OFFLINE_LEASE_PUBLIC_KEY_DER_BASE64 = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA0mUV+QS6M6hRmP1MkcoX2YpGNK8JbAASnTIq0DNfZagDuP6UgEiOPUe5b3Fwo6V8Bb/IKQbkoXnbbu2REbVoVPb1WKSeOwkVoFUMw5oTTsUM/d761IVRILY+eWg4HDV8F8vGUaf0iTcLF3YoXRrTUFzqgCPCkDmC+YT6BDs57BWYmpcQqOjGsDsVLNI5IQI/3dPSJN6bs9f9Lr5+rF1/jVuQXBMW9JNlFBfTcdnKeXOLbniFzC/B+u6tY2xhcm3VbzMigw55YIk6j5/RB616YkPmOTaHkDdJwY8ibbAeaMH9qGrnXzxV0XUvfLXlzQ3R323Q1PM3CRLwmzeskjDgUwIDAQAB"
    }
}
