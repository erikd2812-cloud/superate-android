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
        // Production offline-lease public key (SPKI DER, RSA-3072); private key stays in Supabase Vault.
        const val OFFLINE_LEASE_PUBLIC_KEY_DER_BASE64 = "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEAnO6RQdqI/QpQ3xNjoAAyqv4VWygsMNIhZMaLprjF3vMExcBwdTZbf6HKUgZF7Iikt5Tf/njAPNXAxVSUMsdS0hp852ybzfMJLurwYwIoRg91lMYYFyilN9UQJcvXRruPHwn999LEI/0g7jP3mDr18IUnZS2++7ZPeR/opHEL80/BqclTj29ru+AVlMBvTZGcUTCuqe71Onuw4vMWK3jIFgk6zDv6DMWXUOnfKVw5XSD5BMiETLWF+vYqm2xQQ4sGA0uju4aOLAYafzTLH7K0h/CpT7NDlBUS0HiXzworLsvcJux4Kr/Xch5PhwcSAbFEmRTjnsSuCiUuaRTsWZhC/b9n3+yteeGAZf4TZk37pQAH1AF2rvD4U5FHtwSQm2S9bkSzyC+qcxRYQfZv/ug1QW9nrcDAv1utjKd5YHtm8zcasApM32IUsRPRg+SVkr557pes7JqsBh2Bj/jv0Gw9iQXrEAvnOxu9rgEl0oMttIBn61/QIoAtfb7TSqJhktSTAgMBAAE="
    }
}
