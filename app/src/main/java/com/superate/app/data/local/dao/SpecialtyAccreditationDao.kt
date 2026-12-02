package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.SpecialtyAccreditationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SpecialtyAccreditationDao {
    @Query("SELECT * FROM specialty_accreditations_cache WHERE userId = :userId ORDER BY accreditedAtEpochMillis DESC")
    fun observeForUser(userId: String): Flow<List<SpecialtyAccreditationEntity>>

    @Query("SELECT * FROM specialty_accreditations_cache WHERE userId = :userId AND revokedAtEpochMillis IS NULL")
    suspend fun getActiveForUser(userId: String): List<SpecialtyAccreditationEntity>

    @Upsert
    suspend fun upsertAll(items: List<SpecialtyAccreditationEntity>)

    @Query("DELETE FROM specialty_accreditations_cache WHERE userId = :userId")
    suspend fun deleteForUser(userId: String)
}
