/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.transfer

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
 * Wi-Fi Direct (P2P) helper: one phone creates a group, the other discovers and joins.
 */
class WifiDirectManager(private val context: Context) {

    interface Listener {
        fun onPeers(peers: List<WifiP2pDevice>)
        fun onConnected(groupOwnerIp: String?, isGroupOwner: Boolean)
        fun onState(text: String)
    }

    private var manager: WifiP2pManager? = null
    private var channel: WifiP2pManager.Channel? = null
    private var receiver: BroadcastReceiver? = null
    var listener: Listener? = null
    private var listening = false
    private var scanning = false
    var lastOwnerIp: String? = null
        private set
    var lastIsGroupOwner: Boolean = false
        private set
    private var connectedReported = false
    private val handler = Handler(Looper.getMainLooper())
    private var pollTries = 0

    init {
        try {
            manager = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
            manager?.let { m ->
                channel = m.initialize(context, context.mainLooper, null)
            }
        } catch (_: Throwable) {
            manager = null
            channel = null
        }
    }

    fun isSupported(): Boolean {
        return manager != null && channel != null &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)
    }

    companion object {
        fun permissions(): Array<String> {
            return if (Build.VERSION.SDK_INT >= 33) {
                arrayOf("android.permission.NEARBY_WIFI_DEVICES")
            } else {
                arrayOf("android.permission.ACCESS_FINE_LOCATION")
            }
        }

        fun hasPermissions(context: Context): Boolean {
            return permissions().all {
                context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
            }
        }
    }

    fun start() {
        if (!isSupported() || listening) return
        listening = true
        val rec = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                handle(i)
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
    private fun handle(i: Intent) {
        val m = manager ?: return
        val c = channel ?: return
        when (i.action) {
            WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                m.requestPeers(c) { list ->
                    scanning = false
                    val out = ArrayList<WifiP2pDevice>()
                    list?.deviceList?.let { out.addAll(it) }
                    listener?.onPeers(out)
                }
            }
            WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                @Suppress("DEPRECATION")
                val p2pInfo = if (Build.VERSION.SDK_INT >= 33) {
                    i.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO, WifiP2pInfo::class.java)
                } else {
                    i.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO)
                }
                @Suppress("DEPRECATION")
                val netInfo = if (Build.VERSION.SDK_INT >= 33) {
                    i.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)
                } else {
                    i.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO)
                }
                if (p2pInfo?.groupFormed == false || netInfo?.isConnected == false) {
                    connectedReported = false
                }
                if (p2pInfo?.groupFormed == true && (p2pInfo.groupOwnerAddress?.hostAddress != null || p2pInfo.isGroupOwner)) {
                    reportConnected(p2pInfo.groupOwnerAddress?.hostAddress, p2pInfo.isGroupOwner)
                } else if (netInfo == null || netInfo.isConnected) {
                    resolveConnection(0)
                }
            }
        }
    }

    private fun reportConnected(ip: String?, isOwner: Boolean) {
        if (!connectedReported) {
            connectedReported = true
            lastOwnerIp = ip
            lastIsGroupOwner = isOwner
            handler.removeCallbacks(watchRunnable)
            listener?.onConnected(ip, isOwner)
        }
    }

    @SuppressLint("MissingPermission")
    private fun resolveConnection(attempt: Int) {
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
            if (attempt < 14) {
                handler.postDelayed({ resolveConnection(attempt + 1) }, 700)
            } else if (attempt == 14 && !connectedReported) {
                listener?.onState("Could not get the other phone's address. Turn Wi-Fi off and on, then try again.")
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun scan() {
        if (!isSupported()) {
            listener?.onState("This phone has no Wi-Fi Direct")
            return
        }
        scanning = true
        listener?.onState("Searching for phones…")
        handler.postDelayed({ scanning = false }, 8000)
        try {
            manager?.discoverPeers(channel, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    // Request current peers immediately in case broadcast is delayed
                    try {
                        manager?.requestPeers(channel) { list ->
                            val out = ArrayList<WifiP2pDevice>()
                            list?.deviceList?.let { out.addAll(it) }
                            if (out.isNotEmpty()) {
                                scanning = false
                                listener?.onPeers(out)
                            }
                        }
                    } catch (_: Throwable) {}
                }

                override fun onFailure(reason: Int) {
                    scanning = false
                    listener?.onState("Search failed (code $reason). Turn Wi-Fi and Location on, then try again.")
                }
            })
        } catch (t: Throwable) {
            scanning = false
            listener?.onState("Wi-Fi Direct error: ${t.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun createGroup() {
        if (!isSupported()) {
            listener?.onState("This phone has no Wi-Fi Direct")
            return
        }
        try {
            manager?.createGroup(channel, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    listener?.onState("Visible as Wi-Fi Direct device")
                }

                override fun onFailure(reason: Int) {
                    if (reason == WifiP2pManager.ERROR || reason == WifiP2pManager.BUSY) {
                        listener?.onState("Wi-Fi Direct group already active")
                    } else {
                        listener?.onState("Could not start Wi-Fi Direct (code $reason)")
                    }
                }
            })
        } catch (t: Throwable) {
            listener?.onState("Wi-Fi Direct error: ${t.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(device: WifiP2pDevice) {
        if (!isSupported()) return
        val config = WifiP2pConfig().apply {
            deviceAddress = device.deviceAddress
            groupOwnerIntent = 0
        }
        connectedReported = false
        lastOwnerIp = null
        try {
            manager?.connect(channel, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    listener?.onState("Connecting…")
                }

                override fun onFailure(reason: Int) {
                    listener?.onState("Could not connect (code $reason)")
                }
            })
        } catch (t: Throwable) {
            listener?.onState("Connect error: ${t.message}")
        }
        pollTries = 0
        handler.removeCallbacks(watchRunnable)
        handler.postDelayed(watchRunnable, 800)
    }

    private val watchRunnable = object : Runnable {
        override fun run() {
            pollTries++
            if (connectedReported || pollTries > 25) return
            resolveConnection(0)
            handler.postDelayed(this, 800)
        }
    }

    fun removeGroup() {
        if (!isSupported()) return
        try {
            manager?.removeGroup(channel, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {}
                override fun onFailure(reason: Int) {}
            })
        } catch (_: Throwable) {}
    }

    fun stop() {
        scanning = false
        handler.removeCallbacksAndMessages(null)
        if (listening && receiver != null) {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
            listening = false
        }
        receiver = null
    }

    fun close() {
        stop()
        removeGroup()
        listener = null
    }
}
