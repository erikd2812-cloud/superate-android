package com.superate.app.domain.repository

import com.superate.app.domain.catalog.CatalogSnapshot
import com.superate.app.domain.model.Specialty
import kotlinx.coroutines.flow.Flow

interface SpecialtyRepository {
    fun observeCatalog(
        query: String = "",
        category: String? = null,
        level: String? = null
    ): Flow<List<Specialty>>
    fun observeCategories(): Flow<List<String>>
    fun observeLevels(): Flow<List<String>>
    suspend fun getByCode(code: String): Specialty?
    suspend fun replaceCatalog(snapshot: CatalogSnapshot)
}
