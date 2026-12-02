package com.superate.app.data.local

import androidx.room.withTransaction
import com.superate.app.data.local.entity.SpecialtyAccreditationEntity
import com.superate.app.data.local.entity.SpecialtyRequestEntity
import kotlinx.coroutines.flow.Flow

/** Encrypted local snapshot of one account's requests and accreditations. */
class RoomSpecialtyProgressCache(private val database: SuperateDatabase) {
    fun observeRequests(userId: String): Flow<List<SpecialtyRequestEntity>> {
        require(userId.isNotBlank())
        return database.specialtyRequestDao().observeForUser(userId)
    }

    fun observeAccreditations(userId: String): Flow<List<SpecialtyAccreditationEntity>> {
        require(userId.isNotBlank())
        return database.specialtyAccreditationDao().observeForUser(userId)
    }

    suspend fun replaceSnapshot(
        userId: String,
        requests: List<SpecialtyRequestEntity>,
        accreditations: List<SpecialtyAccreditationEntity>
    ) {
        require(userId.isNotBlank()) { "Se requiere el usuario autenticado." }
        require(requests.all { it.userId == userId }) {
            "La instantánea contiene solicitudes de otra cuenta."
        }
        require(accreditations.all { it.userId == userId }) {
            "La instantánea contiene acreditaciones de otra cuenta."
        }
        require(requests.map { it.requestId }.distinct().size == requests.size) {
            "La instantánea contiene solicitudes duplicadas."
        }
        require(accreditations.map { it.accreditationId }.distinct().size == accreditations.size) {
            "La instantánea contiene acreditaciones duplicadas."
        }

        database.withTransaction {
            database.specialtyRequestDao().deleteForUser(userId)
            database.specialtyAccreditationDao().deleteForUser(userId)
            if (requests.isNotEmpty()) database.specialtyRequestDao().upsertAll(requests)
            if (accreditations.isNotEmpty()) database.specialtyAccreditationDao().upsertAll(accreditations)
        }
    }

    suspend fun clearAccount(userId: String) {
        require(userId.isNotBlank())
        database.withTransaction {
            database.specialtyRequestDao().deleteForUser(userId)
            database.specialtyAccreditationDao().deleteForUser(userId)
        }
    }
}
