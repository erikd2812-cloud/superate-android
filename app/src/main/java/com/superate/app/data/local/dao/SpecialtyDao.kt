package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.SpecialtyEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SpecialtyDao {
    @Query("SELECT * FROM specialties ORDER BY category, name")
    fun observeAll(): Flow<List<SpecialtyEntity>>

    @Query("SELECT * FROM specialties WHERE code = :code LIMIT 1")
    suspend fun findByCode(code: String): SpecialtyEntity?

    @Query("SELECT MAX(catalogVersion) FROM specialties")
    suspend fun currentCatalogVersion(): Long?

    @Upsert
    suspend fun upsertAll(items: List<SpecialtyEntity>)

    @Query("DELETE FROM specialties")
    suspend fun deleteAll()
}
