package com.superate.app

import android.app.Application
import android.os.Build
import com.superate.app.data.local.BadgeAssetStore
import com.superate.app.data.local.CatalogSeedLoader
import com.superate.app.auth.SecureAuthStore
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.core.security.DeviceSessionIdentityStore
import com.superate.app.data.local.RoomOutboxRepository
import com.superate.app.data.local.RoomSpecialtyRepository
import com.superate.app.data.local.RoomSpecialtyAccreditationCache
import com.superate.app.data.local.SuperateDatabase
import com.superate.app.data.local.dao.ChatMessageCacheDao
import com.superate.app.domain.catalog.BadgeManifestVerifier
import com.superate.app.domain.catalog.CatalogSyncCoordinator
import com.superate.app.domain.catalog.RsaBadgeManifestSignatureVerifier
import com.superate.app.domain.catalog.SupabaseCatalogRemoteDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.superate.app.data.remote.SupabaseClientFactory
import com.superate.app.data.remote.SupabaseDeviceSessionRemoteDataSource
import com.superate.app.data.remote.ProfilePhotoRemoteDataSource
import com.superate.app.data.remote.SupabaseProfileRemoteDataSource
import com.superate.app.data.remote.SupabaseSpecialtyProgressRemoteDataSource
import com.superate.app.data.remote.SupabaseCommunityBadgeRemoteDataSource
import com.superate.app.data.remote.UsernameAuthRemoteDataSource
import com.superate.app.data.repository.ProfilePhotoRepository
import com.superate.app.data.repository.RoomSupabaseSessionRepository
import io.github.jan.supabase.SupabaseClient

class SuperateApplication : Application() {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: SuperateDatabase by lazy {
        SuperateDatabase.getInstance(this)
    }

    val chatMessageCacheDao: ChatMessageCacheDao by lazy { database.chatMessageCacheDao() }

    val specialtyRepository: RoomSpecialtyRepository by lazy {
        RoomSpecialtyRepository(database)
    }

    val specialtyAccreditationCache: RoomSpecialtyAccreditationCache by lazy {
        RoomSpecialtyAccreditationCache(database)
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

    /** Null until the isolated development URL and publishable key are supplied at build time. */
    val supabaseClient: SupabaseClient? by lazy {
        SupabaseClientFactory.create(this)
    }

    val specialtyProgressRemote: SupabaseSpecialtyProgressRemoteDataSource? by lazy {
        supabaseClient?.let(::SupabaseSpecialtyProgressRemoteDataSource)
    }

    val communityBadgeRemote: SupabaseCommunityBadgeRemoteDataSource? by lazy {
        supabaseClient?.let(::SupabaseCommunityBadgeRemoteDataSource)
    }

    /** Refreshes from the authoritative backend; a failure never erases the last offline snapshot. */
    suspend fun synchronizeAccreditations(userId: String) {
        val remote = specialtyProgressRemote
            ?: throw IllegalStateException("El servicio de acreditaciones no está configurado.")
        val latest = remote.fetchAccreditations(userId)
        specialtyAccreditationCache.replaceForUser(userId, latest)
    }

    val usernameAuthRemote: UsernameAuthRemoteDataSource? by lazy {
        supabaseClient?.let(::UsernameAuthRemoteDataSource)
    }

    val profileRemote: SupabaseProfileRemoteDataSource? by lazy {
        supabaseClient?.let(::SupabaseProfileRemoteDataSource)
    }

    val deviceSessionRemote: SupabaseDeviceSessionRemoteDataSource? by lazy {
        supabaseClient?.let(::SupabaseDeviceSessionRemoteDataSource)
    }

    val profilePhotoRemote: ProfilePhotoRemoteDataSource? by lazy {
        if (supabaseClient == null) null else ProfilePhotoRemoteDataSource(this)
    }

    val profilePhotoRepository: ProfilePhotoRepository? by lazy {
        profilePhotoRemote?.let { ProfilePhotoRepository(this, database.accountDao(), it) }
    }

    private val deviceSessionIdentityStore: DeviceSessionIdentityStore by lazy {
        DeviceSessionIdentityStore(this)
    }

    val authService: SupabaseAuthService by lazy {
        SupabaseAuthService(SecureAuthStore(this))
    }

    private val deviceLabel: String by lazy {
        listOf(Build.MANUFACTURER, Build.MODEL)
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .joinToString(" ")
            .take(80)
            .ifBlank { "Android" }
    }

    /** Restores encrypted Auth, registers this installation server-side, and synchronizes its profile. */
    val sessionRepository: RoomSupabaseSessionRepository? by lazy {
        val client = supabaseClient ?: return@lazy null
        val profile = profileRemote ?: return@lazy null
        val deviceSessions = deviceSessionRemote ?: return@lazy null
        RoomSupabaseSessionRepository(
            supabase = client,
            accountDao = database.accountDao(),
            deviceSessionDao = database.deviceSessionDao(),
            deviceSessionRemote = deviceSessions,
            identityStore = deviceSessionIdentityStore,
            deviceLabel = deviceLabel,
            profileRemote = profile,
            authService = authService
        )
    }

    override fun onCreate() {
        super.onCreate()
        applicationScope.launch {
            runCatching {
                CatalogSeedLoader(this@SuperateApplication, specialtyRepository, badgeAssetStore).seedIfEmpty()
            }
            catalogSyncCoordinator.synchronize()
        }
    }
}
