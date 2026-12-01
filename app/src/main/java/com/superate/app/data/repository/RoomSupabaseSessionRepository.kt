package com.superate.app.data.repository

import com.superate.app.core.security.DeviceSessionIdentityStore
import com.superate.app.data.local.dao.AccountDao
import com.superate.app.data.local.dao.DeviceSessionDao
import com.superate.app.data.local.entity.AccountEntity
import com.superate.app.data.local.entity.DeviceSessionEntity
import com.superate.app.data.remote.DeviceSessionRecord
import com.superate.app.data.remote.SupabaseDeviceSessionRemoteDataSource
import com.superate.app.data.remote.SupabaseProfileRemoteDataSource
import com.superate.app.domain.model.AccountState
import com.superate.app.domain.repository.SessionRepository
import com.superate.app.domain.repository.SessionSnapshot
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.time.Instant

/**
 * Connects the persisted Supabase Auth session to the server-authoritative profile and
 * the encrypted Room account cache. A local cached profile is never treated as proof
 * of an active or approved session.
 */
class DeviceSessionLimitException(
    val activeSessions: List<DeviceSessionRecord>,
    val maximum: Int
) : IllegalStateException("Se alcanzó el límite de $maximum dispositivo(s). Selecciona uno para desconectarlo.")

class RoomSupabaseSessionRepository(
    private val supabase: SupabaseClient,
    private val accountDao: AccountDao,
    private val deviceSessionDao: DeviceSessionDao,
    private val deviceSessionRemote: SupabaseDeviceSessionRemoteDataSource,
    private val identityStore: DeviceSessionIdentityStore,
    private val deviceLabel: String,
    private val profileRemote: SupabaseProfileRemoteDataSource
) : SessionRepository {
    private val sessionState = MutableStateFlow<SessionSnapshot?>(null)

    override fun observeSession(): Flow<SessionSnapshot?> = sessionState.asStateFlow()

    override suspend fun refreshSession(disconnectSessionId: String?): Result<SessionSnapshot> = runCatching {
        val authUser = supabase.auth.retrieveUserForCurrentSession(updateSession = true)
        val registered = try {
            deviceSessionRemote.register(
                sessionId = UUID.randomUUID().toString(),
                deviceId = identityStore.deviceId(),
                deviceLabel = deviceLabel,
                disconnectSessionId = disconnectSessionId
            )
        } catch (error: Exception) {
            val errorText = error.message.orEmpty()
            if (errorText.contains("DEVICE_SESSION_LIMIT_REACHED")) {
                val active = deviceSessionRemote.list().filter { it.revokedAtEpochMillis == null }
                val maximum = errorText.substringAfter("DEVICE_SESSION_LIMIT_REACHED:")
                    .trim().takeWhile(Char::isDigit).toIntOrNull() ?: 1
                throw DeviceSessionLimitException(active, maximum)
            }
            throw error
        }
        identityStore.replaceSessionId(registered.sessionId)
        val profile = profileRemote.fetchMyProfile(authUser.id)
        require(profile.userId == authUser.id) {
            "El perfil remoto no corresponde a la sesión autenticada."
        }
        val username = profile.username?.takeIf(String::isNotBlank)
            ?: throw IllegalStateException("La cuenta no tiene un nombre de usuario válido.")
        val email = profile.email?.takeIf(String::isNotBlank)
            ?: throw IllegalStateException("El perfil remoto no contiene el correo asociado.")
        val displayName = (profile.publicName ?: profile.displayName ?: username).trim()
        val existing = accountDao.findById(profile.userId)
        val now = System.currentTimeMillis()
        val role = if (profile.adminRole == "USER") "USER" else "ADMIN"
        deviceSessionRemote.list().forEach { record ->
            deviceSessionDao.upsert(record.toEntity(role))
        }
        accountDao.upsert(
            AccountEntity(
                userId = profile.userId,
                username = username,
                email = email,
                displayName = displayName,
                role = role,
                accountStatus = profile.status.uppercase(),
                profilePhotoLocalPath = existing?.profilePhotoLocalPath,
                profilePhotoRemoteKey = profile.profilePhotoKey,
                updatedAtEpochMillis = now
            )
        )
        val snapshot = SessionSnapshot(
            userId = profile.userId,
            username = username,
            displayName = displayName,
            role = role,
            profilePhotoRemoteKey = profile.profilePhotoKey,
            profilePhotoUpdatedAtEpochMillis = profile.profilePhotoUpdatedAt?.let { Instant.parse(it).toEpochMilli() },
            accountState = profile.status.toAccountState(),
            authorizationVersion = profile.authorizationVersion,
            lastServerValidationEpochMillis = now
        )
        sessionState.value = snapshot
        snapshot
    }

    override suspend fun signOut() {
        // Revoke on the server first. If this fails, keep the authenticated UI so the
        // user is not told they signed out while the device token remains authorized.
        deviceSessionRemote.revokeCurrent()
        try {
            supabase.auth.signOut()
        } catch (_: Exception) {
            // The server-side registry is already revoked; clear the local Auth session
            // so the UI cannot remain on an account screen backed by a dead access token.
            supabase.auth.clearSession()
        } finally {
            sessionState.value = null
        }
    }

    suspend fun revokeAllDeviceSessions() {
        deviceSessionRemote.revokeAll()
    }

    fun currentDeviceId(): String = identityStore.deviceId()

    suspend fun activeDeviceSessions(userId: String): List<DeviceSessionRecord> =
        deviceSessionRemote.list().also { records ->
            val role = accountDao.findById(userId)?.role ?: "USER"
            records.forEach { deviceSessionDao.upsert(it.toEntity(role)) }
        }

    suspend fun revokeDeviceSession(sessionId: String) {
        deviceSessionRemote.revoke(sessionId)
        deviceSessionDao.revoke(sessionId, System.currentTimeMillis())
    }

    suspend fun updateUsername(username: String): Result<SessionSnapshot> = runCatching {
        profileRemote.updateUsername(username)
        refreshSession().getOrThrow()
    }

    suspend fun updatePublicName(publicName: String): Result<SessionSnapshot> = runCatching {
        profileRemote.updatePublicName(publicName)
        refreshSession().getOrThrow()
    }

    suspend fun cachedAccount(userId: String): AccountEntity? = accountDao.findById(userId)

    private fun DeviceSessionRecord.toEntity(role: String) = DeviceSessionEntity(
        sessionId = sessionId,
        userId = userId,
        deviceId = deviceId,
        role = role,
        createdAtEpochMillis = createdAtEpochMillis,
        lastSeenAtEpochMillis = lastSeenAtEpochMillis,
        revokedAtEpochMillis = revokedAtEpochMillis,
        // A signed offline lease is intentionally not issued in this block.
        leaseIssuedAtEpochMillis = createdAtEpochMillis,
        leaseExpiresAtEpochMillis = createdAtEpochMillis,
        authorizationVersion = authorizationVersion,
        signedLeasePayload = null,
        leaseSignature = null
    )

    private fun String.toAccountState(): AccountState = when (lowercase()) {
        "pending" -> AccountState.PENDING
        "approved" -> AccountState.APPROVED
        "rejected" -> AccountState.REJECTED
        "suspended" -> AccountState.SUSPENDED
        "blocked" -> AccountState.BLOCKED
        else -> throw IllegalStateException("Estado de cuenta desconocido.")
    }
}
