/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.NetworkInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Clean Wi-Fi Direct (P2P) session controller.
 * Clears stale P2P groups before forming/joining so cached sessions never hang.
 */
class WifiDirectController(private val context: Context) {

    interface Listener {
        fun onPeersChanged(peers: List<WifiP2pDevice>)
        fun onGroupConnected(groupOwnerIp: String?, isGroupOwner: Boolean)
        fun onStatusChanged(text: String)
    }

    private val handler = Handler(Looper.getMainLooper())
    private var manager: WifiP2pManager? = null
    private var channel: WifiP2pManager.Channel? = null
    private var receiver: BroadcastReceiver? = null
    private var registered = false

    @Volatile
    var connectedReported = false
        private set
    @Volatile
    var lastOwnerIp: String? = null
        private set
    @Volatile
    var lastIsGroupOwner: Boolean = false
        private set

    private var pollCount = 0
    var listener: Listener? = null

    init {
        try {
            manager = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
            channel = manager?.initialize(context, context.mainLooper, null)
        } catch (_: Throwable) {
            manager = null
            channel = null
        }
    }

    companion object {
        fun requiredPermissions(): Array<String> {
            return if (Build.VERSION.SDK_INT >= 33) {
                arrayOf("android.permission.NEARBY_WIFI_DEVICES")
            } else {
                arrayOf("android.permission.ACCESS_FINE_LOCATION")
            }
        }

        fun hasPermissions(context: Context): Boolean {
            return requiredPermissions().all {
                context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
            }
        }
    }

    fun isSupported(): Boolean {
        return manager != null && channel != null &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)
    }

    fun startListening() {
        if (!isSupported() || registered) return
        registered = true
        val rec = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                handleBroadcast(intent)
            }
        }
        receiver = rec
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(rec, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(rec, filter)
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleBroadcast(intent: Intent) {
        val m = manager ?: return
        val c = channel ?: return
        when (intent.action) {
            WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                m.requestPeers(c) { list ->
                    listener?.onPeersChanged(list?.deviceList?.toList() ?: emptyList())
                }
            }
            WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                @Suppress("DEPRECATION")
                val p2pInfo = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO, WifiP2pInfo::class.java)
                } else {
                    intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO)
                }
                @Suppress("DEPRECATION")
                val netInfo = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
                } else {
                    intent.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
                }
                if (p2pInfo?.groupFormed == false || netInfo?.isConnected == false) {
                    connectedReported = false
                }
                if (p2pInfo?.groupFormed == true && (p2pInfo.groupOwnerAddress?.hostAddress != null || p2pInfo.isGroupOwner)) {
                    reportConnected(p2pInfo.groupOwnerAddress?.hostAddress, p2pInfo.isGroupOwner)
                } else if (netInfo == null || netInfo.isConnected) {
                    pollConnectionInfo(0)
                }
            }
        }
    }

    private fun reportConnected(ownerIp: String?, isOwner: Boolean) {
        if (connectedReported) return
        connectedReported = true
        lastOwnerIp = ownerIp
        lastIsGroupOwner = isOwner
        handler.removeCallbacks(watchRunnable)
        listener?.onGroupConnected(ownerIp, isOwner)
    }

    @SuppressLint("MissingPermission")
    private fun pollConnectionInfo(attempt: Int) {
        val m = manager ?: return
        val c = channel ?: return
        m.requestConnectionInfo(c) { info ->
            val formed = info?.groupFormed == true
            val owner = info?.isGroupOwner == true
            val ip = info?.groupOwnerAddress?.hostAddress
            if (formed && (ip != null || owner)) {
                reportConnected(ip, owner)
                return@requestConnectionInfo
            }
            if (attempt < 16 && !connectedReported) {
                handler.postDelayed({ pollConnectionInfo(attempt + 1) }, 600)
            }
        }
    }

    /**
     * Clears any stale group first, then starts a fresh receiver group so peers can join cleanly.
     */
    @SuppressLint("MissingPermission")
    fun startReceiverGroup() {
        if (!isSupported()) {
            listener?.onStatusChanged("Wi-Fi Direct not supported on this device")
            return
        }
        startListening()
        val m = manager ?: return
        val c = channel ?: return
        m.requestGroupInfo(c) { existing ->
            if (existing != null) {
                m.removeGroup(c, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        handler.postDelayed({ createFreshGroup() }, 350)
                    }
                    override fun onFailure(reason: Int) {
                        handler.postDelayed({ createFreshGroup() }, 200)
                    }
                })
            } else {
                createFreshGroup()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createFreshGroup() {
        val m = manager ?: return
        val c = channel ?: return
        try {
            m.createGroup(c, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    listener?.onStatusChanged("Visible for Wi-Fi Direct")
                }

                override fun onFailure(reason: Int) {
                    val msg = when (reason) {
                        WifiP2pManager.BUSY -> "Wi-Fi Direct busy — toggle Wi-Fi if peer can't join"
                        else -> "Wi-Fi Direct ready (fallback Same Wi-Fi available)"
                    }
                    listener?.onStatusChanged(msg)
                }
            })
        } catch (t: Throwable) {
            listener?.onStatusChanged("Wi-Fi Direct error: ${t.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun scanPeers() {
        if (!isSupported()) {
            listener?.onStatusChanged("Wi-Fi Direct not supported — switch to Same Wi-Fi")
            return
        }
        startListening()
        listener?.onStatusChanged("Scanning nearby devices…")
        try {
            manager?.discoverPeers(channel, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    manager?.requestPeers(channel) { list ->
                        val items = list?.deviceList?.toList() ?: emptyList()
                        if (items.isNotEmpty()) listener?.onPeersChanged(items)
                    }
                }

                override fun onFailure(reason: Int) {
                    val hint = when (reason) {
                        WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct unsupported"
                        WifiP2pManager.BUSY -> "Wi-Fi Direct busy — tap Scan again"
                        else -> "Turn Wi-Fi & Location ON, then tap Scan"
                    }
                    listener?.onStatusChanged(hint)
                }
            })
        } catch (t: Throwable) {
            listener?.onStatusChanged("Scan error: ${t.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToPeer(device: WifiP2pDevice) {
        if (!isSupported()) return
        val m = manager ?: return
        val c = channel ?: return
        connectedReported = false
        lastOwnerIp = null

        fun doConnect() {
            val config = WifiP2pConfig().apply {
                deviceAddress = device.deviceAddress
                groupOwnerIntent = 0 // Prefer receiver to stay Group Owner (192.168.49.1)
            }
            try {
                m.connect(c, config, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        listener?.onStatusChanged("Connecting to ${device.deviceName ?: "device"}…")
                    }

                    override fun onFailure(reason: Int) {
                        listener?.onStatusChanged("Could not connect (code $reason). Retry or use Same Wi-Fi.")
                    }
                })
            } catch (t: Throwable) {
                listener?.onStatusChanged("Connect error: ${t.message}")
            }
            pollCount = 0
            handler.removeCallbacks(watchRunnable)
            handler.postDelayed(watchRunnable, 700)
        }

        // If device is stuck in an old stale group with a DIFFERENT peer, clear first.
        m.requestGroupInfo(c) { grp ->
            if (grp != null && grp.isGroupOwner && grp.clientList.none { it.deviceAddress == device.deviceAddress }) {
                m.removeGroup(c, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() { handler.postDelayed({ doConnect() }, 350) }
                    override fun onFailure(reason: Int) { doConnect() }
                })
            } else {
                doConnect()
            }
        }
    }

    private val watchRunnable = object : Runnable {
        override fun run() {
            pollCount++
            if (connectedReported || pollCount > 24) return
            pollConnectionInfo(0)
            handler.postDelayed(this, 750)
        }
    }

    fun removeGroup() {
        if (!isSupported()) return
        try {
            manager?.cancelConnect(channel, null)
            manager?.removeGroup(channel, null)
        } catch (_: Throwable) {}
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        if (registered && receiver != null) {
            try { context.unregisterReceiver(receiver) } catch (_: Throwable) {}
            registered = false
        }
        receiver = null
    }

    fun close() {
        stop()
        removeGroup()
        listener = null
    }
}
