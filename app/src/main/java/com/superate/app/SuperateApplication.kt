package com.superate.app

import android.app.Application
import com.superate.app.data.local.RoomOutboxRepository
import com.superate.app.data.local.RoomSpecialtyRepository
import com.superate.app.data.local.SuperateDatabase

class SuperateApplication : Application() {
    val database: SuperateDatabase by lazy {
        SuperateDatabase.getInstance(this)
    }

    val specialtyRepository: RoomSpecialtyRepository by lazy {
        RoomSpecialtyRepository(database)
    }

    val outboxRepository: RoomOutboxRepository by lazy {
        RoomOutboxRepository(database.outboxDao())
    }
}
