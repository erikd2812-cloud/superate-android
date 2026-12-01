package com.superate.app

import android.app.Application
import com.superate.app.data.local.RoomOutboxRepository
import com.superate.app.data.local.RoomSpecialtyRepository
import com.superate.app.data.local.SuperateDatabase
import com.superate.app.data.remote.SupabaseClientFactory
import com.superate.app.data.remote.SupabaseSpecialtyProgressRemoteDataSource
import com.superate.app.data.remote.UsernameAuthRemoteDataSource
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

    /** Remote request/accreditation boundary; local caching is added in the offline-sync stage. */
    val specialtyProgressRemote: SupabaseSpecialtyProgressRemoteDataSource? by lazy {
        supabaseClient?.let(::SupabaseSpecialtyProgressRemoteDataSource)
    }

    /** Username/password sign-in uses the isolated Edge Function and encrypted Auth session storage. */
    val usernameAuthRemote: UsernameAuthRemoteDataSource? by lazy {
        supabaseClient?.let(::UsernameAuthRemoteDataSource)
    }
}
