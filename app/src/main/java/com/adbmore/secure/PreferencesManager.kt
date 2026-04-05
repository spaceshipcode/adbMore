package com.adbmore.secure

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray

/**
 * PreferencesManager - Uygulama ayarlarını yöneten sınıf
 */
class PreferencesManager(context: Context) {

    private val prefs: SharedPreferences = try {
        // Şifreli SharedPreferences kullan
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        // Fallback: Normal SharedPreferences (eski cihazlar için)
        AdbLogger.w("EncryptedSharedPreferences başarısız, normal SharedPreferences kullanılıyor")
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    companion object {
        private const val PREFS_NAME = "adb_armor_secure_prefs"
        private const val KEY_AUTHORIZED_IP = "authorized_ip"  // Legacy - tek IP için
        private const val KEY_AUTHORIZED_IPS = "authorized_ips"  // Yeni - çoklu IP için
        private const val KEY_IS_ACTIVE = "is_active"
        private const val KEY_NETWORK_INTERFACE = "network_interface"
        private const val KEY_CONNECTION_LOGS = "connection_logs"
        private const val KEY_DEBUG_MODE = "debug_mode"
        private const val MAX_LOGS = 100  // Maksimum log sayısı
        
        // Ağ arayüzü sabitleri
        const val INTERFACE_TAILSCALE = "tun0"
        const val INTERFACE_WIFI = "wlan0"
        const val INTERFACE_MOBILE = "rmnet_data0"
    }

    /**
     * İzin verilen IP adreslerini kaydeder
     */
    fun saveAuthorizedIps(ips: List<String>) {
        val jsonArray = JSONArray(ips)
        prefs.edit().putString(KEY_AUTHORIZED_IPS, jsonArray.toString()).apply()
    }

    /**
     * Kaydedilmiş IP adreslerini getirir
     */
    fun getAuthorizedIps(): List<String> {
        val jsonString = prefs.getString(KEY_AUTHORIZED_IPS, null)
        
        // Eğer yeni format varsa onu kullan
        if (jsonString != null) {
            return try {
                val jsonArray = JSONArray(jsonString)
                List(jsonArray.length()) { i -> jsonArray.getString(i) }
            } catch (e: Exception) {
                emptyList()
            }
        }
        
        // Geriye dönük uyumluluk - eski tek IP formatını kontrol et
        val legacyIp = prefs.getString(KEY_AUTHORIZED_IP, "")
        return if (!legacyIp.isNullOrEmpty()) {
            listOf(legacyIp)
        } else {
            emptyList()
        }
    }

    /**
     * Yeni IP adresi ekler
     */
    fun addAuthorizedIp(ip: String): Boolean {
        if (!isValidIp(ip)) return false
        
        val currentIps = getAuthorizedIps().toMutableList()
        if (currentIps.contains(ip)) return false  // Zaten var
        
        currentIps.add(ip)
        saveAuthorizedIps(currentIps)
        return true
    }

    /**
     * IP adresini siler
     */
    fun removeAuthorizedIp(ip: String) {
        val currentIps = getAuthorizedIps().toMutableList()
        currentIps.remove(ip)
        saveAuthorizedIps(currentIps)
    }

    /**
     * İzin verilen IP adresini kaydeder (Legacy - geriye dönük uyumluluk)
     */
    @Deprecated("Use saveAuthorizedIps() instead")
    fun saveAuthorizedIp(ip: String) {
        saveAuthorizedIps(listOf(ip))
    }

    /**
     * Kaydedilmiş IP adresini getirir (Legacy - geriye dönük uyumluluk)
     */
    @Deprecated("Use getAuthorizedIps() instead")
    fun getAuthorizedIp(): String {
        return getAuthorizedIps().firstOrNull() ?: ""
    }

    /**
     * ADB'nin aktif durumunu kaydeder
     */
    fun setAdbActive(isActive: Boolean) {
        prefs.edit().putBoolean(KEY_IS_ACTIVE, isActive).apply()
    }

    /**
     * ADB'nin aktif durumunu getirir
     */
    fun isAdbActive(): Boolean {
        return prefs.getBoolean(KEY_IS_ACTIVE, false)
    }

    /**
     * Seçili ağ arayüzünü kaydeder
     */
    fun saveNetworkInterface(interfaceName: String) {
        prefs.edit().putString(KEY_NETWORK_INTERFACE, interfaceName).apply()
    }

    /**
     * Seçili ağ arayüzünü getirir (varsayılan: Tailscale)
     */
    fun getNetworkInterface(): String {
        return prefs.getString(KEY_NETWORK_INTERFACE, INTERFACE_TAILSCALE) ?: INTERFACE_TAILSCALE
    }

    /**
     * IP adresinin geçerli olup olmadığını kontrol eder (Gelişmiş validasyon)
     */
    fun isValidIp(ip: String): Boolean {
        return IpValidator.isValidIp(ip)
    }
    
    /**
     * IP adresi hakkında detaylı bilgi
     */
    fun getIpInfo(ip: String): IpValidator.IpInfo {
        return IpValidator.getIpInfo(ip)
    }
    
    // ===== Connection Log Yönetimi =====
    
    /**
     * Bağlantı logu ekler
     */
    fun addConnectionLog(log: ConnectionLog) {
        val logs = getConnectionLogs().toMutableList()
        logs.add(0, log)  // En yenisi başta
        
        // Maksimum log sayısını aşarsa eski logları sil
        if (logs.size > MAX_LOGS) {
            logs.subList(MAX_LOGS, logs.size).clear()
        }
        
        saveConnectionLogs(logs)
    }
    
    /**
     * Tüm bağlantı loglarını getirir
     */
    fun getConnectionLogs(): List<ConnectionLog> {
        val json = prefs.getString(KEY_CONNECTION_LOGS, null) ?: return emptyList()
        return ConnectionLog.fromJson(json)
    }
    
    /**
     * Bağlantı loglarını kaydeder
     */
    private fun saveConnectionLogs(logs: List<ConnectionLog>) {
        val json = ConnectionLog.toJson(logs)
        prefs.edit().putString(KEY_CONNECTION_LOGS, json).apply()
    }
    
    /**
     * Tüm logları temizler
     */
    fun clearConnectionLogs() {
        prefs.edit().remove(KEY_CONNECTION_LOGS).apply()
    }
    
    // ===== Debug Mode =====
    
    /**
     * Debug modunu ayarlar
     */
    fun setDebugMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEBUG_MODE, enabled).apply()
        AdbLogger.setDebugMode(enabled)
    }
    
    /**
     * Debug modunu getirir
     */
    fun isDebugMode(): Boolean {
        return prefs.getBoolean(KEY_DEBUG_MODE, false)
    }
}
