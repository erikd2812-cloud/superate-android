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
        // Dedicated offline-lease public key (SPKI DER, RSA-3072).
        const val OFFLINE_LEASE_PUBLIC_KEY_DER_BASE64 = "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEAtYDhAxupFmlqEk2/mRJ4P9fTn4cg7cwFwYhB9Gp6J/09mt2jVGX2Al0rZ96048155JRbeuHutH542p57N1u/cryQcuCyS87Zedf/AtcBhHEpl0DiVxbG5X9kctAcHPe/A5dnIjrOaD4sBpFj1bwmeYdAY+U/8Uucma2QcGMqLLQ7WiBWmwT0iyU6NlRQkxDJE/VknthhBRx8fvMlVGYVR0e4y/8KrSAE7pW2sY9AputFzG6iKSkn+u7YaGD86fXV7NQ/sjxHVOkXfESzv1vlsLHZIzNcS4BQJekF7HbYHeIfikPfYeGPn5x9inzSgEkDXXlCeAaDPaEdNMkY2noP6qtt7YMFFGyMnJzxh6Un9Qb6uZ/0t1OgJKKMRGV5Dph4f8JCwjWcY7nE4ZfvLcj8lhjOQtys9Q7J+otdyHlzUaiLIPvUK2ytWR12NivEhbv8Gnp8+kx7Sdq47HzFq1JC1wReQOX7XwZNppN5ndVwZTCtxnaN4+RK8gXe3Ph/qLcrAgMBAAE="
    }
}
