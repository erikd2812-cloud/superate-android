package com.superate.app

import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

class SuperateFirebaseMessagingService : FirebaseMessagingService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val app = application as? SuperateApplication ?: return
        serviceScope.launch {
            runCatching {
                if (app.authService.hasActiveOnlineSession() && NotificationManagerCompat.from(this@SuperateFirebaseMessagingService).areNotificationsEnabled()) {
                    app.authService.registerMyPushToken(token)
                }
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val app = application as? SuperateApplication ?: return
        if (!app.authService.hasActiveOnlineSession()) return

        val notificationId = message.data["notification_id"].orEmpty()
        val notificationType = message.data["notification_type"].orEmpty().lowercase()
        if (notificationType.isBlank()) return

        val isChatAnnouncement = notificationType == "chat_announcement"
        val appIsForeground = ProcessLifecycleOwner.get().lifecycle.currentState
            .isAtLeast(Lifecycle.State.STARTED)
        if (isChatAnnouncement && appIsForeground) return

        serviceScope.launch {
            val (title, body) = if (isChatAnnouncement) {
                "Nuevo comunicado oficial" to "Hay un nuevo comunicado en el chat grupal. Abre Supérate para verlo."
            } else {
                val matching = runCatching {
                    val items = app.authService.fetchMyNotifications(100)
                    (0 until items.length())
                        .mapNotNull { items.optJSONObject(it) }
                        .firstOrNull { it.optString("notification_id") == notificationId }
                }.getOrNull()
                val row = matching ?: JSONObject()
                row.optString("title").ifBlank { fallbackTitle(notificationType) } to
                    row.optString("body").ifBlank { "Abre Supérate para consultar el aviso." }
            }
            showNotification(notificationId, title, body, isChatAnnouncement)
        }
    }

    private fun showNotification(id: String, title: String, body: String, isChat: Boolean) {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("superate_notification_id", id)
            putExtra("superate_open_chat", isChat)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            id.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, SuperateApplication.PUSH_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            val manager = NotificationManagerCompat.from(this)
            if (manager.areNotificationsEnabled()) {
                manager.notify(id.hashCode(), notification)
            }
        }
    }

    private fun fallbackTitle(type: String): String = when (type) {
        "specialty_request_approved" -> "Solicitud aprobada"
        "specialty_request_rejected" -> "Solicitud rechazada"
        "account_approved" -> "Cuenta aprobada"
        "account_rejected" -> "Actualización de tu cuenta"
        else -> "Nueva notificación de Supérate"
    }
}
