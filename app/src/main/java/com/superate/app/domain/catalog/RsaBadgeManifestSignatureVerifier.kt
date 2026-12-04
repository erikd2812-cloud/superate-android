package com.superate.app.domain.catalog

import java.util.Base64
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** RSA/SHA-256 verification with a public key pinned in the APK. */
class RsaBadgeManifestSignatureVerifier : BadgeManifestSignatureVerifier {
    override fun verify(canonicalPayload: ByteArray, signature: ByteArray): Boolean {
        return try {
            val keyBytes = Base64.getDecoder().decode(PUBLIC_KEY_DER_BASE64)
            val publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(keyBytes))
            Signature.getInstance("SHA256withRSA").run {
                initVerify(publicKey)
                update(canonicalPayload)
                verify(signature)
            }
        } catch (_: Exception) {
            false
        }
    }

    private companion object {
        // Server signing key. The private half remains server-side and is never packaged in the APK.
        const val PUBLIC_KEY_DER_BASE64 =
            "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA2FAl5OAO62cQmC42PR0GaHNVJMbrfGLIRgKVAk5/q+bPXvHjPhz8eY+q1rOpjmQBjnpoRU4WP/FAGVPCashX4ePpmDxEORs6PZk0aFccegH3HHtGaoWoMB8Xff9PrIpVbx7jSb5DmlXKPkkoUTq8t+sAv8/RT0m0O8alv5L4ZZWGRA+afAEvaVOnkBQrjtSm6bMnFKmPeW4nJy0IIjv5b0NpSBUpPoGqRkaL1jNks5X2h934FtUQxlEcFTtmZOgqS4O2PK+Nn4jAnL8XSgivsBZwgnamDGUJynm6NGUv6O7KxKDMGJZZQErbfzdgODKIWuRJxquQqmiXSwdFdITmYQIDAQAB"
    }
}
