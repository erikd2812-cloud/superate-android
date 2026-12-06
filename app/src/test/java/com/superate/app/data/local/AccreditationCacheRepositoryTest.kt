package com.superate.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.superate.app.data.local.dao.AccreditationDao
import com.superate.app.domain.model.AccreditationOrigin
import com.superate.app.domain.model.SpecialtyAccreditation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccreditationCacheRepositoryTest {
    private lateinit var database: SuperateDatabase
    private lateinit var repository: AccreditationCacheRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            SuperateDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = AccreditationCacheRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun cachedAccreditationsRemainObservableWithoutNetworkAndRevocationsReplaceSnapshot() = runBlocking {
        val first = SpecialtyAccreditation("a1", "user-1", "AD001", 100L, AccreditationOrigin.ADMIN_DIRECT, "admin")
        val second = SpecialtyAccreditation("a2", "user-1", "AD002", 200L, AccreditationOrigin.APPROVED_REQUEST, "admin")
        repository.replaceFromServer("user-1", listOf(first, second))
        assertEquals(listOf("AD002", "AD001"), repository.observeAccreditations("user-1").first().map { it.specialtyCode })

        // An online refresh omitting AD001 represents a server-confirmed revocation.
        repository.replaceFromServer("user-1", listOf(second))
        assertEquals(listOf("AD002"), repository.observeAccreditations("user-1").first().map { it.specialtyCode })
    }
}
