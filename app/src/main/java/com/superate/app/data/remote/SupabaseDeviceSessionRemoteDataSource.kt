package com.superate.app.data.remote

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.OffsetDateTime

/** Server-authoritative device registry. All mutations go through authenticated RPCs. */
class SupabaseDeviceSessionRemoteDataSource(
    private val supabase: SupabaseClient
) {
    suspend fun register(
        sessionId: String,
        deviceId: String,
        deviceLabel: String,
        disconnectSessionId: String? = null
    ): DeviceSessionRecord {
        val parameters = buildJsonObject {
            put("p_session_id", sessionId)
            put("p_device_id", deviceId)
            put("p_device_label", deviceLabel.take(80))
            disconnectSessionId?.let { put("p_disconnect_session_id", it) }
        }
        return supabase.postgrest.rpc("register_device_session", parameters)
            .decodeAs<List<DeviceSessionRow>>()
            .singleOrNull()
            ?.toDomain()
            ?: throw IllegalStateException("El servidor no devolvió la sesión registrada.")
    }

    suspend fun touch(sessionId: String) {
        supabase.postgrest.rpc(
            "touch_device_session",
            buildJsonObject { put("p_session_id", sessionId) }
        )
    }

    suspend fun revoke(sessionId: String) {
        supabase.postgrest.rpc(
            "revoke_device_session",
            buildJsonObject { put("p_session_id", sessionId) }
        )
    }

    suspend fun revokeCurrent() {
        supabase.postgrest.rpc("revoke_current_device_session", buildJsonObject {})
    }

    suspend fun revokeAll() {
        supabase.postgrest.rpc("revoke_all_device_sessions", buildJsonObject {})
    }

    suspend fun list(): List<DeviceSessionRecord> =
        supabase.postgrest.rpc("list_device_sessions")
            .decodeList<DeviceSessionRow>()
            .map { it.toDomain() }

    private fun DeviceSessionRow.toDomain() = DeviceSessionRecord(
        sessionId = sessionId,
        userId = userId,
        deviceId = deviceId,
        deviceLabel = deviceLabel,
        createdAtEpochMillis = OffsetDateTime.parse(createdAt).toInstant().toEpochMilli(),
        lastSeenAtEpochMillis = OffsetDateTime.parse(lastSeenAt).toInstant().toEpochMilli(),
        revokedAtEpochMillis = revokedAt?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() },
        authorizationVersion = authorizationVersion
    )

    @Serializable
    private data class DeviceSessionRow(
        @SerialName("session_id") val sessionId: String,
        @SerialName("user_id") val userId: String,
        @SerialName("device_id") val deviceId: String,
        @SerialName("device_label") val deviceLabel: String,
        @SerialName("created_at") val createdAt: String,
        @SerialName("last_seen_at") val lastSeenAt: String,
        @SerialName("revoked_at") val revokedAt: String? = null,
        @SerialName("authorization_version") val authorizationVersion: Long
    )
}

data class DeviceSessionRecord(
    val sessionId: String,
    val userId: String,
    val deviceId: String,
    val deviceLabel: String,
    val createdAtEpochMillis: Long,
    val lastSeenAtEpochMillis: Long,
    val revokedAtEpochMillis: Long?,
    val authorizationVersion: Long
)
