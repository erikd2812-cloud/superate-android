package com.superate.app.data.local

import com.superate.app.data.local.entity.PendingOperationEntity
import com.superate.app.domain.model.PendingOperation
import com.superate.app.domain.repository.OutboxRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class RoomOutboxRepository(
    private val dao: com.superate.app.data.local.dao.OutboxDao
) : OutboxRepository {
    override fun observePending(): Flow<List<PendingOperation>> =
        dao.observePending().map { rows -> rows.map(PendingOperationEntity::toDomain) }

    override suspend fun enqueue(operation: PendingOperation) {
        UUID.fromString(operation.operationId)
        require(operation.operationType.isNotBlank()) { "La operación requiere un tipo." }
        require(operation.payloadJson.isNotBlank()) { "La operación requiere un payload." }
        require(operation.createdAtEpochMillis > 0) { "La operación requiere una fecha válida." }
        require(operation.userId.isNotBlank()) { "La operación requiere un usuario." }
        require(operation.deviceId.isNotBlank()) { "La operación requiere un dispositivo." }
        dao.upsert(
            PendingOperationEntity(
                operationId = operation.operationId,
                userId = operation.userId,
                deviceId = operation.deviceId,
                operationType = operation.operationType,
                payloadJson = operation.payloadJson,
                createdAtEpochMillis = operation.createdAtEpochMillis,
                status = STATUS_PENDING,
                attemptCount = operation.attemptCount,
                lastErrorCode = operation.lastErrorCode
            )
        )
    }

    override suspend fun getNextBatch(limit: Int): List<PendingOperation> {
        require(limit in 1..100) { "El tamaño del lote debe estar entre 1 y 100." }
        return dao.getPendingBatch(limit).map(PendingOperationEntity::toDomain)
    }

    override suspend fun markCompleted(operationId: String) {
        dao.delete(operationId)
    }

    override suspend fun markRetryableFailure(
        operationId: String,
        attemptCount: Int,
        errorCode: String?
    ) {
        require(attemptCount >= 0) { "El contador de intentos no puede ser negativo." }
        dao.updateStatus(operationId, STATUS_PENDING, attemptCount, errorCode)
    }

    private fun PendingOperationEntity.toDomain() = PendingOperation(
        operationId = operationId,
        userId = userId,
        deviceId = deviceId,
        operationType = operationType,
        payloadJson = payloadJson,
        createdAtEpochMillis = createdAtEpochMillis,
        attemptCount = attemptCount,
        lastErrorCode = lastErrorCode
    )

    private companion object {
        const val STATUS_PENDING = "pending"
    }
}
