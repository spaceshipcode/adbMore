package com.adbmore.secure

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * NotificationHelper - Notification management
 */
class NotificationHelper(private val context: Context) {
    
    companion object {
        private const val CHANNEL_ID = "adb_armor_channel"
        private const val CHANNEL_NAME = "adbMore Notifications"
        private const val CHANNEL_DESCRIPTION = "ADB connection status notifications"
        
        const val NOTIFICATION_ID_STATUS = 1
        const val NOTIFICATION_ID_CONNECTION = 2
        const val NOTIFICATION_ID_WARNING = 3
    }
    
    init {
        createNotificationChannel()
    }
    
    /**
     * Creates notification channel (Android 8.0+)
     */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val importance = NotificationManager.IMPORTANCE_DEFAULT
            val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, importance).apply {
                description = CHANNEL_DESCRIPTION
            }
            
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }
    
    /**
     * ADB started notification
     */
    fun showAdbStartedNotification(ipCount: Int, networkInterface: String) {
        val intent = Intent(context, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("🛡️ adbMore Active")
            .setContentText("$ipCount IP addresses accepting connections from ($networkInterface)")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(false)
            .setOngoing(true)
            .build()
        
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_STATUS, notification)
    }
    
    /**
     * ADB stopped notification
     */
    fun showAdbStoppedNotification() {
        val intent = Intent(context, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("adbMore Stopped")
            .setContentText("Secure ADB connection closed")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_STATUS, notification)
        
        // Remove notification after 3 seconds
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            cancelStatusNotification()
        }, 3000)
    }
    
    /**
     * Connection attempt notification
     */
    fun showConnectionAttemptNotification(ipAddress: String, success: Boolean) {
        val intent = Intent(context, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        val title = if (success) "✅ Connection Accepted" else "⛔ Connection Denied"
        val text = if (success) {
            "IP: $ipAddress connected"
        } else {
            "Unauthorized connection attempt: $ipAddress"
        }
        
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(if (success) R.drawable.ic_shield else R.drawable.ic_power)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(if (success) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_CONNECTION, notification)
    }
    
    /**
     * Warning notification
     */
    fun showWarningNotification(title: String, message: String) {
        val intent = Intent(context, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_power)
            .setContentTitle(title)
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_WARNING, notification)
    }
    
    /**
     * Remove status notification
     */
    fun cancelStatusNotification() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_STATUS)
    }
    
    /**
     * Remove all notifications
     */
    fun cancelAllNotifications() {
        NotificationManagerCompat.from(context).cancelAll()
    }
}
