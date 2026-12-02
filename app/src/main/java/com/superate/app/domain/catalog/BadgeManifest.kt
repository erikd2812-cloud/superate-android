package com.superate.app.domain.catalog

data class BadgeManifestEntry(
    val specialtyCode: String,
    val sha256: String
)

data class SignedBadgeManifest(
    val catalogVersion: Long,
    val entries: List<BadgeManifestEntry>,
    val signature: ByteArray
)

fun interface BadgeManifestSignatureVerifier {
    /** Implemented with the pinned server public key; no shared secret is shipped in the APK. */
    fun verify(canonicalPayload: ByteArray, signature: ByteArray): Boolean
}

class VerifiedBadgeManifest internal constructor(
    val catalogVersion: Long,
    entries: List<BadgeManifestEntry>
) {
    private val hashesByCode = entries.associate { it.specialtyCode to it.sha256.lowercase() }

    fun expectedSha256(code: String): String? = hashesByCode[code]
    fun specialtyCodes(): Set<String> = hashesByCode.keys

    fun matches(other: VerifiedBadgeManifest): Boolean =
        catalogVersion == other.catalogVersion && hashesByCode == other.hashesByCode
}

class BadgeManifestVerifier(
    private val signatureVerifier: BadgeManifestSignatureVerifier
) {
    fun verify(manifest: SignedBadgeManifest): VerifiedBadgeManifest? {
        if (manifest.catalogVersion <= 0 || manifest.entries.isEmpty()) return null
        if (manifest.entries.map { it.specialtyCode }.distinct().size != manifest.entries.size) return null
        if (manifest.entries.any {
                !CODE_PATTERN.matches(it.specialtyCode) || !SHA256_PATTERN.matches(it.sha256)
            }) return null

        val canonical = buildString {
            append(manifest.catalogVersion).append('\n')
            manifest.entries.sortedBy { it.specialtyCode }.forEach {
                append(it.specialtyCode).append(':').append(it.sha256.lowercase()).append('\n')
            }
        }.toByteArray(Charsets.UTF_8)

        if (!signatureVerifier.verify(canonical, manifest.signature.copyOf())) return null
        return VerifiedBadgeManifest(manifest.catalogVersion, manifest.entries)
    }

    private companion object {
        val CODE_PATTERN = Regex("[A-Z]{2}[0-9]{3}")
        val SHA256_PATTERN = Regex("[A-Fa-f0-9]{64}")
    }
}
