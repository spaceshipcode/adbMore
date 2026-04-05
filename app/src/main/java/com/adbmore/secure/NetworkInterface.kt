package com.adbmore.secure

/**
 * NetworkInterface - Network interface bilgilerini tutan data class
 */
data class NetworkInterface(
    val name: String,           // Interface name (e.g. tun0, wlan0)
    val displayName: String,    // Display name (e.g. Tailscale, Wi-Fi)
    val ipAddress: String?,     // IP address (varsa)
    val isUp: Boolean           // Aktif mi?
) {
    companion object {
        /**
         * Guesses interface type
         */
        fun getInterfaceType(name: String): String {
            return when {
                name.startsWith("tun") || name.startsWith("tailscale") -> "VPN"
                name.startsWith("wlan") || name.startsWith("wifi") -> "Wi-Fi"
                name.startsWith("rmnet") || name.startsWith("ccmni") || 
                name.startsWith("pdp_ip") || name.startsWith("v4-rmnet") -> "Mobile Data"
                name.startsWith("eth") -> "Ethernet"
                name.startsWith("lo") -> "Loopback"
                name.startsWith("dummy") -> "Dummy"
                else -> "Unknown"
            }
        }
        
        /**
         * Creates display name
         */
        fun createDisplayName(name: String, type: String, ipAddress: String?): String {
            val ip = if (ipAddress != null && ipAddress.isNotEmpty()) {
                " - $ipAddress"
            } else {
                ""
            }
            return "$type ($name)$ip"
        }
    }
}
