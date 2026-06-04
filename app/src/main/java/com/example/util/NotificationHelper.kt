package com.example.util

import android.content.Context
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

object NotificationHelper {
    private const val CHANNEL_ID = "swift_convert_notifications"
    private const val CHANNEL_NAME = "Transaction Updates"
    private const val CHANNEL_DESC = "Notifications for completed and transformed documents"

    fun initNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val importance = NotificationManager.IMPORTANCE_DEFAULT
            val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, importance).apply {
                description = CHANNEL_DESC
            }
            val notificationManager: NotificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    fun showNotification(context: Context, title: String, content: String) {
        // Initialize channel if needed
        initNotificationChannel(context)

        // On Android 13+, check POST_NOTIFICATIONS runtime permission before firing
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permissionStatus = ContextCompat.checkSelfPermission(
                context, 
                "android.permission.POST_NOTIFICATIONS"
            )
            if (permissionStatus != PackageManager.PERMISSION_GRANTED) {
                // If not allowed, we print and have viewModel handle alert updates elegantly
                android.util.Log.w("NotificationHelper", "POST_NOTIFICATIONS permission not granted. Notification blocked.")
                return
            }
        }

        try {
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(com.example.R.mipmap.ic_launcher) // Set the actual branding application launcher icon
                .setContentTitle(title)
                .setContentText(content)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)

            with(NotificationManagerCompat.from(context)) {
                // Send standard notification with unique epoch id
                notify((System.currentTimeMillis() % 100000).toInt(), builder.build())
            }
        } catch (e: SecurityException) {
            android.util.Log.e("NotificationHelper", "Permission bypass error: ${e.message}")
        } catch (e: Exception) {
            android.util.Log.e("NotificationHelper", "General notification error: ${e.message}")
        }
    }
}
