package com.superate.app.data.repository

import com.superate.app.core.security.DeviceSessionIdentityStore
import com.superate.app.auth.StoredAuthSession
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.data.local.dao.AccountDao
import com.superate.app.data.local.dao.DeviceSessionDao
import com.superate.app.data.local.entity.AccountEntity
import com.superate.app.data.local.entity.DeviceSessionEntity
import com.superate.app.data.remote.DeviceSessionRecord
import com.superate.app.data.remote.SupabaseDeviceSessionRemoteDataSource
import com.superate.app.data.remote.SupabaseProfileRemoteDataSource
import com.superate.app.domain.model.AccountState
import com.superate.app.domain.security.OfflineLease
import com.superate.app.domain.repository.SessionRepository
import com.superate.app.domain.repository.SessionSnapshot
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.io.IOException
import java.time.OffsetDateTime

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
    private val profileRemote: SupabaseProfileRemoteDataSource,
    private val authService: SupabaseAuthService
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
        val authSession = supabase.auth.currentSessionOrNull()
            ?: throw IllegalStateException("Supabase no conservó la sesión autenticada.")
        val storedAuthSession = StoredAuthSession(
            accessToken = authSession.accessToken,
            refreshToken = authSession.refreshToken,
            expiresAtEpochSeconds = now / 1000L + authSession.expiresIn,
            sessionId = registered.sessionId,
            userId = profile.userId
        )
        authService.syncSession(storedAuthSession, identityStore.deviceId())
        val offlineLease = runCatching { authService.issueOfflineLease() }.getOrNull()
        deviceSessionRemote.list().forEach { record ->
            val lease = if (record.sessionId == registered.sessionId) offlineLease ?: authService.currentOfflineLease() else null
            deviceSessionDao.upsert(record.toEntity(role, lease))
        }
        if (offlineLease != null) deviceSessionDao.upsert(registered.toEntity(role, offlineLease))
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
            profilePhotoUpdatedAtEpochMillis = profile.profilePhotoUpdatedAt?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() },
            accountState = profile.status.toAccountState(),
            authorizationVersion = profile.authorizationVersion,
            lastServerValidationEpochMillis = now,
            isOffline = false
        )
        sessionState.value = snapshot
        snapshot
    }.recoverCatching { error ->
        if (isAuthorizationFailure(error)) authService.clearLocalSession()
        if (!isNetworkFailure(error)) throw error
        restoreOfflineSession().getOrElse { throw error }
    }

    suspend fun restoreOfflineSession(): Result<SessionSnapshot> = runCatching {
        val userId = authService.currentUserId()
            ?: throw IllegalStateException("No hay una identidad local autenticada.")
        val sessionId = authService.currentSessionId()
            ?: throw IllegalStateException("No hay una sesión de dispositivo local.")
        val deviceId = identityStore.deviceId()
        val account = accountDao.findById(userId)
            ?: throw IllegalStateException("No existe un perfil local para esta cuenta.")
        require(account.accountStatus.equals("APPROVED", ignoreCase = true)) {
            "La cuenta no tiene autorización local para iniciar una sesión sin conexión."
        }
        val device = deviceSessionDao.getActiveForUser(userId).firstOrNull {
            it.sessionId == sessionId && it.deviceId == deviceId
        } ?: throw IllegalStateException("Este dispositivo no tiene una sesión local autorizada.")
        require(authService.restoreOfflineSession(device.authorizationVersion)) {
            "La licencia sin conexión expiró o no superó la verificación criptográfica."
        }
        val lease = authService.currentOfflineLease()
            ?: throw IllegalStateException("No existe una licencia sin conexión almacenada.")
        require(lease.appSessionId == sessionId && lease.userId == userId && lease.deviceId == deviceId) {
            "La licencia sin conexión no corresponde a esta cuenta, sesión y dispositivo."
        }
        require(device.signedLeasePayload == lease.signedPayload && device.leaseSignature == lease.signature) {
            "La licencia local no coincide con el registro cifrado del dispositivo."
        }
        SessionSnapshot(
            userId = account.userId,
            username = account.username,
            displayName = account.displayName,
            role = account.role,
            profilePhotoRemoteKey = account.profilePhotoRemoteKey,
            profilePhotoUpdatedAtEpochMillis = null,
            accountState = account.accountStatus.toAccountState(),
            authorizationVersion = device.authorizationVersion,
            lastServerValidationEpochMillis = device.lastSeenAtEpochMillis,
            isOffline = true
        ).also { sessionState.value = it }
    }

    override suspend fun signOut() {
        check(!authService.isOfflineSession()) {
            "No puedes cerrar la sesión mientras el dispositivo está sin conexión."
        }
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
            authService.clearLocalSession()
            sessionState.value = null
        }
    }

    suspend fun revokeAllDeviceSessions() {
        check(!authService.isOfflineSession()) { "No puedes desconectar dispositivos sin conexión." }
        deviceSessionRemote.revokeAll()
    }

    fun currentDeviceId(): String = identityStore.deviceId()

    suspend fun activeDeviceSessions(userId: String): List<DeviceSessionRecord> {
        if (authService.isOfflineSession()) {
            return deviceSessionDao.getActiveForUser(userId).map { entity ->
                DeviceSessionRecord(
                    sessionId = entity.sessionId,
                    userId = entity.userId,
                    deviceId = entity.deviceId,
                    deviceLabel = if (entity.deviceId == identityStore.deviceId()) "Este dispositivo" else "Dispositivo Android",
                    createdAtEpochMillis = entity.createdAtEpochMillis,
                    lastSeenAtEpochMillis = entity.lastSeenAtEpochMillis,
                    revokedAtEpochMillis = entity.revokedAtEpochMillis,
                    authorizationVersion = entity.authorizationVersion
                )
            }
        }
        return deviceSessionRemote.list().also { records ->
            val role = accountDao.findById(userId)?.role ?: "USER"
            val currentLease = authService.currentOfflineLease()
            records.forEach { record ->
                val lease = if (record.sessionId == authService.currentSessionId()) currentLease else null
                deviceSessionDao.upsert(record.toEntity(role, lease))
            }
        }
    }

    suspend fun revokeDeviceSession(sessionId: String) {
        check(!authService.isOfflineSession()) { "No puedes desconectar dispositivos sin conexión." }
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

    private fun DeviceSessionRecord.toEntity(role: String, lease: OfflineLease? = null) = DeviceSessionEntity(
        sessionId = sessionId,
        userId = userId,
        deviceId = deviceId,
        role = role,
        createdAtEpochMillis = createdAtEpochMillis,
        lastSeenAtEpochMillis = lastSeenAtEpochMillis,
        revokedAtEpochMillis = revokedAtEpochMillis,
        leaseIssuedAtEpochMillis = lease?.issuedAtEpochMillis ?: createdAtEpochMillis,
        leaseExpiresAtEpochMillis = lease?.expiresAtEpochMillis ?: createdAtEpochMillis,
        authorizationVersion = lease?.authorizationVersion ?: authorizationVersion,
        signedLeasePayload = lease?.signedPayload,
        leaseSignature = lease?.signature
    )

    private fun String.toAccountState(): AccountState = when (lowercase()) {
        "pending" -> AccountState.PENDING
        "approved" -> AccountState.APPROVED
        "rejected" -> AccountState.REJECTED
        "suspended" -> AccountState.SUSPENDED
        "blocked" -> AccountState.BLOCKED
        else -> throw IllegalStateException("Estado de cuenta desconocido.")
    }
    private fun isAuthorizationFailure(error: Throwable): Boolean {
        val text = (error.toString() + " " + generateSequence(error) { it.cause }.take(6).joinToString(" ") { it.message.orEmpty() }).lowercase()
        return listOf("device_session_limit_reached", "unauthorized", "forbidden", "not approved", "suspended", "revoked", "401", "403").any(text::contains)
    }

    private fun isNetworkFailure(error: Throwable): Boolean {
        val chain = generateSequence(error) { it.cause }.take(6).toList()
        val text = (error.toString() + " " + chain.joinToString(" ") { it.message.orEmpty() }).lowercase()
        if (listOf("device_session_limit_reached", "unauthorized", "forbidden", "not approved", "suspended", "revoked", "401", "403").any(text::contains)) return false
        if (chain.any { it is IOException || it.javaClass.simpleName.contains("Timeout", true) || it.javaClass.simpleName.contains("UnknownHost", true) || it.javaClass.simpleName.contains("ConnectException", true) }) return true
        return listOf("500", "502", "503", "504", "network is unreachable", "no internet", "connection reset").any(text::contains)
    }

}
