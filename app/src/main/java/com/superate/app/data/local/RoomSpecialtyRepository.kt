package com.superate.app.data.local

import androidx.room.withTransaction
import com.superate.app.data.local.entity.SpecialtyEntity
import com.superate.app.domain.model.Specialty
import com.superate.app.domain.repository.SpecialtyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray

class RoomSpecialtyRepository(
    private val database: SuperateDatabase
) : SpecialtyRepository {
    private val dao = database.specialtyDao()

    override fun observeCatalog(): Flow<List<Specialty>> =
        dao.observeAll().map { rows -> rows.map(SpecialtyEntity::toDomain) }

    override suspend fun getByCode(code: String): Specialty? =
        dao.findByCode(code)?.toDomain()

    override suspend fun replaceCatalog(items: List<Specialty>, catalogVersion: Long) {
        require(catalogVersion > 0) { "La versión del catálogo debe ser positiva." }
        require(items.isNotEmpty()) { "No se puede sustituir el catálogo por una lista vacía." }
        require(items.map { it.code }.distinct().size == items.size) {
            "El catálogo contiene códigos de especialidad duplicados."
        }
        require(items.map { it.id }.distinct().size == items.size) {
            "El catálogo contiene identificadores duplicados."
        }
        val knownCodes = items.map { it.code }.toSet()
        require(items.all { specialty ->
            specialty.code.isNotBlank() && specialty.name.isNotBlank() &&
                specialty.category.isNotBlank() &&
                specialty.code !in specialty.prerequisiteCodes &&
                specialty.prerequisiteCodes.all(knownCodes::contains)
        }) { "El catálogo contiene datos incompletos o prerrequisitos desconocidos." }
        val rows = items.map { specialty ->
            SpecialtyEntity(
                id = specialty.id,
                code = specialty.code,
                name = specialty.name,
                category = specialty.category,
                level = specialty.level,
                prerequisiteCodes = JSONArray(specialty.prerequisiteCodes).toString(),
                badgeAssetName = specialty.badgeAssetName,
                catalogVersion = catalogVersion
            )
        }
        database.withTransaction {
            dao.deleteAll()
            dao.upsertAll(rows)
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
}
