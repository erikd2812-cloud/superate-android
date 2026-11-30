package com.superate.app.data.local

import com.superate.app.data.local.dao.OutboxDao
import com.superate.app.data.local.entity.PendingOperationEntity
import com.superate.app.domain.repository.OutboxRepository
import kotlinx.coroutines.flow.Flow

class RoomOutboxRepository(
    private val dao: OutboxDao
) : OutboxRepository {
    override fun observePending(): Flow<List<PendingOperationEntity>> =
        dao.observePending()

    override suspend fun enqueue(operation: PendingOperationEntity) {
        require(operation.operationId.isNotBlank()) { "La operación requiere un UUID idempotente." }
        require(operation.userId.isNotBlank()) { "La operación requiere un usuario." }
        require(operation.deviceId.isNotBlank()) { "La operación requiere un dispositivo." }
        require(operation.status == STATUS_PENDING) { "Una operación nueva debe quedar pendiente." }
        dao.upsert(operation)
    }

    override suspend fun getNextBatch(limit: Int): List<PendingOperationEntity> {
        require(limit in 1..100) { "El tamaño del lote debe estar entre 1 y 100." }
        return dao.getPendingBatch(limit)
    }

    override suspend fun markCompleted(operationId: String) {
        dao.delete(operationId)
    }

    override suspend fun markRetryableFailure(
        operationId: String,
        attemptCount: Int,
        errorCode: String?
    ) {
        dao.updateStatus(operationId, STATUS_PENDING, attemptCount, errorCode)
    }

    private companion object {
        const val STATUS_PENDING = "pending"
    }
}
