/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.transfer

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

data class DiscoveredDevice(
    val name: String,
    val ip: String,
    val port: Int
)

/**
 * Finds phones that have the Receive screen open via UDP broadcast (sent both on
 * the default wildcard socket and bound to each local Wi-Fi/P2P interface) plus
 * optional unicast hints (e.g. Wi-Fi Direct group owner IP or ARP neighbors).
 */
object Discover {
    fun find(timeoutMs: Int, extraHosts: List<String> = emptyList()): List<DiscoveredDevice> {
        val found = LinkedHashMap<String, DiscoveredDevice>()
        val sockets = ArrayList<DatagramSocket>()
        try {
            val wildcard = DatagramSocket().apply {
                broadcast = true
                soTimeout = 250
            }
            sockets.add(wildcard)

            for (localIp in NetHelper.localIps()) {
                try {
                    val s = DatagramSocket(0, InetAddress.getByName(localIp)).apply {
                        broadcast = true
                        soTimeout = 200
                    }
                    sockets.add(s)
                } catch (_: Exception) {}
            }

            val msg = "CRYNDAL_FIND".toByteArray(Charsets.UTF_8)
            val targets = ArrayList<InetAddress>(NetHelper.broadcastAddresses())
            for (h in extraHosts) {
                try {
                    val a = InetAddress.getByName(h)
                    if (a !in targets) targets.add(a)
                } catch (_: Exception) {}
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            var round = 0
            while (System.currentTimeMillis() < deadline) {
                for (sock in sockets) {
                    for (addr in targets) {
                        try {
                            sock.send(DatagramPacket(msg, msg.size, addr, NetHelper.DISCOVERY_PORT))
                        } catch (_: Exception) {}
                    }
                }
                round++
                val nextRound = System.currentTimeMillis() + 700
                while (System.currentTimeMillis() < nextRound && System.currentTimeMillis() < deadline) {
                    for (sock in sockets) {
                        val p = DatagramPacket(ByteArray(512), 512)
                        try {
                            sock.receive(p)
                        } catch (_: Exception) {
                            continue
                        }
                        val text = String(p.data, 0, p.length, Charsets.UTF_8)
                        if (!text.startsWith("CRYNDAL_HERE|")) continue
                        val parts = text.split("|", limit = 3)
                        if (parts.size < 3) continue
                        val port = parts[2].trim().toIntOrNull() ?: continue
                        val ip = p.address?.hostAddress ?: continue
                        found[ip] = DiscoveredDevice(NetHelper.clean(parts[1]), ip, port)
                    }
                    if (found.isNotEmpty() && extraHosts.isNotEmpty()) break
                }
                if (found.isNotEmpty() && extraHosts.isNotEmpty()) break
                if (round > 4) break
            }
        } catch (_: Exception) {
        } finally {
            for (sock in sockets) {
                try { sock.close() } catch (_: Exception) {}
            }
        }
        return ArrayList(found.values)
    }
}
