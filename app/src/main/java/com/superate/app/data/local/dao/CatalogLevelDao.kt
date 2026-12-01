package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.CatalogLevelEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogLevelDao {
    @Query("SELECT code FROM catalog_levels ORDER BY sortOrder")
    fun observeCodes(): Flow<List<String>>

    @Upsert
    suspend fun upsertAll(items: List<CatalogLevelEntity>)

    @Query("DELETE FROM catalog_levels")
    suspend fun deleteAll()
}
