/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.viewmodel

import android.app.Application
import android.net.wifi.p2p.WifiP2pDevice
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cryndal.files.data.FileUtils
import com.cryndal.files.share.LocalInterfaceIp
import com.cryndal.files.share.PeerDiscovery
import com.cryndal.files.share.ReceivedShareFile
import com.cryndal.files.share.ShareNetwork
import com.cryndal.files.share.TransferProgress
import com.cryndal.files.share.TransferServer
import com.cryndal.files.share.WifiDirectController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReceiveUiState(
    val deviceName: String = "Android",
    val wifiDirectStatus: String = "",
    val statusText: String = "",
    val localInterfaces: List<LocalInterfaceIp> = emptyList(),
    val noNetwork: Boolean = false,
    val progress: TransferProgress? = null,
    val progressLabel: String = "",
    val receivedFiles: List<ReceivedShareFile> = emptyList(),
    val port: Int = -1,
    val requestPermissionNonce: Int = 0,
    val toastMessage: String? = null
)

class ReceiveViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx get() = getApplication<Application>()
    private val server = TransferServer(ctx)
    private val direct = WifiDirectController(ctx)

    private val _state = MutableStateFlow(
        ReceiveUiState(
            deviceName = ShareNetwork.deviceName(ctx),
            localInterfaces = ShareNetwork.localInterfaces()
        )
    )
    val state: StateFlow<ReceiveUiState> = _state.asStateFlow()

    init {
        direct.listener = object : WifiDirectController.Listener {
            override fun onPeersChanged(peers: List<WifiP2pDevice>) {}

            override fun onGroupConnected(groupOwnerIp: String?, isGroupOwner: Boolean) {
                viewModelScope.launch(Dispatchers.IO) {
                    val p2pIp = ShareNetwork.waitForP2pLocalIp(timeoutMs = 8000L)
                    refreshNetworkInfo()
                    val roleMsg = if (isGroupOwner) {
                        "Wi-Fi Direct phone connected (Group Owner). Ready to receive."
                    } else {
                        "Joined Wi-Fi Direct group. Announcing to sender…"
                    }
                    _state.update { it.copy(statusText = roleMsg, wifiDirectStatus = "Wi-Fi Direct connected") }

                    // If Receive happened to join as Client, announce our exact IP & port to Group Owner (Sender)
                    if (!isGroupOwner && !groupOwnerIp.isNullOrBlank()) {
                        val port = _state.value.port.takeIf { it > 0 } ?: ShareNetwork.TRANSFER_PORT
                        val name = _state.value.deviceName
                        repeat(3) {
                            PeerDiscovery.announceP2pReceiver(ctx, groupOwnerIp, name, port, p2pIp)
                            delay(900)
                        }
                    }
                }
            }

            override fun onStatusChanged(text: String) {
                _state.update { it.copy(wifiDirectStatus = text) }
            }
        }

        server.listener = object : TransferServer.Listener {
            override fun onStatus(message: String) {
                _state.update { it.copy(statusText = message) }
            }

            override fun onProgress(progress: TransferProgress) {
                val speed = if (progress.speedBytesPerSec > 0) "${FileUtils.formatSize(progress.speedBytesPerSec)}/s" else ""
                val pct = if (progress.bytesTotal > 0) "${progress.percent}%" else FileUtils.formatSize(progress.bytesDone)
                _state.update {
                    it.copy(
                        progress = progress,
                        progressLabel = "${progress.currentName}  •  $pct  $speed".trim()
                    )
                }
            }

            override fun onFileSaved(item: ReceivedShareFile) {
                _state.update {
                    it.copy(
                        receivedFiles = listOf(item) + it.receivedFiles,
                        progress = null,
                        progressLabel = "",
                        toastMessage = "Received: ${item.name}"
                    )
                }
            }
        }

        startServer()
        startWifiDirect()
    }

    private fun startServer() {
        try {
            val port = server.start(ShareNetwork.deviceName(ctx), ShareNetwork.TRANSFER_PORT)
            _state.update { it.copy(port = port) }
            refreshNetworkInfo()
        } catch (e: Exception) {
            _state.update { it.copy(statusText = "Could not start receiver: ${e.message}") }
        }
    }

    fun startWifiDirect() {
        if (!direct.isSupported()) {
            _state.update {
                it.copy(wifiDirectStatus = "Wi-Fi Direct unavailable — Same Wi-Fi is still active")
            }
            return
        }
        if (!WifiDirectController.hasPermissions(ctx)) {
            _state.update {
                it.copy(
                    wifiDirectStatus = "Allow nearby Wi-Fi permission to receive via Wi-Fi Direct",
                    requestPermissionNonce = it.requestPermissionNonce + 1
                )
            }
            return
        }
        direct.startReceiverGroup()
    }

    fun refreshNetworkInfo() {
        val ifaces = ShareNetwork.localInterfaces()
        _state.update {
            it.copy(
                localInterfaces = ifaces,
                noNetwork = ifaces.isEmpty(),
                statusText = if (ifaces.isEmpty()) {
                    "No Wi-Fi / Hotspot IP detected yet. Connect Wi-Fi, turn on Hotspot, or use Wi-Fi Direct."
                } else {
                    "Ready to receive files & apps. Keep this screen open."
                }
            )
        }
    }

    fun setDeviceName(name: String) {
        val clean = ShareNetwork.cleanName(name)
        ShareNetwork.setDeviceName(ctx, clean)
        _state.update { it.copy(deviceName = clean) }
        server.stop()
        startServer()
    }

    fun clearToast() {
        _state.update { it.copy(toastMessage = null) }
    }

    fun showToast(msg: String) {
        _state.update { it.copy(toastMessage = msg) }
    }

    override fun onCleared() {
        super.onCleared()
        server.stop()
        direct.close()
    }
}
