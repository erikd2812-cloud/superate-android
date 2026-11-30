package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.PendingOperationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OutboxDao {
    @Query("SELECT * FROM pending_operations WHERE status = 'pending' ORDER BY createdAtEpochMillis")
    fun observePending(): Flow<List<PendingOperationEntity>>

    @Query("SELECT * FROM pending_operations WHERE status = 'pending' ORDER BY createdAtEpochMillis LIMIT :limit")
    suspend fun getPendingBatch(limit: Int): List<PendingOperationEntity>

    @Upsert
    suspend fun upsert(operation: PendingOperationEntity)

    @Query("DELETE FROM pending_operations WHERE operationId = :operationId")
    suspend fun delete(operationId: String)

    @Query("UPDATE pending_operations SET status = :status, attemptCount = :attemptCount, lastErrorCode = :errorCode WHERE operationId = :operationId")
    suspend fun updateStatus(
        operationId: String,
        status: String,
        attemptCount: Int,
        errorCode: String?
    )
}
