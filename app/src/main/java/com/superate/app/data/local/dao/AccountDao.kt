package com.superate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.superate.app.data.local.entity.AccountEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE userId = :userId LIMIT 1")
    suspend fun findById(userId: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE username = :username COLLATE NOCASE LIMIT 1")
    suspend fun findByUsername(username: String): AccountEntity?

    @Query("SELECT * FROM accounts ORDER BY displayName COLLATE NOCASE")
    fun observeAll(): Flow<List<AccountEntity>>

    @Upsert
    suspend fun upsert(account: AccountEntity)

    @Query("DELETE FROM accounts WHERE userId = :userId")
    suspend fun delete(userId: String)
}
