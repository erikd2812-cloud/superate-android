package com.superate.app.domain.catalog

import com.superate.app.domain.model.Specialty
import com.superate.app.domain.repository.SpecialtyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class CatalogSyncCoordinatorTest {
    @Test fun rejectsCatalogManifestVersionMismatchBeforeDownloadingBadges() = kotlinx.coroutines.runBlocking {
        val remote = FakeRemote(
            SignedBadgeManifest(8, listOf(BadgeManifestEntry("AA001", "a".repeat(64))), byteArrayOf(1)),
            CatalogSnapshot(9, emptyList(), emptySet())
        )
        val coordinator = CatalogSyncCoordinator(remote,
            BadgeManifestVerifier(BadgeManifestSignatureVerifier { _, _ -> true }), FakeCache(), FakeRepository())
        assertTrue(coordinator.synchronize() is CatalogSyncResult.Failed)
        assertEquals(0, remote.downloadCount)
    }

    @Test fun rejectsManifestThatDoesNotCoverCatalogCodes() = kotlinx.coroutines.runBlocking {
        val catalog = validCatalog()
        val remote = FakeRemote(
            SignedBadgeManifest(8, listOf(BadgeManifestEntry("ZZ999", "a".repeat(64))), byteArrayOf(1)),
            catalog
        )
        val coordinator = CatalogSyncCoordinator(remote,
            BadgeManifestVerifier(BadgeManifestSignatureVerifier { _, _ -> true }), FakeCache(), FakeRepository())
        assertTrue(coordinator.synchronize() is CatalogSyncResult.Failed)
        assertEquals(0, remote.downloadCount)
    }

    @Test fun installsAllVerifiedBadgesAsOneBatchBeforePublishingRoomCatalog() = kotlinx.coroutines.runBlocking {
        val snapshot = validCatalog()
        val manifest = SignedBadgeManifest(
            snapshot.version,
            snapshot.specialties.map { BadgeManifestEntry(it.code, "a".repeat(64)) },
            byteArrayOf(1)
        )
        val remote = FakeRemote(manifest, snapshot)
        val cache = FakeCache()
        val repository = FakeRepository()
        val coordinator = CatalogSyncCoordinator(
            remote,
            BadgeManifestVerifier(BadgeManifestSignatureVerifier { _, _ -> true }),
            cache,
            repository
        )

        val result = coordinator.synchronize()

        assertEquals(CatalogSyncResult.Updated(snapshot.version, 519), result)
        assertEquals(519, remote.downloadCount)
        assertEquals(519, cache.installedCount)
        assertTrue(cache.installedAtomically)
        assertTrue(repository.replaced)
    }


    @Test fun doesNotPublishCatalogIfSignedManifestChangesDuringSync() = kotlinx.coroutines.runBlocking {
        val snapshot = validCatalog()
        val entries = snapshot.specialties.map { BadgeManifestEntry(it.code, "a".repeat(64)) }
        val original = SignedBadgeManifest(snapshot.version, entries, byteArrayOf(1))
        val changed = original.copy(catalogVersion = snapshot.version + 1)
        val remote = FakeRemote(listOf(original, changed), snapshot)
        val repository = FakeRepository()
        val coordinator = CatalogSyncCoordinator(
            remote,
            BadgeManifestVerifier(BadgeManifestSignatureVerifier { _, _ -> true }),
            FakeCache(),
            repository
        )

        val result = coordinator.synchronize()

        assertTrue(result is CatalogSyncResult.Failed)
        assertFalse(repository.replaced)
    }

    private fun validCatalog(): CatalogSnapshot {
        val levels = listOf("I", "II", "III", "IV", "V")
        val specialties = (1..519).map { index ->
            val code = "AA%03d".format(index)
            Specialty(
                id = index.toString(),
                code = code,
                name = "Especialidad $code",
                category = "Categoría ${(index - 1) % 11 + 1}",
                level = levels[(index - 1) % 5],
                prerequisiteCodes = if (index in 2..107) listOf("AA%03d".format(index - 1)) else emptyList(),
                badgeAssetName = "$code.jpg"
            )
        }
        return CatalogSnapshot(123456789L, specialties, specialties.map { it.badgeAssetName!! }.toSet())
    }

    private class FakeRemote(
        private val manifests: List<SignedBadgeManifest>,
        private val snapshot: CatalogSnapshot
    ) : CatalogRemoteDataSource {
        constructor(manifest: SignedBadgeManifest, snapshot: CatalogSnapshot) : this(listOf(manifest), snapshot)
        private val downloads = AtomicInteger()
        val downloadCount: Int get() = downloads.get()
        private var manifestIndex = 0
        override suspend fun fetchSignedBadgeManifest(): SignedBadgeManifest {
            val result = manifests[minOf(manifestIndex, manifests.lastIndex)]
            manifestIndex++
            return result
        }
        override suspend fun fetchCatalogSnapshot(catalogVersion: Long) = snapshot
        override suspend fun downloadBadge(specialtyCode: String, catalogVersion: Long): ByteArray {
            downloads.incrementAndGet()
            return byteArrayOf(1, 2, 3)
        }
    }

    private class FakeCache : BadgeCache {
        var installedCount = 0
        var installedAtomically = false
        override fun containsValidBadge(code: String, manifest: VerifiedBadgeManifest) = false
        override fun installBadgesAtomically(badges: Map<String, ByteArray>, manifest: VerifiedBadgeManifest) {
            installedCount = badges.size
            installedAtomically = true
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
