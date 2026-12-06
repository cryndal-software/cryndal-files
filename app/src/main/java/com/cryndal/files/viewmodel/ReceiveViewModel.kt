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
import com.cryndal.files.transfer.NetHelper
import com.cryndal.files.transfer.ReceiveServer
import com.cryndal.files.transfer.ReceivedItem
import com.cryndal.files.transfer.WifiDirectManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReceiveUiState(
    val deviceName: String = "Phone",
    val wifiDirectState: String = "",
    val statusText: String = "",
    val noWifi: Boolean = false,
    val progressText: String = "",
    val receivedFiles: List<ReceivedItem> = emptyList(),
    val port: Int = -1,
    val requestPermissionNonce: Int = 0,
    val toastMessage: String? = null
)

class ReceiveViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        const val PORT_BASE = 8090
    }

    private val ctx get() = getApplication<Application>()
    private val server = ReceiveServer(ctx)
    private val direct = WifiDirectManager(ctx)

    private val _state = MutableStateFlow(
        ReceiveUiState(deviceName = NetHelper.deviceName(ctx))
    )
    val state: StateFlow<ReceiveUiState> = _state.asStateFlow()

    init {
        direct.listener = object : WifiDirectManager.Listener {
            override fun onPeers(peers: List<WifiP2pDevice>) {}

            override fun onConnected(groupOwnerIp: String?, isGroupOwner: Boolean) {
                val connected = if (isGroupOwner) {
                    "A phone connected (owner). Waiting for files…"
                } else {
                    "Connected as guest. Waiting for files…"
                }
                _state.update {
                    it.copy(
                        statusText = "$connected\n${ipPortLine(NetHelper.localIp(), it.port)}",
                        noWifi = false
                    )
                }
                viewModelScope.launch {
                    delay(1500)
                    val cur = _state.value
                    if (cur.port > 0) {
                        _state.update {
                            it.copy(
                                statusText = "$connected\n${ipPortLine(NetHelper.localIp(), cur.port)}",
                                noWifi = false
                            )
                        }
                    }
                }
            }

            override fun onState(text: String) {
                _state.update { it.copy(wifiDirectState = text) }
            }
        }

        server.listener = object : ReceiveServer.Listener {
            override fun onStatus(line: String) {
                updateWaiting(overridePrefix = line)
            }

            override fun onProgress(name: String, done: Long, total: Long) {
                val line = if (total > 0) {
                    val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                    "$name  $pct%  (${FileUtils.formatSize(done)} / ${FileUtils.formatSize(total)})"
                } else {
                    "$name  (${FileUtils.formatSize(done)})"
                }
                _state.update { it.copy(progressText = line) }
            }

            override fun onSaved(item: ReceivedItem) {
                _state.update {
                    it.copy(
                        receivedFiles = listOf(item) + it.receivedFiles,
                        progressText = "",
                        toastMessage = "Saved: ${item.name}"
                    )
                }
            }
        }

        startServer()
        startDirect()
    }

    private fun startServer() {
        try {
            val port = server.start(NetHelper.deviceName(ctx), PORT_BASE)
            _state.update { it.copy(port = port) }
            updateWaiting(portOverride = port)
        } catch (e: Exception) {
            _state.update { it.copy(statusText = "Could not start receiving: ${e.message}") }
        }
    }

    fun startDirect() {
        if (!direct.isSupported()) {
            _state.update {
                it.copy(wifiDirectState = "Wi-Fi Direct not available - use the Wi-Fi tab on the other phone")
            }
            return
        }
        if (!WifiDirectManager.hasPermissions(ctx)) {
            _state.update {
                it.copy(
                    wifiDirectState = "Allow nearby devices to be found",
                    requestPermissionNonce = it.requestPermissionNonce + 1
                )
            }
            return
        }
        direct.start()
        direct.createGroup()
        _state.update { it.copy(wifiDirectState = "Wi-Fi Direct ready") }
    }

    fun updateWaiting(overridePrefix: String? = null, portOverride: Int? = null) {
        val port = portOverride ?: _state.value.port
        if (port <= 0) return
        val ip = NetHelper.localIp()
        if (ip == null) {
            _state.update {
                it.copy(
                    noWifi = overridePrefix == null,
                    statusText = if (overridePrefix != null) {
                        overridePrefix
                    } else {
                        "No Wi-Fi. Turn on Wi-Fi or hotspot, or connect via Wi-Fi Direct. Tap here for network settings."
                    }
                )
            }
            return
        }
        val line = "Waiting for files…  Keep this screen open.\n${ipPortLine(ip, port)}"
        _state.update {
            it.copy(
                noWifi = false,
                statusText = if (overridePrefix != null) "$overridePrefix\n$line" else line
            )
        }
    }

    private fun ipPortLine(ip: String?, port: Int): String {
        val ips = NetHelper.localIps()
        val ipPart = if (ips.isEmpty()) ip ?: "" else ips.joinToString("  /  ")
        return "Name: ${NetHelper.deviceName(ctx)}\nIP: $ipPart   port $port"
    }

    fun setDeviceName(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        NetHelper.setDeviceName(ctx, clean)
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
