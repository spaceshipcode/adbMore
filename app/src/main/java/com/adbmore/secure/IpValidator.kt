package com.adbmore.secure

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * IpValidator - Advanced IP address validation
 */
object IpValidator {
    
    // Invalid IP addresses
    private val INVALID_IPS = setOf(
        "0.0.0.0",
        "255.255.255.255",
        "127.0.0.1"
    )
    
    /**
     * Validates IPv4 address
     */
    fun isValidIpv4(ip: String): Boolean {
        if (ip.isEmpty() || ip in INVALID_IPS) return false
        
        // Basic format check
        val parts = ip.split(".")
        if (parts.size != 4) return false
        
        // Check each part
        return parts.all { part ->
            try {
                val num = part.toInt()
                num in 0..255 && part == num.toString() // Block leading zeros like "01"
            } catch (e: NumberFormatException) {
                false
            }
        }
    }
    
    /**
     * Validates IPv6 address
     */
    fun isValidIpv6(ip: String): Boolean {
        return try {
            val address = InetAddress.getByName(ip)
            address is Inet6Address
        } catch (e: Exception) {
            false
        }
    }
    
    /**
     * Validates CIDR notation (e.g. 192.168.1.0/24)
     */
    fun isValidCidr(cidr: String): Boolean {
        if (!cidr.contains("/")) return false
        
        val parts = cidr.split("/")
        if (parts.size != 2) return false
        
        val ip = parts[0]
        val prefix = parts[1].toIntOrNull() ?: return false
        
        // IPv4 CIDR
        if (isValidIpv4(ip)) {
            return prefix in 0..32
        }
        
        // IPv6 CIDR
        if (isValidIpv6(ip)) {
            return prefix in 0..128
        }
        
        return false
    }
    
    /**
     * Validates any valid IP format
     */
    fun isValidIp(ip: String): Boolean {
        return isValidIpv4(ip) || isValidIpv6(ip) || isValidCidr(ip)
    }
    
    /**
     * Checks private IP range (RFC 1918)
     */
    fun isPrivateIp(ip: String): Boolean {
        if (!isValidIpv4(ip)) return false
        
        val parts = ip.split(".").map { it.toInt() }
        
        return when {
            // 10.0.0.0/8
            parts[0] == 10 -> true
            // 172.16.0.0/12
            parts[0] == 172 && parts[1] in 16..31 -> true
            // 192.168.0.0/16
            parts[0] == 192 && parts[1] == 168 -> true
            // 127.0.0.0/8 (loopback)
            parts[0] == 127 -> true
            else -> false
        }
    }
    
    /**
     * Checks Tailscale IP range (100.64.0.0/10)
     */
    fun isTailscaleIp(ip: String): Boolean {
        if (!isValidIpv4(ip)) return false
        
        val parts = ip.split(".").map { it.toInt() }
        
        // 100.64.0.0 - 100.127.255.255
        return parts[0] == 100 && parts[1] in 64..127
    }
    
    /**
     * Normalizes IP address (removes leading zeros)
     */
    fun normalizeIp(ip: String): String {
        if (!isValidIpv4(ip)) return ip
        
        return ip.split(".")
            .map { it.toInt().toString() }
            .joinToString(".")
    }
    
    /**
     * Provides detailed information about IP address
     */
    fun getIpInfo(ip: String): IpInfo {
        return IpInfo(
            ip = ip,
            isValid = isValidIp(ip),
            isIpv4 = isValidIpv4(ip),
            isIpv6 = isValidIpv6(ip),
            isCidr = isValidCidr(ip),
            isPrivate = isPrivateIp(ip),
            isTailscale = isTailscaleIp(ip)
        )
    }
    
    data class IpInfo(
        val ip: String,
        val isValid: Boolean,
        val isIpv4: Boolean,
        val isIpv6: Boolean,
        val isCidr: Boolean,
        val isPrivate: Boolean,
        val isTailscale: Boolean
    ) {
        fun getDescription(): String {
            return when {
                !isValid -> "Invalid IP address"
                isTailscale -> "Tailscale VPN IP address"
                isPrivate -> "Private network IP address"
                isCidr -> "CIDR notation"
                isIpv6 -> "IPv6 address"
                isIpv4 -> "IPv4 address"
                else -> "Unknown format"
            }
        }
    }
}
