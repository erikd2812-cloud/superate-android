package com.superate.app.domain.model

data class SpecialtyRequestProgress(val specialtyId: String, val status: String)
data class SpecialtyAccreditationProgress(val specialtyId: String, val isRevoked: Boolean)

data class SpecialtyProgressSummary(
    val totalSpecialties: Int,
    val accreditedSpecialties: Int,
    val pendingRequests: Int,
    val rejectedRequests: Int,
    val revokedAccreditations: Int
) {
    val completionPercent: Int
        get() = if (totalSpecialties == 0) 0
        else ((accreditedSpecialties * 100.0) / totalSpecialties).toInt()
}

object SpecialtyProgressCalculator {
    fun calculate(
        totalCatalogSpecialties: Int,
        requests: List<SpecialtyRequestProgress>,
        accreditations: List<SpecialtyAccreditationProgress>
    ): SpecialtyProgressSummary {
        require(totalCatalogSpecialties >= 0) { "El total del catálogo no puede ser negativo." }

        val activeAccreditedIds = accreditations.asSequence()
            .filterNot { it.isRevoked }
            .map { it.specialtyId }
            .toSet()
        val pendingIds = requests.asSequence()
            .filter { it.status.equals("pending", ignoreCase = true) }
            .map { it.specialtyId }
            .toSet()
        val rejectedIds = requests.asSequence()
            .filter { it.status.equals("rejected", ignoreCase = true) }
            .map { it.specialtyId }
            .toSet()

        return SpecialtyProgressSummary(
            totalSpecialties = totalCatalogSpecialties,
            accreditedSpecialties = activeAccreditedIds.size,
            pendingRequests = pendingIds.count { it !in activeAccreditedIds },
            rejectedRequests = rejectedIds.count { it !in activeAccreditedIds },
            revokedAccreditations = accreditations.count { it.isRevoked }
        )
    }
}
