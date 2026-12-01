package com.superate.app.data.remote

import android.content.Context
import com.superate.app.BuildConfig
import com.superate.app.core.security.EncryptedAuthStorage
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.postgrest.Postgrest

/**
 * Builds a client configured exclusively for the isolated APK development project.
 * No service-role or secret key is accepted by this factory.
 */
object SupabaseClientFactory {
    fun create(context: Context): SupabaseClient? {
        val url = BuildConfig.SUPABASE_URL.trim()
        val publishableKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
        if (url.isBlank() || publishableKey.isBlank()) return null
        require(url == DEVELOPMENT_PROJECT_URL) {
            "La compilación actual solo puede conectarse al backend aislado de desarrollo."
        }

        val secureAuthStorage = EncryptedAuthStorage(context.applicationContext)
        return createSupabaseClient(
            supabaseUrl = url,
            supabaseKey = publishableKey
        ) {
            install(Auth) {
                sessionManager = secureAuthStorage
                codeVerifierCache = secureAuthStorage
                flowType = FlowType.PKCE
                scheme = "superate"
                host = "auth"
                alwaysAutoRefresh = true
                autoLoadFromStorage = true
                autoSaveToStorage = true
                enableLifecycleCallbacks = true
            }
            install(Postgrest)
        }
    }

    private const val DEVELOPMENT_PROJECT_URL = "https://fhmnovnowavuzcieulkq.supabase.co"
}
