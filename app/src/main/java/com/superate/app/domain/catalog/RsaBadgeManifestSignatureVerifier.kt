package com.superate.app.domain.catalog

import android.util.Base64
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** RSA/SHA-256 verification with a public key pinned in the APK. */
class RsaBadgeManifestSignatureVerifier : BadgeManifestSignatureVerifier {
    override fun verify(canonicalPayload: ByteArray, signature: ByteArray): Boolean {
        return try {
            val keyBytes = Base64.decode(PUBLIC_KEY_DER_BASE64, Base64.DEFAULT)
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
        // DEV signing key. The private half is server-side only and is never packaged in the APK.
        const val PUBLIC_KEY_DER_BASE64 =
            "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAuhhUbwvUCW5OQf7v1nuEm6OG8HvHwltEb75WxVU9eLwUGiTYSnqWD6Mfh7du0VDOsMrL6zrMEl98zlS1boxEHKsVLISY3wJONOm9uNXzIM5DjhOeUe6JMrimqjoNGM67FtMaLx9aWIR6/a4XQAtzwhUp8/sue/w6vbtpbu/YbFanQ1FBXUR3CeZmF7u3LbRQGBPVkxkV5znIoL4sES68jlyR/IaeB4qncRID2yB0N6K1L+YHWb077DtP5lo2km+5je/eKYyfIfUyd0bAvprMRqDl0lfuo+t8njhzu527331zJjlA+lect7Trr9n7+44LhWs7Pmcuyk10Jr6lKP8z6wIDAQAB"
    }
}
