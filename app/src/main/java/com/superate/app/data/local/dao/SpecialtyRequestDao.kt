package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.SpecialtyRequestEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SpecialtyRequestDao {
    @Query("SELECT * FROM specialty_requests_cache WHERE userId = :userId ORDER BY submittedAtEpochMillis DESC")
    fun observeForUser(userId: String): Flow<List<SpecialtyRequestEntity>>

    @Query("SELECT * FROM specialty_requests_cache WHERE userId = :userId ORDER BY submittedAtEpochMillis DESC")
    suspend fun getForUser(userId: String): List<SpecialtyRequestEntity>

    @Upsert
    suspend fun upsertAll(items: List<SpecialtyRequestEntity>)

    @Query("DELETE FROM specialty_requests_cache WHERE userId = :userId")
    suspend fun deleteForUser(userId: String)
}
