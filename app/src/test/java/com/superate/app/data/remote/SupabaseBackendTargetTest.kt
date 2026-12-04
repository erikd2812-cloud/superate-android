package com.superate.app.data.remote

import com.superate.app.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseBackendTargetTest {
    @Test
    fun buildVariantUsesItsDeclaredSupabaseProject() {
        when (BuildConfig.SUPABASE_TARGET) {
            "development" -> {
                assertTrue(BuildConfig.SUPABASE_URL.contains("fhmnovnowavuzcieulkq"))
                assertTrue(BuildConfig.SUPABASE_ANON_KEY.isNotBlank())
            }
            "production" -> {
                assertTrue(BuildConfig.SUPABASE_URL.contains("stzziwphennkzqhsenlo"))
                assertTrue(BuildConfig.SUPABASE_ANON_KEY.isNotBlank())
            }
            else -> assertEquals("development or production", BuildConfig.SUPABASE_TARGET)
        }
    }
}
