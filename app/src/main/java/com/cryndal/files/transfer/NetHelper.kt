/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.transfer

import android.content.Context
import android.os.Build
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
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

    private fun isWifiLike(ifName: String): Boolean {
        val n = ifName.lowercase(Locale.US)
        return n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan") ||
            n.startsWith("p2p") || n.startsWith("softap") || n.startsWith("wifi")
    }

    private fun isCellular(ifName: String): Boolean {
        val n = ifName.lowercase(Locale.US)
        return n.startsWith("ccmni") || n.startsWith("rmnet") || n.startsWith("radio") ||
            n.startsWith("pdp") || n.startsWith("vsnet") || n.startsWith("ppp") ||
            n.startsWith("tun") || n.startsWith("clat") || n.startsWith("dummy")
    }

    fun localIp(): String? {
        val wifi = wifiIps()
        if (wifi.isNotEmpty()) return wifi[0]
        val p2p = p2pIps()
        if (p2p.isNotEmpty()) return p2p[0]
        return null
    }

    fun p2pIps(): List<String> = interfaceIps(wantP2p = true)

    fun wifiIps(): List<String> = interfaceIps(wantP2p = false)

    fun localIps(): List<String> {
        val out = ArrayList(p2pIps())
        for (ip in wifiIps()) {
            if (ip !in out) out.add(ip)
        }
        return out
    }

    private fun interfaceIps(wantP2p: Boolean): List<String> {
        val out = ArrayList<String>()
        try {
            val ifs = NetworkInterface.getNetworkInterfaces() ?: return out
            while (ifs.hasMoreElements()) {
                val ni = ifs.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val ifName = ni.name ?: ""
                if (isCellular(ifName)) continue
                val n = ifName.lowercase(Locale.US)
                val isP2p = n.startsWith("p2p")
                if (wantP2p != isP2p) continue
                if (!wantP2p && !isWifiLike(ifName)) continue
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
        localIp()?.let { ip ->
            val dot = ip.lastIndexOf('.')
            if (dot > 0) {
                try {
                    val addr = InetAddress.getByName("${ip.substring(0, dot)}.255")
                    if (addr !in out) out.add(addr)
                } catch (_: Exception) {}
            }
        }
        for (other in localIps()) {
            val dot = other.lastIndexOf('.')
            if (dot <= 0) continue
            try {
                val addr = InetAddress.getByName("${other.substring(0, dot)}.255")
                if (addr !in out) out.add(addr)
            } catch (_: Exception) {}
        }
        return out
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
