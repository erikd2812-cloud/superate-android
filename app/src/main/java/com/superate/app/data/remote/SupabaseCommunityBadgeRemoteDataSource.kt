package com.superate.app.data.remote

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class CommunityBadge(
    val id: Long,
    val name: String,
    val color: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

@Serializable
data class CommunityBadgeAssignment(
    @SerialName("badge_id") val badgeId: Long,
    @SerialName("assigned_at") val assignedAt: String,
    @SerialName("community_badges") val badge: CommunityBadge? = null
)

@Serializable
data class ApprovedCommunityUser(
    @SerialName("user_id") val userId: String,
    val username: String,
    @SerialName("public_name") val publicName: String? = null,
    @SerialName("display_name") val displayName: String? = null
) {
    val label: String get() = (publicName ?: displayName ?: username).ifBlank { username }
}

@Serializable
private data class ApprovedCommunityUserRow(
    @SerialName("user_id") val userId: String,
    val username: String? = null,
    @SerialName("public_name") val publicName: String? = null,
    @SerialName("display_name") val displayName: String? = null
)

@Serializable
private data class BadgeAssignmentRow(
    @SerialName("badge_id") val badgeId: Long,
    @SerialName("assigned_at") val assignedAt: String,
    @SerialName("community_badges") val badge: BadgeRelation? = null
)

@Serializable
private data class BadgeRelation(
    val id: Long,
    val name: String,
    val color: String
)

/**
 * Uses the production Web contract. All mutations call server-side SECURITY DEFINER RPCs;
 * the server rechecks the primary-admin identity and authorization on every operation.
 */
class SupabaseCommunityBadgeRemoteDataSource(
    private val supabase: SupabaseClient
) {
    suspend fun fetchMyBadges(userId: String): List<CommunityBadgeAssignment> =
        fetchAssignments(userId)

    suspend fun fetchAssignments(userId: String): List<CommunityBadgeAssignment> {
        require(userId.isNotBlank())
        return supabase.from("community_user_badges")
            .select(
                Columns.raw("badge_id,assigned_at,community_badges(id,name,color)")
            ) {
                filter { eq("user_id", userId) }
                order("assigned_at", Order.ASCENDING)
            }
            .decodeList<BadgeAssignmentRow>()
            .map {
                CommunityBadgeAssignment(
                    badgeId = it.badgeId,
                    assignedAt = it.assignedAt,
                    badge = it.badge?.let { badge ->
                        CommunityBadge(badge.id, badge.name, badge.color)
                    }
                )
            }
    }

    suspend fun fetchAllBadges(): List<CommunityBadge> =
        supabase.from("community_badges")
            .select(Columns.raw("id,name,color,created_at,updated_at")) {
                order("name", Order.ASCENDING)
            }
            .decodeList()

    suspend fun fetchApprovedUsers(): List<ApprovedCommunityUser> =
        supabase.from("user_access")
            .select(Columns.raw("user_id,username,public_name,display_name")) {
                filter { eq("status", "approved") }
                order("username", Order.ASCENDING)
            }
            .decodeList<ApprovedCommunityUserRow>()
            .mapNotNull { row ->
                row.username?.takeIf(String::isNotBlank)?.let { username ->
                    ApprovedCommunityUser(row.userId, username, row.publicName, row.displayName)
                }
            }

    suspend fun createBadge(name: String, color: String): CommunityBadge {
        validate(name, color)
        return supabase.postgrest.rpc(
            "community_create_badge",
            buildJsonObject {
                put("p_name", name.trim())
                put("p_color", color.uppercase())
            }
        ).decodeAs()
    }

    suspend fun updateBadge(id: Long, name: String, color: String): CommunityBadge {
        require(id > 0)
        validate(name, color)
        return supabase.postgrest.rpc(
            "community_update_badge",
            buildJsonObject {
                put("p_badge_id", id)
                put("p_name", name.trim())
                put("p_color", color.uppercase())
            }
        ).decodeAs()
    }

    suspend fun deleteBadge(id: Long) {
        require(id > 0)
        supabase.postgrest.rpc(
            "community_delete_badge",
            buildJsonObject { put("p_badge_id", id) }
        )
    }

    suspend fun assignBadge(userId: String, badgeId: Long) {
        require(userId.isNotBlank() && badgeId > 0)
        supabase.postgrest.rpc(
            "community_assign_badge",
            buildJsonObject {
                put("p_user_id", userId)
                put("p_badge_id", badgeId)
            }
        )
    }

    suspend fun unassignBadge(userId: String, badgeId: Long) {
        require(userId.isNotBlank() && badgeId > 0)
        supabase.postgrest.rpc(
            "community_unassign_badge",
            buildJsonObject {
                put("p_user_id", userId)
                put("p_badge_id", badgeId)
            }
        )
    }

    private fun validate(name: String, color: String) {
        require(name.trim().length in 2..30) {
            "El nombre del distintivo debe tener entre 2 y 30 caracteres."
        }
        require(COLOR_PATTERN.matches(color)) {
            "El color debe usar el formato hexadecimal #RRGGBB."
        }
    }

    private companion object {
        val COLOR_PATTERN = Regex("^#[0-9A-Fa-f]{6}$")
    }
}
