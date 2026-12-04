package com.superate.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SupabaseWebContractTest {
    @Test
    fun officialAndDevelopmentProjectsRemainDistinct() {
        assertNotEquals(
            SupabaseWebContract.OFFICIAL_PROJECT_REF,
            SupabaseWebContract.DEVELOPMENT_PROJECT_REF
        )
    }

    @Test
    fun webAuthenticationAndRequestContractsUseOfficialNames() {
        assertEquals("user_access", SupabaseWebContract.Tables.USER_ACCESS)
        assertEquals("username-login", SupabaseWebContract.Functions.USERNAME_LOGIN)
        assertEquals("submit_specialty_request", SupabaseWebContract.Rpc.SUBMIT_SPECIALTY_REQUEST)
    }

    @Test
    fun officialProfilePhotoLimitsArePreserved() {
        assertEquals(3 * 1024 * 1024, SupabaseWebContract.Storage.PROFILE_PHOTO_MAX_BYTES)
        assertEquals(30, SupabaseWebContract.Storage.PROFILE_PHOTO_COOLDOWN_DAYS)
        assertEquals("profile-photos", SupabaseWebContract.Storage.PROFILE_PHOTOS_BUCKET)
    }
}
