package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.superate.app.data.local.entity.AccreditedSpecialtyCacheEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AccreditedSpecialtyCacheDao {
    @Query("SELECT specialtyId FROM cached_accredited_specialties WHERE userId = :userId ORDER BY specialtyId")
    fun observeForUser(userId: String): Flow<List<String>>

    @Query("DELETE FROM cached_accredited_specialties WHERE userId = :userId")
    suspend fun deleteForUser(userId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<AccreditedSpecialtyCacheEntity>)
}
