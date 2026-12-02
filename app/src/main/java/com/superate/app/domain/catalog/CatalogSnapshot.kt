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

/** Optional fixed shape for validating the immutable catalog seed packaged in the APK. */
data class CatalogShapeExpectation(
    val specialties: Int,
    val categories: Int,
    val levels: Int,
    val prerequisites: Int
)

object CatalogSnapshotValidator {
    const val EXPECTED_SPECIALTIES = 519
    const val EXPECTED_CATEGORIES = 11
    const val EXPECTED_LEVELS = 5
    const val EXPECTED_PREREQUISITES = 106

    val OFFICIAL_SEED_EXPECTATION = CatalogShapeExpectation(
        specialties = EXPECTED_SPECIALTIES,
        categories = EXPECTED_CATEGORIES,
        levels = EXPECTED_LEVELS,
        prerequisites = EXPECTED_PREREQUISITES
    )

    private val officialLevels = setOf("I", "II", "III", "IV", "V")
    private val codePattern = Regex("[A-Z]{2}[0-9]{3}")

    /**
     * Remote snapshots are validated structurally and against the signed badge manifest,
     * without freezing future catalog size/category/prerequisite counts. The bundled seed
     * passes OFFICIAL_SEED_EXPECTATION to retain its exact audited shape.
     */
    fun validate(
        snapshot: CatalogSnapshot,
        expectedShape: CatalogShapeExpectation? = null
    ): CatalogValidationReport {
        val errors = mutableListOf<String>()
        val items = snapshot.specialties
        val categories = items.map { it.category }.toSet()
        val presentLevels = items.mapNotNull { it.level }.toSet()
        val prerequisiteCount = items.sumOf { it.prerequisiteCodes.size }

        if (snapshot.version <= 0) errors += "La versión del catálogo debe ser positiva."
        if (items.isEmpty()) errors += "El catálogo remoto está vacío."
        expectedShape?.let { expected ->
            if (items.size != expected.specialties) {
                errors += "El catálogo inicial debe contener exactamente ${expected.specialties} especialidades."
            }
            if (categories.size != expected.categories) {
                errors += "El catálogo inicial debe contener exactamente ${expected.categories} categorías."
            }
            if (presentLevels.size != expected.levels) {
                errors += "El catálogo inicial debe contener exactamente ${expected.levels} niveles."
            }
            if (prerequisiteCount != expected.prerequisites) {
                errors += "El catálogo inicial debe contener exactamente ${expected.prerequisites} relaciones de prerrequisitos."
            }
        }
        if (items.map { it.id }.distinct().size != items.size) errors += "Hay identificadores duplicados."
        if (items.map { it.code }.distinct().size != items.size) errors += "Hay códigos duplicados."

        items.forEach { item ->
            if (!codePattern.matches(item.code)) errors += "Código inválido: ${item.code}"
            if (item.name.isBlank()) errors += "Hay una especialidad sin nombre."
            if (item.category.isBlank()) errors += "Hay una especialidad sin categoría."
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

        if (presentLevels.any { it !in officialLevels }) {
            errors += "Hay niveles fuera del conjunto oficial I–V."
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
