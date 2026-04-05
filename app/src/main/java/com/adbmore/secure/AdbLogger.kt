package com.adbmore.secure

import android.util.Log

/**
 * AdbLogger - Merkezi logging sistemi
 */
object AdbLogger {
    private const val TAG = "adbMoreApp"
    private var isDebugMode = false
    
    /**
     * Debug modunu aç/kapat
     */
    fun setDebugMode(enabled: Boolean) {
        isDebugMode = enabled
    }
    
    /**
     * Debug log
     */
    fun d(message: String, tag: String = TAG) {
        if (isDebugMode) {
            Log.d(tag, message)
        }
    }
    
    /**
     * Info log
     */
    fun i(message: String, tag: String = TAG) {
        Log.i(tag, message)
    }
    
    /**
     * Warning log
     */
    fun w(message: String, tag: String = TAG) {
        Log.w(tag, message)
    }
    
    /**
     * Error log
     */
    fun e(message: String, throwable: Throwable? = null, tag: String = TAG) {
        if (throwable != null) {
            Log.e(tag, message, throwable)
        } else {
            Log.e(tag, message)
        }
    }
    
    /**
     * Root komut logu
     */
    fun logRootCommand(command: String, success: Boolean) {
        val status = if (success) "SUCCESS" else "FAILED"
        i("[$status] Root Command: $command", "$TAG-Root")
    }
    
    /**
     * Güvenlik duvarı logu
     */
    fun logFirewall(action: String, details: String) {
        i("[FIREWALL] $action: $details", "$TAG-Firewall")
    }
    
    /**
     * Connection log
     */
    fun logConnection(ip: String, action: String, success: Boolean) {
        val status = if (success) "ALLOWED" else "DENIED"
        i("[CONNECTION] $status - IP: $ip, Action: $action", "$TAG-Connection")
    }
}
