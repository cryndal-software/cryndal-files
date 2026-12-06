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
import com.cryndal.files.data.ArchiveHelper
import com.cryndal.files.data.FileUtils
import com.cryndal.files.transfer.Discover
import com.cryndal.files.transfer.DiscoveredDevice
import com.cryndal.files.transfer.NetHelper
import com.cryndal.files.transfer.QrCode
import com.cryndal.files.transfer.ShareServer
import com.cryndal.files.transfer.WifiDirectManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

data class SendUiState(
    val mode: Int = 0, // 0=Wi-Fi Direct, 1=Wi-Fi, 2=Browser
    val files: List<File> = emptyList(),
    val peers: List<WifiP2pDevice> = emptyList(),
    val lanDevices: List<DiscoveredDevice> = emptyList(),
    val scanning: Boolean = false,
    val sending: Boolean = false,
    val stateText: String = "",
    val statusText: String = "",
    val progress: Int? = null,
    val browserRunning: Boolean = false,
    val browserPort: Int = -1,
    val localIp: String? = null,
    val alternateUrls: List<String> = emptyList(),
    val qrBitmap: Bitmap? = null,
    val requestPermissionNonce: Int = 0,
    val toastMessage: String? = null
)

class SendViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        const val MODE_DIRECT = 0
        const val MODE_LAN = 1
        const val MODE_BROWSER = 2
        const val DIRECT_PORT_BASE = 8090
    }

    private val ctx get() = getApplication<Application>()
    private val direct = WifiDirectManager(ctx)
    private var browser: ShareServer? = null
    private var directTransferJob: Job? = null
    private var lanScanJob: Job? = null
    @Volatile
    private var lastProbeCount = 0

    private val _state = MutableStateFlow(
        SendUiState(localIp = NetHelper.localIp())
    )
    val state: StateFlow<SendUiState> = _state.asStateFlow()

    init {
        direct.listener = object : WifiDirectManager.Listener {
            override fun onPeers(peers: List<WifiP2pDevice>) {
                val filtered = ArrayList<WifiP2pDevice>()
                val byAddress = LinkedHashMap<String, WifiP2pDevice>()
                val seenNames = HashSet<String>()
                for (d in peers) {
                    if (d.status != WifiP2pDevice.AVAILABLE &&
                        d.status != WifiP2pDevice.INVITED &&
                        d.status != WifiP2pDevice.CONNECTED
                    ) continue
                    val addr = d.deviceAddress ?: ""
                    if (byAddress.containsKey(addr)) continue
                    val nm = d.deviceName?.trim() ?: ""
                    if (nm.isNotEmpty() && !seenNames.add(nm)) continue
                    byAddress[addr] = d
                    filtered.add(d)
                }
                _state.update { it.copy(peers = filtered, scanning = false) }
            }

            override fun onConnected(groupOwnerIp: String?, isGroupOwner: Boolean) {
                if (_state.value.mode != MODE_DIRECT) return
                if (_state.value.files.isEmpty() || _state.value.sending) return
                val msg = "Connected" + (if (groupOwnerIp != null) " to $groupOwnerIp" else "") +
                    ".\nFinding the other phone…"
                _state.update { it.copy(stateText = msg) }
                sendToDirect(groupOwnerIp, isGroupOwner)
            }

            override fun onState(text: String) {
                if (_state.value.mode == MODE_DIRECT) {
                    _state.update { it.copy(stateText = text) }
                }
            }
        }
    }

    fun initWithPaths(paths: List<String>) {
        if (paths.isNotEmpty()) {
            addPaths(paths)
        }
        startDirectScan()
    }

    fun syncPaths(paths: List<String>) {
        val next = ArrayList<File>()
        for (p in paths) {
            val f = File(p)
            if (f.exists() && next.none { it.absolutePath == f.absolutePath }) {
                next.add(f)
            }
        }
        _state.update { it.copy(files = next) }
        browser?.setFiles(next)
    }

    fun addPaths(paths: List<String>) {
        val current = _state.value.files.toMutableList()
        var added = false
        for (p in paths) {
            val f = File(p)
            if (f.exists() && current.none { it.absolutePath == f.absolutePath }) {
                current.add(f)
                added = true
            }
        }
        if (added) {
            _state.update { it.copy(files = current) }
            browser?.setFiles(current)
        }
    }

    fun removeFile(file: File) {
        val updated = _state.value.files.filterNot { it.absolutePath == file.absolutePath }
        _state.update { it.copy(files = updated) }
        browser?.setFiles(updated)
    }

    fun clearToast() {
        _state.update { it.copy(toastMessage = null) }
    }

    fun showToast(msg: String) {
        _state.update { it.copy(toastMessage = msg) }
    }

    fun setMode(newMode: Int) {
        val cur = _state.value.mode
        if (newMode == cur && (newMode != MODE_BROWSER || browser != null)) {
            when (newMode) {
                MODE_DIRECT -> startDirectScan()
                MODE_LAN -> startLanScan()
                else -> startBrowser()
            }
            return
        }
        stopModeWork(cur)
        _state.update {
            it.copy(
                mode = newMode,
                scanning = false,
                stateText = "",
                statusText = "",
                progress = null,
                localIp = NetHelper.localIp(),
                alternateUrls = emptyList()
            )
        }
        when (newMode) {
            MODE_DIRECT -> startDirectScan()
            MODE_LAN -> startLanScan()
            MODE_BROWSER -> startBrowser()
        }
    }

    private fun stopModeWork(prevMode: Int) {
        directTransferJob?.cancel()
        lanScanJob?.cancel()
        direct.stop()
        if (prevMode == MODE_DIRECT) direct.removeGroup()
        stopBrowserInternal()
    }

    // ---------- Direct ----------

    fun startDirectScan() {
        if (!direct.isSupported()) {
            _state.update {
                it.copy(
                    scanning = false,
                    stateText = "This phone has no Wi-Fi Direct. Use the Wi-Fi tab instead."
                )
            }
            return
        }
        if (!WifiDirectManager.hasPermissions(ctx)) {
            _state.update {
                it.copy(
                    stateText = "Allow nearby devices permission, then tap Scan.",
                    requestPermissionNonce = it.requestPermissionNonce + 1
                )
            }
            return
        }
        direct.start()
        direct.scan()
        _state.update {
            it.copy(
                scanning = true,
                stateText = "Searching for phones near you…"
            )
        }
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) {
            startDirectScan()
        } else {
            _state.update {
                it.copy(stateText = "Permission denied. Wi-Fi Direct needs \"Nearby devices\".")
            }
        }
    }

    fun connectAndSendDirect(device: WifiP2pDevice) {
        if (_state.value.sending) {
            showToast("Already sending…")
            return
        }
        val name = device.deviceName?.trim()?.takeIf { it.isNotEmpty() } ?: device.deviceAddress ?: "Phone"
        val alreadyIp = direct.lastOwnerIp
        val alreadyConnected = (alreadyIp != null || direct.lastIsGroupOwner) &&
            device.status == WifiP2pDevice.CONNECTED
        _state.update { it.copy(stateText = "Connecting to $name…") }
        if (alreadyConnected) {
            sendToDirect(alreadyIp, isGroupOwner = direct.lastIsGroupOwner)
        } else {
            direct.connect(device)
        }
    }

    private fun sendToDirect(ownerIp: String?, isGroupOwner: Boolean) {
        if (directTransferJob?.isActive == true || _state.value.sending) return
        val initMsg = "Connected" + (if (ownerIp != null) " to $ownerIp" else "") +
            ".\nLooking for the receiving phone…"
        _state.update { it.copy(stateText = initMsg, statusText = "Looking for receiving phone…") }

        directTransferJob = viewModelScope.launch(Dispatchers.IO) {
            var receiver: DiscoveredDevice? = null

            // Allow Wi-Fi Direct DHCP/interface a moment to finish coming up
            delay(500)

            // 1) Fast path: probe the Group Owner directly (with retries) if we are the client
            if (!isGroupOwner && !ownerIp.isNullOrBlank()) {
                for (attempt in 0 until 4) {
                    receiver = probePorts(ownerIp, DIRECT_PORT_BASE until DIRECT_PORT_BASE + 5, 700)
                    if (receiver != null) break
                    delay(600)
                }
            }

            // 2) Interface-bound UDP discovery with unicast hints (ownerIp + ARP neighbors)
            if (receiver == null) {
                val hints = ArrayList<String>()
                if (!ownerIp.isNullOrBlank() && !isGroupOwner) hints.add(ownerIp)
                for (arp in NetHelper.readArpIps()) {
                    if (arp !in hints) hints.add(arp)
                }
                val udp = Discover.find(2500, extraHosts = hints)
                for (d in udp) {
                    receiver = probePorts(d.ip, d.port..d.port, 800) ?: d
                    break
                }
            }

            // 3) Check ARP neighbors directly on port 8090..8094
            if (receiver == null) {
                for (arp in NetHelper.readArpIps()) {
                    if (arp == ownerIp && isGroupOwner) continue
                    receiver = probePorts(arp, DIRECT_PORT_BASE until DIRECT_PORT_BASE + 5, 600)
                    if (receiver != null) break
                }
            }

            // 4) Subnet scan on P2P + Wi-Fi subnets
            if (receiver == null) {
                receiver = scanForReceiver(ownerIp, isGroupOwner)
            }

            if (receiver == null) {
                val tried = lastProbeCount
                _state.update {
                    it.copy(
                        stateText = "Connected, but the other phone is not answering.\n" +
                            "Tried $tried addresses.\n" +
                            "On that phone: open Received, keep it on screen, then tap its name again to retry.",
                        statusText = "Connected, but the receiving phone did not answer. Keep Received open on the other phone and retry."
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(stateText = "Receiver found at ${receiver.ip}:${receiver.port}.\nSending now…")
            }
            sendAll(receiver.ip, receiver.port, "Wi-Fi Direct")
        }
    }

    private fun scanForReceiver(ownerIp: String?, isGroupOwner: Boolean): DiscoveredDevice? {
        val ips = LinkedHashSet<String>()
        val subnets = LinkedHashSet<String>()
        val myIps = NetHelper.localIps().toSet()

        if (!isGroupOwner && !ownerIp.isNullOrBlank() && ownerIp.indexOf('.') > 0) {
            ips.add(ownerIp)
            subnets.add(ownerIp.substring(0, ownerIp.lastIndexOf('.') + 1))
        }
        subnets.add("192.168.49.")
        for (ip in NetHelper.p2pIps()) addSubnet(subnets, ip)
        for (ip in NetHelper.wifiIps()) addSubnet(subnets, ip)

        for (subnet in subnets) {
            for (host in 1..254) {
                val ip = "$subnet$host"
                if (ip !in myIps) ips.add(ip)
            }
        }

        val found = AtomicReference<DiscoveredDevice?>()
        val left = AtomicInteger(ips.size)
        val deadline = System.currentTimeMillis() + 12_000
        val pool = Executors.newFixedThreadPool(64)

        for (ip in ips) {
            pool.execute {
                try {
                    if (found.get() != null) return@execute
                    for (port in DIRECT_PORT_BASE until DIRECT_PORT_BASE + 4) {
                        if (found.get() != null || System.currentTimeMillis() > deadline) return@execute
                        val d = probeOne(ip, port, 450)
                        if (d != null) {
                            found.compareAndSet(null, d)
                            return@execute
                        }
                    }
                } finally {
                    left.decrementAndGet()
                }
            }
        }

        while (found.get() == null && left.get() > 0 && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(100)
            } catch (_: InterruptedException) {
                break
            }
        }
        pool.shutdownNow()
        lastProbeCount = ips.size
        return found.get()
    }

    private fun probePorts(ip: String, ports: IntRange, timeoutMs: Int): DiscoveredDevice? {
        for (p in ports) {
            val d = probeOne(ip, p, timeoutMs)
            if (d != null) return d
        }
        return null
    }

    private fun addSubnet(set: MutableSet<String>, ip: String?) {
        if (ip == null) return
        val dot = ip.lastIndexOf('.')
        if (dot > 0) set.add(ip.substring(0, dot + 1))
    }

    /** Asks /info once over a network-bound socket. Returns the device when a Cryndal receiver answers. */
    private fun probeOne(ip: String, port: Int, timeoutMs: Int = 500): DiscoveredDevice? {
        return try {
            NetHelper.openSocket(ctx, ip, port, timeoutMs, timeoutMs).use { sock ->
                val out = sock.getOutputStream()
                out.write("GET /info HTTP/1.1\r\nHost: $ip:$port\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                out.flush()
                val raw = sock.getInputStream().bufferedReader(Charsets.UTF_8).readText()
                val body = raw.substringAfter("\r\n\r\n", "")
                val line = body.lineSequence().firstOrNull()?.trim()
                if (line != null && line.startsWith("CRYNDAL|")) {
                    DiscoveredDevice(line.substring(8).trim(), ip, port)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    // ---------- LAN ----------

    fun startLanScan() {
        lanScanJob?.cancel()
        _state.update {
            it.copy(
                scanning = true,
                lanDevices = emptyList(),
                stateText = "Looking for phones on this Wi-Fi…"
            )
        }
        lanScanJob = viewModelScope.launch(Dispatchers.IO) {
            val found = Discover.find(3500, extraHosts = NetHelper.readArpIps()).toMutableList()
            if (found.isEmpty()) {
                // Fallback for routers/hotspots that drop UDP broadcast (AP isolation): quick TCP probe on 8090..8092
                val subnetHits = scanLanSubnetQuick()
                for (hit in subnetHits) {
                    if (found.none { it.ip == hit.ip }) found.add(hit)
                }
            }
            _state.update { st ->
                if (st.mode == MODE_LAN) {
                    st.copy(
                        scanning = false,
                        lanDevices = found,
                        stateText = if (found.isEmpty()) "No phone found yet." else "Tap a phone below to send."
                    )
                } else {
                    st.copy(scanning = false)
                }
            }
        }
    }

    private fun scanLanSubnetQuick(): List<DiscoveredDevice> {
        val myIps = NetHelper.localIps()
        val targets = LinkedHashSet<String>()
        val subnets = LinkedHashSet<String>()
        for (ip in myIps) addSubnet(subnets, ip)
        for (subnet in subnets) {
            for (host in 1..254) {
                val candidate = "$subnet$host"
                if (candidate !in myIps) targets.add(candidate)
            }
        }
        if (targets.isEmpty()) return emptyList()

        val found = java.util.Collections.synchronizedList(ArrayList<DiscoveredDevice>())
        val left = AtomicInteger(targets.size)
        val deadline = System.currentTimeMillis() + 3500
        val pool = Executors.newFixedThreadPool(64)
        for (ip in targets) {
            pool.execute {
                try {
                    for (port in DIRECT_PORT_BASE until DIRECT_PORT_BASE + 3) {
                        if (System.currentTimeMillis() > deadline) return@execute
                        val d = probeOne(ip, port, 300)
                        if (d != null) {
                            found.add(d)
                            return@execute
                        }
                    }
                } finally {
                    left.decrementAndGet()
                }
            }
        }
        while (left.get() > 0 && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(80) } catch (_: InterruptedException) { break }
        }
        pool.shutdownNow()
        return found.toList()
    }

    fun sendToManual(ip: String, port: Int) {
        if (_state.value.sending) {
            showToast("Already sending…")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            sendAll(ip, port, "Wi-Fi")
        }
    }

    fun sendToLanDevice(device: DiscoveredDevice) {
        if (_state.value.sending) {
            showToast("Already sending…")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            sendAll(device.ip, device.port, device.name)
        }
    }

    // ---------- Browser ----------

    fun startBrowser() {
        if (browser != null && _state.value.browserPort > 0) {
            browser?.setFiles(_state.value.files)
            return
        }
        stopBrowserInternal()

        val srv = ShareServer()
        srv.setFiles(_state.value.files)
        srv.listener = object : ShareServer.Listener {
            override fun onLog(line: String) {
                if (_state.value.mode == MODE_BROWSER) {
                    _state.update { it.copy(statusText = line) }
                }
            }

            override fun onProgress(name: String, sent: Long, total: Long) {
                if (_state.value.mode != MODE_BROWSER) return
                val pct = if (total > 0) ((sent * 100) / total).toInt().coerceIn(0, 100) else 0
                _state.update {
                    it.copy(
                        progress = pct,
                        statusText = "Sending $name  $pct%"
                    )
                }
            }
        }
        try {
            val port = srv.start()
            browser = srv
            val allIps = NetHelper.localIps()
            val primaryIp = NetHelper.localIp() ?: allIps.firstOrNull()
            val link = "http://${primaryIp ?: "127.0.0.1"}:$port"
            val alternates = allIps
                .filter { it != primaryIp }
                .map { "http://$it:$port" }
            val qr = QrCode.renderBitmap(link)
            _state.update {
                it.copy(
                    browserRunning = true,
                    browserPort = port,
                    localIp = primaryIp,
                    alternateUrls = alternates,
                    qrBitmap = qr,
                    stateText = "Server running on port $port.\nTesting the server…"
                )
            }
            viewModelScope.launch(Dispatchers.IO) {
                val result = runSelfTest(port)
                if (_state.value.mode == MODE_BROWSER) {
                    _state.update { it.copy(stateText = result, statusText = result) }
                }
            }
        } catch (e: Exception) {
            browser = null
            _state.update {
                it.copy(
                    browserRunning = false,
                    browserPort = -1,
                    alternateUrls = emptyList(),
                    qrBitmap = null,
                    stateText = "Server could not start: ${e.message}",
                    statusText = "Server could not start: ${e.message}"
                )
            }
        }
    }

    private fun runSelfTest(port: Int): String {
        return try {
            NetHelper.openSocket(ctx, "127.0.0.1", port, 1500, 1500).use { sock ->
                val out = sock.getOutputStream()
                out.write("GET /info HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                out.flush()
                val raw = sock.getInputStream().bufferedReader(Charsets.UTF_8).readText()
                val statusLine = raw.lineSequence().firstOrNull() ?: ""
                val body = raw.substringAfter("\r\n\r\n", "")
                if (statusLine.contains(" 200 ") && body.startsWith("CRYNDAL|")) {
                    "Server ready - open the link above on your PC or other phone."
                } else {
                    "Server test FAILED ($statusLine)."
                }
            }
        } catch (e: Exception) {
            "Server test FAILED: ${e.message}"
        }
    }

    fun stopBrowser() {
        stopBrowserInternal()
        _state.update {
            it.copy(
                browserRunning = false,
                browserPort = -1,
                alternateUrls = emptyList(),
                qrBitmap = null,
                stateText = "Server stopped",
                statusText = "Server stopped",
                progress = null
            )
        }
    }

    private fun stopBrowserInternal() {
        browser?.stop()
        browser = null
    }

    // ---------- Transfer ----------

    private suspend fun sendAll(ip: String, port: Int, targetName: String) {
        val queue = _state.value.files.toList()
        if (queue.isEmpty()) {
            _state.update { it.copy(toastMessage = "Add a file first") }
            return
        }

        _state.update {
            it.copy(
                sending = true,
                progress = 0,
                statusText = "Sending to $targetName…",
                stateText = "Sending to $targetName…"
            )
        }

        var ok = 0
        val failed = ArrayList<String>()
        withContext(Dispatchers.IO) {
            for (i in queue.indices) {
                val f = queue[i]
                val idx = i + 1
                _state.update {
                    it.copy(
                        statusText = "Sending $idx/${queue.size}: ${f.name}",
                        stateText = "Sending $idx of ${queue.size}\n${f.name}"
                    )
                }
                try {
                    if (!f.exists()) throw Exception("File does not exist")
                    if (f.isDirectory) {
                        val zip = File(ctx.cacheDir, "${f.name}.zip")
                        if (zip.exists()) zip.delete()
                        ArchiveHelper.zipFolder(f, zip)
                        try {
                            uploadSocket(ip, port, zip, zip.name, f.name)
                        } finally {
                            zip.delete()
                        }
                    } else {
                        uploadSocket(ip, port, f, f.name, f.name)
                    }
                    ok++
                } catch (e: Exception) {
                    failed.add("${f.name} (${e.message ?: "error"})")
                }
            }
        }

        _state.update {
            if (failed.isEmpty()) {
                it.copy(
                    sending = false,
                    progress = 100,
                    statusText = "Sent $ok file(s) to $targetName. Saved in Download/CryndalShare on that phone.",
                    stateText = "Sent $ok file(s).\nSaved in Download/CryndalShare on that phone.",
                    toastMessage = "Sent to $targetName"
                )
            } else {
                val failText = failed.joinToString(", ")
                it.copy(
                    sending = false,
                    progress = 100,
                    statusText = "Sent $ok/${queue.size}. Failed: $failText",
                    stateText = "Sent $ok/${queue.size}.\nFailed: $failText",
                    toastMessage = "Transfer error"
                )
            }
        }
    }

    private fun uploadSocket(ip: String, port: Int, f: File, sendName: String, displayName: String) {
        if (!f.canRead()) throw Exception("Permission denied reading ${f.name}")
        val len = f.length()
        val encoded = URLEncoder.encode(sendName, "UTF-8")
        NetHelper.openSocket(ctx, ip, port, 8000, 120_000).use { sock ->
            val out = BufferedOutputStream(sock.getOutputStream(), 64 * 1024)
            val headers = "POST /upload?name=$encoded HTTP/1.1\r\n" +
                "Host: $ip:$port\r\n" +
                "Content-Type: application/octet-stream\r\n" +
                "Content-Length: $len\r\n" +
                "Connection: close\r\n\r\n"
            out.write(headers.toByteArray(Charsets.UTF_8))

            FileInputStream(f).use { input ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var lastPost = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    done += n
                    val now = System.currentTimeMillis()
                    if (now - lastPost > 150 || done == len) {
                        lastPost = now
                        val pct = if (len > 0) ((done * 100) / len).toInt().coerceIn(0, 100) else 100
                        _state.update {
                            it.copy(
                                progress = pct,
                                statusText = "Sending $displayName  $pct%  (${FileUtils.formatSize(done)} / ${FileUtils.formatSize(len)})"
                            )
                        }
                    }
                }
            }
            out.flush()

            val resp = readHttpResponse(sock.getInputStream())
            if (resp.code != 200) {
                val reason = resp.body.ifBlank { "HTTP ${resp.code}" }
                throw Exception(reason)
            }
        }
    }

    private data class HttpResp(val code: Int, val body: String)

    private fun readHttpResponse(input: InputStream): HttpResp {
        val statusLine = readLine(input) ?: return HttpResp(0, "Empty response")
        val code = statusLine.split(" ").getOrNull(1)?.toIntOrNull() ?: 0
        var contentLength = -1
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            if (line.lowercase().startsWith("content-length:")) {
                contentLength = line.substring(15).trim().toIntOrNull() ?: -1
            }
        }
        val body = if (contentLength == 0) {
            ""
        } else {
            val bo = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            var left = if (contentLength > 0) contentLength else 4096
            while (left > 0) {
                val n = input.read(buf, 0, minOf(buf.size, left))
                if (n <= 0) break
                bo.write(buf, 0, n)
                left -= n
            }
            bo.toString("UTF-8").trim()
        }
        return HttpResp(code, body)
    }

    private fun readLine(input: InputStream): String? {
        val bo = ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c == -1) return if (bo.size() == 0) null else bo.toString("UTF-8")
            if (c == '\n'.code) break
            if (c != '\r'.code) bo.write(c)
            if (bo.size() > 8192) break
        }
        return bo.toString("UTF-8")
    }

    override fun onCleared() {
        super.onCleared()
        directTransferJob?.cancel()
        lanScanJob?.cancel()
        direct.close()
        stopBrowserInternal()
    }
}
