package com.superate.app.domain.catalog

import com.superate.app.domain.repository.SpecialtyRepository

/** Read-only catalog transport matching the official Supérate Web schema. */
interface CatalogRemoteDataSource {
    suspend fun fetchCatalogSnapshot(): CatalogSnapshot
}

/** Bundled, APK-signed assets are the only trusted badge source until Web publishes a signed manifest. */
interface BadgeCache {
    fun installBundledBadges(catalogVersion: Long, expectedCodes: Set<String>): Int
}

sealed interface CatalogSyncResult {
    data class Updated(val catalogVersion: Long, val downloadedBadges: Int) : CatalogSyncResult
    data class Failed(val reason: String) : CatalogSyncResult
}

/**
 * Publishes Web catalog rows only when the complete catalog is valid and every required
 * badge exists in the integrity-checked assets packaged inside the APK. No unverified
 * public Storage object is ever installed as an official badge.
 */
class CatalogSyncCoordinator(
    private val remote: CatalogRemoteDataSource,
    private val badgeCache: BadgeCache,
    private val repository: SpecialtyRepository
) {
    suspend fun synchronize(): CatalogSyncResult {
        return try {
            val snapshot = remote.fetchCatalogSnapshot()
            val codes = snapshot.specialties.map { it.code }.toSet()
            if (codes.size != snapshot.specialties.size) {
                return CatalogSyncResult.Failed("El catálogo contiene códigos de especialidad duplicados.")
            }
            val expectedFiles = codes.map { "$it.jpg" }.toSet()
            val normalized = snapshot.copy(
                specialties = snapshot.specialties.map { it.copy(level = null, badgeAssetName = "${it.code}.jpg") },
                availableBadgeFiles = expectedFiles
            )
            val validation = CatalogSnapshotValidator.validate(normalized)
            if (!validation.isValid) {
                return CatalogSyncResult.Failed(validation.errors.joinToString(" "))
            }

            // This operation validates each packaged JPEG against its bundled SHA-256,
            // checks the exact code set, and atomically activates the private cache.
            val installedBadges = badgeCache.installBundledBadges(snapshot.version, codes)
            repository.replaceCatalog(normalized)
            CatalogSyncResult.Updated(snapshot.version, installedBadges)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            CatalogSyncResult.Failed(error.message ?: "No se pudo sincronizar el catálogo.")
        }
    }
}
