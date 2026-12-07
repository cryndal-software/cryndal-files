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
import com.cryndal.files.share.LocalInterfaceIp
import com.cryndal.files.share.PeerDiscovery
import com.cryndal.files.share.PeerSource
import com.cryndal.files.share.QrCode
import com.cryndal.files.share.ShareIntakeHelper
import com.cryndal.files.share.ShareItemKind
import com.cryndal.files.share.ShareNetwork
import com.cryndal.files.share.SharePeer
import com.cryndal.files.share.ShareQueuedItem
import com.cryndal.files.share.TransferClient
import com.cryndal.files.share.TransferProgress
import com.cryndal.files.share.WebShareServer
import com.cryndal.files.share.WifiDirectController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicReference

data class SendUiState(
    val mode: Int = SendViewModel.MODE_DIRECT,
    val items: List<ShareQueuedItem> = emptyList(),
    val p2pPeers: List<WifiP2pDevice> = emptyList(),
    val p2pServiceNames: Map<String, Pair<String, Int>> = emptyMap(),
    val lanPeers: List<SharePeer> = emptyList(),
    val readyDirectPeer: SharePeer? = null,
    val scanning: Boolean = false,
    val sending: Boolean = false,
    val waitingForAccept: Boolean = false,
    val lastError: String? = null,
    val stateTitle: String = "",
    val statusDetail: String = "",
    val progress: TransferProgress? = null,
    val browserRunning: Boolean = false,
    val browserPort: Int = -1,
    val localInterfaces: List<LocalInterfaceIp> = emptyList(),
    val selectedInterfaceIp: String? = null,
    val qrBitmap: Bitmap? = null,
    val requestPermissionNonce: Int = 0,
    val toastMessage: String? = null
)

class SendViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        const val MODE_DIRECT = 0
        const val MODE_LAN = 1
        const val MODE_BROWSER = 2
    }

    private val ctx get() = getApplication<Application>()
    private val direct = WifiDirectController(ctx)
    private var webServer: WebShareServer? = null
    private var reverseListener: AutoCloseable? = null
    private val reversePeerRef = AtomicReference<SharePeer?>(null)

    private var activeTransferJob: Job? = null
    private var lanScanJob: Job? = null
    private var directConnectJob: Job? = null
    private var browserWatchJob: Job? = null

    private val _state = MutableStateFlow(
        SendUiState(
            localInterfaces = ShareNetwork.localInterfaces(ctx),
            selectedInterfaceIp = ShareNetwork.primaryIp(ctx)
        )
    )
    val state: StateFlow<SendUiState> = _state.asStateFlow()

    init {
        direct.listener = object : WifiDirectController.Listener {
            override fun onPeersChanged(peers: List<WifiP2pDevice>) {
                val filtered = peers.filter {
                    it.status == WifiP2pDevice.AVAILABLE ||
                        it.status == WifiP2pDevice.INVITED ||
                        it.status == WifiP2pDevice.CONNECTED
                }.distinctBy { it.deviceAddress }
                _state.update {
                    it.copy(
                        p2pPeers = filtered,
                        scanning = false,
                        stateTitle = if (filtered.isEmpty()) "No nearby Wi-Fi Direct phone found yet" else "Tap a device to send"
                    )
                }
            }

            override fun onCryndalServiceResolved(deviceAddress: String, cryndalName: String, port: Int) {
                _state.update { st ->
                    val nextMap = st.p2pServiceNames.toMutableMap()
                    nextMap[deviceAddress] = cryndalName to port
                    st.copy(p2pServiceNames = nextMap)
                }
            }

            override fun onGroupConnected(groupOwnerIp: String?, isGroupOwner: Boolean) {
                if (_state.value.mode != MODE_DIRECT) return
                resolveDirectAndSend(groupOwnerIp, isGroupOwner)
            }

            override fun onStatusChanged(text: String) {
                if (_state.value.mode == MODE_DIRECT && !_state.value.sending) {
                    _state.update { it.copy(stateTitle = text) }
                }
            }
        }
    }

    fun initialize(initialPaths: List<String>) {
        val merged = ArrayList<ShareQueuedItem>(_state.value.items)
        val intake = ShareIntakeHelper.consumePendingExternalItems()
        for (ext in intake) {
            if (merged.none { it.id == ext.id }) merged.add(ext)
        }
        for (p in initialPaths) {
            val f = File(p)
            if (!f.exists()) continue
            val item = fileToQueuedItem(f)
            if (merged.none { it.id == item.id }) merged.add(item)
        }
        if (merged.isNotEmpty()) {
            _state.update { it.copy(items = merged) }
            webServer?.setItems(merged)
        }
        startDirectScan()
    }

    fun consumeExternalIntakeIfAny() {
        val intake = ShareIntakeHelper.consumePendingExternalItems()
        if (intake.isEmpty()) return
        val merged = _state.value.items.toMutableList()
        for (item in intake) {
            if (merged.none { it.id == item.id }) merged.add(item)
        }
        _state.update { it.copy(items = merged, toastMessage = "${intake.size} shared item(s) added") }
        webServer?.setItems(merged)
    }

    fun replaceItems(next: List<ShareQueuedItem>) {
        _state.update { it.copy(items = next) }
        webServer?.setItems(next)
    }

    fun removeItem(item: ShareQueuedItem) {
        val updated = _state.value.items.filterNot { it.id == item.id }
        _state.update { it.copy(items = updated) }
        webServer?.setItems(updated)
    }

    fun clearToast() {
        _state.update { it.copy(toastMessage = null) }
    }

    fun showToast(msg: String) {
        _state.update { it.copy(toastMessage = msg) }
    }

    fun clearError() {
        _state.update { it.copy(lastError = null) }
    }

    fun setMode(newMode: Int) {
        val prev = _state.value.mode
        if (newMode == prev && (newMode != MODE_BROWSER || webServer?.isRunning() == true)) {
            when (newMode) {
                MODE_DIRECT -> startDirectScan()
                MODE_LAN -> startLanScan()
                MODE_BROWSER -> startBrowser()
            }
            return
        }

        cancelOngoingTasks(stopGroup = prev == MODE_DIRECT && newMode != MODE_DIRECT)
        if (newMode != MODE_BROWSER) stopBrowserInternal()

        val ifaces = ShareNetwork.localInterfaces(ctx)
        val nonP2p = ifaces.filter { it.priority < 9 }
        _state.update {
            it.copy(
                mode = newMode,
                scanning = false,
                waitingForAccept = false,
                lastError = null,
                stateTitle = "",
                statusDetail = "",
                progress = null,
                localInterfaces = if (newMode == MODE_BROWSER) nonP2p else ifaces,
                selectedInterfaceIp = nonP2p.firstOrNull()?.ip ?: ifaces.firstOrNull()?.ip
            )
        }
        when (newMode) {
            MODE_DIRECT -> startDirectScan()
            MODE_LAN -> startLanScan()
            MODE_BROWSER -> startBrowser()
        }
    }

    private fun cancelOngoingTasks(stopGroup: Boolean) {
        directConnectJob?.cancel()
        lanScanJob?.cancel()
        activeTransferJob?.cancel()
        browserWatchJob?.cancel()
        direct.stop()
        if (stopGroup) direct.removeGroup()
        try { reverseListener?.close() } catch (_: Throwable) {}
        reverseListener = null
    }

    // ---------- Wi-Fi Direct ----------

    fun startDirectScan() {
        if (!direct.isSupported()) {
            _state.update {
                it.copy(
                    scanning = false,
                    stateTitle = "Wi-Fi Direct unavailable on this device",
                    statusDetail = "Switch to Same Wi-Fi or Browser mode."
                )
            }
            return
        }
        if (!WifiDirectController.hasPermissions(ctx)) {
            _state.update {
                it.copy(
                    stateTitle = "Nearby Wi-Fi permission needed",
                    requestPermissionNonce = it.requestPermissionNonce + 1
                )
            }
            return
        }
        direct.startListening()
        direct.scanPeers()
        _state.update {
            it.copy(
                scanning = true,
                lastError = null,
                stateTitle = "Searching for nearby devices…",
                statusDetail = "Open Cryndal Files → Receive on the other phone."
            )
        }
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) {
            startDirectScan()
        } else {
            _state.update {
                it.copy(stateTitle = "Permission denied. Enable Nearby Devices / Location to use Wi-Fi Direct.")
            }
        }
    }

    fun connectAndSendDirect(device: WifiP2pDevice) {
        if (_state.value.sending) {
            showToast("Transfer already running")
            return
        }
        if (_state.value.items.isEmpty()) {
            showToast("Add files or apps first")
            return
        }

        if (reverseListener == null) {
            reversePeerRef.set(null)
            reverseListener = PeerDiscovery.startP2pReverseListener { peer ->
                reversePeerRef.compareAndSet(null, peer)
            }
        }

        val resolvedName = _state.value.p2pServiceNames[device.deviceAddress]?.first
            ?: device.deviceName?.trim()?.takeIf { it.isNotEmpty() }
            ?: device.deviceAddress ?: "Device"

        val ready = _state.value.readyDirectPeer
        if (ready != null && device.status == WifiP2pDevice.CONNECTED) {
            sendToPeer(ready)
            return
        }

        _state.update {
            it.copy(
                lastError = null,
                stateTitle = if (device.status == WifiP2pDevice.CONNECTED) "Connecting to $resolvedName…" else "Linking Wi-Fi Direct with $resolvedName…",
                statusDetail = if (device.status == WifiP2pDevice.CONNECTED) {
                    "Locating Cryndal Receiver over P2P link…"
                } else {
                    "Accept Wi-Fi Direct connection on $resolvedName if prompted."
                }
            )
        }

        if (device.status == WifiP2pDevice.CONNECTED) {
            direct.queryConnectionNow(onNotConnected = {
                direct.connectToPeer(device)
            })
        } else {
            direct.connectToPeer(device)
        }
    }

    private fun resolveDirectAndSend(ownerIp: String?, isGroupOwner: Boolean) {
        if (directConnectJob?.isActive == true || _state.value.sending) return
        directConnectJob = viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(
                    lastError = null,
                    stateTitle = "Wi-Fi Direct linked — locating receiver…",
                    statusDetail = "Waiting for P2P network address."
                )
            }

            val p2pIp = ShareNetwork.waitForP2pLocalIp(timeoutMs = 8_000L)
            if (p2pIp != null) {
                delay(250)
            }

            val hintedPorts = LinkedHashSet<Int>().apply {
                _state.value.p2pServiceNames.values.forEach { add(it.second) }
                add(ShareNetwork.TRANSFER_PORT)
                add(ShareNetwork.TRANSFER_PORT + 1)
                add(ShareNetwork.TRANSFER_PORT + 2)
            }.toList()

            var target: SharePeer? = null

            // Path A: Receiver is Group Owner (usually 192.168.49.1) -> probe ports concurrently
            if (!isGroupOwner && !ownerIp.isNullOrBlank()) {
                _state.update {
                    it.copy(
                        stateTitle = "Linked to $ownerIp",
                        statusDetail = "Contacting Cryndal Receiver…"
                    )
                }
                for (attempt in 0 until 6) {
                    if (!isActive || target != null) break
                    val candidates = coroutineScope {
                        hintedPorts.map { port ->
                            async(Dispatchers.IO) {
                                ShareNetwork.probeReceiver(ctx, ownerIp, port, timeoutMs = 1100, source = PeerSource.WIFI_DIRECT)
                            }
                        }.awaitAll()
                    }
                    target = candidates.firstOrNull { it != null }
                    if (target == null) {
                        target = reversePeerRef.get()
                    }
                    if (target != null) break
                    delay(450)
                }
            }

            // Path B: Sender became Group Owner -> wait for Receiver reverse-announce & probe ARP neighbors
            if (target == null) {
                _state.update { it.copy(statusDetail = "Waiting for Receiver P2P announcement…") }
                val waitEnd = System.currentTimeMillis() + 5500L
                while (System.currentTimeMillis() < waitEnd && target == null && isActive) {
                    target = reversePeerRef.get()
                    if (target == null) {
                        val arpList = ShareNetwork.arpNeighborIps().filter { it != p2pIp }
                        if (arpList.isNotEmpty()) {
                            val probes = coroutineScope {
                                arpList.flatMap { arpIp ->
                                    hintedPorts.take(2).map { port ->
                                        async(Dispatchers.IO) {
                                            ShareNetwork.probeReceiver(ctx, arpIp, port, timeoutMs = 900, source = PeerSource.WIFI_DIRECT)
                                        }
                                    }
                                }.awaitAll()
                            }
                            target = probes.firstOrNull { it != null }
                        }
                    }
                    if (target == null) delay(450)
                }
            }

            // Path C: Full NSD + UDP + P2P subnet sweep fallback
            if (target == null && isActive) {
                _state.update { it.copy(statusDetail = "Scanning P2P subnet for receiver…") }
                val hits = PeerDiscovery.discoverLanPeers(ctx, durationMs = 4000L, allowP2pSubnet = true) { live ->
                    if (target == null) target = live.copy(source = PeerSource.WIFI_DIRECT)
                }
                if (target == null) {
                    target = hits.firstOrNull()?.copy(source = PeerSource.WIFI_DIRECT)
                }
            }

            if (target == null) {
                _state.update {
                    it.copy(
                        readyDirectPeer = null,
                        stateTitle = "Receiver not answering on Wi-Fi Direct",
                        statusDetail = "Keep Receive open on the other phone, or switch both phones to Same Wi-Fi / Browser.",
                        lastError = "Connected via Wi-Fi Direct (${p2pIp ?: "no P2P IP"}), but Cryndal Receiver port did not respond.",
                        toastMessage = "Receiver did not respond — retry or try Same Wi-Fi"
                    )
                }
                return@launch
            }

            val resolved = target!!
            _state.update { it.copy(readyDirectPeer = resolved, lastError = null) }
            sendToPeer(resolved)
        }
    }

    // ---------- Same Wi-Fi / Hotspot ----------

    fun startLanScan() {
        lanScanJob?.cancel()
        val ifaces = ShareNetwork.nonP2pInterfaces(ctx)
        _state.update {
            it.copy(
                scanning = true,
                lanPeers = emptyList(),
                lastError = null,
                localInterfaces = ifaces,
                stateTitle = "Scanning Wi-Fi / Hotspot…",
                statusDetail = "Looking via mDNS, UDP & local subnet."
            )
        }
        lanScanJob = viewModelScope.launch {
            val collected = LinkedHashMap<String, SharePeer>()
            val result = PeerDiscovery.discoverLanPeers(ctx, durationMs = 5000L, allowP2pSubnet = false) { live ->
                collected[live.ip] = live
                _state.update { st ->
                    if (st.mode == MODE_LAN) {
                        st.copy(
                            lanPeers = collected.values.sortedBy { p -> p.name.lowercase() },
                            stateTitle = "Tap a phone below to send"
                        )
                    } else st
                }
            }
            _state.update { st ->
                if (st.mode == MODE_LAN) {
                    val peers = if (result.isNotEmpty()) result else collected.values.toList()
                    st.copy(
                        scanning = false,
                        lanPeers = peers,
                        stateTitle = if (peers.isEmpty()) "No phone found on this Wi-Fi" else "Tap a phone below to send",
                        statusDetail = if (peers.isEmpty()) {
                            "Both phones must share the same Wi-Fi or hotspot. You can also enter the IP shown on Receive."
                        } else {
                            "Found ${peers.size} receiver(s)"
                        }
                    )
                } else {
                    st.copy(scanning = false)
                }
            }
        }
    }

    fun sendToManualIp(ip: String, port: Int) {
        sendToPeer(
            SharePeer(
                id = "$ip:$port",
                name = ip,
                ip = ip,
                port = port,
                source = PeerSource.MANUAL
            )
        )
    }

    fun sendToPeer(peer: SharePeer) {
        if (_state.value.sending) {
            showToast("Transfer already running")
            return
        }
        val queue = _state.value.items.toList()
        if (queue.isEmpty()) {
            showToast("Add files or apps first")
            return
        }

        activeTransferJob = viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(
                    sending = true,
                    waitingForAccept = false,
                    lastError = null,
                    progress = null,
                    stateTitle = "Connecting to ${peer.name}…",
                    statusDetail = "Sending request to ${peer.ip}:${peer.port}"
                )
            }
            try {
                val myName = ShareNetwork.deviceName(ctx)
                val result = TransferClient.sendAll(
                    context = ctx,
                    peer = peer,
                    items = queue,
                    senderName = myName,
                    requireAcceptHandshake = true,
                    onWaitingForAccept = {
                        _state.update {
                            it.copy(
                                waitingForAccept = true,
                                stateTitle = "Waiting for ${peer.name} to accept…",
                                statusDetail = "Tap Accept on ${peer.name} to start sending."
                            )
                        }
                    },
                    onItemPreparing = { idx, total, item ->
                        _state.update {
                            it.copy(
                                waitingForAccept = false,
                                stateTitle = "Sending $idx / $total to ${peer.name}",
                                statusDetail = "Preparing ${item.displayName}…"
                            )
                        }
                    },
                    onProgress = { prog ->
                        val speed = if (prog.speedBytesPerSec > 0) "${FileUtils.formatSize(prog.speedBytesPerSec)}/s" else ""
                        _state.update {
                            it.copy(
                                waitingForAccept = false,
                                progress = prog,
                                statusDetail = "${prog.currentName}  •  ${prog.percent}%  •  $speed"
                            )
                        }
                    }
                )
                _state.update {
                    when {
                        result.declined -> it.copy(
                            sending = false,
                            waitingForAccept = false,
                            progress = null,
                            stateTitle = "${peer.name} declined",
                            statusDetail = "The receiver declined the transfer.",
                            lastError = "${peer.name} declined the transfer.",
                            toastMessage = "${peer.name} declined"
                        )
                        result.timedOutWaitingAccept -> it.copy(
                            sending = false,
                            waitingForAccept = false,
                            progress = null,
                            stateTitle = "No response from ${peer.name}",
                            statusDetail = "Accept was not tapped in time.",
                            lastError = "${peer.name} did not respond to the Accept prompt.",
                            toastMessage = "Timed out waiting for Accept"
                        )
                        result.failed.isEmpty() -> it.copy(
                            sending = false,
                            waitingForAccept = false,
                            progress = null,
                            lastError = null,
                            stateTitle = "Sent ${result.succeeded} item(s) to ${peer.name}",
                            statusDetail = "Saved in Download/CryndalShare on ${peer.name}.",
                            toastMessage = "Transfer complete!"
                        )
                        else -> {
                            val errText = result.failed.joinToString(", ")
                            it.copy(
                                sending = false,
                                waitingForAccept = false,
                                progress = null,
                                stateTitle = "Sent ${result.succeeded}/${queue.size} items",
                                statusDetail = errText,
                                lastError = errText,
                                toastMessage = "Transfer failed"
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                _state.update {
                    it.copy(
                        sending = false,
                        waitingForAccept = false,
                        progress = null,
                        stateTitle = "Transfer cancelled",
                        statusDetail = "Cancelled by user.",
                        toastMessage = "Transfer cancelled"
                    )
                }
            }
        }
    }

    fun cancelActiveTransfer() {
        activeTransferJob?.cancel()
    }

    // ---------- Browser Mode ----------

    fun startBrowser() {
        val current = webServer
        if (current != null && current.isRunning() && _state.value.browserPort > 0) {
            current.setItems(_state.value.items)
            refreshBrowserInterfaces()
            return
        }
        stopBrowserInternal()

        val srv = WebShareServer(ctx)
        srv.setItems(_state.value.items)
        srv.listener = object : WebShareServer.Listener {
            override fun onLog(message: String) {
                if (_state.value.mode == MODE_BROWSER) {
                    _state.update { it.copy(statusDetail = message) }
                }
            }

            override fun onProgress(name: String, sent: Long, total: Long) {
                if (_state.value.mode != MODE_BROWSER) return
                _state.update {
                    it.copy(
                        progress = TransferProgress(name, 1, 1, sent, total, 0L),
                        statusDetail = "Downloading $name (${if (total > 0) ((sent * 100) / total).toInt() else 0}%)"
                    )
                }
            }
        }

        try {
            val port = srv.start(ShareNetwork.BROWSER_PORT)
            webServer = srv
            val ifaces = ShareNetwork.nonP2pInterfaces(ctx)
            val primary = ifaces.firstOrNull()?.ip
            val qr = primary?.let { QrCode.renderBitmap("http://$it:$port", targetSizePx = 640) }
            _state.update {
                it.copy(
                    browserRunning = true,
                    browserPort = port,
                    localInterfaces = ifaces,
                    selectedInterfaceIp = primary,
                    qrBitmap = qr,
                    stateTitle = if (primary != null) "Web Share active on port $port" else "No Wi-Fi or Hotspot active",
                    statusDetail = if (primary != null) {
                        "Testing local server…"
                    } else {
                        "Turn on Hotspot or connect to Wi-Fi, then tap Refresh IP."
                    }
                )
            }
            if (primary != null) {
                viewModelScope.launch(Dispatchers.IO) {
                    val ok = ShareNetwork.probeReceiver(ctx, "127.0.0.1", port, timeoutMs = 1500) != null
                    if (_state.value.mode == MODE_BROWSER) {
                        _state.update { st ->
                            val curIp = st.selectedInterfaceIp ?: primary
                            st.copy(
                                statusDetail = if (ok) {
                                    "Ready — open http://$curIp:$port on any phone or PC on the same network."
                                } else {
                                    "Server active on http://$curIp:$port"
                                }
                            )
                        }
                    }
                }
            }
            startBrowserInterfaceWatcher()
        } catch (e: Exception) {
            webServer = null
            _state.update {
                it.copy(
                    browserRunning = false,
                    browserPort = -1,
                    qrBitmap = null,
                    stateTitle = "Could not start Web Share",
                    statusDetail = e.message ?: "Error"
                )
            }
        }
    }

    private fun startBrowserInterfaceWatcher() {
        browserWatchJob?.cancel()
        browserWatchJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive && _state.value.mode == MODE_BROWSER && _state.value.browserRunning) {
                delay(2000)
                val ifaces = ShareNetwork.nonP2pInterfaces(ctx)
                val currentIfaces = _state.value.localInterfaces
                if (ifaces.map { it.ip } != currentIfaces.map { it.ip }) {
                    refreshBrowserInterfaces()
                }
            }
        }
    }

    fun selectBrowserInterface(ip: String) {
        val port = _state.value.browserPort
        if (port <= 0) return
        val url = "http://$ip:$port"
        _state.update {
            it.copy(
                selectedInterfaceIp = ip,
                qrBitmap = QrCode.renderBitmap(url, targetSizePx = 640),
                statusDetail = "Open $url on another phone or PC browser."
            )
        }
    }

    fun refreshBrowserInterfaces() {
        val ifaces = ShareNetwork.nonP2pInterfaces(ctx)
        val selected = _state.value.selectedInterfaceIp?.takeIf { ip -> ifaces.any { it.ip == ip } }
            ?: ifaces.firstOrNull()?.ip
        val port = _state.value.browserPort
        val qr = if (port > 0 && selected != null) QrCode.renderBitmap("http://$selected:$port", targetSizePx = 640) else null
        _state.update {
            it.copy(
                localInterfaces = ifaces,
                selectedInterfaceIp = selected,
                qrBitmap = qr,
                stateTitle = if (selected != null) "Web Share active on port $port" else "No Wi-Fi or Hotspot active",
                statusDetail = if (selected != null) {
                    "Ready — open http://$selected:$port on any phone or PC on the same network."
                } else {
                    "Turn on Hotspot or connect to Wi-Fi, then tap Refresh IP."
                }
            )
        }
    }

    fun stopBrowser() {
        stopBrowserInternal()
        _state.update {
            it.copy(
                browserRunning = false,
                browserPort = -1,
                qrBitmap = null,
                progress = null,
                stateTitle = "Web Share stopped",
                statusDetail = ""
            )
        }
    }

    private fun stopBrowserInternal() {
        browserWatchJob?.cancel()
        browserWatchJob = null
        webServer?.stop()
        webServer = null
    }

    private fun fileToQueuedItem(f: File): ShareQueuedItem {
        val dir = f.isDirectory
        return ShareQueuedItem(
            id = if (dir) "dir:${f.absolutePath}" else "file:${f.absolutePath}",
            displayName = f.name,
            sendFileName = if (dir) "${f.name}.zip" else f.name,
            path = f.absolutePath,
            sizeBytes = if (dir) 0L else f.length(),
            kind = if (dir) ShareItemKind.FOLDER else ShareItemKind.FILE
        )
    }

    override fun onCleared() {
        super.onCleared()
        cancelOngoingTasks(stopGroup = true)
        stopBrowserInternal()
        direct.close()
    }
}
