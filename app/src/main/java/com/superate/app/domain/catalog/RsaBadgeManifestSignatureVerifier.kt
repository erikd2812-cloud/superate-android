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
        // Production manifest verification key. The private half is stored in Supabase Vault and used only server-side.
        const val PRODUCTION_PUBLIC_KEY_DER_BASE64 =
            "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA3EbdwgqVsGYj3LP99v7nVGcOYkzQQ08LnlKz+oHj0/gGZyzF/SmgLYuoJzspTg7gDvFYlh9q19hT72UUUBw3pgK4e+LWXvkUUpGc6RGW2iS6w/qIRcIxiJCp+RRknujOUvmMo257MdRJerTWcAZIQrVA+gNSrJGqoIHQ5rIB97Peg5ypDnatpy93mODkYaMCc/sfMYEFCZc+ko5qs3NjVz+W6Av4p0UgqrkoduXmoz93zDWze/Voodo/scQaoQ9HC7b8GbkCeW9LQlURhn2MMhBa852OGPLiqAagjaQgGqorJO8sc9RmAQn8xgjuRt7CEOEkvSLBD+ci/jN6bQZJpwIDAQAB"
    }
}
