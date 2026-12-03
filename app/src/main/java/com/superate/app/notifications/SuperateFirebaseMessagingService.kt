package com.superate.app.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.superate.app.MainActivity
import com.superate.app.R
import com.superate.app.auth.SecureAuthStore
import com.superate.app.auth.SupabaseAuthService
import com.superate.app.data.notifications.NotificationRemoteDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SuperateFirebaseMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        if (FirebaseApp.getApps(this).isEmpty()) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                NotificationRemoteDataSource(
                    SupabaseAuthService(SecureAuthStore(this@SuperateFirebaseMessagingService))
                ).registerPushToken(token)
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        if (message.data["notification_id"].isNullOrBlank()) return
        val notificationType = (message.data["notification_type"] ?: message.data["type"]).orEmpty()
        if (notificationType.equals("NEWS", ignoreCase = true) || notificationType.startsWith("NEWS_", ignoreCase = true)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return

        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_notifications", true)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            message.data["notification_id"].hashCode(),
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, "superate_updates")
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle("Supérate")
            .setContentText("Tienes una notificación nueva. Abre la bandeja para consultar los detalles.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Tienes una notificación nueva. Abre Supérate para consultar los detalles."))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        NotificationManagerCompat.from(this).notify(
            message.data["notification_id"].hashCode(),
            notification
        )
    }
}
