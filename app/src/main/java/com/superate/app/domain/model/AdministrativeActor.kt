package com.superate.app.domain.model

enum class ActorRole {
    USER,
    ADMIN
}

data class AdministrativeActor(
    val userId: String,
    val role: ActorRole
)
