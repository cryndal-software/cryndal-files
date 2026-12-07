/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.wifi.p2p.WifiP2pDevice
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cryndal.files.data.FileUtils
import com.cryndal.files.share.HotspotCredentials
import com.cryndal.files.share.HotspotLinkManager
import com.cryndal.files.share.IncomingTransferOffer
import com.cryndal.files.share.LocalInterfaceIp
import com.cryndal.files.share.PeerDiscovery
import com.cryndal.files.share.QrCode
import com.cryndal.files.share.ReceivedShareFile
import com.cryndal.files.share.ShareNetwork
import com.cryndal.files.share.ShareQrParser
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
    val autoAccept: Boolean = false,
    val hotspotActive: Boolean = false,
    val hotspotBusy: Boolean = false,
    val hotspotCreds: HotspotCredentials? = null,
    val wifiQrBitmap: Bitmap? = null,
    val fallbackDirectQrBitmap: Bitmap? = null,
    val hotspotHint: String? = null,
    val needsLocationToggle: Boolean = false,
    val pendingOffer: IncomingTransferOffer? = null,
    val progress: TransferProgress? = null,
    val progressLabel: String = "",
    val receivedFiles: List<ReceivedShareFile> = emptyList(),
    val port: Int = ShareNetwork.TRANSFER_PORT,
    val requestPermissionNonce: Int = 0,
    val toastMessage: String? = null
)

class ReceiveViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx get() = getApplication<Application>()
    private val server = TransferServer(ctx)
    private val direct = WifiDirectController(ctx)
    private val hotspotLink = HotspotLinkManager(ctx)
    private var wifiWatcher: AutoCloseable? = null

    private val _state = MutableStateFlow(
        ReceiveUiState(
            deviceName = ShareNetwork.deviceName(ctx),
            localInterfaces = ShareNetwork.localInterfaces(ctx),
            needsLocationToggle = !ShareNetwork.isLocationEnabled(ctx)
        )
    )
    val state: StateFlow<ReceiveUiState> = _state.asStateFlow()

    init {
        direct.listener = object : WifiDirectController.Listener {
            override fun onPeersChanged(peers: List<WifiP2pDevice>) {}

            override fun onGroupCredentialsReady(credentials: HotspotCredentials) {
                viewModelScope.launch(Dispatchers.IO) {
                    if (_state.value.hotspotCreds == null) {
                        applyHotspotCredentials(credentials)
                    }
                    refreshNetworkInfo()
                }
            }

            override fun onGroupConnected(groupOwnerIp: String?, isGroupOwner: Boolean) {
                viewModelScope.launch(Dispatchers.IO) {
                    val p2pIp = ShareNetwork.waitForP2pLocalIp(timeoutMs = 7000L)
                    refreshNetworkInfo()
                    val roleMsg = if (isGroupOwner) {
                        "Peer connected directly. Ready to receive."
                    } else {
                        "Linked to sender group. Announcing receiver…"
                    }
                    _state.update { it.copy(statusText = roleMsg, wifiDirectStatus = "Direct Link Active") }

                    if (!isGroupOwner && !groupOwnerIp.isNullOrBlank()) {
                        val port = _state.value.port.takeIf { it > 0 } ?: ShareNetwork.TRANSFER_PORT
                        val name = _state.value.deviceName
                        repeat(10) {
                            PeerDiscovery.announceP2pReceiver(ctx, groupOwnerIp, name, port, p2pIp)
                            delay(800)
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

            override fun onIncomingOffer(offer: IncomingTransferOffer) {
                _state.update { it.copy(pendingOffer = offer) }
            }

            override fun onOfferCancelled(offerId: String) {
                _state.update { st ->
                    if (st.pendingOffer?.offerId == offerId) {
                        st.copy(pendingOffer = null, toastMessage = "Sender cancelled the request")
                    } else st
                }
            }

            override fun onProgress(progress: TransferProgress) {
                val speed = if (progress.speedBytesPerSec > 0) "${FileUtils.formatSize(progress.speedBytesPerSec)}/s" else ""
                val pct = "${progress.percent}%"
                _state.update {
                    it.copy(
                        progress = progress,
                        progressLabel = "${progress.currentName} • $pct $speed".trim()
                    )
                }
            }

            override fun onFileSaved(item: ReceivedShareFile) {
                _state.update {
                    it.copy(
                        receivedFiles = listOf(item) + it.receivedFiles,
                        progress = null,
                        progressLabel = "",
                        toastMessage = "Saved: ${item.name}"
                    )
                }
            }
        }

        wifiWatcher = HotspotLinkManager.observeWifiChanges(ctx) {
            refreshNetworkInfo()
        }

        startServer()
        startDiscoveryAndHotspot()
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

    fun startDiscoveryAndHotspot() {
        _state.update { it.copy(needsLocationToggle = !ShareNetwork.isLocationEnabled(ctx)) }
        if (!WifiDirectController.hasPermissions(ctx)) {
            _state.update {
                it.copy(
                    wifiDirectStatus = "Allow Nearby Wi-Fi permission to activate Offline Hotspot & Radar",
                    requestPermissionNonce = it.requestPermissionNonce + 1
                )
            }
            return
        }

        val port = _state.value.port.takeIf { it > 0 } ?: ShareNetwork.TRANSFER_PORT
        val devName = _state.value.deviceName

        // Publish Cryndal P2P service immediately so Senders see our real name right away,
        // then update TXT with SoftAP credentials once LocalOnlyHotspot starts.
        direct.registerReceiverService(devName, port)

        // Try LocalOnlyHotspot (API 26+) first for instant SHAREit-style AP
        if (hotspotLink.isHotspotSupported()) {
            startOfflineHotspotInternal(devName, port, fallbackToP2pGroup = true)
        } else {
            direct.startReceiverGroup(devName, port)
        }
    }

    fun toggleOfflineHotspot() {
        if (_state.value.hotspotBusy) return
        if (_state.value.hotspotActive) {
            hotspotLink.stopOfflineHotspot()
            server.setHotspotCredentials(null)
            _state.update {
                it.copy(
                    hotspotActive = false,
                    hotspotCreds = null,
                    wifiQrBitmap = null,
                    hotspotHint = "Offline Hotspot turned off"
                )
            }
            refreshNetworkInfo()
        } else {
            if (!WifiDirectController.hasPermissions(ctx)) {
                _state.update { it.copy(requestPermissionNonce = it.requestPermissionNonce + 1) }
                return
            }
            val port = _state.value.port.takeIf { it > 0 } ?: ShareNetwork.TRANSFER_PORT
            startOfflineHotspotInternal(_state.value.deviceName, port, fallbackToP2pGroup = true)
        }
    }

    private fun startOfflineHotspotInternal(deviceName: String, port: Int, fallbackToP2pGroup: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(hotspotBusy = true, hotspotHint = "Creating fast offline Wi-Fi hotspot…") }
            when (val res = hotspotLink.startOfflineHotspot(port)) {
                is HotspotLinkManager.HotspotStartResult.Started -> {
                    applyHotspotCredentials(res.credentials)
                    direct.registerReceiverService(
                        deviceName = deviceName,
                        transferPort = port,
                        ssid = res.credentials.ssid,
                        passphrase = res.credentials.passphrase,
                        hostIp = res.credentials.ip
                    )
                    refreshNetworkInfo()
                    _state.update {
                        it.copy(
                            hotspotActive = true,
                            hotspotBusy = false,
                            wifiDirectStatus = "Offline Hotspot Ready",
                            hotspotHint = "Sender can tap Scan QR for instant link, or wait for auto-discovery"
                        )
                    }
                }
                is HotspotLinkManager.HotspotStartResult.Failed -> {
                    _state.update {
                        it.copy(
                            hotspotActive = false,
                            hotspotBusy = false,
                            hotspotHint = res.reason
                        )
                    }
                    if (fallbackToP2pGroup && direct.isSupported()) {
                        direct.startReceiverGroup(deviceName, port)
                    }
                }
            }
        }
    }

    private fun applyHotspotCredentials(creds: HotspotCredentials) {
        server.setHotspotCredentials(creds)
        val qr = QrCode.renderBitmap(creds.wifiQrPayload(), targetSizePx = 560)
        _state.update {
            it.copy(
                hotspotCreds = creds,
                wifiQrBitmap = qr
            )
        }
    }

    fun acceptPendingOffer() {
        val offer = _state.value.pendingOffer ?: return
        server.acceptOffer(offer.offerId)
        _state.update { it.copy(pendingOffer = null, statusText = "Receiving from ${offer.senderName}…") }
    }

    fun declinePendingOffer() {
        val offer = _state.value.pendingOffer ?: return
        server.declineOffer(offer.offerId)
        _state.update { it.copy(pendingOffer = null, statusText = "Declined transfer from ${offer.senderName}") }
    }

    fun setAutoAccept(enabled: Boolean) {
        server.autoAccept = enabled
        _state.update { it.copy(autoAccept = enabled) }
    }

    fun refreshNetworkInfo() {
        val ifaces = ShareNetwork.localInterfaces(ctx)
        val locOk = ShareNetwork.isLocationEnabled(ctx)
        val currentPort = _state.value.port.takeIf { it > 0 } ?: ShareNetwork.TRANSFER_PORT
        val devName = _state.value.deviceName
        val primaryIp = ifaces.firstOrNull()?.ip
        val directQr = if (_state.value.hotspotCreds == null && primaryIp != null) {
            QrCode.renderBitmap(
                ShareQrParser.buildDirectQrPayload(devName, primaryIp, currentPort),
                targetSizePx = 480
            )
        } else {
            null
        }
        _state.update {
            it.copy(
                localInterfaces = ifaces,
                noNetwork = ifaces.isEmpty() && it.hotspotCreds == null,
                needsLocationToggle = !locOk,
                fallbackDirectQrBitmap = if (it.hotspotCreds == null) directQr else null,
                statusText = if (ifaces.isEmpty() && it.hotspotCreds == null) {
                    "Enable Wi-Fi or tap Start Offline Hotspot so Sender can connect."
                } else {
                    "Ready to receive at full Wi-Fi speed."
                }
            )
        }
    }

    fun setDeviceName(name: String) {
        val clean = ShareNetwork.cleanName(name)
        ShareNetwork.setDeviceName(ctx, clean)
        _state.update { it.copy(deviceName = clean) }
        val creds = _state.value.hotspotCreds
        server.stop()
        startServer()
        if (creds != null) server.setHotspotCredentials(creds)
        val port = _state.value.port.takeIf { it > 0 } ?: ShareNetwork.TRANSFER_PORT
        direct.registerReceiverService(clean, port, creds?.ssid, creds?.passphrase, creds?.ip)
    }

    fun clearToast() {
        _state.update { it.copy(toastMessage = null) }
    }

    fun showToast(msg: String) {
        _state.update { it.copy(toastMessage = msg) }
    }

    override fun onCleared() {
        super.onCleared()
        try { wifiWatcher?.close() } catch (_: Throwable) {}
        wifiWatcher = null
        hotspotLink.stopOfflineHotspot()
        server.stop()
        direct.close()
    }
}
