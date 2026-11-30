package com.superate.app.domain.catalog

import org.junit.Assert.*
import org.junit.Test

class BadgeAssetIndexTest {
    @Test fun resolvesOnlyExactCodeAndExistingFile() {
        val index = BadgeAssetIndex(
            specialtyCodes = setOf("AA001", "CB001"),
            assetFileNames = setOf("AA001.jpg")
        )
        assertEquals("badges/AA001.jpg", index.assetPathFor("AA001"))
        assertNull(index.assetPathFor("CB001"))
        assertNull(index.assetPathFor("../AA001"))
    }

    @Test fun reportsMissingAndUnassignedAssets() {
        val index = BadgeAssetIndex(
            specialtyCodes = setOf("AA001", "CB001"),
            assetFileNames = setOf("AA001.jpg", "ZZ999.jpg")
        )
        assertEquals(setOf("CB001"), index.missingCodes())
        assertEquals(setOf("ZZ999.jpg"), index.unassignedFiles())
    }
}
