/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.net.Network
import android.net.Uri
import kotlinx.serialization.Serializable
import java.io.File

enum class ShareItemKind {
    FILE,
    FOLDER,
    APP,
    EXTERNAL
}

@Serializable
data class ShareQueuedItem(
    val id: String,
    val displayName: String,
    val sendFileName: String,
    val path: String,
    val sizeBytes: Long,
    val kind: ShareItemKind,
    val packageName: String? = null,
    val versionName: String? = null,
    val splitPaths: List<String> = emptyList()
) {
    val isSplitApp: Boolean get() = kind == ShareItemKind.APP && splitPaths.isNotEmpty()
}

enum class PeerSource(val label: String) {
    HOTSPOT("Offline Hotspot"),
    WIFI_DIRECT("Wi-Fi Direct"),
    GATEWAY("Host Gateway"),
    NSD("Wi-Fi mDNS"),
    UDP("Wi-Fi Radar"),
    SUBNET("Same Wi-Fi"),
    MANUAL("Direct IP")
}

data class SharePeer(
    val id: String,
    val name: String,
    val ip: String,
    val port: Int,
    val source: PeerSource,
    val ssid: String? = null,
    val passphrase: String? = null,
    val p2pDeviceAddress: String? = null,
    val boundNetwork: Network? = null
) {
    val hasHotspotCredentials: Boolean
        get() = !ssid.isNullOrBlank() && passphrase != null
}

data class HotspotCredentials(
    val ssid: String,
    val passphrase: String,
    val ip: String,
    val port: Int,
    val isP2pGroup: Boolean = false
) {
    fun wifiQrPayload(): String {
        val escSsid = escapeWifiQrField(ssid)
        val escPass = escapeWifiQrField(passphrase)
        return if (passphrase.isEmpty()) {
            "WIFI:T:nopass;S:$escSsid;;"
        } else {
            "WIFI:T:WPA;S:$escSsid;P:$escPass;;"
        }
    }

    private fun escapeWifiQrField(raw: String): String {
        return raw
            .replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(",", "\\,")
            .replace(":", "\\:")
            .replace("\"", "\\\"")
    }
}

data class ReceivedShareFile(
    val name: String,
    val size: Long,
    val file: File? = null,
    val contentUri: Uri? = null,
    val mimeType: String = "*/*",
    val receivedAtMs: Long = System.currentTimeMillis()
)

data class TransferProgress(
    val currentName: String,
    val itemIndex: Int,
    val itemTotal: Int,
    val bytesDone: Long,
    val bytesTotal: Long,
    val speedBytesPerSec: Long,
    val overallBytesDone: Long = bytesDone,
    val overallBytesTotal: Long = bytesTotal,
    val etaSeconds: Long = -1L
) {
    val percent: Int
        get() = when {
            overallBytesTotal > 0L -> ((overallBytesDone * 100L) / overallBytesTotal).toInt().coerceIn(0, 100)
            bytesTotal > 0L -> ((bytesDone * 100L) / bytesTotal).toInt().coerceIn(0, 100)
            else -> 0
        }

    val currentItemPercent: Int
        get() = if (bytesTotal > 0L) ((bytesDone * 100L) / bytesTotal).toInt().coerceIn(0, 100) else 0
}

enum class OfferDecision {
    PENDING,
    ACCEPTED,
    DECLINED,
    CANCELLED
}

data class IncomingTransferOffer(
    val offerId: String,
    val senderName: String,
    val remoteIp: String,
    val itemCount: Int,
    val totalBytes: Long,
    val previewNames: List<String>
)
