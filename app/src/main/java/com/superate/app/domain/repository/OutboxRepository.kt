package com.superate.app.domain.repository

import com.superate.app.data.local.entity.PendingOperationEntity
import kotlinx.coroutines.flow.Flow

interface OutboxRepository {
    fun observePending(): Flow<List<PendingOperationEntity>>
    suspend fun enqueue(operation: PendingOperationEntity)
    suspend fun getNextBatch(limit: Int): List<PendingOperationEntity>
    suspend fun markCompleted(operationId: String)
    suspend fun markRetryableFailure(
        operationId: String,
        attemptCount: Int,
        errorCode: String?
    )
}
