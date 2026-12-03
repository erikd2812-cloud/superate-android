package com.superate.app.core.security

import android.content.Context
import java.util.UUID

/** Stable, non-secret installation identifier used by the server-side device registry. */
class DeviceSessionIdentityStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun deviceId(): String {
        preferences.getString(DEVICE_ID, null)?.let { return it }
        val value = UUID.randomUUID().toString()
        check(preferences.edit().putString(DEVICE_ID, value).commit()) {
            "No se pudo guardar el identificador de este dispositivo."
        }
        return value
    }

    private companion object {
        const val PREFERENCES_NAME = "superate_device_identity_v1"
        const val DEVICE_ID = "device_id"
    }
}
