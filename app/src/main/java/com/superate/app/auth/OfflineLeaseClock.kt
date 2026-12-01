package com.superate.app.auth

import android.content.Context
import android.provider.Settings
import android.os.SystemClock

/**
 * Offline time is trusted only while the device has remained in the same boot.
 * Wall-clock time is deliberately not used to extend a lease after reboot.
 */
data class TrustedTimeAnchor(
    val serverEpochMillis: Long,
    val elapsedRealtimeMillis: Long,
    val bootCount: Int
)

class OfflineLeaseClock(private val context: Context) {
    fun currentBootCount(): Int =
        runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1)

    fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()

    fun trustedNow(anchor: TrustedTimeAnchor): Long? {
        val boot = currentBootCount()
        val elapsed = elapsedRealtimeMillis()
        if (boot < 0 || boot != anchor.bootCount || elapsed < anchor.elapsedRealtimeMillis) return null
        return anchor.serverEpochMillis + (elapsed - anchor.elapsedRealtimeMillis)
    }

    fun newAnchor(serverEpochMillis: Long): TrustedTimeAnchor? {
        val boot = currentBootCount()
        if (boot < 0) return null
        return TrustedTimeAnchor(serverEpochMillis, elapsedRealtimeMillis(), boot)
    }
}
