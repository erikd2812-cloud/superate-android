package com.superate.app

import android.app.Application
import com.superate.app.data.local.BadgeAssetStore
import com.superate.app.data.local.CatalogSeedLoader
import com.superate.app.data.local.RoomOutboxRepository
import com.superate.app.data.local.RoomSpecialtyRepository
import com.superate.app.data.local.RoomUserSpecialtyProgressRepository
import com.superate.app.data.local.SuperateDatabase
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

    val userSpecialtyProgressRepository: RoomUserSpecialtyProgressRepository by lazy {
        RoomUserSpecialtyProgressRepository(database, database.userSpecialtyProgressDao())
    }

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
