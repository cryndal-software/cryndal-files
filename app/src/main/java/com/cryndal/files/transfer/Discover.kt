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

data class DiscoveredDevice(
    val name: String,
    val ip: String,
    val port: Int
)

/** Finds phones that have the Receive screen open via UDP broadcast. */
object Discover {
    fun find(timeoutMs: Int): List<DiscoveredDevice> {
        val found = LinkedHashMap<String, DiscoveredDevice>()
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 300
            }
            val msg = "CRYNDAL_FIND".toByteArray(Charsets.UTF_8)
            val addrs = NetHelper.broadcastAddresses()
            val deadline = System.currentTimeMillis() + timeoutMs
            var round = 0
            while (System.currentTimeMillis() < deadline) {
                for (addr in addrs) {
                    try {
                        socket.send(DatagramPacket(msg, msg.size, addr, NetHelper.DISCOVERY_PORT))
                    } catch (_: Exception) {}
                }
                round++
                val nextRound = System.currentTimeMillis() + 900
                while (System.currentTimeMillis() < nextRound && System.currentTimeMillis() < deadline) {
                    val p = DatagramPacket(ByteArray(512), 512)
                    try {
                        socket.receive(p)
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
                if (round > 3) break
            }
        } catch (_: Exception) {
        } finally {
            try { socket?.close() } catch (_: Exception) {}
        }
        return ArrayList(found.values)
    }
}
