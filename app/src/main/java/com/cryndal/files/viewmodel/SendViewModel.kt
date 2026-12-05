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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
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
                val msg = "Connected" + (if (groupOwnerIp != null) " to $groupOwnerIp" else "") +
                    ".\nFinding the other phone…"
                _state.update { it.copy(stateText = msg) }
                sendToDirect(groupOwnerIp)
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
            if (_state.value.mode == MODE_BROWSER && browser != null) {
                restartBrowser()
            }
        }
    }

    fun removeFile(file: File) {
        val updated = _state.value.files.filterNot { it.absolutePath == file.absolutePath }
        _state.update { it.copy(files = updated) }
        if (_state.value.mode == MODE_BROWSER && browser != null) {
            restartBrowser()
        }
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
                localIp = NetHelper.localIp()
            )
        }
    }

    private fun stopModeWork(prevMode: Int) {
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
        val alreadyConnected = alreadyIp != null && device.status == WifiP2pDevice.CONNECTED
        _state.update { it.copy(stateText = "Connecting to $name…") }
        if (alreadyConnected) {
            sendToDirect(alreadyIp)
        } else {
            direct.connect(device)
        }
    }

    private fun sendToDirect(ownerIp: String?) {
        val initMsg = "Connected" + (if (ownerIp != null) " to $ownerIp" else "") +
            ".\nLooking for the receiving phone…"
        _state.update { it.copy(stateText = initMsg) }

        viewModelScope.launch(Dispatchers.IO) {
            val udp = Discover.find(2500)
            var receiver: DiscoveredDevice? = null
            for (d in udp) {
                receiver = probeOne(d.ip, d.port)
                if (receiver != null) break
            }
            if (receiver == null) {
                receiver = scanForReceiver(ownerIp)
            }

            if (receiver == null) {
                val tried = lastProbeCount
                _state.update {
                    it.copy(
                        stateText = "Connected, but the other phone is not answering.\n" +
                            "Tried $tried addresses.\n" +
                            "On that phone: open Received, keep it on screen, " +
                            "then tap this phone's name again to retry."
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

    private fun scanForReceiver(ownerIp: String?): DiscoveredDevice? {
        val ips = LinkedHashSet<String>()
        val subnets = LinkedHashSet<String>()

        if (ownerIp != null && ownerIp.indexOf('.') > 0) {
            ips.add(ownerIp)
            subnets.add(ownerIp.substring(0, ownerIp.lastIndexOf('.') + 1))
        }
        subnets.add("192.168.49.")
        for (ip in NetHelper.p2pIps()) addSubnet(subnets, ip)
        for (ip in NetHelper.wifiIps()) addSubnet(subnets, ip)

        for (subnet in subnets) {
            for (host in 1..254) ips.add("$subnet$host")
        }

        val found = AtomicReference<DiscoveredDevice?>()
        val left = AtomicInteger(ips.size)
        val deadline = System.currentTimeMillis() + 12_000
        val pool = Executors.newFixedThreadPool(48)

        for (ip in ips) {
            pool.execute {
                try {
                    if (found.get() != null) return@execute
                    for (port in DIRECT_PORT_BASE until DIRECT_PORT_BASE + 10) {
                        if (found.get() != null || System.currentTimeMillis() > deadline) return@execute
                        val d = probeOne(ip, port)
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
                Thread.sleep(120)
            } catch (_: InterruptedException) {
                break
            }
        }
        pool.shutdownNow()
        lastProbeCount = ips.size
        return found.get()
    }

    private fun addSubnet(set: MutableSet<String>, ip: String?) {
        if (ip == null) return
        val dot = ip.lastIndexOf('.')
        if (dot > 0) set.add(ip.substring(0, dot + 1))
    }

    private fun probeOne(ip: String, port: Int): DiscoveredDevice? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL("http://$ip:$port/info").openConnection() as HttpURLConnection).apply {
                connectTimeout = 350
                readTimeout = 350
                useCaches = false
                setRequestProperty("Connection", "close")
            }
            if (c.responseCode != 200) return null
            val line = BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { it.readLine() }
            if (line != null && line.startsWith("CRYNDAL|")) {
                DiscoveredDevice(line.substring(8).trim(), ip, port)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    // ---------- LAN ----------

    fun startLanScan() {
        _state.update { it.copy(scanning = true, lanDevices = emptyList()) }
        viewModelScope.launch(Dispatchers.IO) {
            val found = Discover.find(8000)
            _state.update { st ->
                if (st.mode == MODE_LAN) {
                    st.copy(scanning = false, lanDevices = found)
                } else {
                    st.copy(scanning = false)
                }
            }
        }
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
        if (browser != null && _state.value.browserPort > 0) return
        stopBrowserInternal()

        val srv = ShareServer()
        for (f in _state.value.files) srv.add(f)
        srv.listener = object : ShareServer.Listener {
            override fun onLog(line: String) {
                if (_state.value.mode == MODE_BROWSER) {
                    _state.update { it.copy(statusText = line) }
                }
            }

            override fun onProgress(name: String, sent: Long, total: Long) {
                if (_state.value.mode != MODE_BROWSER) return
                val pct = if (total > 0) ((sent * 100) / total).toInt() else 0
                _state.update {
                    it.copy(
                        progress = pct,
                        statusText = "Downloading $name  $pct%"
                    )
                }
            }
        }
        try {
            val port = srv.start()
            browser = srv
            val ip = NetHelper.localIp()
            val link = "http://${ip ?: "127.0.0.1"}:$port"
            val qr = QrCode.renderBitmap(link)
            _state.update {
                it.copy(
                    browserRunning = true,
                    browserPort = port,
                    localIp = ip,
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
                    qrBitmap = null,
                    stateText = "Server could not start: ${e.message}",
                    statusText = "Server could not start: ${e.message}"
                )
            }
        }
    }

    private fun runSelfTest(port: Int): String {
        return try {
            val c = (URL("http://127.0.0.1:$port/info").openConnection() as HttpURLConnection).apply {
                connectTimeout = 1500
                readTimeout = 1500
            }
            val code = c.responseCode
            val line = BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { it.readLine() }
            c.disconnect()
            if (code == 200 && line != null && line.startsWith("CRYNDAL|")) {
                "Server test PASSED - the phone's network is OK."
            } else {
                "Server test FAILED (HTTP $code)."
            }
        } catch (e: Exception) {
            "Server test FAILED: ${e.message}\n" +
                "A firewall or network-permission app may be blocking Cryndal Files. Allow network for this app."
        }
    }

    fun stopBrowser() {
        stopBrowserInternal()
        _state.update {
            it.copy(
                browserRunning = false,
                browserPort = -1,
                qrBitmap = null,
                stateText = "Server stopped",
                statusText = "Server stopped",
                progress = null
            )
        }
    }

    private fun restartBrowser() {
        stopBrowserInternal()
        startBrowser()
    }

    private fun stopBrowserInternal() {
        browser?.stop()
        browser = null
    }

    // ---------- Transfer ----------

    private suspend fun sendAll(ip: String, port: Int, targetName: String) {
        val queue = _state.value.files.toList()
        if (queue.isEmpty()) return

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
                    if (f.isDirectory) {
                        val zip = File(ctx.cacheDir, "${f.name}.zip")
                        if (zip.exists()) zip.delete()
                        ArchiveHelper.zipFolder(f, zip)
                        try {
                            upload(ip, port, zip, zip.name)
                        } finally {
                            zip.delete()
                        }
                    } else {
                        upload(ip, port, f, f.name)
                    }
                    ok++
                } catch (e: Exception) {
                    failed.add("${f.name} (${e.message})")
                }
            }
        }

        _state.update {
            if (failed.isEmpty()) {
                it.copy(
                    sending = false,
                    progress = 100,
                    statusText = "Sent $ok file(s) to $targetName. They are in Download/CryndalShare on that phone.",
                    stateText = "Sent $ok file(s).\nSaved in Download/CryndalShare on that phone.",
                    toastMessage = "Sent to $targetName"
                )
            } else {
                val failText = failed.joinToString(", ")
                it.copy(
                    sending = false,
                    progress = 100,
                    statusText = "Sent $ok file(s). Failed: $failText",
                    stateText = "Sent $ok file(s).\nFailed: $failText",
                    toastMessage = "Some files failed"
                )
            }
        }
    }

    private fun upload(ip: String, port: Int, f: File, sendName: String) {
        val url = "http://$ip:$port/upload?name=${URLEncoder.encode(sendName, "UTF-8")}"
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 120_000
        }
        val len = f.length()
        c.setFixedLengthStreamingMode(len)
        c.setRequestProperty("Content-Type", "application/octet-stream")

        BufferedInputStream(FileInputStream(f), 64 * 1024).use { input ->
            c.outputStream.use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var lastPost = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    done += n
                    val now = System.currentTimeMillis()
                    if (now - lastPost > 200) {
                        lastPost = now
                        val pct = if (len > 0) ((done * 100) / len).toInt() else 0
                        _state.update {
                            it.copy(
                                progress = pct,
                                statusText = "Sending ${f.name}  $pct%  (${FileUtils.formatSize(done)} / ${FileUtils.formatSize(len)})"
                            )
                        }
                    }
                }
                out.flush()
            }
        }
        val code = c.responseCode
        c.disconnect()
        if (code != 200) throw Exception("HTTP $code")
    }

    override fun onCleared() {
        super.onCleared()
        direct.close()
        stopBrowserInternal()
    }
}
