package com.superate.app.domain.catalog

import com.superate.app.domain.model.Specialty
import com.superate.app.domain.repository.SpecialtyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.*
import org.junit.Test

class CatalogSyncCoordinatorTest {
    @Test fun installsIntegrityCheckedBundledBadgesBeforePublishingWebCatalog() = kotlinx.coroutines.runBlocking {
        val snapshot = validCatalog()
        val cache = FakeCache()
        val repository = FakeRepository()
        val coordinator = CatalogSyncCoordinator(FakeRemote(snapshot), cache, repository)

        val result = coordinator.synchronize()

        assertEquals(CatalogSyncResult.Updated(snapshot.version, 519), result)
        assertEquals(519, cache.installedCodes.size)
        assertEquals(snapshot.specialties.map { it.code }.toSet(), cache.installedCodes)
        assertTrue(repository.replaced)
        assertTrue(cache.installedBeforeCatalog)
    }

    @Test fun doesNotPublishCatalogWhenBundledBadgeSetDoesNotMatch() = kotlinx.coroutines.runBlocking {
        val snapshot = validCatalog()
        val cache = FakeCache().apply { failInstall = true }
        val repository = FakeRepository()
        val result = CatalogSyncCoordinator(FakeRemote(snapshot), cache, repository).synchronize()
        assertTrue(result is CatalogSyncResult.Failed)
        assertFalse(repository.replaced)
    }

    @Test fun rejectsInvalidCatalogBeforeInstallingBadges() = kotlinx.coroutines.runBlocking {
        val valid = validCatalog()
        val snapshot = valid.copy(specialties = valid.specialties.drop(1))
        val cache = FakeCache()
        val repository = FakeRepository()
        val result = CatalogSyncCoordinator(FakeRemote(snapshot), cache, repository).synchronize()
        assertTrue(result is CatalogSyncResult.Failed)
        assertTrue(cache.installedCodes.isEmpty())
        assertFalse(repository.replaced)
    }

    private fun validCatalog(): CatalogSnapshot {
        val specialties = (1..519).map { index ->
            val code = "AA%03d".format(index)
            Specialty(
                id = index.toString(),
                code = code,
                name = "Especialidad $code",
                category = "Categoría ${(index - 1) % 11 + 1}",
                level = null,
                prerequisiteCodes = if (index in 2..107) listOf("AA%03d".format(index - 1)) else emptyList(),
                badgeAssetName = "$code.jpg"
            )
        }
        return CatalogSnapshot(123456789L, specialties, specialties.map { it.badgeAssetName!! }.toSet())
    }

    private class FakeRemote(private val snapshot: CatalogSnapshot) : CatalogRemoteDataSource {
        override suspend fun fetchCatalogSnapshot() = snapshot
    }

    private class FakeCache : BadgeCache {
        var installedCodes: Set<String> = emptySet()
        var failInstall = false
        var installedBeforeCatalog = false
        override fun installBundledBadges(catalogVersion: Long, expectedCodes: Set<String>): Int {
            if (failInstall) error("Bundled badge set mismatch")
            installedCodes = expectedCodes
            installedBeforeCatalog = true
            return expectedCodes.size
        }
    }

    private class FakeRepository : SpecialtyRepository {
        var replaced = false
        override fun observeCatalog(query: String, category: String?, level: String?): Flow<List<Specialty>> = emptyFlow()
        override fun observeCategories(): Flow<List<String>> = emptyFlow()
        override suspend fun getByCode(code: String): Specialty? = null
        override suspend fun replaceCatalog(snapshot: CatalogSnapshot) { replaced = true }
    }
}
