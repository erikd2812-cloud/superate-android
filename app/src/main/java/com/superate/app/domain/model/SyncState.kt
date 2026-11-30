package com.superate.app.domain.model

sealed interface SyncState {
    data object Idle : SyncState
    data object Running : SyncState
    data class WaitingForNetwork(val pendingOperations: Int) : SyncState
    data class Failed(val reason: SyncFailure, val pendingOperations: Int) : SyncState
}

enum class SyncFailure {
    AUTHENTICATION_REQUIRED,
    DEVICE_REVOKED,
    ACCOUNT_RESTRICTED,
    AUTHORIZATION_CHANGED,
    SERVER_UNAVAILABLE,
    DATA_INTEGRITY_ERROR,
    UNKNOWN
}
