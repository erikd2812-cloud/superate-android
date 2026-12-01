package com.superate.app.domain.catalog

import com.superate.app.domain.model.Specialty
import com.superate.app.domain.repository.SpecialtyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.*
import org.junit.Test

class CatalogSyncCoordinatorTest {
    private val levels = setOf("I", "II", "III", "IV", "V")

    @Test fun rejectsCatalogManifestVersionMismatchBeforeDownloadingBadges() = kotlinx.coroutines.runBlocking {
        val remote = FakeRemote(
            SignedBadgeManifest(8, listOf(BadgeManifestEntry("AA001", "a".repeat(64))), byteArrayOf(1)),
            CatalogSnapshot(9, emptyList(), levels, emptySet())
        )
        val coordinator = CatalogSyncCoordinator(remote,
            BadgeManifestVerifier(BadgeManifestSignatureVerifier { _, _ -> true }), FakeCache(), FakeRepository())
        assertTrue(coordinator.synchronize() is CatalogSyncResult.Failed)
        assertEquals(0, remote.downloadCount)
    }

    @Test fun rejectsManifestThatDoesNotCoverCatalogCodes() = kotlinx.coroutines.runBlocking {
        val specialties = (1..519).map { index ->
            val code = "AA%03d".format(index)
            Specialty(code, code, "Especialidad $code", "Categoría ${(index - 1) % 11 + 1}",
                if (index <= 9) levels.elementAt((index - 1) % 5) else null, emptyList(), "$code.jpg")
        }
        val remote = FakeRemote(
            SignedBadgeManifest(8, listOf(BadgeManifestEntry("ZZ999", "a".repeat(64))), byteArrayOf(1)),
            CatalogSnapshot(8, specialties, levels, emptySet())
        )
        val coordinator = CatalogSyncCoordinator(remote,
            BadgeManifestVerifier(BadgeManifestSignatureVerifier { _, _ -> true }), FakeCache(), FakeRepository())
        assertTrue(coordinator.synchronize() is CatalogSyncResult.Failed)
        assertEquals(0, remote.downloadCount)
    }

    private class FakeRemote(private val manifest: SignedBadgeManifest, private val snapshot: CatalogSnapshot) : CatalogRemoteDataSource {
        var downloadCount = 0
        override suspend fun fetchSignedBadgeManifest() = manifest
        override suspend fun fetchCatalogSnapshot() = snapshot
        override suspend fun downloadBadge(specialtyCode: String): ByteArray { downloadCount++; return byteArrayOf() }
    }
    private class FakeCache : BadgeCache {
        override fun containsValidBadge(code: String, manifest: VerifiedBadgeManifest) = false
        override fun installBadge(code: String, bytes: ByteArray, manifest: VerifiedBadgeManifest) = Unit
    }
    private class FakeRepository : SpecialtyRepository {
        override fun observeCatalog(query: String, category: String?, level: String?): Flow<List<Specialty>> = emptyFlow()
        override fun observeCategories(): Flow<List<String>> = emptyFlow()
        override fun observeLevels(): Flow<List<String>> = emptyFlow()
        override suspend fun getByCode(code: String): Specialty? = null
        override suspend fun replaceCatalog(snapshot: CatalogSnapshot) = Unit
    }
}
