package com.superate.app.domain.catalog

import java.util.Base64
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** RSA/SHA-256 verification with a public key pinned in the APK. */
class RsaBadgeManifestSignatureVerifier(
    private val publicKeyDerBase64: String = PRODUCTION_PUBLIC_KEY_DER_BASE64
) : BadgeManifestSignatureVerifier {
    override fun verify(canonicalPayload: ByteArray, signature: ByteArray): Boolean {
        return try {
            val keyBytes = Base64.getDecoder().decode(publicKeyDerBase64)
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
        // Production catalog public key. The private key is held server-side in Supabase Vault.
        const val PRODUCTION_PUBLIC_KEY_DER_BASE64 =
            "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA2FAl5OAO62cQmC42PR0GaHNVJMbrfGLIRgKVAk5/q+bPXvHjPhz8eY+q1rOpjmQBjnpoRU4WP/FAGVPCashX4ePpmDxEORs6PZk0aFccegH3HHtGaoWoMB8Xff9PrIpVbx7jSb5DmlXKPkkoUTq8t+sAv8/RT0m0O8alv5L4ZZWGRA+afAEvaVOnkBQrjtSm6bMnFKmPeW4nJy0IIjv5b0NpSBUpPoGqRkaL1jNks5X2h934FtUQxlEcFTtmZOgqS4O2PK+Nn4jAnL8XSgivsBZwgnamDGUJynm6NGUv6O7KxKDMGJZZQErbfzdgODKIWuRJxquQqmiXSwdFdITmYQIDAQAB"
    }
}
