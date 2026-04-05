package com.adbmore.secure

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * RootCommandExecutor - Class that executes root commands
 * Performs root operations using the LibSU library
 */
class RootCommandExecutor {

    companion object {
        private const val ADB_PORT = "5555"
        
        init {
            // Configure LibSU
            Shell.enableVerboseLogging = false
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_REDIRECT_STDERR)
                    .setTimeout(10)
            )
        }
    }
    
    // Store previous rules for rollback
    private var previousRules: List<String> = emptyList()

    /**
     * Checks if root access is available
     */
    suspend fun checkRootAccess(): Boolean = withContext(Dispatchers.IO) {
        try {
            Shell.getShell().isRoot
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Detects all network interfaces in the system
     */
    suspend fun detectNetworkInterfaces(): List<NetworkInterface> = withContext(Dispatchers.IO) {
        try {
            // List all interfaces with the ip addr command
            val result = Shell.cmd("ip addr show").exec()
            
            if (!result.isSuccess) {
                return@withContext emptyList()
            }
            
            val interfaces = mutableListOf<NetworkInterface>()
            var currentInterface: String? = null
            var currentIp: String? = null
            var isUp = false
            
            result.out.forEach { line ->
                // New interface start (e.g.: "2: wlan0: <BROADCAST,MULTICAST,UP>")
                if (line.matches(Regex("^\\d+:\\s+\\S+:.*"))) {
                    // Save previous interface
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
                    
                    // Get new interface info
                    val parts = line.split(":", limit = 3)
                    if (parts.size >= 2) {
                        currentInterface = parts[1].trim()
                        isUp = line.contains("UP")
                        currentIp = null
                    }
                }
                // IP address line (e.g.: "    inet 192.168.1.100/24")
                else if (line.trim().startsWith("inet ") && !line.contains("127.0.0.1")) {
                    val ipMatch = Regex("inet\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)").find(line)
                    if (ipMatch != null) {
                        currentIp = ipMatch.groupValues[1]
                    }
                }
            }
            
            // Save last interface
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
            
            // Return only active interfaces, excluding loopback
            interfaces.filter { it.isUp && it.name != "lo" }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Starts Secure ADB (single IP - backward compatibility)
     * @param authorizedIp Authorized IP address
     * @param networkInterface Network interface (default: tun0)
     * @return Command output
     */
    suspend fun startSecureAdb(
        authorizedIp: String,
        networkInterface: String = PreferencesManager.INTERFACE_TAILSCALE
    ): CommandResult {
        return startSecureAdb(listOf(authorizedIp), networkInterface)
    }

    /**
     * Starts Secure ADB (multiple IPs)
     * @param authorizedIps List of authorized IP addresses
     * @param networkInterface Network interface (tun0, wlan0, rmnet_data0)
     * @return Command output
     */
    suspend fun startSecureAdb(
        authorizedIps: List<String>,
        networkInterface: String = PreferencesManager.INTERFACE_TAILSCALE
    ): CommandResult = withContext(Dispatchers.IO) {
        try {
            AdbLogger.i("Starting Secure ADB with ${authorizedIps.size} authorized IPs on interface: $networkInterface")
            
            // Backup current rules (for rollback)
            previousRules = getCurrentFirewallRules()
            
            val commands = mutableListOf<String>()
            
            // 0. IMPORTANT: Stop ADB FIRST (apply rules while port is closed)
            commands.add("# CRITICAL: Stop ADB FIRST (close port before applying rules)")
            commands.add("setprop service.adb.tcp.port -1")
            commands.add("stop adbd")
            
            // 1. Configure Firewall - Cleanup (delete all old rules)
            commands.add("# Configure Firewall (iptables) - Clean up old rules")
            
            // INPUT chain cleanup
            commands.add("iptables -D INPUT ! -i $networkInterface -p tcp --dport $ADB_PORT -j DROP 2>/dev/null || true")
            commands.add("iptables -S INPUT | grep \"dport $ADB_PORT\" | grep ACCEPT | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            commands.add("iptables -D INPUT -p tcp --dport $ADB_PORT -j DROP 2>/dev/null || true")
            
            // OUTPUT chain cleanup (Tailscale bypass prevention)
            commands.add("iptables -S OUTPUT | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            
            // FORWARD chain cleanup (NAT bypass prevention)
            commands.add("iptables -S FORWARD | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            
            // NAT table cleanup (PREROUTING/POSTROUTING)
            commands.add("iptables -t nat -S PREROUTING | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables -t nat 2>/dev/null || true")
            commands.add("iptables -t nat -S POSTROUTING | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables -t nat 2>/dev/null || true")
            
            // 2. Armoring - Security Rules (while port is closed)
            commands.add("# Apply Security Rules WHILE port is CLOSED (interface: $networkInterface)")
            
            // FIRST: ACCEPT rules for authorized IPs (high priority)
            authorizedIps.forEach { ip ->
                // Add /32 if no CIDR notation (single IP)
                val ipWithCidr = if (ip.contains("/")) ip else "$ip/32"
                commands.add("iptables -I INPUT 1 -i $networkInterface -p tcp -s $ipWithCidr --dport $ADB_PORT -j ACCEPT")
                AdbLogger.logFirewall("ADD_RULE", "Allow $ipWithCidr on $networkInterface:$ADB_PORT")
            }
            
            // THEN: DROP from other interfaces (INPUT)
            commands.add("iptables -A INPUT ! -i $networkInterface -p tcp --dport $ADB_PORT -j DROP")
            
            // CRITICAL: Block FORWARD chain (NAT/VPN bypass prevention)
            commands.add("iptables -I FORWARD 1 -p tcp --dport $ADB_PORT -j DROP")
            
            // CRITICAL: Block PREROUTING in NAT table (port forwarding prevention)
            commands.add("iptables -t nat -I PREROUTING 1 -p tcp --dport $ADB_PORT -j RETURN")
            
            // LAST: General DROP (fallback)
            commands.add("iptables -A INPUT -p tcp --dport $ADB_PORT -j DROP")
            
            // 3. Trigger ADB Service (rules ready, now open the port)
            commands.add("# Start ADB Service (NOW safe to open port)")
            commands.add("setprop service.adb.tcp.port $ADB_PORT")
            commands.add("start adbd")
            
            // 4. A short wait (for ADB to start)
            commands.add("sleep 1")
            
            val result = executeCommands(commands)
            
            // Check if rules are applied correctly
            if (result.success) {
                val verificationResult = verifyFirewallRules(authorizedIps, networkInterface)
                if (!verificationResult.success) {
                    AdbLogger.e("Firewall rules verification failed: ${verificationResult.error}")
                    // Perform rollback
                    rollbackFirewallRules()
                    return@withContext CommandResult(
                        success = false,
                        output = result.output,
                        error = "Firewall rules could not be verified: ${verificationResult.error}",
                        commands = commands
                    )
                }
                AdbLogger.i("Secure ADB started successfully")
            } else {
                AdbLogger.e("Failed to start Secure ADB: ${result.error}")
                // Perform rollback
                rollbackFirewallRules()
            }
            
            result
        } catch (e: Exception) {
            AdbLogger.e("Exception in startSecureAdb", e)
            rollbackFirewallRules()
            CommandResult(
                success = false,
                output = "",
                error = "Error: ${e.message}",
                commands = emptyList()
            )
        }
    }

    /**
     * Stops Secure ADB
     * @return Command output
     */
    suspend fun stopSecureAdb(): CommandResult = withContext(Dispatchers.IO) {
        try {
            AdbLogger.i("Stopping Secure ADB")
            
            val commands = mutableListOf<String>()
            
            // 1. Disable TCP port
            commands.add("# Disable TCP port")
            commands.add("setprop service.adb.tcp.port -1")
            
            // 2. Stop ADB (port closes)
            commands.add("# Stop ADB (port closes)")
            commands.add("stop adbd")
            
            // 3. Remove Firewall (secure while port is closed)
            commands.add("# Remove Firewall Rules (safe while port is closed)")
            
            // INPUT chain cleanup
            commands.add("iptables -S INPUT | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            
            // OUTPUT chain temizliği
            commands.add("iptables -S OUTPUT | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            
            // FORWARD chain temizliği
            commands.add("iptables -S FORWARD | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true")
            
            // NAT table temizliği
            commands.add("iptables -t nat -S PREROUTING | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables -t nat 2>/dev/null || true")
            commands.add("iptables -t nat -S POSTROUTING | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables -t nat 2>/dev/null || true")
            
            // 4. Restart ADB (now USB-only mode)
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
                error = "Error: ${e.message}",
                commands = emptyList()
            )
        }
    }

    /**
     * Executes commands and returns the result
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
     * Returns formatted commands for terminal output
     */
    fun getFormattedCommands(commands: List<String>): String {
        return commands.joinToString("\n") { "$ $it" }
    }
    
    /**
     * Gets current iptables rules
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
     * Verifies firewall rules
     */
    private suspend fun verifyFirewallRules(
        authorizedIps: List<String>,
        networkInterface: String
    ): CommandResult = withContext(Dispatchers.IO) {
        try {
            val currentRules = getCurrentFirewallRules()
            
            // Expected rules
            val expectedRules = mutableListOf<String>()
            expectedRules.add("-A INPUT ! -i $networkInterface -p tcp -m tcp --dport $ADB_PORT -j DROP")
            authorizedIps.forEach { ip ->
                expectedRules.add("-A INPUT -i $networkInterface -p tcp -s $ip -m tcp --dport $ADB_PORT -j ACCEPT")
            }
            expectedRules.add("-A INPUT -p tcp -m tcp --dport $ADB_PORT -j DROP")
            
            // Check the rules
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
                    error = "Missing firewall rules: ${missingRules.joinToString(", ")}",
                    commands = emptyList()
                )
            } else {
                AdbLogger.i("All firewall rules verified successfully")
                CommandResult(
                    success = true,
                    output = "All firewall rules verified",
                    error = "",
                    commands = emptyList()
                )
            }
        } catch (e: Exception) {
            AdbLogger.e("Failed to verify firewall rules", e)
            CommandResult(
                success = false,
                output = "",
                error = "Verification error: ${e.message}",
                commands = emptyList()
            )
        }
    }
    
    /**
     * Rolls back firewall rules (rollback)
     */
    private suspend fun rollbackFirewallRules() = withContext(Dispatchers.IO) {
        try {
            AdbLogger.w("Rolling back firewall rules")
            
            // Remove all ADB rules
            val cleanupCommands = listOf(
                "iptables -S INPUT | grep \"dport $ADB_PORT\" | sed 's/-A/-D/' | xargs -r -L1 iptables 2>/dev/null || true"
            )
            
            executeCommands(cleanupCommands)
            
            // Restore previous rules (if any)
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
 * Command result data class
 */
data class CommandResult(
    val success: Boolean,
    val output: String,
    val error: String,
    val commands: List<String>
)
