package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.SpecialtyAccreditationEntity
import kotlinx.coroutines.flow.Flow

data class AccreditedSpecialtyRow(
    val specialtyCode: String,
    val specialtyName: String?,
    val accreditedAtEpochMillis: Long,
    val origin: String
)

@Dao
interface SpecialtyAccreditationDao {
    @Query("""
        SELECT a.specialtyCode AS specialtyCode,
               s.name AS specialtyName,
               a.accreditedAtEpochMillis AS accreditedAtEpochMillis,
               a.origin AS origin
        FROM specialty_accreditations AS a
        LEFT JOIN specialties AS s ON s.code = a.specialtyCode
        WHERE a.userId = :userId
        ORDER BY a.accreditedAtEpochMillis DESC, a.specialtyCode COLLATE NOCASE
    """)
    fun observeForUser(userId: String): Flow<List<AccreditedSpecialtyRow>>

    @Query("DELETE FROM specialty_accreditations WHERE userId = :userId")
    suspend fun deleteForUser(userId: String)

    @Upsert
    suspend fun upsertAll(items: List<SpecialtyAccreditationEntity>)
}
