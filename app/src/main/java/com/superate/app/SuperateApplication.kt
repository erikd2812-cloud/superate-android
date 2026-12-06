package com.superate.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.superate.app.BuildConfig
import com.superate.app.data.local.AccreditationCacheRepository
import com.superate.app.data.local.BadgeAssetStore
import com.superate.app.data.local.BundledBrandingAssetStore
import com.superate.app.data.local.CatalogSeedLoader
import com.superate.app.data.local.RoomOutboxRepository
import com.superate.app.data.local.RoomSpecialtyRepository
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

    val accreditationCache: AccreditationCacheRepository by lazy {
        AccreditationCacheRepository(database)
    }

    val specialtyRepository: RoomSpecialtyRepository by lazy {
        RoomSpecialtyRepository(database)
    }

    val chatMessageCacheDao by lazy { database.chatMessageCacheDao() }

    val outboxRepository: RoomOutboxRepository by lazy {
        RoomOutboxRepository(database.outboxDao())
    }

    val brandingAssetStore: BundledBrandingAssetStore by lazy {
        BundledBrandingAssetStore(this)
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

    private fun initializePush() {
        val firebaseAppId = if (BuildConfig.DEBUG) BuildConfig.FIREBASE_DEBUG_APP_ID else BuildConfig.FIREBASE_APP_ID
        if (BuildConfig.FIREBASE_API_KEY.isNotBlank() &&
            firebaseAppId.isNotBlank() &&
            BuildConfig.FIREBASE_PROJECT_ID.isNotBlank() &&
            BuildConfig.FIREBASE_MESSAGING_SENDER_ID.isNotBlank() &&
            FirebaseApp.getApps(this).isEmpty()
        ) {
            val options = FirebaseOptions.Builder()
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setApplicationId(firebaseAppId)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setGcmSenderId(BuildConfig.FIREBASE_MESSAGING_SENDER_ID)
                .build()
            FirebaseApp.initializeApp(this, options)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "superate_updates",
                "Avisos de Supérate",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "Avisos de solicitudes y comunicados oficiales." }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onCreate() {
        super.onCreate()
        initializePush()
        applicationScope.launch {
            // Copy all packaged branding into private storage without blocking app startup.
            brandingAssetStore.installBundledAssets()
            // Seed the audited catalog before networking so first launch already has offline data.
            runCatching {
                CatalogSeedLoader(this@SuperateApplication, specialtyRepository, badgeAssetStore).seedIfEmpty()
            }
            // Room remains the read source; a failed/absent network never clears local data.
            catalogSyncCoordinator.synchronize()
        }
    }
}
