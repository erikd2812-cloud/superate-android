package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.DeviceSessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceSessionDao {
    @Query("SELECT * FROM device_sessions WHERE userId = :userId AND revokedAtEpochMillis IS NULL ORDER BY lastSeenAtEpochMillis DESC")
    fun observeActiveForUser(userId: String): Flow<List<DeviceSessionEntity>>

    @Query("SELECT * FROM device_sessions WHERE userId = :userId AND revokedAtEpochMillis IS NULL ORDER BY lastSeenAtEpochMillis DESC")
    suspend fun getActiveForUser(userId: String): List<DeviceSessionEntity>

    @Query("SELECT * FROM device_sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun findBySessionId(sessionId: String): DeviceSessionEntity?

    @Upsert
    suspend fun upsert(session: DeviceSessionEntity)

    @Query("UPDATE device_sessions SET revokedAtEpochMillis = :revokedAt WHERE sessionId = :sessionId AND revokedAtEpochMillis IS NULL")
    suspend fun revoke(sessionId: String, revokedAt: Long): Int

    @Query("DELETE FROM device_sessions WHERE revokedAtEpochMillis IS NOT NULL AND revokedAtEpochMillis < :olderThan")
    suspend fun purgeRevokedBefore(olderThan: Long): Int
}
