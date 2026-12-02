package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.superate.app.data.local.entity.UserSpecialtyAccreditationEntity
import com.superate.app.data.local.entity.UserSpecialtyRequestEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserSpecialtyProgressDao {
    @Query("SELECT * FROM user_specialty_requests WHERE userId = :userId ORDER BY submittedAt DESC")
    fun observeRequests(userId: String): Flow<List<UserSpecialtyRequestEntity>>

    @Query("SELECT * FROM user_specialty_accreditations WHERE userId = :userId ORDER BY accreditedAt DESC")
    fun observeAccreditations(userId: String): Flow<List<UserSpecialtyAccreditationEntity>>

    @Query("DELETE FROM user_specialty_requests WHERE userId = :userId")
    suspend fun deleteRequests(userId: String)

    @Query("DELETE FROM user_specialty_accreditations WHERE userId = :userId")
    suspend fun deleteAccreditations(userId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRequests(rows: List<UserSpecialtyRequestEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccreditations(rows: List<UserSpecialtyAccreditationEntity>)
}
