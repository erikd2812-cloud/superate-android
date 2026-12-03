package com.superate.app.domain.catalog

import com.superate.app.domain.repository.SpecialtyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Read-only network boundary for the Supérate APK DEV catalog backend. */
interface CatalogRemoteDataSource {
    suspend fun fetchSignedBadgeManifest(): SignedBadgeManifest
    suspend fun fetchCatalogSnapshot(catalogVersion: Long): CatalogSnapshot
    suspend fun downloadBadge(specialtyCode: String, catalogVersion: Long): ByteArray
}

interface BadgeCache {
    fun containsValidBadge(code: String, manifest: VerifiedBadgeManifest): Boolean
    fun installBadgesAtomically(badges: Map<String, ByteArray>, manifest: VerifiedBadgeManifest)
}

sealed interface CatalogSyncResult {
    data class Updated(val catalogVersion: Long, val downloadedBadges: Int) : CatalogSyncResult
    data class Failed(val reason: String) : CatalogSyncResult
}

/** Keeps Room as the offline read source and validates all remote metadata before publishing a catalog. */
class CatalogSyncCoordinator(
    private val remote: CatalogRemoteDataSource,
    private val manifestVerifier: BadgeManifestVerifier,
    private val badgeCache: BadgeCache,
    private val repository: SpecialtyRepository
) {
    suspend fun synchronize(): CatalogSyncResult {
        return try {
            val verified = manifestVerifier.verify(remote.fetchSignedBadgeManifest())
                ?: return CatalogSyncResult.Failed("La firma o estructura del manifiesto no es válida.")
            val snapshot = remote.fetchCatalogSnapshot(verified.catalogVersion)
            if (snapshot.version != verified.catalogVersion) {
                return CatalogSyncResult.Failed("La versión del catálogo y del manifiesto no coincide.")
            }
            val codes = snapshot.specialties.map { it.code }.toSet()
            if (codes.size != snapshot.specialties.size || codes != verified.specialtyCodes()) {
                return CatalogSyncResult.Failed("Los códigos del catálogo no coinciden exactamente con el manifiesto.")
            }
            val expectedFiles = codes.map { it + ".jpg" }.toSet()
            val normalized = snapshot.copy(availableBadgeFiles = expectedFiles)
            val validation = CatalogSnapshotValidator.validate(normalized)
            if (!validation.isValid) return CatalogSyncResult.Failed(validation.errors.joinToString(" "))
            val missingCodes = codes.sorted().filterNot { code ->
                badgeCache.containsValidBadge(code, verified)
            }
            val pendingBadges = coroutineScope {
                val downloadLimit = Semaphore(6)
                missingCodes.map { code ->
                    async(Dispatchers.IO) {
                        downloadLimit.withPermit {
                            code to remote.downloadBadge(code, verified.catalogVersion)
                        }
                    }
                }.awaitAll().toMap(linkedMapOf())
            }
            // The cache validates every hash before swapping the complete directory.
            // Room is updated only after the verified badge set is safely installed.
            badgeCache.installBadgesAtomically(pendingBadges, verified)
            val latestManifest = manifestVerifier.verify(remote.fetchSignedBadgeManifest())
                ?: return CatalogSyncResult.Failed("No se pudo revalidar el manifiesto antes de publicar el catálogo.")
            if (!verified.matches(latestManifest)) {
                return CatalogSyncResult.Failed("El catálogo cambió durante la sincronización; se conservaron los datos locales anteriores.")
            }
            repository.replaceCatalog(normalized)
            CatalogSyncResult.Updated(snapshot.version, pendingBadges.size)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            CatalogSyncResult.Failed(error.message ?: "No se pudo sincronizar el catálogo.")
        }
    }
}
