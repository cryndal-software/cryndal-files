/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.util.Base64
import kotlinx.coroutines.delay
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.Locale

data class LocalInterfaceIp(
    val ip: String,
    val ifName: String,
    val label: String,
    val priority: Int
)

class ShareLocks(
    private val multicastLock: WifiManager.MulticastLock?,
    private val wifiLock: WifiManager.WifiLock?,
    private val wakeLock: PowerManager.WakeLock?
) {
    fun release() {
        try {
            if (multicastLock?.isHeld == true) multicastLock.release()
        } catch (_: Throwable) {}
        try {
            if (wifiLock?.isHeld == true) wifiLock.release()
        } catch (_: Throwable) {}
        try {
            if (wakeLock?.isHeld == true) wakeLock.release()
        } catch (_: Throwable) {}
    }
}

object ShareNetwork {

    const val TRANSFER_PORT = 8095
    const val P2P_ANNOUNCE_PORT = 8096
    const val BROWSER_PORT = 8098
    const val UDP_DISCOVERY_PORT = 45701
    const val UDP_P2P_ANNOUNCE_PORT = 45702
    const val NSD_SERVICE_TYPE = "_cryndalshare._tcp."

    fun deviceName(context: Context): String {
        val prefs = context.getSharedPreferences("files", Context.MODE_PRIVATE)
        val saved = prefs.getString("device_name", null)
        return if (saved.isNullOrBlank()) cleanName(Build.MODEL ?: "Android") else cleanName(saved)
    }

    fun setDeviceName(context: Context, name: String) {
        context.getSharedPreferences("files", Context.MODE_PRIVATE)
            .edit()
            .putString("device_name", cleanName(name))
            .apply()
    }

    fun cleanName(raw: String?): String {
        if (raw.isNullOrBlank()) return "Android"
        return raw.replace('|', ' ').replace('\n', ' ').replace('\r', ' ').trim().ifEmpty { "Android" }
    }

    fun encodeNameB64(name: String): String {
        return Base64.encodeToString(name.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)
    }

    fun decodeNameB64(encoded: String): String? {
        return try {
            String(Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }

    fun isLanIpv4(ip: String): Boolean {
        if (ip.startsWith("192.168.") || ip.startsWith("10.")) return true
        if (ip.startsWith("172.")) {
            val second = ip.split('.').getOrNull(1)?.toIntOrNull() ?: return false
            return second in 16..31
        }
        return false
    }

    private fun isIgnoredInterface(ifName: String): Boolean {
        val n = ifName.lowercase(Locale.US)
        return n.startsWith("ccmni") || n.startsWith("rmnet") || n.startsWith("radio") ||
            n.startsWith("pdp") || n.startsWith("vsnet") || n.startsWith("ppp") ||
            n.startsWith("tun") || n.startsWith("tap") || n.startsWith("clat") ||
            n.startsWith("dummy") || n.startsWith("v4-") || n.startsWith("sit") ||
            n.startsWith("ip6") || n.startsWith("lo")
    }

    private fun classifyInterface(ifName: String, ip: String): Pair<String, Int>? {
        val n = ifName.lowercase(Locale.US)
        return when {
            n.startsWith("p2p") || ip.startsWith("192.168.49.") -> "Wi-Fi Direct" to 3
            n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap") ||
                n.startsWith("wifi_ap") || n.startsWith("wlan1") || n.startsWith("bridge") ||
                ip.startsWith("192.168.43.") -> "Hotspot" to 1
            n.startsWith("wlan") || n.startsWith("wl") || n.startsWith("wifi") -> "Wi-Fi" to 2
            n.startsWith("rndis") || n.startsWith("usb") || n.startsWith("ncm") ||
                n.startsWith("eth") || n.startsWith("tether") -> "USB / LAN" to 4
            else -> if (isLanIpv4(ip)) "LAN" to 5 else null
        }
    }

    fun localInterfaces(): List<LocalInterfaceIp> {
        val out = ArrayList<LocalInterfaceIp>()
        val seenIps = HashSet<String>()
        try {
            val ifs = NetworkInterface.getNetworkInterfaces() ?: return out
            while (ifs.hasMoreElements()) {
                val ni = ifs.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val ifName = ni.name ?: continue
                if (isIgnoredInterface(ifName)) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr !is Inet4Address || addr.isLoopbackAddress || addr.isLinkLocalAddress) continue
                    val ip = addr.hostAddress ?: continue
                    if (!isLanIpv4(ip) || !seenIps.add(ip)) continue
                    val classified = classifyInterface(ifName, ip) ?: continue
                    out.add(
                        LocalInterfaceIp(
                            ip = ip,
                            ifName = ifName,
                            label = classified.first,
                            priority = classified.second
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }
        return out.sortedBy { it.priority }
    }

    fun localIps(): List<String> = localInterfaces().map { it.ip }

    fun primaryIp(): String? = localInterfaces().firstOrNull()?.ip

    fun p2pLocalIp(): String? = localInterfaces().firstOrNull {
        it.ifName.lowercase(Locale.US).startsWith("p2p") || it.ip.startsWith("192.168.49.")
    }?.ip

    suspend fun waitForP2pLocalIp(timeoutMs: Long = 10_000L): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val ip = p2pLocalIp()
            if (ip != null) return ip
            delay(250)
        }
        return p2pLocalIp()
    }

    fun broadcastAddresses(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        fun addAddr(host: String) {
            try {
                val a = InetAddress.getByName(host)
                if (a !in out) out.add(a)
            } catch (_: Throwable) {}
        }
        addAddr("255.255.255.255")
        addAddr("192.168.49.255")
        addAddr("192.168.43.255")
        try {
            val ifs = NetworkInterface.getNetworkInterfaces()
            while (ifs != null && ifs.hasMoreElements()) {
                val ni = ifs.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                if (isIgnoredInterface(ni.name ?: "")) continue
                for (ia in ni.interfaceAddresses) {
                    val bcast = ia.broadcast ?: continue
                    if (bcast is Inet4Address && bcast !in out) out.add(bcast)
                }
            }
        } catch (_: Throwable) {}
        for (item in localInterfaces()) {
            val dot = item.ip.lastIndexOf('.')
            if (dot > 0) addAddr("${item.ip.substring(0, dot)}.255")
        }
        return out
    }

    fun arpNeighborIps(): List<String> {
        val out = ArrayList<String>()
        try {
            File("/proc/net/arp").bufferedReader().useLines { lines ->
                lines.drop(1).forEach { line ->
                    val cols = line.trim().split(Regex("\\s+"))
                    if (cols.size >= 4) {
                        val ip = cols[0]
                        val flags = cols[2]
                        val mac = cols[3]
                        if (isLanIpv4(ip) && flags != "0x0" && mac != "00:00:00:00:00:00" && ip !in out) {
                            out.add(ip)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    fun subnetPrefix(ip: String?): String? {
        if (ip == null) return null
        val dot = ip.lastIndexOf('.')
        return if (dot > 0) ip.substring(0, dot + 1) else null
    }

    /**
     * Opens a TCP socket cleanly even when VPN, mobile data, hotspot, or Wi-Fi Direct
     * interfaces are active simultaneously.
     */
    fun openSmartSocket(
        context: Context,
        host: String,
        port: Int,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): Socket {
        if (host == "127.0.0.1" || host.equals("localhost", ignoreCase = true)) {
            return Socket().apply {
                tcpNoDelay = true
                soTimeout = readTimeoutMs
                connect(InetSocketAddress("127.0.0.1", port), connectTimeoutMs)
            }
        }

        val targetPrefix = subnetPrefix(host)
        val localMatch = localInterfaces().firstOrNull { subnetPrefix(it.ip) == targetPrefix }?.ip
        val wifiNet = findMatchingWifiNetwork(context, targetPrefix)

        var lastError: Exception? = null

        // 1) If we know the exact local interface on the same /24 subnet (essential for P2P & Hotspot),
        //    bind the client socket directly to that local IP.
        if (localMatch != null) {
            try {
                return Socket().apply {
                    tcpNoDelay = true
                    soTimeout = readTimeoutMs
                    bind(InetSocketAddress(InetAddress.getByName(localMatch), 0))
                    connect(InetSocketAddress(host, port), connectTimeoutMs)
                }
            } catch (e: Exception) {
                lastError = e
            }
        }

        // 2) For standard Wi-Fi LAN, try ConnectivityManager's TRANSPORT_WIFI Network socketFactory
        //    to bypass cellular/VPN routing hijacks.
        if (wifiNet != null) {
            try {
                val s = wifiNet.socketFactory.createSocket()
                s.tcpNoDelay = true
                s.soTimeout = readTimeoutMs
                s.connect(InetSocketAddress(host, port), connectTimeoutMs)
                return s
            } catch (e: Exception) {
                lastError = e
            }
        }

        // 3) Fallback unbound socket
        try {
            return Socket().apply {
                tcpNoDelay = true
                soTimeout = readTimeoutMs
                connect(InetSocketAddress(host, port), connectTimeoutMs)
            }
        } catch (e: Exception) {
            throw lastError ?: e
        }
    }

    @Suppress("DEPRECATION")
    private fun findMatchingWifiNetwork(context: Context, targetPrefix: String?): Network? {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            var anyWifi: Network? = null
            for (net in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
                if (anyWifi == null) anyWifi = net
                if (targetPrefix != null) {
                    val lp = cm.getLinkProperties(net)
                    val matches = lp?.linkAddresses?.any { la ->
                        val addr = la.address
                        addr is Inet4Address && addr.hostAddress?.startsWith(targetPrefix) == true
                    } == true
                    if (matches) return net
                }
            }
            if (targetPrefix != null && !targetPrefix.startsWith("192.168.49.") && !targetPrefix.startsWith("192.168.43.")) {
                anyWifi
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun probeReceiver(
        context: Context,
        ip: String,
        port: Int,
        timeoutMs: Int = 900,
        source: PeerSource = PeerSource.SUBNET
    ): SharePeer? {
        return try {
            openSmartSocket(context, ip, port, timeoutMs, timeoutMs).use { sock ->
                val out = sock.getOutputStream()
                out.write("GET /cryndal/info HTTP/1.1\r\nHost: $ip:$port\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                out.flush()
                val raw = sock.getInputStream().bufferedReader(Charsets.UTF_8).readText()
                val body = raw.substringAfter("\r\n\r\n", "")
                val line = body.lineSequence().firstOrNull()?.trim().orEmpty()
                if (line.startsWith("CRYNDAL2|")) {
                    val parts = line.split("|", limit = 3)
                    val name = cleanName(parts.getOrNull(1))
                    val reportedPort = parts.getOrNull(2)?.toIntOrNull() ?: port
                    SharePeer(
                        id = "$ip:$reportedPort",
                        name = name,
                        ip = ip,
                        port = reportedPort,
                        source = source
                    )
                } else {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    @Suppress("DEPRECATION")
    fun acquireLocks(context: Context, tag: String): ShareLocks {
        val appCtx = context.applicationContext
        val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val mLock = try {
            wm?.createMulticastLock("cryndal_mcast_$tag")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Throwable) {
            null
        }
        val wLock = try {
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wm?.createWifiLock(mode, "cryndal_wifi_$tag")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Throwable) {
            null
        }
        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wake = try {
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CryndalFiles:$tag")?.apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L)
            }
        } catch (_: Throwable) {
            null
        }
        return ShareLocks(mLock, wLock, wake)
    }
}
