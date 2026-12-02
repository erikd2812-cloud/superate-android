package com.superate.app.data.local

import android.content.Context
import com.superate.app.domain.catalog.CatalogSnapshot
import com.superate.app.domain.catalog.CatalogSnapshotValidator
import com.superate.app.domain.model.Specialty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Seeds the audited catalog and all official badges before any network request. */
class CatalogSeedLoader(
    private val context: Context,
    private val repository: RoomSpecialtyRepository,
    private val badgeAssetStore: BadgeAssetStore
) {
    suspend fun seedIfEmpty() = withContext(Dispatchers.IO) {
        val root = context.assets.open("catalog.json").bufferedReader(Charsets.UTF_8).use {
            JSONObject(it.readText())
        }
        val rows = root.getJSONArray("specialties")
        val specialties = List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val prerequisites = row.getJSONArray("prerequisiteCodes")
            Specialty(
                id = row.getString("id"),
                code = row.getString("code"),
                name = row.getString("name"),
                category = row.getString("category"),
                level = row.optString("level").takeIf { it.isNotBlank() && it != "null" },
                prerequisiteCodes = List(prerequisites.length()) { prerequisiteIndex ->
                    prerequisites.getString(prerequisiteIndex)
                },
                badgeAssetName = row.getString("badgeAssetName")
            )
        }
        val snapshot = CatalogSnapshot(
            version = root.getLong("version"),
            specialties = specialties,
            availableBadgeFiles = specialties.mapNotNull { it.badgeAssetName }.toSet()
        )
        val validation = CatalogSnapshotValidator.validate(snapshot, CatalogSnapshotValidator.OFFICIAL_SEED_EXPECTATION)
        require(validation.isValid) {
            "El catálogo inicial incluido en la APK no superó la validación: " +
                validation.errors.joinToString(" ")
        }

        val localVersion = repository.currentCatalogVersion()
        // Install the complete versioned badge directory before Room switches its catalog rows.
        // A crash before the Room transaction leaves only an unused directory; the old catalog
        // continues reading its own version. A crash after the transaction finds the new directory.
        if (localVersion == null || localVersion <= snapshot.version) {
            badgeAssetStore.installBundledBadgeBundles(
                catalogVersion = snapshot.version,
                expectedCodes = specialties.map { it.code }.toSet()
            )
            if (localVersion == null || localVersion < snapshot.version) {
                repository.replaceCatalog(snapshot)
            }
        }
    }
}
