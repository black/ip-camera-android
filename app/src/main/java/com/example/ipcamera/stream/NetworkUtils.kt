package com.example.ipcamera.stream

import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {
    /**
     * Returns the phone's local IPv4 addresses (Wi‑Fi, hotspot, Ethernet), best candidates first.
     */
    fun localIpv4Addresses(): List<String> {
        val result = mutableListOf<Pair<Int, String>>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (nif in interfaces) {
                if (!nif.isUp || nif.isLoopback) continue
                val name = nif.name.lowercase()
                // Prefer Wi‑Fi / hotspot / Ethernet; deprioritise mobile data.
                val priority = when {
                    name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan") -> 0
                    name.startsWith("eth") -> 1
                    name.startsWith("rmnet") || name.startsWith("ccmni") -> 3
                    else -> 2
                }
                for (addr in nif.inetAddresses) {
                    // Skip loopback and 192.0.0.x (mobile-data CLAT address, not reachable on the LAN).
                    if (addr is Inet4Address && !addr.isLoopbackAddress &&
                        addr.hostAddress?.startsWith("192.0.0.") != true
                    ) {
                        addr.hostAddress?.let { result += priority to it }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result.sortedBy { it.first }.map { it.second }.distinct()
    }
}
