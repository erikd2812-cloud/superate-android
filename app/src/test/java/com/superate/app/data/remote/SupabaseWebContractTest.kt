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
    fun webCommunityAndProfileAssetTablesUseOfficialNames() {
        assertEquals("community_messages", SupabaseWebContract.Tables.COMMUNITY_MESSAGES)
        assertEquals("community_message_reactions", SupabaseWebContract.Tables.COMMUNITY_MESSAGE_REACTIONS)
        assertEquals("community_chat_restrictions", SupabaseWebContract.Tables.COMMUNITY_CHAT_RESTRICTIONS)
        assertEquals("community_badges", SupabaseWebContract.Tables.COMMUNITY_BADGES)
        assertEquals("community_user_badges", SupabaseWebContract.Tables.COMMUNITY_USER_BADGES)
        assertEquals("community_create_badge", SupabaseWebContract.Rpc.COMMUNITY_CREATE_BADGE)
        assertEquals("community_update_badge", SupabaseWebContract.Rpc.COMMUNITY_UPDATE_BADGE)
        assertEquals("community_delete_badge", SupabaseWebContract.Rpc.COMMUNITY_DELETE_BADGE)
        assertEquals("community_assign_badge", SupabaseWebContract.Rpc.COMMUNITY_ASSIGN_BADGE)
        assertEquals("community_unassign_badge", SupabaseWebContract.Rpc.COMMUNITY_UNASSIGN_BADGE)
        assertEquals("profile_photo_assets", SupabaseWebContract.Tables.PROFILE_PHOTO_ASSETS)
        assertEquals("edavid021129@gmail.com", SupabaseWebContract.ADMIN_EMAIL)
    }

    @Test
    fun officialProfilePhotoLimitsArePreserved() {
        assertEquals(3 * 1024 * 1024, SupabaseWebContract.Storage.PROFILE_PHOTO_MAX_BYTES)
        assertEquals(30, SupabaseWebContract.Storage.PROFILE_PHOTO_COOLDOWN_DAYS)
        assertEquals("profile-photos", SupabaseWebContract.Storage.PROFILE_PHOTOS_BUCKET)
    }
}
