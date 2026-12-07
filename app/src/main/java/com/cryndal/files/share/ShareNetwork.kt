/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.content.Context
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.util.Base64
import kotlinx.coroutines.delay
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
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
    const val SOCKET_BUFFER_BYTES = 512 * 1024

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

    fun isWifiEnabled(context: Context): Boolean {
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.isWifiEnabled == true
        } catch (_: Throwable) {
            true
        }
    }

    fun isLocationEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33) return true
        return try {
            val lm = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                ?: return true
            if (Build.VERSION.SDK_INT >= 28) {
                lm.isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (_: Throwable) {
            true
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
        return n.startsWith("ccmni") || n.startsWith("rmnet") || n.startsWith("r_rmnet") ||
            n.startsWith("seth") || n.startsWith("epdg") || n.startsWith("ipsec") ||
            n.startsWith("xfrm") || n.startsWith("vti") || n.startsWith("radio") ||
            n.startsWith("pdp") || n.startsWith("vsnet") || n.startsWith("ppp") ||
            n.startsWith("tun") || n.startsWith("tap") || n.startsWith("clat") ||
            n.startsWith("dummy") || n.startsWith("v4-") || n.startsWith("sit") ||
            n.startsWith("ip6") || n == "lo" || n.startsWith("lo:") ||
            n.startsWith("bt-pan") || n.startsWith("arcbr") || n.startsWith("docker") ||
            n.startsWith("virbr") || n.startsWith("ifb") || n.startsWith("ims")
    }

    @Suppress("DEPRECATION")
    private fun wifiStaEndpoints(context: Context?): Pair<Set<String>, Set<String>> {
        if (context == null) return emptySet<String>() to emptySet()
        val ips = HashSet<String>()
        val ifNames = HashSet<String>()
        try {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return ips to ifNames
            for (net in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
                val lp = cm.getLinkProperties(net) ?: continue
                lp.interfaceName?.let { ifNames.add(it.lowercase(Locale.US)) }
                for (la in lp.linkAddresses) {
                    val addr = la.address
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        addr.hostAddress?.let { if (isLanIpv4(it)) ips.add(it) }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return ips to ifNames
    }

    private fun classifyInterface(
        ifName: String,
        ip: String,
        wifiStaIps: Set<String>,
        wifiStaIfNames: Set<String>
    ): Pair<String, Int>? {
        val n = ifName.lowercase(Locale.US)
        val isSta = ip in wifiStaIps || n in wifiStaIfNames
        return when {
            n.startsWith("p2p") || ip.startsWith("192.168.49.") -> "Wi-Fi Direct" to 9
            n.startsWith("ap") || n.contains("softap") || n.startsWith("swlan") ||
                n.startsWith("sap") || n.startsWith("wifi_ap") -> "Hotspot" to 1
            !isSta && (n.startsWith("bridge") || n.startsWith("wlan") || n.startsWith("wl")) &&
                (ip.endsWith(".1") || ip.startsWith("192.168.43.")) -> "Hotspot" to 1
            isSta -> {
                val prio = if (n == "wlan0") 2 else 3
                "Wi-Fi" to prio
            }
            n.startsWith("wlan") || n.startsWith("wl") || n.startsWith("wifi") -> "Wi-Fi" to 3
            n.startsWith("rndis") || n.startsWith("usb") || n.startsWith("ncm") ||
                n.startsWith("eth") || n.startsWith("tether") -> "USB / LAN" to 4
            else -> if (isLanIpv4(ip)) "LAN" to 5 else null
        }
    }

    fun localInterfaces(context: Context? = null): List<LocalInterfaceIp> {
        val (wifiStaIps, wifiStaIfNames) = wifiStaEndpoints(context)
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
                    val classified = classifyInterface(ifName, ip, wifiStaIps, wifiStaIfNames) ?: continue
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

    fun nonP2pInterfaces(context: Context? = null): List<LocalInterfaceIp> {
        return localInterfaces(context).filter { it.priority < 9 }
    }

    fun localIps(context: Context? = null): List<String> = localInterfaces(context).map { it.ip }

    fun primaryIp(context: Context? = null): String? {
        val all = localInterfaces(context)
        return all.firstOrNull { it.priority < 9 }?.ip ?: all.firstOrNull()?.ip
    }

    fun findHotspotIp(context: Context, baselineIps: Set<String> = emptySet()): String? {
        val current = nonP2pInterfaces(context)
        val newIface = current.firstOrNull { it.ip !in baselineIps && it.priority <= 3 }
        if (newIface != null) return newIface.ip
        return current.firstOrNull { it.priority == 1 }?.ip
            ?: current.firstOrNull { it.ip.endsWith(".1") }?.ip
            ?: current.firstOrNull()?.ip
    }

    fun p2pLocalIp(): String? = localInterfaces().firstOrNull {
        it.ifName.lowercase(Locale.US).startsWith("p2p") || it.ip.startsWith("192.168.49.")
    }?.ip

    suspend fun waitForP2pLocalIp(timeoutMs: Long = 8_000L): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val ip = p2pLocalIp()
            if (ip != null) return ip
            delay(180)
        }
        return p2pLocalIp()
    }

    @Suppress("DEPRECATION")
    fun findWifiGatewayIps(context: Context): List<String> {
        val out = LinkedHashSet<String>()
        try {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) {
                for (net in cm.allNetworks) {
                    val caps = cm.getNetworkCapabilities(net) ?: continue
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                        !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    ) continue
                    val lp = cm.getLinkProperties(net) ?: continue
                    for (route in lp.routes) {
                        val gw = route.gateway
                        if (gw is Inet4Address && !gw.isAnyLocalAddress && !gw.isLoopbackAddress) {
                            gw.hostAddress?.let { if (isLanIpv4(it)) out.add(it) }
                        }
                    }
                    for (la in lp.linkAddresses) {
                        val addr = la.address
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            subnetPrefix(addr.hostAddress)?.let { pfx ->
                                val gwCandidate = "${pfx}1"
                                if (gwCandidate != addr.hostAddress) out.add(gwCandidate)
                            }
                        }
                    }
                }
            }
        } catch (_: Throwable) {}

        try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val gwInt = wm?.dhcpInfo?.gateway ?: 0
            if (gwInt != 0) {
                val gwIp = intToIpLittleEndian(gwInt)
                if (isLanIpv4(gwIp)) out.add(gwIp)
            }
        } catch (_: Throwable) {}

        return out.toList()
    }

    private fun intToIpLittleEndian(ipInt: Int): String {
        return "${ipInt and 0xFF}.${(ipInt ushr 8) and 0xFF}.${(ipInt ushr 16) and 0xFF}.${(ipInt ushr 24) and 0xFF}"
    }

    @Suppress("DEPRECATION")
    fun allWifiNetworks(context: Context): List<Network> {
        return try {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return emptyList()
            cm.allNetworks.filter { net ->
                val caps = cm.getNetworkCapabilities(net) ?: return@filter false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun broadcastAddresses(context: Context? = null): List<InetAddress> {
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
        for (item in localInterfaces(context)) {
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

    fun configureFastSocket(sock: Socket, readTimeoutMs: Int) {
        try { sock.tcpNoDelay = true } catch (_: Throwable) {}
        try { sock.soTimeout = readTimeoutMs } catch (_: Throwable) {}
        try { sock.sendBufferSize = SOCKET_BUFFER_BYTES } catch (_: Throwable) {}
        try { sock.receiveBufferSize = SOCKET_BUFFER_BYTES } catch (_: Throwable) {}
    }

    /**
     * Opens a high-speed TCP socket bound cleanly to the exact Wi-Fi / P2P / Hotspot network,
     * bypassing Mobile Data or VPN routing blackholes on Android 10+.
     */
    fun openSmartSocket(
        context: Context,
        host: String,
        port: Int,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        preferredNetwork: Network? = null
    ): Socket {
        if (host == "127.0.0.1" || host.equals("localhost", ignoreCase = true)) {
            return Socket().apply {
                configureFastSocket(this, readTimeoutMs)
                connect(InetSocketAddress("127.0.0.1", port), connectTimeoutMs)
            }
        }

        val targetPrefix = subnetPrefix(host)
        val localMatch = localInterfaces(context).firstOrNull { subnetPrefix(it.ip) == targetPrefix }?.ip
        val wifiNet = preferredNetwork ?: findMatchingWifiNetwork(context, targetPrefix)
        val isP2pTarget = host.startsWith("192.168.49.")

        var lastError: Exception? = null

        fun tryNetworkSocket(net: Network, timeout: Int): Socket? {
            return try {
                val s = net.socketFactory.createSocket()
                configureFastSocket(s, readTimeoutMs)
                s.connect(InetSocketAddress(host, port), timeout)
                s
            } catch (e: Exception) {
                lastError = e
                null
            }
        }

        fun tryBoundSocket(localIp: String, timeout: Int): Socket? {
            return try {
                Socket().apply {
                    configureFastSocket(this, readTimeoutMs)
                    bind(InetSocketAddress(InetAddress.getByName(localIp), 0))
                    connect(InetSocketAddress(host, port), timeout)
                }
            } catch (e: Exception) {
                lastError = e
                null
            }
        }

        val quickTimeout = connectTimeoutMs.coerceAtMost(3000)

        if (preferredNetwork != null) {
            tryNetworkSocket(preferredNetwork, quickTimeout)?.let { return it }
        }

        if (isP2pTarget) {
            if (localMatch != null) {
                tryBoundSocket(localMatch, quickTimeout)?.let { return it }
            }
            if (wifiNet != null && wifiNet != preferredNetwork) {
                tryNetworkSocket(wifiNet, quickTimeout)?.let { return it }
            }
        } else {
            if (wifiNet != null && wifiNet != preferredNetwork) {
                tryNetworkSocket(wifiNet, quickTimeout)?.let { return it }
            }
            if (localMatch != null) {
                tryBoundSocket(localMatch, quickTimeout)?.let { return it }
            }
        }

        try {
            return Socket().apply {
                configureFastSocket(this, readTimeoutMs)
                connect(InetSocketAddress(host, port), connectTimeoutMs)
            }
        } catch (e: Exception) {
            throw lastError ?: e
        }
    }

    @Suppress("DEPRECATION")
    private fun findMatchingWifiNetwork(context: Context, targetPrefix: String?): Network? {
        return try {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            var anyWifi: Network? = null
            for (net in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ) continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && anyWifi == null) {
                    anyWifi = net
                }
                if (targetPrefix != null) {
                    val lp = cm.getLinkProperties(net)
                    val addrMatch = lp?.linkAddresses?.any { la ->
                        val addr = la.address
                        addr is Inet4Address && addr.hostAddress?.startsWith(targetPrefix) == true
                    } == true
                    if (addrMatch) return net
                }
            }
            if (targetPrefix != null && !targetPrefix.startsWith("192.168.49.")) {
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
        timeoutMs: Int = 1100,
        source: PeerSource = PeerSource.SUBNET,
        preferredNetwork: Network? = null
    ): SharePeer? {
        return try {
            openSmartSocket(context, ip, port, timeoutMs, timeoutMs, preferredNetwork).use { sock ->
                val out = sock.getOutputStream()
                out.write("GET /cryndal/info HTTP/1.1\r\nHost: $ip:$port\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                out.flush()
                val raw = readHttpBody(BufferedInputStream(sock.getInputStream(), 4096)) ?: return null
                val line = raw.lineSequence().firstOrNull()?.trim().orEmpty()
                if (line.startsWith("CRYNDAL3|") || line.startsWith("CRYNDAL2|")) {
                    val parts = line.split("|")
                    val name = cleanName(parts.getOrNull(1))
                    val reportedPort = parts.getOrNull(2)?.toIntOrNull() ?: port
                    val ssid = parts.getOrNull(3)?.let { decodeNameB64(it) }?.takeIf { it.isNotBlank() }
                    val pass = parts.getOrNull(4)?.let { decodeNameB64(it) }
                    SharePeer(
                        id = "$ip:$reportedPort",
                        name = name,
                        ip = ip,
                        port = reportedPort,
                        source = source,
                        ssid = ssid,
                        passphrase = pass,
                        boundNetwork = preferredNetwork
                    )
                } else {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun readHttpBody(input: BufferedInputStream): String? {
        fun readLine(): String? {
            val bo = ByteArrayOutputStream()
            while (true) {
                val c = input.read()
                if (c == -1) return if (bo.size() == 0) null else bo.toString("UTF-8")
                if (c == '\n'.code) break
                if (c != '\r'.code) bo.write(c)
                if (bo.size() > 4096) break
            }
            return bo.toString("UTF-8")
        }

        val status = readLine() ?: return null
        if (!status.contains("200")) return null
        var contentLength = -1
        while (true) {
            val line = readLine() ?: break
            if (line.isEmpty()) break
            if (line.lowercase(Locale.US).startsWith("content-length:")) {
                contentLength = line.substring(15).trim().toIntOrNull() ?: -1
            }
        }
        val bo = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        var left = if (contentLength >= 0) contentLength else 4096
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size, left))
            if (n <= 0) break
            bo.write(buf, 0, n)
            left -= n
        }
        return bo.toString("UTF-8")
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
