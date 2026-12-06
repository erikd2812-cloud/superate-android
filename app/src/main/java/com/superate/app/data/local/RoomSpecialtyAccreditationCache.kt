package com.superate.app.data.local

import androidx.room.withTransaction
import com.superate.app.data.local.dao.AccreditedSpecialtyRow
import com.superate.app.data.local.entity.SpecialtyAccreditationEntity
import com.superate.app.domain.model.SpecialtyAccreditation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class AccreditedSpecialtyDisplay(
    val code: String,
    val name: String,
    val accreditedAtEpochMillis: Long,
    val origin: String
)

class RoomSpecialtyAccreditationCache(
    private val database: SuperateDatabase
) {
    private val dao = database.specialtyAccreditationDao()

    fun observeForUser(userId: String): Flow<List<AccreditedSpecialtyDisplay>> =
        dao.observeForUser(userId).map { rows ->
            rows.map { row ->
                AccreditedSpecialtyDisplay(
                    code = row.specialtyCode,
                    name = row.specialtyName ?: row.specialtyCode,
                    accreditedAtEpochMillis = row.accreditedAtEpochMillis,
                    origin = row.origin
                )
            }
        }

    suspend fun replaceForUser(userId: String, accreditations: List<SpecialtyAccreditation>) {
        require(userId.isNotBlank()) { "El usuario de la caché no puede estar vacío." }
        require(accreditations.all { it.userId == userId }) {
            "La respuesta contiene acreditaciones de otro usuario."
        }
        require(accreditations.map { it.specialtyCode }.distinct().size == accreditations.size) {
            "La respuesta contiene especialidades acreditadas duplicadas."
        }
        val rows = accreditations.map { accreditation ->
            SpecialtyAccreditationEntity(
                accreditationId = accreditation.accreditationId,
                userId = userId,
                specialtyCode = accreditation.specialtyCode,
                accreditedAtEpochMillis = accreditation.accreditedAtEpochMillis,
                origin = accreditation.origin.name,
                approvedByUserId = accreditation.approvedByUserId
            )
        }
        // Replace only after the complete server response has been validated.
        // An empty successful response intentionally clears stale/revoked local entries.
        database.withTransaction {
            dao.deleteForUser(userId)
            if (rows.isNotEmpty()) dao.upsertAll(rows)
        }
    }
}
