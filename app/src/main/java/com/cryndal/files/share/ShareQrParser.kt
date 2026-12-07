/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.net.Uri

sealed class ParsedShareQr {
    data class WifiHotspot(
        val ssid: String,
        val passphrase: String,
        val portHint: Int = ShareNetwork.TRANSFER_PORT
    ) : ParsedShareQr()

    data class DirectIp(
        val name: String,
        val ip: String,
        val port: Int,
        val fromBrowserPort: Boolean = false
    ) : ParsedShareQr()

    data class Unknown(val raw: String) : ParsedShareQr()
}

object ShareQrParser {

    fun buildDirectQrPayload(name: String, ip: String, port: Int): String {
        val clean = ShareNetwork.cleanName(name).replace("|", " ")
        return "CRYNDAL3|$clean|$ip|$port"
    }

    fun parse(rawInput: String): ParsedShareQr {
        val raw = rawInput.trim()
        if (raw.isEmpty()) return ParsedShareQr.Unknown(rawInput)

        // 1. Standard Wi-Fi QR: WIFI:T:WPA;S:AndroidShare_1234;P:abcd1234;;
        if (raw.startsWith("WIFI:", ignoreCase = true)) {
            val fields = splitWifiFields(raw.substring(5))
            val ssid = fields["S"]?.takeIf { it.isNotEmpty() }
            if (ssid != null) {
                val pass = fields["P"].orEmpty()
                val port = fields["C"]?.toIntOrNull()?.takeIf { it in 1..65535 }
                    ?: ShareNetwork.TRANSFER_PORT
                return ParsedShareQr.WifiHotspot(ssid = ssid, passphrase = pass, portHint = port)
            }
        }

        // 2. Cryndal direct QR: CRYNDAL3|<name>|<ip>|<port>
        if (raw.startsWith("CRYNDAL3|", ignoreCase = true) || raw.startsWith("CRYNDAL|", ignoreCase = true)) {
            val parts = raw.split("|")
            val name = ShareNetwork.cleanName(parts.getOrNull(1))
            val ip = parts.getOrNull(2)?.trim().orEmpty()
            val port = parts.getOrNull(3)?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }
                ?: ShareNetwork.TRANSFER_PORT
            if (ShareNetwork.isLanIpv4(ip)) {
                return ParsedShareQr.DirectIp(name = name, ip = ip, port = port)
            }
        }

        // 3. Browser Share QR / URL: http://192.168.43.1:8096
        if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            try {
                val uri = Uri.parse(raw)
                val host = uri.host?.trim().orEmpty()
                if (ShareNetwork.isLanIpv4(host)) {
                    val urlPort = uri.port.takeIf { it in 1..65535 } ?: ShareNetwork.BROWSER_PORT
                    return ParsedShareQr.DirectIp(
                        name = host,
                        ip = host,
                        port = ShareNetwork.TRANSFER_PORT,
                        fromBrowserPort = urlPort == ShareNetwork.BROWSER_PORT
                    )
                }
            } catch (_: Throwable) {}
        }

        // 4. Plain IP[:port]
        val hostPort = raw.split(":")
        val plainIp = hostPort.getOrNull(0)?.trim().orEmpty()
        if (ShareNetwork.isLanIpv4(plainIp)) {
            val port = hostPort.getOrNull(1)?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }
                ?: ShareNetwork.TRANSFER_PORT
            return ParsedShareQr.DirectIp(name = plainIp, ip = plainIp, port = port)
        }

        return ParsedShareQr.Unknown(raw)
    }

    private fun splitWifiFields(body: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        var i = 0
        val n = body.length
        while (i < n) {
            if (body[i] == ';') {
                i++
                continue
            }
            val keyStart = i
            while (i < n && body[i] != ':' && body[i] != ';') i++
            if (i >= n || body[i] != ':') {
                while (i < n && body[i] != ';') i++
                continue
            }
            val key = body.substring(keyStart, i).uppercase()
            i++ // skip ':'
            val valSb = StringBuilder()
            while (i < n) {
                val ch = body[i]
                if (ch == '\\' && i + 1 < n) {
                    val next = body[i + 1]
                    if (next == '\\' || next == ';' || next == ',' || next == ':' || next == '"') {
                        valSb.append(next)
                        i += 2
                        continue
                    }
                }
                if (ch == ';') {
                    i++
                    break
                }
                valSb.append(ch)
                i++
            }
            map[key] = valSb.toString()
        }
        return map
    }
}
