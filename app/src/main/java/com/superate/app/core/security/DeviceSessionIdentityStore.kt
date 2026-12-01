package com.superate.app.core.security

import android.content.Context
import java.util.UUID

/** Non-secret installation/session identifiers used by the server-side device registry. */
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

    fun currentSessionId(): String? = preferences.getString(SESSION_ID, null)

    @Synchronized
    fun sessionId(): String {
        preferences.getString(SESSION_ID, null)?.let { return it }
        val value = UUID.randomUUID().toString()
        check(preferences.edit().putString(SESSION_ID, value).commit()) {
            "No se pudo guardar el identificador de la sesión."
        }
        return value
    }

    @Synchronized
    fun replaceSessionId(value: String) {
        UUID.fromString(value)
        check(preferences.edit().putString(SESSION_ID, value).commit()) {
            "No se pudo guardar el identificador de la sesión."
        }
    }

    @Synchronized
    fun clearSessionId() {
        check(preferences.edit().remove(SESSION_ID).commit()) {
            "No se pudo limpiar el identificador de la sesión."
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "superate_device_identity_v1"
        const val DEVICE_ID = "device_id"
        const val SESSION_ID = "session_id"
    }
}
