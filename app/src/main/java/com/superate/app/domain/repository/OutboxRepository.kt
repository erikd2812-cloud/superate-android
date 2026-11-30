package com.superate.app.domain.repository

import com.superate.app.domain.model.PendingOperation
import kotlinx.coroutines.flow.Flow

interface OutboxRepository {
    fun observePending(): Flow<List<PendingOperation>>
    suspend fun enqueue(operation: PendingOperation)
    suspend fun getNextBatch(limit: Int): List<PendingOperation>
    suspend fun markCompleted(operationId: String)
    suspend fun markRetryableFailure(
        operationId: String,
        attemptCount: Int,
        errorCode: String?
    )
}
