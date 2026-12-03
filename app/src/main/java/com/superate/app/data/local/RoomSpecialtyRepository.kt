package com.superate.app.data.local

import androidx.room.withTransaction
import com.superate.app.data.local.entity.CatalogLevelEntity
import com.superate.app.data.local.entity.SpecialtyEntity
import com.superate.app.domain.catalog.CatalogSnapshot
import com.superate.app.domain.catalog.CatalogSnapshotValidator
import com.superate.app.domain.model.Specialty
import com.superate.app.domain.repository.SpecialtyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import org.json.JSONArray

class RoomSpecialtyRepository(
    private val database: SuperateDatabase
) : SpecialtyRepository {
    private val dao = database.specialtyDao()
    private val levelDao = database.catalogLevelDao()

    override fun observeCatalog(
        query: String,
        category: String?,
        level: String?
    ): Flow<List<Specialty>> =
        dao.observeFiltered(query.trim(), category, level).map { rows -> rows.map { it.toDomain() } }

    override fun observeCategories(): Flow<List<String>> = dao.observeCategories()

    override fun observeLevels(): Flow<List<String>> = levelDao.observeCodes()

    suspend fun currentCatalogVersion(): Long? = dao.currentCatalogVersion()

    override suspend fun getByCode(code: String): Specialty? =
        dao.findByCode(code)?.toDomain()

    override suspend fun replaceCatalog(snapshot: CatalogSnapshot) {
        val report = CatalogSnapshotValidator.validate(snapshot)
        require(report.isValid) {
            "El catálogo no superó la validación y no se modificó el catálogo local: " +
                report.errors.joinToString(" ")
        }

        val currentVersion = dao.currentCatalogVersion() ?: 0L
        require(snapshot.version >= currentVersion) {
            "La versión recibida es anterior al catálogo local."
        }
        if (snapshot.version == currentVersion && levelDao.observeCodes().first().toSet() == snapshot.availableLevels) return

        val rows = snapshot.specialties.map { specialty ->
            SpecialtyEntity(
                id = specialty.id,
                code = specialty.code,
                name = specialty.name,
                category = specialty.category,
                level = specialty.level,
                prerequisiteCodes = JSONArray(specialty.prerequisiteCodes).toString(),
                badgeAssetName = specialty.badgeAssetName,
                catalogVersion = snapshot.version
            )
        }
        val levelRows = snapshot.availableLevels
            .sortedBy { OFFICIAL_LEVEL_ORDER.indexOf(it) }
            .mapIndexed { index, code ->
                CatalogLevelEntity(code = code, sortOrder = index + 1, catalogVersion = snapshot.version)
            }

        database.withTransaction {
            dao.deleteAll()
            levelDao.deleteAll()
            dao.upsertAll(rows)
            levelDao.upsertAll(levelRows)
        }
    }

    private fun SpecialtyEntity.toDomain() = Specialty(
        id = id,
        code = code,
        name = name,
        category = category,
        level = level,
        prerequisiteCodes = JSONArray(prerequisiteCodes).let { json ->
            List(json.length()) { index -> json.getString(index) }
        },
        badgeAssetName = badgeAssetName
    )

    private companion object {
        val OFFICIAL_LEVEL_ORDER = listOf("I", "II", "III", "IV", "V")
    }
}
