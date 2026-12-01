package com.superate.app.domain.catalog

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class RsaBadgeManifestSignatureVerifierTest {
    private val verifier = BadgeManifestVerifier(RsaBadgeManifestSignatureVerifier())

    @Test
    fun acceptsManifestSignedByPinnedPrivateKey() {
        val manifest = SignedBadgeManifest(
            catalogVersion = 123456789L,
            entries = listOf(
                BadgeManifestEntry("AD001", "0".repeat(64))
            ),
            signature = Base64.getDecoder().decode(
                "AfChGW7OBDvGBj4VgnXSuqbytqBmqWf1DHT8HspsxvXeXqFIFy/WvK1EFfPyxBL+ptvQn+Gg07m4q9Lo59lefPCM7s66gAzOnOH3Zy77wCI5xzqZI5As1MHlDDx167BuQU3KEPpddAGiTxoNgUPItDHvBsztm4pgS/CaEGjGvgXP/NTicAkWDtq/MwG09ZdVmC533Xs2UEvgABuLj1xxYWhiajzPNv/fCaa75HrEeLMuUqlBT93dUJze/k9p3Jq/ev+mchCrVMq7Iw/c4CR8zqY8QBlog208V4GNdPW4zpxaSR2ZGGkNZyMxhmmV9BA4NXjhM4wmJPZ1Rxe25cHQ+A=="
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
                "AfChGW7OBDvGBj4VgnXSuqbytqBmqWf1DHT8HspsxvXeXqFIFy/WvK1EFfPyxBL+ptvQn+Gg07m4q9Lo59lefPCM7s66gAzOnOH3Zy77wCI5xzqZI5As1MHlDDx167BuQU3KEPpddAGiTxoNgUPItDHvBsztm4pgS/CaEGjGvgXP/NTicAkWDtq/MwG09ZdVmC533Xs2UEvgABuLj1xxYWhiajzPNv/fCaa75HrEeLMuUqlBT93dUJze/k9p3Jq/ev+mchCrVMq7Iw/c4CR8zqY8QBlog208V4GNdPW4zpxaSR2ZGGkNZyMxhmmV9BA4NXjhM4wmJPZ1Rxe25cHQ+A=="
            )
        )
        assertFalse(verifier.verify(manifest) != null)
    }
}
