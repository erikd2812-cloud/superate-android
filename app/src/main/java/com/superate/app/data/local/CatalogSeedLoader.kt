package com.superate.app.data.local

import android.content.Context
import com.superate.app.domain.catalog.CatalogSnapshot
import com.superate.app.domain.catalog.CatalogSnapshotValidator
import com.superate.app.domain.repository.SpecialtyRepository
import com.superate.app.domain.model.Specialty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Loads the audited catalog bundled in the APK when Room has no local snapshot yet. */
class CatalogSeedLoader(
    private val context: Context,
    private val repository: SpecialtyRepository
) {
    suspend fun seedIfEmpty() = withContext(Dispatchers.IO) {
        val database = (repository as? RoomSpecialtyRepository)
            ?: error("El cargador inicial requiere el repositorio Room.")
        if (database.currentCatalogVersion() != null) return@withContext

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
        val validation = CatalogSnapshotValidator.validate(snapshot)
        require(validation.isValid) {
            "El catálogo inicial incluido en la APK no superó la validación: " +
                validation.errors.joinToString(" ")
        }
        repository.replaceCatalog(snapshot)
    }
}
