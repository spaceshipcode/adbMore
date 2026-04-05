package com.adbmore.secure

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * ConnectionLog - Connection history record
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
         * Convert log list from JSON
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
         * Convert log list to JSON
         */
        fun toJson(logs: List<ConnectionLog>): String {
            return gson.toJson(logs)
        }
        
        /**
         * Readable time format
         */
        fun formatTimestamp(timestamp: Long): String {
            val sdf = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", java.util.Locale.getDefault())
            return sdf.format(java.util.Date(timestamp))
        }
        
        /**
         * Translate action to English description
         */
        fun getActionDescription(action: ConnectionAction): String {
            return when (action) {
                ConnectionAction.ADB_STARTED -> "ADB Started"
                ConnectionAction.ADB_STOPPED -> "ADB Stopped"
                ConnectionAction.CONNECTION_ATTEMPT -> "Connection Attempt"
                ConnectionAction.UNAUTHORIZED_ATTEMPT -> "Unauthorized Connection Attempt"
                ConnectionAction.FIREWALL_RULE_APPLIED -> "Firewall Rule Applied"
                ConnectionAction.FIREWALL_RULE_REMOVED -> "Firewall Rule Removed"
            }
        }
    }
    
    /**
     * Format log record to readable format
     */
    fun toReadableString(): String {
        val time = formatTimestamp(timestamp)
        val actionDesc = getActionDescription(action)
        val status = if (success) "✓" else "✗"
        return "[$time] $status $actionDesc - $ipAddress ${if (message.isNotEmpty()) "($message)" else ""}"
    }
}
