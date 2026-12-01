package com.superate.app.domain.catalog

import com.superate.app.domain.model.Specialty

data class CatalogSnapshot(
    val version: Long,
    val specialties: List<Specialty>,
    /** Exact packaged asset names, for example AD001.jpg. */
    val availableBadgeFiles: Set<String>
)

data class CatalogValidationReport(
    val errors: List<String>
) {
    val isValid: Boolean get() = errors.isEmpty()
}

object CatalogSnapshotValidator {
    const val EXPECTED_SPECIALTIES = 519
    const val EXPECTED_CATEGORIES = 11
    const val EXPECTED_LEVELS = 5
    const val EXPECTED_PREREQUISITES = 106

    private val officialLevels = setOf("I", "II", "III", "IV", "V")
    private val codePattern = Regex("[A-Z]{2}[0-9]{3}")

    fun validate(snapshot: CatalogSnapshot): CatalogValidationReport {
        val errors = mutableListOf<String>()
        val items = snapshot.specialties

        if (snapshot.version <= 0) errors += "La versión del catálogo debe ser positiva."
        if (items.size != EXPECTED_SPECIALTIES) {
            errors += "El catálogo debe contener exactamente $EXPECTED_SPECIALTIES especialidades."
        }
        if (items.map { it.id }.distinct().size != items.size) errors += "Hay identificadores duplicados."
        if (items.map { it.code }.distinct().size != items.size) errors += "Hay códigos duplicados."

        items.forEach { item ->
            if (!codePattern.matches(item.code)) errors += "Código inválido: ${item.code}"
            if (item.name.isBlank()) errors += "Hay una especialidad sin nombre."
            if (item.category.isBlank()) errors += "Hay una especialidad sin categoría."
            // El nivel es opcional en el catálogo maestro; si está informado, debe ser oficial.
            if (item.level != null && item.level !in officialLevels) {
                errors += "Nivel inválido en ${item.code}."
            }
            if (item.prerequisiteCodes.distinct().size != item.prerequisiteCodes.size) {
                errors += "Prerrequisito repetido en ${item.code}."
            }
            if (item.code in item.prerequisiteCodes) errors += "Autorrequisito en ${item.code}."
            if (item.badgeAssetName != "${item.code}.jpg") {
                errors += "La insignia de ${item.code} no coincide con su código."
            }
        }

        if (items.map { it.category }.toSet().size != EXPECTED_CATEGORIES) {
            errors += "El catálogo debe contener exactamente $EXPECTED_CATEGORIES categorías."
        }
        val presentLevels = items.mapNotNull { it.level }.toSet()
        if (presentLevels != officialLevels) {
            errors += "Los niveles informados deben pertenecer al conjunto oficial I–V y contener los cinco niveles."
        }

        val prerequisiteCount = items.sumOf { it.prerequisiteCodes.size }
        if (prerequisiteCount != EXPECTED_PREREQUISITES) {
            errors += "Se esperaban exactamente $EXPECTED_PREREQUISITES relaciones de prerrequisitos."
        }

        val knownCodes = items.map { it.code }.toSet()
        items.forEach { item ->
            item.prerequisiteCodes.filterNot(knownCodes::contains).forEach { missing ->
                errors += "Prerrequisito $missing no existe (especialidad ${item.code})."
            }
        }

        if (hasPrerequisiteCycle(items)) errors += "El catálogo contiene un ciclo de prerrequisitos."

        val expectedBadgeFiles = items.map { "${it.code}.jpg" }.toSet()
        val missingBadges = expectedBadgeFiles - snapshot.availableBadgeFiles
        val unexpectedBadges = snapshot.availableBadgeFiles - expectedBadgeFiles
        if (missingBadges.isNotEmpty()) errors += "Faltan ${missingBadges.size} insignias oficiales."
        if (unexpectedBadges.isNotEmpty()) errors += "Hay ${unexpectedBadges.size} archivos de insignia sin especialidad."

        return CatalogValidationReport(errors.distinct())
    }

    private fun hasPrerequisiteCycle(items: List<Specialty>): Boolean {
        val graph = items.associate { it.code to it.prerequisiteCodes }
        val visiting = mutableSetOf<String>()
        val visited = mutableSetOf<String>()

        fun visit(code: String): Boolean {
            if (code in visiting) return true
            if (code in visited) return false
            visiting += code
            for (prerequisite in graph[code].orEmpty()) {
                if (prerequisite in graph && visit(prerequisite)) return true
            }
            visiting -= code
            visited += code
            return false
        }

        return graph.keys.any(::visit)
    }
}
