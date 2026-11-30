package com.superate.app.domain.repository

import com.superate.app.domain.catalog.CatalogSnapshot
import com.superate.app.domain.model.Specialty
import kotlinx.coroutines.flow.Flow

interface SpecialtyRepository {
    fun observeCatalog(): Flow<List<Specialty>>
    suspend fun getByCode(code: String): Specialty?
    suspend fun replaceCatalog(snapshot: CatalogSnapshot)
}
