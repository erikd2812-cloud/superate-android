package com.superate.app.domain.catalog

import com.superate.app.domain.model.Specialty
import org.junit.Assert.*
import org.junit.Test

class CatalogSnapshotValidatorTest {
    private fun validSnapshot(): CatalogSnapshot {
        val categories = (1..11).map { "Categoría $it" }
        val levels = listOf("I", "II", "III", "IV", "V")
        val items = (1..519).map { index ->
            val code = "AA%03d".format(index)
            Specialty(
                id = "id-$index",
                code = code,
                name = "Especialidad $index",
                category = categories[(index - 1) % categories.size],
                level = levels[(index - 1) % levels.size],
                prerequisiteCodes = if (index in 2..107) listOf("AA%03d".format(index - 1)) else emptyList(),
                badgeAssetName = "$code.jpg"
            )
        }
        return CatalogSnapshot(
            version = 1,
            specialties = items,
            availableBadgeFiles = items.map { it.badgeAssetName!! }.toSet()
        )
    }

    @Test fun acceptsCompleteOfficialSnapshot() {
        val report = CatalogSnapshotValidator.validate(validSnapshot(), CatalogSnapshotValidator.OFFICIAL_SEED_EXPECTATION)
        assertTrue(report.errors.joinToString(), report.isValid)
    }

    @Test fun acceptsRealCatalogWithOptionalNullLevels() {
        val original = validSnapshot()
        val realCatalogShape = original.copy(
            specialties = original.specialties.mapIndexed { index, specialty ->
                if (index < 510) specialty.copy(level = null) else specialty
            }
        )
        val report = CatalogSnapshotValidator.validate(realCatalogShape)
        assertTrue(report.errors.joinToString(), report.isValid)
    }

    @Test fun rejectsUnrecognizedAssignedLevel() {
        val original = validSnapshot()
        val items = original.specialties.mapIndexed { index, specialty ->
            if (index == 0) specialty.copy(level = "Nivel no oficial") else specialty
        }
        val report = CatalogSnapshotValidator.validate(original.copy(specialties = items))
        assertFalse(report.isValid)
        assertTrue(report.errors.any { it.contains("Nivel no reconocido") })
    }

    @Test fun rejectsIncompleteGlobalLevelList() {
        val original = validSnapshot()
        val report = CatalogSnapshotValidator.validate(original.copy(availableLevels = setOf("I", "II")))
        assertFalse(report.isValid)
        assertTrue(report.errors.any { it.contains("cinco niveles oficiales") })
    }

    @Test fun rejectsIncompleteCatalog() {
        val snapshot = validSnapshot()
        val report = CatalogSnapshotValidator.validate(
            snapshot.copy(specialties = snapshot.specialties.dropLast(1)),
            CatalogSnapshotValidator.OFFICIAL_SEED_EXPECTATION
        )
        assertFalse(report.isValid)
        assertTrue(report.errors.any { it.contains("519 especialidades") })
    }


    @Test fun acceptsRemoteCatalogGrowthWhenCodesAndBadgesMatch() {
        val original = validSnapshot()
        val added = Specialty(
            id = "id-520",
            code = "AB001",
            name = "Nueva especialidad",
            category = original.specialties.first().category,
            level = "I",
            prerequisiteCodes = emptyList(),
            badgeAssetName = "AB001.jpg"
        )
        val expanded = original.copy(
            specialties = original.specialties + added,
            availableBadgeFiles = original.availableBadgeFiles + "AB001.jpg"
        )
        val report = CatalogSnapshotValidator.validate(expanded)
        assertTrue(report.errors.joinToString(), report.isValid)
    }

    @Test fun rejectsMissingBadgeFile() {
        val snapshot = validSnapshot()
        val report = CatalogSnapshotValidator.validate(
            snapshot.copy(availableBadgeFiles = snapshot.availableBadgeFiles - "AA519.jpg")
        )
        assertFalse(report.isValid)
        assertTrue(report.errors.any { it.contains("Faltan") })
    }

    @Test fun rejectsUnknownPrerequisite() {
        val original = validSnapshot()
        val items = original.specialties.toMutableList()
        items[0] = items[0].copy(prerequisiteCodes = listOf("ZZ999"))
        items[2] = items[2].copy(prerequisiteCodes = emptyList())
        val report = CatalogSnapshotValidator.validate(original.copy(specialties = items))
        assertFalse(report.isValid)
        assertTrue(report.errors.any { it.contains("no existe") })
    }

    @Test fun rejectsPrerequisiteCycles() {
        val original = validSnapshot()
        val items = original.specialties.toMutableList()
        items[0] = items[0].copy(prerequisiteCodes = listOf(items[1].code))
        items[1] = items[1].copy(prerequisiteCodes = listOf(items[0].code))
        val report = CatalogSnapshotValidator.validate(original.copy(specialties = items))
        assertFalse(report.isValid)
        assertTrue(report.errors.any { it.contains("ciclo") })
    }

    @Test fun rejectsBadgeMappedToDifferentCode() {
        val original = validSnapshot()
        val items = original.specialties.toMutableList()
        items[0] = items[0].copy(badgeAssetName = "AA002.jpg")
        val report = CatalogSnapshotValidator.validate(original.copy(specialties = items))
        assertFalse(report.isValid)
        assertTrue(report.errors.any { it.contains("no coincide") })
    }
}
