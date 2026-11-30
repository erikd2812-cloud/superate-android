package com.superate.app.domain.repository

import com.superate.app.domain.model.SpecialtyAccreditation
import com.superate.app.domain.model.SpecialtyRequest
import kotlinx.coroutines.flow.Flow

/**
 * Persistence boundary for requests and accredited specialties.
 *
 * Implementations must persist a multi-specialty submission atomically. Review and direct
 * accreditation must be performed online by the authoritative backend; local state alone
 * must never grant an accreditation or mark a request approved.
 */
interface SpecialtyProgressRepository {
    fun observeRequests(userId: String): Flow<List<SpecialtyRequest>>
    fun observeAccreditations(userId: String): Flow<List<SpecialtyAccreditation>>
    suspend fun getRequest(requestId: String): SpecialtyRequest?
    suspend fun submitRequestsAtomically(requests: List<SpecialtyRequest>)
    suspend fun reviewRequestOnline(
        requestId: String,
        reviewerUserId: String,
        expectedStatus: String,
        replacement: SpecialtyRequest,
        accreditation: SpecialtyAccreditation?
    )
    suspend fun accreditDirectlyOnline(accreditation: SpecialtyAccreditation)
}
