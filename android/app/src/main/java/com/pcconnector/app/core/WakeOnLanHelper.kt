package com.pcconnector.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Standard Wake-on-LAN (WoL) magic packet sender (UDP ports 9 and 7).
 * Sends 6x 0xFF followed by 16x the target 6-byte MAC address to global and subnet broadcasts.
 */
object WakeOnLanHelper {

    fun normalizeMac(raw: String): String {
        val hex = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
        if (hex.length != 12) return ""
        return hex.chunked(2).joinToString(":")
    }

    suspend fun sendMagicPacket(rawMac: String, targetIpHint: String = ""): Boolean =
        withContext(Dispatchers.IO) {
            val macBytes = parseMacBytes(rawMac) ?: return@withContext false
            val payload = ByteArray(6 + 16 * 6)
            for (i in 0 until 6) payload[i] = 0xFF.toByte()
            for (i in 0 until 16) {
                System.arraycopy(macBytes, 0, payload, 6 + i * 6, 6)
            }

            val targets = linkedSetOf<InetAddress>()
            runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }
            collectSubnetBroadcasts(targets)
            if (targetIpHint.isNotBlank()) {
                val parts = targetIpHint.trim().split(".")
                if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
                    runCatching {
                        targets.add(InetAddress.getByName("${parts[0]}.${parts[1]}.${parts[2]}.255"))
                    }
                }
            }

            var sentAny = false
            val ports = intArrayOf(9, 7)
            runCatching {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    repeat(2) { attempt ->
                        for (addr in targets) {
                            for (port in ports) {
                                runCatching {
                                    socket.send(DatagramPacket(payload, payload.size, addr, port))
                                    sentAny = true
                                }
                            }
                        }
                        if (attempt == 0) {
                            runCatching { Thread.sleep(120L) }
                        }
                    }
                }
            }
            sentAny
        }

    private fun parseMacBytes(raw: String): ByteArray? {
        val hex = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
        if (hex.length != 12) return null
        return ByteArray(6) { idx ->
            hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }
    }

    private fun collectSubnetBroadcasts(targets: MutableSet<InetAddress>) {
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.interfaceAddresses) {
                    val broadcast = addr.broadcast
                    if (broadcast is Inet4Address) {
                        targets.add(broadcast)
                    }
                }
            }
        }
    }
}
