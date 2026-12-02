package com.superate.app.data.local

import androidx.room.withTransaction
import com.superate.app.data.local.dao.UserSpecialtyProgressDao
import com.superate.app.data.local.entity.UserSpecialtyAccreditationEntity
import com.superate.app.data.local.entity.UserSpecialtyRequestEntity
import com.superate.app.domain.model.UserSpecialtyAccreditation
import com.superate.app.domain.model.UserSpecialtyProgress
import com.superate.app.domain.model.UserSpecialtyRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class RoomUserSpecialtyProgressRepository(
    private val database: SuperateDatabase,
    private val dao: UserSpecialtyProgressDao
) {
    fun observeForUser(userId: String): Flow<UserSpecialtyProgress> =
        combine(dao.observeRequests(userId), dao.observeAccreditations(userId)) { requests, accreditations ->
            UserSpecialtyProgress(
                requests = requests.map { it.toDomain() },
                accreditations = accreditations.map { it.toDomain() }
            )
        }

    suspend fun replaceForUser(userId: String, progress: UserSpecialtyProgress) {
        require(userId.isNotBlank())
        database.withTransaction {
            dao.deleteRequests(userId)
            dao.deleteAccreditations(userId)
            dao.insertRequests(progress.requests.map { row ->
                UserSpecialtyRequestEntity(
                    id = row.id, userId = userId, specialtyId = row.specialtyId,
                    status = row.status, submittedAt = row.submittedAt,
                    reviewedAt = row.reviewedAt, reviewedBy = row.reviewedBy,
                    reviewNote = row.reviewNote
                )
            })
            dao.insertAccreditations(progress.accreditations.map { row ->
                UserSpecialtyAccreditationEntity(
                    id = row.id, userId = userId, specialtyId = row.specialtyId,
                    accreditedAt = row.accreditedAt, origin = row.origin,
                    approvedBy = row.approvedBy, sourceRequestId = row.sourceRequestId,
                    revokedAt = row.revokedAt, revokedBy = row.revokedBy,
                    revocationReason = row.revocationReason
                )
            })
        }
    }

    private fun UserSpecialtyRequestEntity.toDomain() = UserSpecialtyRequest(
        id, specialtyId, status, submittedAt, reviewedAt, reviewedBy, reviewNote
    )

    private fun UserSpecialtyAccreditationEntity.toDomain() = UserSpecialtyAccreditation(
        id, specialtyId, accreditedAt, origin, approvedBy, sourceRequestId,
        revokedAt, revokedBy, revocationReason
    )
}
