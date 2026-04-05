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
 * NotificationHelper - Bildirim yönetimi
 */
class NotificationHelper(private val context: Context) {
    
    companion object {
        private const val CHANNEL_ID = "adb_armor_channel"
        private const val CHANNEL_NAME = "adbMore Notifications"
        private const val CHANNEL_DESCRIPTION = "ADB bağlantı durumu bildirimleri"
        
        const val NOTIFICATION_ID_STATUS = 1
        const val NOTIFICATION_ID_CONNECTION = 2
        const val NOTIFICATION_ID_WARNING = 3
    }
    
    init {
        createNotificationChannel()
    }
    
    /**
     * Notification channelnı oluşturur (Android 8.0+)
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
     * ADB başlatıldı bildirimi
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
            .setContentTitle("🛡️ adbMore Aktif")
            .setContentText("$ipCount IP addressnden bağlantı kabul ediliyor ($networkInterface)")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(false)
            .setOngoing(true)
            .build()
        
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_STATUS, notification)
    }
    
    /**
     * ADB durduruldu bildirimi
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
            .setContentTitle("adbMore Stopuldu")
            .setContentText("Secure ADB bağlantısı kapatıldı")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_STATUS, notification)
        
        // 3 saniye sonra bildirimi kaldır
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            cancelStatusNotification()
        }, 3000)
    }
    
    /**
     * Bağlantı girişimi bildirimi
     */
    fun showConnectionAttemptNotification(ipAddress: String, success: Boolean) {
        val intent = Intent(context, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        val title = if (success) "✅ Bağlantı Kabul Edildi" else "⛔ Bağlantı Reddedildi"
        val text = if (success) {
            "IP: $ipAddress bağlandı"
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
     * Warning bildirimi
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
     * Durum bildirimini kaldır
     */
    fun cancelStatusNotification() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_STATUS)
    }
    
    /**
     * Tüm bildirimleri kaldır
     */
    fun cancelAllNotifications() {
        NotificationManagerCompat.from(context).cancelAll()
    }
}
