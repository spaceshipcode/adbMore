package com.adbmore.secure

import android.content.Context
import kotlinx.coroutines.*
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * ADB bağlantılarını izleyen servis
 */
class AdbConnectionMonitor(
    private val context: Context,
    private val onConnectionDetected: (String, Boolean) -> Unit
) {
    private var monitorJob: Job? = null
    private var isMonitoring = false
    private val knownConnections = mutableSetOf<String>()
    
    companion object {
        private const val TAG = "adbMoreApp-Monitor"
        private const val CHECK_INTERVAL = 3000L // 3 saniye
    }
    
    /**
     * İzlemeyi başlat
     */
    fun startMonitoring() {
        if (isMonitoring) {
            AdbLogger.w("Monitor already running")
            return
        }
        
        isMonitoring = true
        AdbLogger.i("Starting ADB connection monitor")
        
        monitorJob = CoroutineScope(Dispatchers.IO).launch {
            while (isMonitoring) {
                try {
                    checkConnections()
                    delay(CHECK_INTERVAL)
                } catch (e: Exception) {
                    AdbLogger.e("Monitor error", e)
                    delay(CHECK_INTERVAL)
                }
            }
        }
    }
    
    /**
     * İzlemeyi durdur
     */
    fun stopMonitoring() {
        AdbLogger.i("Stopping ADB connection monitor")
        isMonitoring = false
        monitorJob?.cancel()
        monitorJob = null
        knownConnections.clear()
    }
    
    /**
     * Aktif bağlantıları kontrol et
     */
    private suspend fun checkConnections() = withContext(Dispatchers.IO) {
        try {
            // ADB bağlantılarını listele
            val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", "netstat -tn | grep ':5555'"))
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            
            val currentConnections = mutableSetOf<String>()
            var line: String?
            
            while (reader.readLine().also { line = it } != null) {
                line?.let { parseLine(it, currentConnections) }
            }
            
            reader.close()
            process.waitFor()
            
            // Yeni bağlantıları tespit et
            val newConnections = currentConnections - knownConnections
            newConnections.forEach { ip ->
                AdbLogger.i("New connection detected: $ip")
                withContext(Dispatchers.Main) {
                    onConnectionDetected(ip, true)
                }
            }
            
            // Kopan bağlantıları tespit et
            val disconnected = knownConnections - currentConnections
            disconnected.forEach { ip ->
                AdbLogger.i("Connection closed: $ip")
                withContext(Dispatchers.Main) {
                    onConnectionDetected(ip, false)
                }
            }
            
            // Bilinen bağlantıları güncelle
            knownConnections.clear()
            knownConnections.addAll(currentConnections)
            
        } catch (e: Exception) {
            AdbLogger.e("Failed to check connections", e)
        }
    }
    
    /**
     * netstat satırını parse et
     */
    private fun parseLine(line: String, connections: MutableSet<String>) {
        try {
            // netstat çıktısı: tcp 0 0 10.0.2.15:5555 100.97.166.98:12345 ESTABLISHED
            val parts = line.trim().split("\\s+".toRegex())
            
            if (parts.size >= 5) {
                val state = parts.last()
                
                // Sadece ESTABLISHED bağlantıları
                if (state == "ESTABLISHED") {
                    val foreignAddress = parts[4]
                    
                    // IP addressni çıkar (port'u kaldır)
                    val ip = foreignAddress.substringBeforeLast(":")
                    
                    // Localhost değilse ekle
                    if (!ip.startsWith("127.") && !ip.startsWith("::1")) {
                        connections.add(ip)
                        AdbLogger.d("Active connection: $ip")
                    }
                }
            }
        } catch (e: Exception) {
            AdbLogger.e("Failed to parse netstat line: $line", e)
        }
    }
    
    /**
     * İzleme durumunu kontrol et
     */
    fun isMonitoring(): Boolean = isMonitoring
}
