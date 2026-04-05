package com.adbmore.secure

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * ConnectionLog - Bağlantı geçmişi kaydı
 */
data class ConnectionLog(
    val timestamp: Long,
    val ipAddress: String,
    val action: ConnectionAction,
    val success: Boolean,
    val message: String = ""
) {
    enum class ConnectionAction {
        ADB_STARTED,
        ADB_STOPPED,
        CONNECTION_ATTEMPT,
        UNAUTHORIZED_ATTEMPT,
        FIREWALL_RULE_APPLIED,
        FIREWALL_RULE_REMOVED
    }
    
    companion object {
        private val gson = Gson()
        
        /**
         * JSON'dan log listesine dönüştür
         */
        fun fromJson(json: String): List<ConnectionLog> {
            return try {
                val type = object : TypeToken<List<ConnectionLog>>() {}.type
                gson.fromJson(json, type) ?: emptyList()
            } catch (e: Exception) {
                emptyList()
            }
        }
        
        /**
         * Log listesini JSON'a dönüştür
         */
        fun toJson(logs: List<ConnectionLog>): String {
            return gson.toJson(logs)
        }
        
        /**
         * Okunabilir zaman formatı
         */
        fun formatTimestamp(timestamp: Long): String {
            val sdf = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", java.util.Locale.getDefault())
            return sdf.format(java.util.Date(timestamp))
        }
        
        /**
         * Action'ı Türkçe açıklamaya çevir
         */
        fun getActionDescription(action: ConnectionAction): String {
            return when (action) {
                ConnectionAction.ADB_STARTED -> "ADB Başlatıldı"
                ConnectionAction.ADB_STOPPED -> "ADB Durduruldu"
                ConnectionAction.CONNECTION_ATTEMPT -> "Bağlantı Girişimi"
                ConnectionAction.UNAUTHORIZED_ATTEMPT -> "Yetkisiz Bağlantı Girişimi"
                ConnectionAction.FIREWALL_RULE_APPLIED -> "Güvenlik Duvarı Kuralı Uygulandı"
                ConnectionAction.FIREWALL_RULE_REMOVED -> "Güvenlik Duvarı Kuralı Kaldırıldı"
            }
        }
    }
    
    /**
     * Log kaydını okunabilir formata çevir
     */
    fun toReadableString(): String {
        val time = formatTimestamp(timestamp)
        val actionDesc = getActionDescription(action)
        val status = if (success) "✓" else "✗"
        return "[$time] $status $actionDesc - $ipAddress ${if (message.isNotEmpty()) "($message)" else ""}"
    }
}
