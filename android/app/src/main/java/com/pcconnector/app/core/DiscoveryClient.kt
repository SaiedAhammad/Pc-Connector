package com.pcconnector.app.core

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

data class DiscoveredPc(
    val pcId: String,
    val pcName: String,
    val ip: String,
    val tlsPort: Int,
    val fingerprint: String,
    val requiresPassword: Boolean,
    val allIps: List<String>,
    val macAddress: String = ""
)

class DiscoveryClient(private val context: Context) {

    suspend fun discover(clientId: String, clientName: String, timeoutMs: Int = 2200): List<DiscoveredPc> =
        withContext(Dispatchers.IO) {
            val found = linkedMapOf<String, DiscoveredPc>()
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val multicastLock = wifiManager?.createMulticastLock("pc_connector_discovery")?.apply {
                setReferenceCounted(false)
                try {
                    acquire()
                } catch (_: SecurityException) {
                }
            }

            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 450

                    val reqJson = JSONObject().apply {
                        put("type", "DISCOVER_REQUEST")
                        put("clientId", clientId)
                        put("clientName", clientName)
                        put("version", Protocol.VERSION.toInt())
                    }
                    val reqBytes = reqJson.toString().toByteArray(Charsets.UTF_8)

                    val targets = linkedSetOf<InetAddress>()
                    targets.add(InetAddress.getByName("255.255.255.255"))
                    collectSubnetBroadcasts(targets)

                    // Send 2 gentle bursts so noisy phone hotspot links never drop the discover packet
                    repeat(2) { attempt ->
                        for (target in targets) {
                            try {
                                val packet = DatagramPacket(reqBytes, reqBytes.size, target, Protocol.DISCOVERY_PORT)
                                socket.send(packet)
                            } catch (_: Exception) {
                                // Ignore unreachable interface broadcast errors (e.g. cellular data)
                            }
                        }
                        if (attempt == 0) {
                            runCatching { Thread.sleep(160L) }
                        }
                    }

                    val deadline = System.currentTimeMillis() + timeoutMs
                    val buf = ByteArray(4096)
                    while (System.currentTimeMillis() < deadline) {
                        try {
                            val response = DatagramPacket(buf, buf.size)
                            socket.receive(response)
                            val text = String(response.data, 0, response.length, Charsets.UTF_8)
                            val json = JSONObject(text)
                            if (json.optString("type") == "DISCOVER_RESPONSE") {
                                val pcId = json.optString("pcId")
                                val pcName = json.optString("pcName", "Windows PC")
                                val tlsPort = json.optInt("tlsPort", Protocol.TLS_PORT)
                                val fp = json.optString("fingerprint", "")
                                val requiresPassword = json.optBoolean("requiresPassword", false)
                                val macAddress = WakeOnLanHelper.normalizeMac(json.optString("macAddress", ""))
                                val ipsArray = json.optJSONArray("ips")
                                val allIps = mutableListOf<String>()
                                if (ipsArray != null) {
                                    for (i in 0 until ipsArray.length()) {
                                        allIps.add(ipsArray.optString(i))
                                    }
                                }
                                val senderIp = response.address.hostAddress ?: allIps.firstOrNull().orEmpty()
                                if (pcId.isNotBlank() && senderIp.isNotBlank()) {
                                    found[pcId] = DiscoveredPc(
                                        pcId = pcId,
                                        pcName = pcName,
                                        ip = senderIp,
                                        tlsPort = tlsPort,
                                        fingerprint = Protocol.normalizeFingerprint(fp),
                                        requiresPassword = requiresPassword,
                                        allIps = allIps.ifEmpty { listOf(senderIp) },
                                        macAddress = macAddress
                                    )
                                }
                            }
                        } catch (_: SocketTimeoutException) {
                            // Loop until deadline
                        } catch (_: Exception) {
                            // Ignore malformed UDP packets
                        }
                    }
                }
            } finally {
                try {
                    if (multicastLock?.isHeld == true) {
                        multicastLock.release()
                    }
                } catch (_: Exception) {
                }
            }
            found.values.toList()
        }

    private fun collectSubnetBroadcasts(targets: MutableSet<InetAddress>) {
        try {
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
        } catch (_: Exception) {
        }
    }
}
