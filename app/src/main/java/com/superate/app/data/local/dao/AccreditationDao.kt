package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.AccreditationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AccreditationDao {
    @Query("SELECT * FROM accreditations WHERE userId = :userId ORDER BY accreditedAtEpochMillis DESC")
    fun observeForUser(userId: String): Flow<List<AccreditationEntity>>

    @Query("DELETE FROM accreditations WHERE userId = :userId")
    suspend fun deleteForUser(userId: String)

    @Upsert
    suspend fun upsertAll(rows: List<AccreditationEntity>)
}
