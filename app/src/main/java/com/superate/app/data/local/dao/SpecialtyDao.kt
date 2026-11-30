package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.SpecialtyEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SpecialtyDao {
    @Query("""
        SELECT * FROM specialties
        WHERE (:category IS NULL OR category = :category)
          AND (:level IS NULL OR level = :level)
          AND (:query = '' OR LOWER(name) LIKE '%' || LOWER(:query) || '%'
               OR LOWER(code) LIKE '%' || LOWER(:query) || '%')
        ORDER BY category COLLATE NOCASE, name COLLATE NOCASE
    """)
    fun observeFiltered(query: String, category: String?, level: String?): Flow<List<SpecialtyEntity>>

    @Query("SELECT DISTINCT category FROM specialties ORDER BY category COLLATE NOCASE")
    fun observeCategories(): Flow<List<String>>

    @Query("SELECT * FROM specialties WHERE code = :code LIMIT 1")
    suspend fun findByCode(code: String): SpecialtyEntity?

    @Query("SELECT MAX(catalogVersion) FROM specialties")
    suspend fun currentCatalogVersion(): Long?

    @Upsert
    suspend fun upsertAll(items: List<SpecialtyEntity>)

    @Query("DELETE FROM specialties")
    suspend fun deleteAll()
}
