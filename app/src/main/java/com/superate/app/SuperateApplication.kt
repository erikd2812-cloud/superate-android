package com.superate.app

import android.app.Application
import com.superate.app.data.local.BadgeAssetStore
import com.superate.app.data.local.CatalogSeedLoader
import com.superate.app.data.local.RoomOutboxRepository
import com.superate.app.data.local.RoomSpecialtyRepository
import com.superate.app.data.local.SuperateDatabase
import com.superate.app.data.remote.SupabaseSpecialtyProgressRemoteDataSource
import com.superate.app.auth.SecureAuthStore
import com.superate.app.domain.catalog.BadgeManifestVerifier
import com.superate.app.domain.catalog.CatalogSyncCoordinator
import com.superate.app.domain.catalog.RsaBadgeManifestSignatureVerifier
import com.superate.app.domain.catalog.SupabaseCatalogRemoteDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SuperateApplication : Application() {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: SuperateDatabase by lazy {
        SuperateDatabase.getInstance(this)
    }

    val specialtyRepository: RoomSpecialtyRepository by lazy {
        RoomSpecialtyRepository(database)
    }

    val specialtyProgressCache by lazy { RoomSpecialtyProgressCache(database) }

    val specialtyProgressRemote by lazy { SupabaseSpecialtyProgressRemoteDataSource(SecureAuthStore(this)) }

    val specialtyRequestDao by lazy { database.specialtyRequestDao() }

    val specialtyAccreditationDao by lazy { database.specialtyAccreditationDao() }

    val outboxRepository: RoomOutboxRepository by lazy {
        RoomOutboxRepository(database.outboxDao())
    }

    val badgeAssetStore: BadgeAssetStore by lazy {
        BadgeAssetStore(this)
    }

    private val catalogSyncCoordinator: CatalogSyncCoordinator by lazy {
        CatalogSyncCoordinator(
            remote = SupabaseCatalogRemoteDataSource(),
            manifestVerifier = BadgeManifestVerifier(RsaBadgeManifestSignatureVerifier()),
            badgeCache = badgeAssetStore,
            repository = specialtyRepository
        )
    }

    suspend fun synchronizeCatalog() = catalogSyncCoordinator.synchronize()

    override fun onCreate() {
        super.onCreate()
        applicationScope.launch {
            // Seed the audited catalog before networking so first launch already has offline data.
            runCatching {
                CatalogSeedLoader(this@SuperateApplication, specialtyRepository, badgeAssetStore).seedIfEmpty()
            }
            // Room remains the read source; a failed/absent network never clears local data.
            catalogSyncCoordinator.synchronize()
        }
    }
}
