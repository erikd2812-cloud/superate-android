package com.superate.app.data.local

import androidx.room.withTransaction
import com.superate.app.data.local.dao.AccreditedSpecialtyCacheDao
import com.superate.app.data.local.entity.AccreditedSpecialtyCacheEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Encrypted Room cache containing only server-confirmed active specialty approvals. */
class AccreditationCacheRepository(
    private val database: SuperateDatabase,
    private val dao: AccreditedSpecialtyCacheDao = database.accreditedSpecialtyCacheDao()
) {
    fun observeAccreditedIds(userId: String): Flow<Set<String>> =
        dao.observeForUser(userId).map { it.toSet() }

    /** Replace one user's complete server snapshot atomically; revoked approvals disappear. */
    suspend fun replaceFromServer(userId: String, specialtyIds: Set<String>) {
        require(userId.isNotBlank()) { "No se pudo identificar al usuario de la caché." }
        require(specialtyIds.none(String::isBlank)) { "El servidor devolvió un identificador de especialidad vacío." }
        val rows = specialtyIds.map { specialtyId ->
            AccreditedSpecialtyCacheEntity(userId = userId, specialtyId = specialtyId)
        }
        database.withTransaction {
            dao.deleteForUser(userId)
            if (rows.isNotEmpty()) dao.insertAll(rows)
        }
    }
}
