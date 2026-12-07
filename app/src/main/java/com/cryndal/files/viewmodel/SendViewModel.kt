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
import com.cryndal.files.share.BoundWifiConnection
import com.cryndal.files.share.HotspotCredentials
import com.cryndal.files.share.HotspotLinkManager
import com.cryndal.files.share.LocalInterfaceIp
import com.cryndal.files.share.ParsedShareQr
import com.cryndal.files.share.PeerDiscovery
import com.cryndal.files.share.PeerSource
import com.cryndal.files.share.QrCode
import com.cryndal.files.share.ShareQrParser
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
    val p2pServiceDetails: Map<String, WifiDirectController.DiscoveredService> = emptyMap(),
    val lanPeers: List<SharePeer> = emptyList(),
    val readyDirectPeer: SharePeer? = null,
    val scanning: Boolean = false,
    val linkingHotspot: Boolean = false,
    val sending: Boolean = false,
    val waitingForAccept: Boolean = false,
    val lastError: String? = null,
    val stateTitle: String = "",
    val statusDetail: String = "",
    val progress: TransferProgress? = null,
    val browserRunning: Boolean = false,
    val browserPort: Int = -1,
    val browserHotspotBusy: Boolean = false,
    val browserHotspotCreds: HotspotCredentials? = null,
    val browserWifiQrBitmap: Bitmap? = null,
    val localInterfaces: List<LocalInterfaceIp> = emptyList(),
    val selectedInterfaceIp: String? = null,
    val qrBitmap: Bitmap? = null,
    val needsLocationToggle: Boolean = false,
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
    private val hotspotLink = HotspotLinkManager(ctx)
    private var webServer: WebShareServer? = null
    private var reverseListener: AutoCloseable? = null
    private var wifiWatcher: AutoCloseable? = null
    private var activeBoundHotspot: BoundWifiConnection? = null
    private val reversePeerRef = AtomicReference<SharePeer?>(null)

    private var activeTransferJob: Job? = null
    private var lanScanJob: Job? = null
    private var directConnectJob: Job? = null
    private var browserWatchJob: Job? = null

    private val _state = MutableStateFlow(
        SendUiState(
            localInterfaces = ShareNetwork.localInterfaces(ctx),
            selectedInterfaceIp = ShareNetwork.primaryIp(ctx),
            needsLocationToggle = !ShareNetwork.isLocationEnabled(ctx)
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
                    val hasAny = filtered.isNotEmpty() || it.lanPeers.isNotEmpty()
                    it.copy(
                        p2pPeers = filtered,
                        scanning = false,
                        stateTitle = if (hasAny) "Tap a device to send" else "Searching nearby receivers…"
                    )
                }
            }

            override fun onCryndalServiceResolved(service: WifiDirectController.DiscoveredService) {
                _state.update { st ->
                    val nextMap = st.p2pServiceDetails.toMutableMap()
                    nextMap[service.deviceAddress] = service
                    st.copy(
                        p2pServiceDetails = nextMap,
                        stateTitle = "Tap a device to send"
                    )
                }
            }

            override fun onGroupConnected(groupOwnerIp: String?, isGroupOwner: Boolean) {
                if (_state.value.mode != MODE_DIRECT) return
                resolveDirectAndSend(groupOwnerIp, isGroupOwner)
            }

            override fun onStatusChanged(text: String) {
                if (_state.value.mode == MODE_DIRECT && !_state.value.sending && !_state.value.linkingHotspot) {
                    _state.update { it.copy(stateTitle = text) }
                }
            }
        }

        // Automatically detect receiver when user joins Receiver's Hotspot / Wi-Fi (e.g. via Camera QR)
        wifiWatcher = HotspotLinkManager.observeWifiChanges(ctx) { net ->
            val mode = _state.value.mode
            if (mode == MODE_DIRECT || mode == MODE_LAN) {
                viewModelScope.launch(Dispatchers.IO) {
                    delay(350)
                    val gwPeers = PeerDiscovery.probeGatewaysNow(ctx, preferredNetwork = net)
                    if (gwPeers.isNotEmpty()) {
                        _state.update { st ->
                            val merged = (gwPeers + st.lanPeers).distinctBy { it.ip }
                            st.copy(
                                lanPeers = merged,
                                readyDirectPeer = st.readyDirectPeer ?: gwPeers.first(),
                                stateTitle = "Receiver ready on Wi-Fi / Hotspot!"
                            )
                        }
                    }
                }
            } else if (mode == MODE_BROWSER && _state.value.browserRunning) {
                refreshBrowserInterfaces()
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
                linkingHotspot = false,
                waitingForAccept = false,
                lastError = null,
                stateTitle = "",
                statusDetail = "",
                progress = null,
                needsLocationToggle = !ShareNetwork.isLocationEnabled(ctx),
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

    private fun releaseBoundHotspot() {
        try { activeBoundHotspot?.handle?.close() } catch (_: Throwable) {}
        activeBoundHotspot = null
    }

    private fun cancelOngoingTasks(stopGroup: Boolean) {
        directConnectJob?.cancel()
        lanScanJob?.cancel()
        activeTransferJob?.cancel()
        browserWatchJob?.cancel()
        direct.stop()
        if (stopGroup) direct.removeGroup()
        releaseBoundHotspot()
        try { reverseListener?.close() } catch (_: Throwable) {}
        reverseListener = null
    }

    // ---------- Nearby (Hotspot Specifier + Wi-Fi Direct + Instant Gateway) ----------

    fun startDirectScan() {
        _state.update { it.copy(needsLocationToggle = !ShareNetwork.isLocationEnabled(ctx)) }

        // Always probe Wi-Fi gateways / local LAN in parallel so Hotspot-joined or same-Wi-Fi receivers appear instantly!
        lanScanJob?.cancel()
        lanScanJob = viewModelScope.launch {
            val gw = PeerDiscovery.probeGatewaysNow(ctx)
            if (gw.isNotEmpty()) {
                _state.update { st ->
                    val merged = (gw + st.lanPeers).distinctBy { it.ip }
                    st.copy(
                        lanPeers = merged,
                        readyDirectPeer = st.readyDirectPeer ?: gw.first(),
                        stateTitle = "Tap a device to send"
                    )
                }
            }
            val lan = PeerDiscovery.discoverLanPeers(ctx, durationMs = 3500L, allowP2pSubnet = false) { live ->
                _state.update { st ->
                    val merged = (st.lanPeers + live).distinctBy { it.ip }
                    st.copy(
                        lanPeers = merged,
                        stateTitle = "Tap a device to send"
                    )
                }
            }
            if (lan.isNotEmpty()) {
                _state.update { st ->
                    st.copy(lanPeers = (st.lanPeers + lan).distinctBy { it.ip })
                }
            }
        }

        if (!direct.isSupported()) {
            _state.update {
                it.copy(
                    scanning = false,
                    stateTitle = if (it.lanPeers.isNotEmpty()) "Tap a device to send" else "Nearby Wi-Fi Ready",
                    statusDetail = "Join Receiver's Hotspot or use Same Wi-Fi / Browser."
                )
            }
            return
        }
        if (!WifiDirectController.hasPermissions(ctx)) {
            _state.update {
                it.copy(
                    stateTitle = "Allow Nearby Wi-Fi permission to discover phones",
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
                stateTitle = if (it.lanPeers.isNotEmpty() || it.p2pPeers.isNotEmpty()) "Tap a device to send" else "Scanning Nearby Radar…",
                statusDetail = "Open Receive on the other phone."
            )
        }
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) {
            if (_state.value.mode == MODE_BROWSER) {
                startBrowserOfflineHotspot()
            } else {
                startDirectScan()
            }
        } else {
            _state.update {
                it.copy(stateTitle = "Permission needed for Nearby Discovery & Hotspot.")
            }
        }
    }

    fun probeGatewayQuick() {
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(scanning = true, statusDetail = "Checking Wi-Fi / Hotspot gateway…") }
            val gw = PeerDiscovery.probeGatewaysNow(ctx)
            if (gw.isNotEmpty()) {
                _state.update { st ->
                    val merged = (gw + st.lanPeers).distinctBy { it.ip }
                    st.copy(
                        scanning = false,
                        lanPeers = merged,
                        readyDirectPeer = gw.first(),
                        stateTitle = "Found ${gw.first().name}!",
                        statusDetail = "${gw.first().ip}:${gw.first().port}"
                    )
                }
            } else {
                startLanScan()
            }
        }
    }

    fun connectAndSendDirect(device: WifiP2pDevice) {
        if (_state.value.sending || _state.value.linkingHotspot) {
            showToast("Connection or transfer already running")
            return
        }
        if (_state.value.items.isEmpty()) {
            showToast("Add files or apps first")
            return
        }

        val svc = _state.value.p2pServiceDetails[device.deviceAddress]
        val resolvedName = svc?.cryndalName
            ?: device.deviceName?.trim()?.takeIf { it.isNotEmpty() }
            ?: device.deviceAddress ?: "Device"

        // If already linked cleanly via readyDirectPeer matching, send immediately
        val ready = _state.value.readyDirectPeer
        if (ready != null && (ready.p2pDeviceAddress == device.deviceAddress || device.status == WifiP2pDevice.CONNECTED)) {
            sendToPeer(ready)
            return
        }

        // Preferred SHAREit/Xender path (API 29+): Receiver advertised SoftAP SSID + Passphrase via DNS-SD!
        // Join using WifiNetworkSpecifier and stream over the bound Network.socketFactory!
        if (hotspotLink.isNetworkSpecifierSupported() && svc?.ssid != null && svc.passphrase != null) {
            directConnectJob?.cancel()
            directConnectJob = viewModelScope.launch(Dispatchers.IO) {
                _state.update {
                    it.copy(
                        linkingHotspot = true,
                        lastError = null,
                        stateTitle = "Joining $resolvedName's High-Speed Link…",
                        statusDetail = "Tap Connect if Android prompts to join ${svc.ssid}."
                    )
                }
                releaseBoundHotspot()
                val bound = hotspotLink.connectToHotspotNetwork(svc.ssid, svc.passphrase)
                if (bound != null) {
                    activeBoundHotspot = bound
                    val candidateIps = listOfNotNull(
                        bound.gatewayIp,
                        svc.hostIp
                    ).distinct()

                    var hit: SharePeer? = null
                    for (attempt in 0 until 8) {
                        if (!isActive || hit != null) break
                        for (ip in candidateIps) {
                            hit = ShareNetwork.probeReceiver(
                                context = ctx,
                                ip = ip,
                                port = svc.port,
                                timeoutMs = 1100,
                                source = PeerSource.HOTSPOT,
                                preferredNetwork = bound.network
                            )
                            if (hit != null) break
                        }
                        if (hit == null) delay(300)
                    }
                    val targetPeer = (hit ?: SharePeer(
                        id = "${bound.gatewayIp}:${svc.port}",
                        name = resolvedName,
                        ip = svc.hostIp ?: bound.gatewayIp,
                        port = svc.port,
                        source = PeerSource.HOTSPOT,
                        ssid = svc.ssid,
                        passphrase = svc.passphrase,
                        p2pDeviceAddress = device.deviceAddress,
                        boundNetwork = bound.network
                    )).copy(
                        p2pDeviceAddress = device.deviceAddress,
                        boundNetwork = bound.network
                    )
                    _state.update {
                        it.copy(
                            linkingHotspot = false,
                            readyDirectPeer = targetPeer,
                            lastError = null
                        )
                    }
                    sendToPeer(targetPeer)
                    return@launch
                }

                // Fallback to WifiP2pManager connect if user declined WifiNetworkSpecifier or timeout
                _state.update {
                    it.copy(
                        linkingHotspot = false,
                        stateTitle = "Linking via Wi-Fi Direct with $resolvedName…",
                        statusDetail = "Accept connection prompt on $resolvedName if shown."
                    )
                }
                startClassicP2pConnect(device, svc)
            }
            return
        }

        _state.update {
            it.copy(
                lastError = null,
                stateTitle = "Linking Wi-Fi Direct with $resolvedName…",
                statusDetail = "Accept connection prompt on $resolvedName if shown."
            )
        }
        startClassicP2pConnect(device, svc)
    }

    private fun startClassicP2pConnect(device: WifiP2pDevice, svc: WifiDirectController.DiscoveredService?) {
        if (reverseListener == null) {
            reversePeerRef.set(null)
            reverseListener = PeerDiscovery.startP2pReverseListener { peer ->
                reversePeerRef.compareAndSet(null, peer)
            }
        }
        if (device.status == WifiP2pDevice.CONNECTED) {
            direct.queryConnectionNow(onNotConnected = {
                direct.connectToPeer(device, svc?.ssid, svc?.passphrase)
            })
        } else {
            direct.connectToPeer(device, svc?.ssid, svc?.passphrase)
        }
    }

    private fun resolveDirectAndSend(ownerIp: String?, isGroupOwner: Boolean) {
        if (directConnectJob?.isActive == true || _state.value.sending) return
        directConnectJob = viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(
                    lastError = null,
                    stateTitle = "Direct link formed — finding receiver…",
                    statusDetail = "Waiting for local link IP."
                )
            }

            val p2pIp = ShareNetwork.waitForP2pLocalIp(timeoutMs = 7_000L)
            if (p2pIp != null) delay(200)

            val hintedPorts = LinkedHashSet<Int>().apply {
                _state.value.p2pServiceDetails.values.forEach { add(it.port) }
                add(ShareNetwork.TRANSFER_PORT)
                add(ShareNetwork.TRANSFER_PORT + 1)
                add(ShareNetwork.TRANSFER_PORT + 2)
            }.toList()

            var target: SharePeer? = null

            if (!isGroupOwner && !ownerIp.isNullOrBlank()) {
                for (attempt in 0 until 6) {
                    if (!isActive || target != null) break
                    val candidates = coroutineScope {
                        hintedPorts.map { port ->
                            async(Dispatchers.IO) {
                                ShareNetwork.probeReceiver(ctx, ownerIp, port, timeoutMs = 1000, source = PeerSource.WIFI_DIRECT)
                            }
                        }.awaitAll()
                    }
                    target = candidates.firstOrNull { it != null } ?: reversePeerRef.get()
                    if (target != null) break
                    delay(400)
                }
            }

            if (target == null) {
                val waitEnd = System.currentTimeMillis() + 5000L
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
                    if (target == null) delay(400)
                }
            }

            if (target == null && isActive) {
                val hits = PeerDiscovery.discoverLanPeers(ctx, durationMs = 3500L, allowP2pSubnet = true) { live ->
                    if (target == null) target = live.copy(source = PeerSource.WIFI_DIRECT)
                }
                if (target == null) target = hits.firstOrNull()?.copy(source = PeerSource.WIFI_DIRECT)
            }

            if (target == null) {
                _state.update {
                    it.copy(
                        readyDirectPeer = null,
                        stateTitle = "Receiver did not respond",
                        statusDetail = "Keep Receive open on the other phone, or scan its Wi-Fi QR / use Same Wi-Fi.",
                        lastError = "Connected (${p2pIp ?: "link formed"}), but Cryndal Receiver port did not answer.",
                        toastMessage = "Receiver not answering — retry or scan Wi-Fi QR"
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
                statusDetail = "Probing Gateway, mDNS, UDP & subnet."
            )
        }
        lanScanJob = viewModelScope.launch {
            val collected = LinkedHashMap<String, SharePeer>()
            val result = PeerDiscovery.discoverLanPeers(ctx, durationMs = 4500L, allowP2pSubnet = false) { live ->
                collected[live.ip] = live
                _state.update { st ->
                    if (st.mode == MODE_LAN || st.mode == MODE_DIRECT) {
                        st.copy(
                            lanPeers = collected.values.sortedBy { p -> p.name.lowercase() },
                            stateTitle = "Tap a device to send"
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
                        stateTitle = if (peers.isEmpty()) "No receiver found on this Wi-Fi" else "Tap a device to send",
                        statusDetail = if (peers.isEmpty()) {
                            "Connect to Receiver's Offline Hotspot (Wi-Fi QR on Receive) or same Wi-Fi, then tap Rescan."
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
                source = PeerSource.MANUAL,
                boundNetwork = ShareNetwork.allWifiNetworks(ctx).firstOrNull()
            )
        )
    }

    fun handleScannedQr(raw: String) {
        when (val parsed = ShareQrParser.parse(raw)) {
            is ParsedShareQr.WifiHotspot -> connectFromWifiQr(parsed.ssid, parsed.passphrase, parsed.portHint)
            is ParsedShareQr.DirectIp -> connectFromDirectQr(parsed.name, parsed.ip, parsed.port)
            is ParsedShareQr.Unknown -> showToast("Unrecognized QR code")
        }
    }

    private fun connectFromWifiQr(ssid: String, passphrase: String, portHint: Int) {
        if (_state.value.sending || _state.value.linkingHotspot) {
            showToast("Connection or transfer already running")
            return
        }
        directConnectJob?.cancel()
        directConnectJob = viewModelScope.launch(Dispatchers.IO) {
            if (hotspotLink.isNetworkSpecifierSupported()) {
                _state.update {
                    it.copy(
                        linkingHotspot = true,
                        lastError = null,
                        stateTitle = "Connecting via QR to $ssid…",
                        statusDetail = "Tap Connect if Android prompts to join $ssid."
                    )
                }
                releaseBoundHotspot()
                val bound = hotspotLink.connectToHotspotNetwork(ssid, passphrase)
                if (bound != null) {
                    activeBoundHotspot = bound
                    val ports = listOf(portHint, ShareNetwork.TRANSFER_PORT, ShareNetwork.TRANSFER_PORT + 1).distinct()
                    var hit: SharePeer? = null
                    for (attempt in 0 until 8) {
                        if (!isActive || hit != null) break
                        for (p in ports) {
                            hit = ShareNetwork.probeReceiver(
                                context = ctx,
                                ip = bound.gatewayIp,
                                port = p,
                                timeoutMs = 900,
                                source = PeerSource.HOTSPOT,
                                preferredNetwork = bound.network
                            )
                            if (hit != null) break
                        }
                        if (hit == null) delay(250)
                    }
                    val targetPeer = (hit ?: SharePeer(
                        id = "${bound.gatewayIp}:$portHint",
                        name = ssid,
                        ip = bound.gatewayIp,
                        port = portHint,
                        source = PeerSource.HOTSPOT,
                        ssid = ssid,
                        passphrase = passphrase,
                        boundNetwork = bound.network
                    )).copy(boundNetwork = bound.network)

                    _state.update { st ->
                        st.copy(
                            linkingHotspot = false,
                            readyDirectPeer = targetPeer,
                            lanPeers = (listOf(targetPeer) + st.lanPeers).distinctBy { it.ip },
                            lastError = null,
                            stateTitle = "Connected to ${targetPeer.name}!",
                            statusDetail = "${targetPeer.ip}:${targetPeer.port} • Turbo Link ready"
                        )
                    }
                    if (_state.value.items.isNotEmpty()) {
                        sendToPeer(targetPeer)
                    } else {
                        showToast("Linked to ${targetPeer.name} — add files to send")
                    }
                    return@launch
                }

                _state.update {
                    it.copy(
                        linkingHotspot = false,
                        stateTitle = "Could not join $ssid",
                        statusDetail = "Tap Connect on the Wi-Fi prompt or join $ssid in Wi-Fi settings, then tap Detect Hotspot.",
                        lastError = "QR Hotspot join to $ssid timed out or was cancelled."
                    )
                }
            } else {
                // Legacy Android 5-9 fallback: probe gateways or guide user to connect in Wi-Fi settings
                _state.update {
                    it.copy(
                        linkingHotspot = true,
                        stateTitle = "Joining $ssid…",
                        statusDetail = "Connect to $ssid (Pass: $passphrase) if not auto-connected."
                    )
                }
                val legacyConnected = tryLegacyWifiConnect(ssid, passphrase)
                if (legacyConnected) {
                    delay(1800)
                    val gw = PeerDiscovery.probeGatewaysNow(ctx).firstOrNull()
                    if (gw != null) {
                        _state.update { st ->
                            st.copy(
                                linkingHotspot = false,
                                readyDirectPeer = gw,
                                lanPeers = (listOf(gw) + st.lanPeers).distinctBy { it.ip },
                                stateTitle = "Connected to ${gw.name}!"
                            )
                        }
                        if (_state.value.items.isNotEmpty()) sendToPeer(gw)
                        return@launch
                    }
                }
                _state.update {
                    it.copy(
                        linkingHotspot = false,
                        stateTitle = "Connect Wi-Fi to $ssid",
                        statusDetail = "Password: $passphrase — then tap Detect Hotspot."
                    )
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun tryLegacyWifiConnect(ssid: String, passphrase: String): Boolean {
        return try {
            val wm = ctx.applicationContext.getSystemService(android.content.Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
                ?: return false
            if (!wm.isWifiEnabled) wm.isWifiEnabled = true
            val cfg = android.net.wifi.WifiConfiguration().apply {
                SSID = "\"$ssid\""
                if (passphrase.isEmpty()) {
                    allowedKeyManagement.set(android.net.wifi.WifiConfiguration.KeyMgmt.NONE)
                } else {
                    preSharedKey = "\"$passphrase\""
                }
            }
            val netId = wm.addNetwork(cfg)
            if (netId == -1) return false
            wm.disconnect()
            val ok = wm.enableNetwork(netId, true)
            wm.reconnect()
            ok
        } catch (_: Throwable) {
            false
        }
    }

    private fun connectFromDirectQr(name: String, ip: String, port: Int) {
        if (_state.value.sending) {
            showToast("Transfer already running")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(
                    scanning = true,
                    lastError = null,
                    stateTitle = "Connecting via QR to $ip…",
                    statusDetail = "Probing receiver at $ip:$port"
                )
            }
            val ports = listOf(port, ShareNetwork.TRANSFER_PORT, ShareNetwork.TRANSFER_PORT + 1).distinct()
            val nets = ShareNetwork.allWifiNetworks(ctx)
            var hit: SharePeer? = null
            for (p in ports) {
                hit = ShareNetwork.probeReceiver(
                    context = ctx,
                    ip = ip,
                    port = p,
                    timeoutMs = 1100,
                    source = PeerSource.MANUAL,
                    preferredNetwork = nets.firstOrNull()
                )
                if (hit != null) break
            }
            val peer = hit ?: SharePeer(
                id = "$ip:$port",
                name = name,
                ip = ip,
                port = port,
                source = PeerSource.MANUAL,
                boundNetwork = nets.firstOrNull()
            )
            _state.update { st ->
                st.copy(
                    scanning = false,
                    readyDirectPeer = peer,
                    lanPeers = (listOf(peer) + st.lanPeers).distinctBy { it.ip },
                    stateTitle = "Found ${peer.name}!",
                    statusDetail = "${peer.ip}:${peer.port}"
                )
            }
            if (_state.value.items.isNotEmpty()) {
                sendToPeer(peer)
            } else {
                showToast("Ready: ${peer.name} — pick files to send")
            }
        }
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
                    statusDetail = "Opening Turbo Stream to ${peer.ip}:${peer.port}"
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
                                statusDetail = "Tap Accept on ${peer.name}."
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
                        val eta = if (prog.etaSeconds in 1..3600) " • ${prog.etaSeconds}s left" else ""
                        _state.update {
                            it.copy(
                                waitingForAccept = false,
                                progress = prog,
                                statusDetail = "${prog.currentName} • ${prog.percent}% • $speed$eta"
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

    // ---------- Browser Mode (with built-in Offline Hotspot!) ----------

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

            override fun onProgress(name: String, sent: Long, total: Long, speedBytesPerSec: Long) {
                if (_state.value.mode != MODE_BROWSER) return
                val pct = if (total > 0) ((sent * 100) / total).toInt() else 0
                val spd = if (speedBytesPerSec > 0) " • ${FileUtils.formatSize(speedBytesPerSec)}/s" else ""
                _state.update {
                    it.copy(
                        progress = TransferProgress(name, 1, 1, sent, total, speedBytesPerSec),
                        statusDetail = "Sending $name ($pct%$spd)"
                    )
                }
            }
        }

        try {
            val port = srv.start(ShareNetwork.BROWSER_PORT)
            webServer = srv
            val ifaces = ShareNetwork.nonP2pInterfaces(ctx)
            val primary = ifaces.firstOrNull()?.ip
            val qr = primary?.let { QrCode.renderBitmap("http://$it:$port", targetSizePx = 600) }
            _state.update {
                it.copy(
                    browserRunning = true,
                    browserPort = port,
                    localInterfaces = ifaces,
                    selectedInterfaceIp = primary,
                    qrBitmap = qr,
                    stateTitle = if (primary != null) "Web Share ready on port $port" else "Offline — start Local Hotspot below",
                    statusDetail = if (primary != null) {
                        "Open http://$primary:$port on any browser (same Wi-Fi/Hotspot)."
                    } else {
                        "No Wi-Fi router needed! Tap 'Create Offline Hotspot' below."
                    }
                )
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

    fun startBrowserOfflineHotspot() {
        if (!hotspotLink.isHotspotSupported()) {
            showToast("Requires Android 8+ — use System Hotspot or Wi-Fi")
            return
        }
        if (!WifiDirectController.hasPermissions(ctx)) {
            _state.update { it.copy(requestPermissionNonce = it.requestPermissionNonce + 1) }
            return
        }
        if (!_state.value.browserRunning) {
            startBrowser()
        }
        val port = _state.value.browserPort.takeIf { it > 0 } ?: ShareNetwork.BROWSER_PORT
        viewModelScope.launch {
            _state.update { it.copy(browserHotspotBusy = true, statusDetail = "Creating offline Wi-Fi hotspot…") }
            when (val res = hotspotLink.startOfflineHotspot(port)) {
                is HotspotLinkManager.HotspotStartResult.Started -> {
                    val creds = res.credentials
                    val url = "http://${creds.ip}:$port"
                    val wifiQr = QrCode.renderBitmap(creds.wifiQrPayload(), targetSizePx = 560)
                    val webQr = QrCode.renderBitmap(url, targetSizePx = 560)
                    val ifaces = ShareNetwork.nonP2pInterfaces(ctx)
                    _state.update {
                        it.copy(
                            browserHotspotBusy = false,
                            browserHotspotCreds = creds,
                            browserWifiQrBitmap = wifiQr,
                            qrBitmap = webQr,
                            localInterfaces = ifaces,
                            selectedInterfaceIp = creds.ip,
                            stateTitle = "Offline Hotspot + Web Share Active",
                            statusDetail = "1) Connect other phone to Wi-Fi QR  2) Open $url"
                        )
                    }
                }
                is HotspotLinkManager.HotspotStartResult.Failed -> {
                    _state.update {
                        it.copy(
                            browserHotspotBusy = false,
                            statusDetail = res.reason
                        )
                    }
                    refreshBrowserInterfaces()
                }
            }
        }
    }

    fun stopBrowserHotspot() {
        hotspotLink.stopOfflineHotspot()
        _state.update {
            it.copy(
                browserHotspotCreds = null,
                browserWifiQrBitmap = null
            )
        }
        refreshBrowserInterfaces()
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
                qrBitmap = QrCode.renderBitmap(url, targetSizePx = 600),
                statusDetail = "Open $url on another phone or PC browser."
            )
        }
    }

    fun refreshBrowserInterfaces() {
        val ifaces = ShareNetwork.nonP2pInterfaces(ctx)
        val hotspotIp = _state.value.browserHotspotCreds?.ip
        val selected = _state.value.selectedInterfaceIp?.takeIf { ip -> ifaces.any { it.ip == ip } || ip == hotspotIp }
            ?: hotspotIp
            ?: ifaces.firstOrNull()?.ip
        val port = _state.value.browserPort
        val qr = if (port > 0 && selected != null) QrCode.renderBitmap("http://$selected:$port", targetSizePx = 600) else null
        _state.update {
            it.copy(
                localInterfaces = ifaces,
                selectedInterfaceIp = selected,
                qrBitmap = qr,
                stateTitle = if (selected != null) "Web Share ready on port $port" else "Offline — start Local Hotspot below",
                statusDetail = if (selected != null) {
                    "Ready — open http://$selected:$port on any browser."
                } else {
                    "No Wi-Fi router needed! Tap 'Create Offline Hotspot' below."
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
                browserHotspotCreds = null,
                browserWifiQrBitmap = null,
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
        hotspotLink.stopOfflineHotspot()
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
        try { wifiWatcher?.close() } catch (_: Throwable) {}
        wifiWatcher = null
        cancelOngoingTasks(stopGroup = true)
        stopBrowserInternal()
        direct.close()
    }
}
