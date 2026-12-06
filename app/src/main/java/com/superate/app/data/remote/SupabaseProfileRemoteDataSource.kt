package com.superate.app.data.remote

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Reads and updates only the authenticated user's own profile; RLS remains authoritative. */
class SupabaseProfileRemoteDataSource(
    private val supabase: SupabaseClient
) {
    suspend fun fetchMyProfile(userId: String): RemoteAccountProfile {
        val rows = supabase.from("user_access")
            .select(
                Columns.raw(
                    "user_id,username,email,display_name,public_name,status,admin_role,authorization_version"
                )
            ) {
                filter { eq("user_id", userId) }
                limit(1)
            }
            .decodeList<RemoteAccountProfile>()

        val profile = rows.singleOrNull()
            ?: throw IllegalStateException("No se encontró el perfil asociado a la sesión.")

        // Photo metadata is stored in its own owner-scoped table, not in user_access.
        val photoRows = supabase.from("profile_photo_metadata")
            .select(Columns.raw("object_key,changed_at")) {
                filter { eq("user_id", userId) }
                limit(1)
            }
            .decodeList<ProfilePhotoMetadataRow>()
        val photo = photoRows.singleOrNull()

        return profile.copy(
            profilePhotoKey = photo?.objectKey,
            profilePhotoUpdatedAt = photo?.changedAt
        )
    }

    suspend fun updateUsername(username: String) {
        val normalized = username.trim().lowercase()
        require(USERNAME_PATTERN.matches(normalized)) {
            "El nombre de usuario debe tener entre 3 y 20 caracteres y usar letras, números o guion bajo."
        }
        supabase.postgrest.rpc(
            "set_my_username",
            buildJsonObject { put("p_username", normalized) }
        )
    }

    suspend fun updatePublicName(publicName: String) {
        val normalized = publicName.trim().replace(WHITESPACE, " ")
        require(normalized.length in 2..40) {
            "El nombre público debe tener entre 2 y 40 caracteres."
        }
        supabase.postgrest.rpc(
            "set_my_public_name",
            buildJsonObject { put("p_public_name", normalized) }
        )
    }

    @Serializable
    private data class ProfilePhotoMetadataRow(
        @SerialName("object_key") val objectKey: String,
        @SerialName("changed_at") val changedAt: String? = null
    )

    @Serializable
    data class RemoteAccountProfile(
        @SerialName("user_id") val userId: String,
        val username: String? = null,
        val email: String? = null,
        @SerialName("display_name") val displayName: String? = null,
        @SerialName("public_name") val publicName: String? = null,
        val status: String,
        @SerialName("admin_role") val adminRole: String,
        @SerialName("authorization_version") val authorizationVersion: Long,
        @SerialName("profile_photo_key") val profilePhotoKey: String? = null,
        @SerialName("profile_photo_updated_at") val profilePhotoUpdatedAt: String? = null
    )

    private companion object {
        val USERNAME_PATTERN = Regex("^[a-z0-9_]{3,20}$")
        val WHITESPACE = Regex("\\s+")
    }
}
