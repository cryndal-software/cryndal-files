/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.transfer

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.Locale

object NetHelper {

    const val DISCOVERY_PORT = 45679

    private fun isLanIp(ip: String): Boolean {
        if (ip.startsWith("192.168.") || ip.startsWith("10.")) return true
        if (ip.startsWith("172.")) {
            val second = ip.split(".").getOrNull(1)?.toIntOrNull() ?: return false
            return second in 16..31
        }
        return false
    }

    private fun isWifiOrHotspot(ifName: String): Boolean {
        val n = ifName.lowercase(Locale.US)
        return n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan") ||
            n.startsWith("softap") || n.startsWith("wifi") || n.startsWith("wl") ||
            n.startsWith("bridge") || n.startsWith("tether")
    }

    private fun isTetherOrEth(ifName: String): Boolean {
        val n = ifName.lowercase(Locale.US)
        return n.startsWith("rndis") || n.startsWith("usb") || n.startsWith("ncm") ||
            n.startsWith("eth")
    }

    private fun isCellularOrTunnel(ifName: String): Boolean {
        val n = ifName.lowercase(Locale.US)
        return n.startsWith("ccmni") || n.startsWith("rmnet") || n.startsWith("radio") ||
            n.startsWith("pdp") || n.startsWith("vsnet") || n.startsWith("ppp") ||
            n.startsWith("tun") || n.startsWith("tap") || n.startsWith("clat") ||
            n.startsWith("dummy") || n.startsWith("v4-") || n.startsWith("sit") ||
            n.startsWith("ip6")
    }

    fun localIp(): String? {
        val wifi = wifiIps()
        if (wifi.isNotEmpty()) return wifi[0]
        val p2p = p2pIps()
        if (p2p.isNotEmpty()) return p2p[0]
        val other = tetherIps()
        if (other.isNotEmpty()) return other[0]
        return null
    }

    fun p2pIps(): List<String> = interfaceIps(kind = IfKind.P2P)

    fun wifiIps(): List<String> = interfaceIps(kind = IfKind.WIFI)

    fun tetherIps(): List<String> = interfaceIps(kind = IfKind.TETHER)

    fun localIps(): List<String> {
        val out = ArrayList<String>()
        for (ip in wifiIps()) if (ip !in out) out.add(ip)
        for (ip in p2pIps()) if (ip !in out) out.add(ip)
        for (ip in tetherIps()) if (ip !in out) out.add(ip)
        return out
    }

    private enum class IfKind { WIFI, P2P, TETHER }

    private fun interfaceIps(kind: IfKind): List<String> {
        val out = ArrayList<String>()
        try {
            val ifs = NetworkInterface.getNetworkInterfaces() ?: return out
            while (ifs.hasMoreElements()) {
                val ni = ifs.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val ifName = ni.name ?: ""
                if (isCellularOrTunnel(ifName)) continue
                val n = ifName.lowercase(Locale.US)
                val isP2p = n.startsWith("p2p")
                val matches = when (kind) {
                    IfKind.P2P -> isP2p
                    IfKind.WIFI -> !isP2p && isWifiOrHotspot(ifName)
                    IfKind.TETHER -> !isP2p && isTetherOrEth(ifName)
                }
                if (!matches) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a !is Inet4Address || a.isLoopbackAddress || a.isLinkLocalAddress) continue
                    val ip = a.hostAddress ?: continue
                    if (isLanIp(ip) && ip !in out) out.add(ip)
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun broadcastAddresses(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        try { out.add(InetAddress.getByName("255.255.255.255")) } catch (_: Exception) {}
        try { out.add(InetAddress.getByName("192.168.49.255")) } catch (_: Exception) {}
        try {
            val ifs = NetworkInterface.getNetworkInterfaces()
            while (ifs != null && ifs.hasMoreElements()) {
                val ni = ifs.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                if (isCellularOrTunnel(ni.name ?: "")) continue
                for (ia in ni.interfaceAddresses) {
                    val bcast = ia.broadcast ?: continue
                    if (bcast is Inet4Address && bcast !in out) out.add(bcast)
                }
            }
        } catch (_: Exception) {}
        for (ip in localIps()) {
            val dot = ip.lastIndexOf('.')
            if (dot <= 0) continue
            try {
                val addr = InetAddress.getByName("${ip.substring(0, dot)}.255")
                if (addr !in out) out.add(addr)
            } catch (_: Exception) {}
        }
        return out
    }

    fun readArpIps(): List<String> {
        val out = ArrayList<String>()
        try {
            File("/proc/net/arp").bufferedReader().useLines { lines ->
                lines.drop(1).forEach { line ->
                    val cols = line.trim().split(Regex("\\s+"))
                    if (cols.size >= 4) {
                        val ip = cols[0]
                        val flags = cols[2]
                        val mac = cols[3]
                        if (isLanIp(ip) && flags != "0x0" && mac != "00:00:00:00:00:00" && ip !in out) {
                            out.add(ip)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    /**
     * Opens a TCP socket to [host]:[port], preferring a matching Wi-Fi [Network] or
     * binding to the matching local LAN/P2P interface address so mobile data or VPNs
     * do not hijack local transfers.
     */
    fun openSocket(
        context: Context,
        host: String,
        port: Int,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): Socket {
        val targetPrefix = subnetPrefix(host)
        val wifiNet = findMatchingWifiNetwork(context, targetPrefix)
        val localMatch = localIps().firstOrNull { subnetPrefix(it) == targetPrefix }

        var lastError: Exception? = null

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

        if (localMatch != null) {
            try {
                val s = Socket()
                s.tcpNoDelay = true
                s.soTimeout = readTimeoutMs
                s.bind(InetSocketAddress(InetAddress.getByName(localMatch), 0))
                s.connect(InetSocketAddress(host, port), connectTimeoutMs)
                return s
            } catch (e: Exception) {
                lastError = e
            }
        }

        try {
            val s = Socket()
            s.tcpNoDelay = true
            s.soTimeout = readTimeoutMs
            s.connect(InetSocketAddress(host, port), connectTimeoutMs)
            return s
        } catch (e: Exception) {
            throw lastError ?: e
        }
    }

    private fun subnetPrefix(ip: String?): String? {
        if (ip == null) return null
        val dot = ip.lastIndexOf('.')
        return if (dot > 0) ip.substring(0, dot + 1) else null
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
            if (targetPrefix != null && !targetPrefix.startsWith("192.168.49.")) anyWifi else null
        } catch (_: Throwable) {
            null
        }
    }

    fun deviceName(context: Context): String {
        val p = context.getSharedPreferences("files", Context.MODE_PRIVATE)
        val n = p.getString("device_name", null)
        return if (n.isNullOrBlank()) (Build.MODEL ?: "Phone") else n
    }

    fun setDeviceName(context: Context, name: String) {
        context.getSharedPreferences("files", Context.MODE_PRIVATE)
            .edit()
            .putString("device_name", name)
            .apply()
    }

    fun clean(s: String?): String {
        if (s == null) return "Phone"
        return s.replace('|', ' ').replace('\n', ' ').replace('\r', ' ').trim()
    }
}
