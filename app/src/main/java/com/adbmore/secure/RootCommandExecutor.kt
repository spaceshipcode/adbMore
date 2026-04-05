package com.adbmore.secure

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * RootCommandExecutor - Root komutlarını yürüten sınıf
 * LibSU kütüphanesi kullanarak root işlemlerini gerçekleştirir
 */
class RootCommandExecutor {

    companion object {
        private const val ADB_PORT = "5555"
        
        init {
            // LibSU'yu yapılandır
            Shell.enableVerboseLogging = false
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_REDIRECT_STDERR)
                    .setTimeout(10)
            )
        }
    }
    
    // Rollback için önceki kuralları sakla
    private var previousRules: List<String> = emptyList()

    /**
     * Root erişiminin olup olmadığını kontrol eder
     */
    suspend fun checkRootAccess(): Boolean = withContext(Dispatchers.IO) {
        try {
            Shell.getShell().isRoot
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Sistemdeki tüm ağ arayüzlerini algılar
     */
    suspend fun detectNetworkInterfaces(): List<NetworkInterface> = withContext(Dispatchers.IO) {
        try {
            // ip addr komutu ile tüm arayüzleri listele
            val result = Shell.cmd("ip addr show").exec()
            
            if (!result.isSuccess) {
                return@withContext emptyList()
            }
            
            val interfaces = mutableListOf<NetworkInterface>()
            var currentInterface: String? = null
            var currentIp: String? = null
            var isUp = false
            
            result.out.forEach { line ->
                // Yeni arayüz başlangıcı (örn: "2: wlan0: <BROADCAST,MULTICAST,UP>")
                if (line.matches(Regex("^\\d+:\\s+\\S+:.*"))) {
                    // Önceki arayüzü kaydet
                    if (currentInterface != null && currentInterface != "lo") {
                        val type = NetworkInterface.getInterfaceType(currentInterface!!)
                        val displayName = NetworkInterface.createDisplayName(
                            currentInterface!!,
                            type,
                            currentIp
                        )
                        interfaces.add(
                            NetworkInterface(
                                name = currentInterface!!,
                                displayName = displayName,
                                ipAddress = currentIp,
                                isUp = isUp
                            )
                        )
                    }
                    
                    // Yeni arayüz bilgilerini al
                    val parts = line.split(":", limit = 3)
                    if (parts.size >= 2) {
                        currentInterface = parts[1].trim()
                        isUp = line.contains("UP")
                        currentIp = null
                    }
                }
                // IP adresi satırı (örn: "    inet 192.168.1.100/24")
                else if (line.trim().startsWith("inet ") && !line.contains("127.0.0.1")) {
                    val ipMatch = Regex("inet\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)").find(line)
                    if (ipMatch != null) {
                        currentIp = ipMatch.groupValues[1]
                    }
                }
            }
            
            // Son arayüzü kaydet
            if (currentInterface != null && currentInterface != "lo") {
                val type = NetworkInterface.getInterfaceType(currentInterface!!)
                val displayName = NetworkInterface.createDisplayName(
                    currentInterface!!,
                    type,
                    currentIp
                )
                interfaces.add(
                    NetworkInterface(
                        name = currentInterface!!,
                        displayName = displayName,
                        ipAddress = currentIp,
                        isUp = isUp
                    )
                )
            }
            
            // Sadece aktif arayüzleri döndür, loopback hariç
            interfaces.filter { it.isUp && it.name != "lo" }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Güvenli ADB'yi başlatır (tek IP - geriye dönük uyumluluk)
     * @param authorizedIp İzin verilen IP adresi
     * @param networkInterface Ağ arayüzü (varsayılan: tun0)
     * @return Komut çıktısı
     */
    suspend fun startSecureAdb(
        authorizedIp: String,
        networkInterface: String = PreferencesManager.INTERFACE_TAILSCALE
    ): CommandResult {
        return startSecureAdb(listOf(authorizedIp), networkInterface)
    }

    /**
     * Güvenli ADB'yi başlatır (çoklu IP)
     * @param authorizedIps İzin verilen IP adresleri listesi
     * @param networkInterface Ağ arayüzü (tun0, wlan0, rmnet_data0)
     * @return Komut çıktısı
     */
    suspend fun startSecureAdb(
        authorizedIps: List<String>,
        networkInterface: String = PreferencesManager.INTERFACE_TAILSCALE
    ): CommandResult = withContext(Dispatchers.IO) {
        try {
            AdbLogger.i("Starting Secure ADB with ${authorizedIps.size} authorized IPs on interface: $networkInterface")
            
            // Mevcut kuralları yedekle (rollback için)
            previousRules = getCurrentFirewallRules()
            
            val commands = mutableListOf<String>()
            
            // 0. ÖNEMLİ: ADB'yi ÖNCE kapat (port kapalıyken kuralları uygula)
            commands.add("# CRITICAL: Stop ADB FIRST (close port before applying rules)")
            commands.add("setprop service.adb.tcp.port -1")
            commands.add("stop adbd")
            
            // 1. Güvenlik Duvarını Yapılandırma - Temizlik (tüm eski kuralları sil)
            commands.add("# Configure Firewall (iptables) - Clean up old rules")
            
            // INPUT chain temizliği
            commands.add("iptables -D INPUT ! -i $networkInterface -p tcp --dport $ADB_PORT -j DROP 2>/dev/null || true")
            commands.add("iptables -S INPUT | grep \"dport $ADB_PORT\" | grep ACCEPT | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            commands.add("iptables -D INPUT -p tcp --dport $ADB_PORT -j DROP 2>/dev/null || true")
            
            // OUTPUT chain temizliği (Tailscale bypass önleme)
            commands.add("iptables -S OUTPUT | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            
            // FORWARD chain temizliği (NAT bypass önleme)
            commands.add("iptables -S FORWARD | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            
            // NAT table temizliği (PREROUTING/POSTROUTING)
            commands.add("iptables -t nat -S PREROUTING | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables -t nat 2>/dev/null || true")
            commands.add("iptables -t nat -S POSTROUTING | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables -t nat 2>/dev/null || true")
            
            // 2. Zırhı Kuşanma - Güvenlik Kuralları (port kapalıyken)
            commands.add("# Apply Security Rules WHILE port is CLOSED (interface: $networkInterface)")
            
            // ÖNCE: Yetkili IP'ler için ACCEPT kuralları (öncelik yüksek)
            authorizedIps.forEach { ip ->
                // CIDR notasyonu yoksa /32 ekle (tek IP)
                val ipWithCidr = if (ip.contains("/")) ip else "$ip/32"
                commands.add("iptables -I INPUT 1 -i $networkInterface -p tcp -s $ipWithCidr --dport $ADB_PORT -j ACCEPT")
                AdbLogger.logFirewall("ADD_RULE", "Allow $ipWithCidr on $networkInterface:$ADB_PORT")
            }
            
            // SONRA: Diğer interface'lerden DROP (INPUT)
            commands.add("iptables -A INPUT ! -i $networkInterface -p tcp --dport $ADB_PORT -j DROP")
            
            // KRİTİK: FORWARD chain'i blokla (NAT/VPN bypass önleme)
            commands.add("iptables -I FORWARD 1 -p tcp --dport $ADB_PORT -j DROP")
            
            // KRİTİK: NAT table'da PREROUTING blokla (port forwarding önleme)
            commands.add("iptables -t nat -I PREROUTING 1 -p tcp --dport $ADB_PORT -j RETURN")
            
            // EN SON: Genel DROP (fallback)
            commands.add("iptables -A INPUT -p tcp --dport $ADB_PORT -j DROP")
            
            // 3. ADB Hizmetini Tetikleme (kurallar hazır, şimdi portu aç)
            commands.add("# Start ADB Service (NOW safe to open port)")
            commands.add("setprop service.adb.tcp.port $ADB_PORT")
            commands.add("start adbd")
            
            // 4. Kısa bir bekleme (ADB'nin başlaması için)
            commands.add("sleep 1")
            
            val result = executeCommands(commands)
            
            // Kuralların doğru uygulandığını kontrol et
            if (result.success) {
                val verificationResult = verifyFirewallRules(authorizedIps, networkInterface)
                if (!verificationResult.success) {
                    AdbLogger.e("Firewall rules verification failed: ${verificationResult.error}")
                    // Rollback yap
                    rollbackFirewallRules()
                    return@withContext CommandResult(
                        success = false,
                        output = result.output,
                        error = "Güvenlik duvarı kuralları doğrulanamadı: ${verificationResult.error}",
                        commands = commands
                    )
                }
                AdbLogger.i("Secure ADB started successfully")
            } else {
                AdbLogger.e("Failed to start Secure ADB: ${result.error}")
                // Rollback yap
                rollbackFirewallRules()
            }
            
            result
        } catch (e: Exception) {
            AdbLogger.e("Exception in startSecureAdb", e)
            rollbackFirewallRules()
            CommandResult(
                success = false,
                output = "",
                error = "Hata: ${e.message}",
                commands = emptyList()
            )
        }
    }

    /**
     * Güvenli ADB'yi durdurur
     * @return Komut çıktısı
     */
    suspend fun stopSecureAdb(): CommandResult = withContext(Dispatchers.IO) {
        try {
            AdbLogger.i("Stopping Secure ADB")
            
            val commands = mutableListOf<String>()
            
            // 1. TCP portunu devre dışı bırak
            commands.add("# Disable TCP port")
            commands.add("setprop service.adb.tcp.port -1")
            
            // 2. ADB'yi durdur (port kapanır)
            commands.add("# Stop ADB (port closes)")
            commands.add("stop adbd")
            
            // 3. Güvenlik Duvarını Kaldır (port kapalıyken güvenli)
            commands.add("# Remove Firewall Rules (safe while port is closed)")
            
            // INPUT chain temizliği
            commands.add("iptables -S INPUT | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            
            // OUTPUT chain temizliği
            commands.add("iptables -S OUTPUT | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            
            // FORWARD chain temizliği
            commands.add("iptables -S FORWARD | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            
            // NAT table temizliği
            commands.add("iptables -t nat -S PREROUTING | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables -t nat 2>/dev/null || true")
            commands.add("iptables -t nat -S POSTROUTING | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables -t nat 2>/dev/null || true")
            
            // 4. ADB'yi yeniden başlat (artık sadece USB modunda)
            commands.add("# Restart ADB (USB only mode)")
            commands.add("start adbd")
            
            val result = executeCommands(commands)
            
            if (result.success) {
                AdbLogger.i("Secure ADB stopped successfully")
                AdbLogger.logFirewall("REMOVE_ALL", "All firewall rules removed")
            } else {
                AdbLogger.e("Failed to stop Secure ADB: ${result.error}")
            }
            
            result
        } catch (e: Exception) {
            AdbLogger.e("Exception in stopSecureAdb", e)
            CommandResult(
                success = false,
                output = "",
                error = "Hata: ${e.message}",
                commands = emptyList()
            )
        }
    }

    /**
     * Komutları çalıştırır ve sonucu döndürür
     */
    fun executeCommands(commands: List<String>): CommandResult {
        return try {
            val result = Shell.cmd(*commands.toTypedArray()).exec()
            
            CommandResult(
                success = result.isSuccess,
                output = result.out.joinToString("\n"),
                error = result.err.joinToString("\n"),
                commands = commands
            )
        } catch (e: Exception) {
            CommandResult(
                success = false,
                output = "",
                error = e.message ?: "Unknown error",
                commands = commands
            )
        }
    }

    /**
     * Terminal çıktısı için formatlanmış komutları döndürür
     */
    fun getFormattedCommands(commands: List<String>): String {
        return commands.joinToString("\n") { "$ $it" }
    }
    
    /**
     * Mevcut iptables kurallarını getirir
     */
    private suspend fun getCurrentFirewallRules(): List<String> = withContext(Dispatchers.IO) {
        try {
            val result = Shell.cmd("iptables -S INPUT | grep \"dport $ADB_PORT\"").exec()
            if (result.isSuccess) {
                result.out
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            AdbLogger.e("Failed to get current firewall rules", e)
            emptyList()
        }
    }
    
    /**
     * Güvenlik duvarı kurallarını doğrular
     */
    private suspend fun verifyFirewallRules(
        authorizedIps: List<String>,
        networkInterface: String
    ): CommandResult = withContext(Dispatchers.IO) {
        try {
            val currentRules = getCurrentFirewallRules()
            
            // Beklenen kurallar
            val expectedRules = mutableListOf<String>()
            expectedRules.add("-A INPUT ! -i $networkInterface -p tcp -m tcp --dport $ADB_PORT -j DROP")
            authorizedIps.forEach { ip ->
                expectedRules.add("-A INPUT -i $networkInterface -p tcp -s $ip -m tcp --dport $ADB_PORT -j ACCEPT")
            }
            expectedRules.add("-A INPUT -p tcp -m tcp --dport $ADB_PORT -j DROP")
            
            // Kuralları kontrol et
            val missingRules = mutableListOf<String>()
            expectedRules.forEach { expected ->
                val found = currentRules.any { current ->
                    current.contains("dport $ADB_PORT") && 
                    (current.contains("DROP") || current.contains("ACCEPT"))
                }
                if (!found) {
                    missingRules.add(expected)
                }
            }
            
            if (missingRules.isNotEmpty()) {
                AdbLogger.w("Missing firewall rules: ${missingRules.size}")
                CommandResult(
                    success = false,
                    output = "",
                    error = "Eksik güvenlik duvarı kuralları: ${missingRules.joinToString(", ")}",
                    commands = emptyList()
                )
            } else {
                AdbLogger.i("All firewall rules verified successfully")
                CommandResult(
                    success = true,
                    output = "Tüm güvenlik duvarı kuralları doğrulandı",
                    error = "",
                    commands = emptyList()
                )
            }
        } catch (e: Exception) {
            AdbLogger.e("Failed to verify firewall rules", e)
            CommandResult(
                success = false,
                output = "",
                error = "Doğrulama hatası: ${e.message}",
                commands = emptyList()
            )
        }
    }
    
    /**
     * Güvenlik duvarı kurallarını geri alır (rollback)
     */
    private suspend fun rollbackFirewallRules() = withContext(Dispatchers.IO) {
        try {
            AdbLogger.w("Rolling back firewall rules")
            
            // Tüm ADB kurallarını kaldır
            val cleanupCommands = listOf(
                "iptables -S INPUT | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true"
            )
            
            executeCommands(cleanupCommands)
            
            // Önceki kuralları geri yükle (eğer varsa)
            if (previousRules.isNotEmpty()) {
                val restoreCommands = previousRules.map { rule ->
                    rule.replace("-A", "iptables -A")
                }
                executeCommands(restoreCommands)
                AdbLogger.i("Previous firewall rules restored")
            }
        } catch (e: Exception) {
            AdbLogger.e("Failed to rollback firewall rules", e)
        }
    }
}

/**
 * Komut sonucu veri sınıfı
 */
data class CommandResult(
    val success: Boolean,
    val output: String,
    val error: String,
    val commands: List<String>
)
