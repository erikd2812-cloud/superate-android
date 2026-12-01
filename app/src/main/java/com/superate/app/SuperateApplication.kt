package com.superate.app

import android.app.Application
import android.os.Build
import com.superate.app.core.security.DeviceSessionIdentityStore
import com.superate.app.data.local.RoomOutboxRepository
import com.superate.app.data.local.RoomSpecialtyRepository
import com.superate.app.data.local.SuperateDatabase
import com.superate.app.data.remote.SupabaseClientFactory
import com.superate.app.data.remote.SupabaseDeviceSessionRemoteDataSource
import com.superate.app.data.remote.ProfilePhotoRemoteDataSource
import com.superate.app.data.remote.SupabaseProfileRemoteDataSource
import com.superate.app.data.remote.SupabaseSpecialtyProgressRemoteDataSource
import com.superate.app.data.remote.UsernameAuthRemoteDataSource
import com.superate.app.data.repository.ProfilePhotoRepository
import com.superate.app.data.repository.RoomSupabaseSessionRepository
import io.github.jan.supabase.SupabaseClient

class SuperateApplication : Application() {
    val database: SuperateDatabase by lazy {
        SuperateDatabase.getInstance(this)
    }

    val specialtyRepository: RoomSpecialtyRepository by lazy {
        RoomSpecialtyRepository(database)
    }

    val outboxRepository: RoomOutboxRepository by lazy {
        RoomOutboxRepository(database.outboxDao())
    }

    /** Null until the isolated development URL and publishable key are supplied at build time. */
    val supabaseClient: SupabaseClient? by lazy {
        SupabaseClientFactory.create(this)
    }

    val specialtyProgressRemote: SupabaseSpecialtyProgressRemoteDataSource? by lazy {
        supabaseClient?.let(::SupabaseSpecialtyProgressRemoteDataSource)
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
            profileRemote = profile
        )
    }
}
