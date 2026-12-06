package com.superate.app.data.remote

import com.superate.app.domain.model.AccreditationOrigin
import com.superate.app.domain.model.SpecialtyAccreditation
import com.superate.app.domain.model.SpecialtyRequest
import com.superate.app.domain.model.SpecialtyRequestStatus
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.OffsetDateTime

/**
 * Online-only boundary for request and accreditation operations.
 * Room/offline caching and UI observation are layered above this data source in later block-9 work.
 */
class SupabaseSpecialtyProgressRemoteDataSource(
    private val supabase: SupabaseClient
) {
    suspend fun fetchRequests(userId: String): List<SpecialtyRequest> {
        val rows = supabase.from("specialty_requests")
            .select(
                Columns.raw(
                    "id,user_id,status,submitted_at,reviewed_at,reviewed_by,review_note,specialties(code)"
                )
            ) {
                filter { eq("user_id", userId) }
                order("submitted_at", Order.DESCENDING)
            }
            .decodeList<SpecialtyRequestRow>()

        return rows.map { it.toDomain() }
    }

    suspend fun fetchAccreditations(userId: String): List<SpecialtyAccreditation> {
        // Production Web stores accreditations as approved, non-revoked specialty_requests.
        // There is no separate specialty_accreditations table in the shared schema.
        val rows = supabase.from("specialty_requests")
            .select(
                Columns.raw(
                    "id,user_id,status,submitted_at,reviewed_at,reviewed_by,review_note,revoked_at,specialties(code)"
                )
            ) {
                filter {
                    eq("user_id", userId)
                    eq("status", "approved")
                    isNull("revoked_at")
                }
                order("reviewed_at", Order.DESCENDING)
            }
            .decodeList<SpecialtyRequestRow>()

        return rows.map { row ->
            val directAccreditation = row.reviewNote
                ?.trim()
                ?.equals("Acreditación directa por administración", ignoreCase = true) == true
            SpecialtyAccreditation(
                accreditationId = row.id.toString(),
                userId = row.userId,
                specialtyCode = row.specialties?.code
                    ?: error("La acreditación ${row.id} no tiene una especialidad asociada."),
                accreditedAtEpochMillis = OffsetDateTime.parse(row.reviewedAt ?: row.submittedAt)
                    .toInstant().toEpochMilli(),
                origin = if (directAccreditation) AccreditationOrigin.ADMIN_DIRECT
                    else AccreditationOrigin.APPROVED_REQUEST,
                approvedByUserId = row.reviewedBy
            )
        }
    }

    suspend fun getRequest(requestId: String): SpecialtyRequest? {
        val numericId = requestId.toLongOrNull() ?: return null
        val rows = supabase.from("specialty_requests")
            .select(
                Columns.raw(
                    "id,user_id,status,submitted_at,reviewed_at,reviewed_by,review_note,specialties(code)"
                )
            ) {
                filter { eq("id", numericId) }
                limit(1)
            }
            .decodeList<SpecialtyRequestRow>()
        return rows.firstOrNull()?.toDomain()
    }

    /** The backend validates the whole batch and commits every row or none of them. */
    suspend fun submitRequestsAtomically(specialtyCodes: List<String>): List<String> {
        require(specialtyCodes.isNotEmpty() && specialtyCodes.size <= MAX_BATCH_SIZE) {
            "Selecciona entre 1 y $MAX_BATCH_SIZE especialidades."
        }
        require(specialtyCodes.distinct().size == specialtyCodes.size) {
            "La selección contiene especialidades repetidas."
        }

        val normalizedCodes = specialtyCodes.map(String::trim)
        require(normalizedCodes.none(String::isBlank)) { "Hay un código de especialidad vacío." }

        val rows = supabase.from("specialties")
            .select(Columns.list("id", "code")) {
                filter { isIn("code", normalizedCodes) }
            }
            .decodeList<SpecialtyIdRow>()

        val idsByCode = rows.associate { it.code to it.id }
        require(idsByCode.keys == normalizedCodes.toSet()) {
            "No se pudieron resolver todos los códigos del catálogo remoto."
        }

        val orderedIds = normalizedCodes.map { idsByCode.getValue(it) }
        val parameters = buildJsonObject {
            put("p_specialty_ids", buildJsonArray {
                orderedIds.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
            })
        }

        return supabase.postgrest
            .rpc("submit_specialty_requests", parameters)
            .decodeAs<List<Long>>()
            .map { it.toString() }
    }

    suspend fun reviewRequest(
        requestId: String,
        replacementStatus: SpecialtyRequestStatus,
        reviewNote: String?
    ) {
        val numericId = requestId.toLongOrNull()
            ?: throw IllegalArgumentException("Identificador de solicitud no válido.")
        require(replacementStatus == SpecialtyRequestStatus.APPROVED ||
            replacementStatus == SpecialtyRequestStatus.REJECTED) {
            "La revisión debe aprobar o rechazar la solicitud."
        }

        val parameters = buildJsonObject {
            put("p_request_id", numericId)
            put("p_status", replacementStatus.name.lowercase())
            reviewNote?.trim()?.takeIf(String::isNotEmpty)?.let { put("p_review_note", it) }
        }
        supabase.postgrest.rpc("review_specialty_request", parameters)
    }

    suspend fun accreditDirectly(accreditation: SpecialtyAccreditation) {
        require(accreditation.origin == AccreditationOrigin.ADMIN_DIRECT) {
            "La acreditación directa debe usar el origen ADMIN_DIRECT."
        }
        val specialtyId = resolveSpecialtyId(accreditation.specialtyCode)
        val parameters = buildJsonObject {
            put("p_user_id", accreditation.userId)
            put("p_specialty_id", specialtyId)
            put("p_accredited_at", accreditation.accreditedAtEpochMillis)
        }
        supabase.postgrest.rpc("admin_accredit_specialty", parameters)
    }

    private suspend fun resolveSpecialtyId(code: String): Long {
        val rows = supabase.from("specialties")
            .select(Columns.list("id", "code")) {
                filter { eq("code", code) }
                limit(1)
            }
            .decodeList<SpecialtyIdRow>()
        return rows.singleOrNull()?.id
            ?: throw IllegalArgumentException("No existe la especialidad $code en el catálogo remoto.")
    }

    private fun SpecialtyRequestRow.toDomain(): SpecialtyRequest {
        val mappedStatus = when (status.lowercase()) {
            "pending" -> SpecialtyRequestStatus.PENDING
            "approved" -> SpecialtyRequestStatus.APPROVED
            "rejected" -> SpecialtyRequestStatus.REJECTED
            "cancelled" -> SpecialtyRequestStatus.CANCELLED
            else -> error("Estado de solicitud desconocido: $status")
        }
        return SpecialtyRequest(
            requestId = id.toString(),
            userId = userId,
            specialtyCode = specialties?.code
                ?: error("La solicitud $id no tiene una especialidad asociada."),
            requestedAtEpochMillis = OffsetDateTime.parse(submittedAt).toInstant().toEpochMilli(),
            status = mappedStatus,
            reviewedAtEpochMillis = reviewedAt?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() },
            reviewedByUserId = reviewedBy,
            rejectionReason = if (mappedStatus == SpecialtyRequestStatus.REJECTED) reviewNote else null
        )
    }

    private fun SpecialtyAccreditationRow.toDomain() = SpecialtyAccreditation(
        accreditationId = id,
        userId = userId,
        specialtyCode = specialties?.code
            ?: error("La acreditación $id no tiene una especialidad asociada."),
        accreditedAtEpochMillis = OffsetDateTime.parse(accreditedAt).toInstant().toEpochMilli(),
        origin = when (origin.lowercase()) {
            "approved_request" -> AccreditationOrigin.APPROVED_REQUEST
            "admin_direct" -> AccreditationOrigin.ADMIN_DIRECT
            else -> error("Origen de acreditación desconocido: $origin")
        },
        approvedByUserId = approvedBy
    )

    @Serializable
    private data class SpecialtyIdRow(
        val id: Long,
        val code: String
    )

    @Serializable
    private data class SpecialtyRelation(
        val code: String? = null
    )

    @Serializable
    private data class SpecialtyRequestRow(
        val id: Long,
        @SerialName("user_id") val userId: String,
        val status: String,
        @SerialName("submitted_at") val submittedAt: String,
        @SerialName("reviewed_at") val reviewedAt: String? = null,
        @SerialName("reviewed_by") val reviewedBy: String? = null,
        @SerialName("review_note") val reviewNote: String? = null,
        val specialties: SpecialtyRelation? = null
    )


    private companion object {
        const val MAX_BATCH_SIZE = 20
    }
}
