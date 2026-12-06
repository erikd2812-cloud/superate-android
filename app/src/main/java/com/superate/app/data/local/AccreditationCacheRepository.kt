package com.superate.app.data.local

import androidx.room.withTransaction
import com.superate.app.data.local.dao.AccreditationDao
import com.superate.app.data.local.entity.AccreditationEntity
import com.superate.app.domain.model.AccreditationOrigin
import com.superate.app.domain.model.SpecialtyAccreditation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Device-encrypted Room cache of server-confirmed, non-revoked accreditations. */
class AccreditationCacheRepository(
    private val database: SuperateDatabase,
    private val dao: AccreditationDao = database.accreditationDao()
) {
    fun observeAccreditations(userId: String): Flow<List<SpecialtyAccreditation>> =
        dao.observeForUser(userId).map { rows -> rows.map { it.toDomain() } }

    /** Replace the full user snapshot atomically so server-side revocations disappear locally. */
    suspend fun replaceFromServer(userId: String, accreditations: List<SpecialtyAccreditation>) {
        require(accreditations.all { it.userId == userId }) {
            "La respuesta contiene acreditaciones de otra cuenta."
        }
        require(accreditations.map { it.specialtyCode }.distinct().size == accreditations.size) {
            "La respuesta contiene acreditaciones duplicadas."
        }
        val rows = accreditations.map { item ->
            AccreditationEntity(
                accreditationId = item.accreditationId,
                userId = item.userId,
                specialtyCode = item.specialtyCode,
                accreditedAtEpochMillis = item.accreditedAtEpochMillis,
                origin = item.origin.name,
                approvedByUserId = item.approvedByUserId
            )
        }
        database.withTransaction {
            dao.deleteForUser(userId)
            if (rows.isNotEmpty()) dao.upsertAll(rows)
        }
    }

    private fun AccreditationEntity.toDomain() = SpecialtyAccreditation(
        accreditationId = accreditationId,
        userId = userId,
        specialtyCode = specialtyCode,
        accreditedAtEpochMillis = accreditedAtEpochMillis,
        origin = AccreditationOrigin.valueOf(origin),
        approvedByUserId = approvedByUserId
    )
}
