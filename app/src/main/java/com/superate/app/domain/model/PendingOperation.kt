package com.superate.app.domain.model

data class PendingOperation(
    val operationId: String,
    val userId: String,
    val deviceId: String,
    val operationType: String,
    val payloadJson: String,
    val createdAtEpochMillis: Long,
    val attemptCount: Int = 0,
    val lastErrorCode: String? = null
)
