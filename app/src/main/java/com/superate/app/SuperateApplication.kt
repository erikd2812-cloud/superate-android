package com.superate.app

import android.app.Application
import com.superate.app.data.local.RoomOutboxRepository
import com.superate.app.data.local.RoomSpecialtyRepository
import com.superate.app.data.local.SuperateDatabase
import com.superate.app.data.remote.SupabaseClientFactory
import com.superate.app.data.remote.SupabaseProfileRemoteDataSource
import com.superate.app.data.remote.SupabaseSpecialtyProgressRemoteDataSource
import com.superate.app.data.remote.UsernameAuthRemoteDataSource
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

    /** Restores the encrypted Supabase session and synchronizes its server-authoritative account profile. */
    val sessionRepository: RoomSupabaseSessionRepository? by lazy {
        val client = supabaseClient ?: return@lazy null
        val remote = profileRemote ?: return@lazy null
        RoomSupabaseSessionRepository(client, database.accountDao(), remote)
    }
}
