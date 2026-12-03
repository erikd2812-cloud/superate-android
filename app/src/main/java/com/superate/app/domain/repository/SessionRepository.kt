package com.superate.app.domain.repository

import com.superate.app.domain.model.AccountState
import kotlinx.coroutines.flow.Flow

data class SessionSnapshot(
    val userId: String,
    val username: String,
    val displayName: String,
    val role: String,
    val profilePhotoRemoteKey: String?,
    val profilePhotoUpdatedAtEpochMillis: Long?,
    val accountState: AccountState,
    val authorizationVersion: Long,
    val lastServerValidationEpochMillis: Long,
    val isOffline: Boolean = false
)

interface SessionRepository {
    fun observeSession(): Flow<SessionSnapshot?>
    suspend fun refreshSession(disconnectSessionId: String? = null): Result<SessionSnapshot>
    suspend fun signOut()
}
