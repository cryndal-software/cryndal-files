/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import kotlin.coroutines.resume

data class BoundWifiConnection(
    val network: Network,
    val gatewayIp: String,
    val handle: AutoCloseable
)

/**
 * Manages SHAREit/Xender-style direct Wi-Fi Hotspot AP creation (LocalOnlyHotspot on API 26+)
 * and programmatic Sender AP joining (WifiNetworkSpecifier on API 29+) bound directly to
 * ConnectivityManager's Network handle so cellular data / VPN never hijacks local traffic.
 */
class HotspotLinkManager(private val context: Context) {

    private val appCtx = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    fun isHotspotSupported(): Boolean = Build.VERSION.SDK_INT >= 26

    fun isNetworkSpecifierSupported(): Boolean = Build.VERSION.SDK_INT >= 29

    sealed interface HotspotStartResult {
        data class Started(val credentials: HotspotCredentials) : HotspotStartResult
        data class Failed(val reason: String, val incompatibleMode: Boolean = false) : HotspotStartResult
    }

    @SuppressLint("MissingPermission")
    suspend fun startOfflineHotspot(port: Int): HotspotStartResult {
        if (Build.VERSION.SDK_INT < 26) {
            return HotspotStartResult.Failed("Offline hotspot requires Android 8.0 or newer")
        }
        stopOfflineHotspot()

        val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return HotspotStartResult.Failed("Wi-Fi service unavailable")

        val baselineIps = ShareNetwork.localIps(appCtx).toSet()

        val rawResult = suspendCancellableCoroutine<Pair<WifiManager.LocalOnlyHotspotReservation?, Int?>> { cont ->
            try {
                wm.startLocalOnlyHotspot(
                    object : WifiManager.LocalOnlyHotspotCallback() {
                        override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation?) {
                            if (cont.isActive) {
                                cont.resume(res to null)
                            } else {
                                try { res?.close() } catch (_: Throwable) {}
                            }
                        }

                        override fun onStopped() {
                            reservation = null
                        }

                        override fun onFailed(reason: Int) {
                            if (cont.isActive) {
                                cont.resume(null to reason)
                            }
                        }
                    },
                    mainHandler
                )
            } catch (t: Throwable) {
                if (cont.isActive) cont.resume(null to -999)
            }
        }

        val res = rawResult.first
        val failCode = rawResult.second
        if (res == null) {
            val incompatible = failCode == WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE
            val reasonText = when (failCode) {
                WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE ->
                    "System Hotspot is already ON — using active Hotspot"
                WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED ->
                    "Device policy restricts Local Hotspot"
                WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL ->
                    "Turn Wi-Fi ON to create an offline hotspot"
                else -> "Could not start Offline Hotspot (code ${failCode ?: -1})"
            }
            return HotspotStartResult.Failed(reasonText, incompatibleMode = incompatible)
        }

        reservation = res
        val (ssid, pass) = extractCredentials(res)
        if (ssid.isBlank()) {
            return HotspotStartResult.Failed("Hotspot started without SSID")
        }

        // Wait briefly for OS SoftAP interface IP to come up (up to ~3.2s)
        var detectedIp: String? = null
        withContext(Dispatchers.IO) {
            for (attempt in 0 until 16) {
                val candidate = ShareNetwork.findHotspotIp(appCtx, baselineIps)
                if (candidate != null && (candidate !in baselineIps || attempt >= 6)) {
                    detectedIp = candidate
                    break
                }
                delay(200)
            }
            if (detectedIp == null) {
                detectedIp = ShareNetwork.findHotspotIp(appCtx, baselineIps) ?: "192.168.43.1"
            }
        }

        return HotspotStartResult.Started(
            HotspotCredentials(
                ssid = ssid,
                passphrase = pass,
                ip = detectedIp ?: "192.168.43.1",
                port = port,
                isP2pGroup = false
            )
        )
    }

    @Suppress("DEPRECATION")
    private fun extractCredentials(res: WifiManager.LocalOnlyHotspotReservation): Pair<String, String> {
        if (Build.VERSION.SDK_INT >= 30) {
            val softAp = res.softApConfiguration
            if (softAp != null) {
                val rawSsid = if (Build.VERSION.SDK_INT >= 33) {
                    softAp.wifiSsid?.let { String(it.bytes, Charsets.UTF_8) } ?: softAp.ssid
                } else {
                    softAp.ssid
                }
                val cleanSsid = rawSsid.orEmpty().trim().removeSurrounding("\"")
                val pass = softAp.passphrase.orEmpty()
                if (cleanSsid.isNotEmpty()) return cleanSsid to pass
            }
        }
        val legacy = res.wifiConfiguration
        val ssid = legacy?.SSID.orEmpty().trim().removeSurrounding("\"")
        val pass = legacy?.preSharedKey.orEmpty()
        return ssid to pass
    }

    fun stopOfflineHotspot() {
        try {
            reservation?.close()
        } catch (_: Throwable) {}
        reservation = null
    }

    /**
     * Programmatically connects Sender to Receiver's offline SoftAP / Wi-Fi Direct group (Android 10+)
     * and returns the exact bound Network + gateway IPv4 address.
     */
    suspend fun connectToHotspotNetwork(
        ssid: String,
        passphrase: String,
        timeoutMs: Long = 22_000L
    ): BoundWifiConnection? {
        if (Build.VERSION.SDK_INT < 29 || ssid.isBlank()) return null
        val cm = appCtx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null

        val specBuilder = WifiNetworkSpecifier.Builder().setSsid(ssid)
        if (passphrase.isNotEmpty()) {
            specBuilder.setWpa2Passphrase(passphrase)
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specBuilder.build())
            .build()

        var callbackRef: ConnectivityManager.NetworkCallback? = null
        val netResult: Network? = suspendCancellableCoroutine { cont: CancellableContinuation<Network?> ->
            val timeoutRunnable = Runnable {
                if (cont.isActive) cont.resume(null)
            }
            mainHandler.postDelayed(timeoutRunnable, timeoutMs)

            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    if (cont.isActive) cont.resume(network)
                }

                override fun onUnavailable() {
                    mainHandler.removeCallbacks(timeoutRunnable)
                    if (cont.isActive) cont.resume(null)
                }
            }
            callbackRef = cb
            cont.invokeOnCancellation {
                mainHandler.removeCallbacks(timeoutRunnable)
                try { cm.unregisterNetworkCallback(cb) } catch (_: Throwable) {}
            }
            try {
                cm.requestNetwork(request, cb)
            } catch (_: Throwable) {
                mainHandler.removeCallbacks(timeoutRunnable)
                if (cont.isActive) cont.resume(null)
            }
        }

        val cb = callbackRef
        if (netResult == null) {
            if (cb != null) {
                try { cm.unregisterNetworkCallback(cb) } catch (_: Throwable) {}
            }
            return null
        }

        val gatewayIp = withContext(Dispatchers.IO) {
            var gw: String? = null
            for (i in 0 until 20) {
                val lp = try { cm.getLinkProperties(netResult) } catch (_: Throwable) { null }
                gw = extractGatewayFromLinkProperties(lp)
                if (gw != null) break
                delay(180)
            }
            gw ?: "192.168.49.1"
        }

        val handle = AutoCloseable {
            if (cb != null) {
                try { cm.unregisterNetworkCallback(cb) } catch (_: Throwable) {}
            }
        }
        return BoundWifiConnection(netResult, gatewayIp, handle)
    }

    private fun extractGatewayFromLinkProperties(lp: LinkProperties?): String? {
        if (lp == null) return null
        for (route in lp.routes) {
            val g = route.gateway
            if (g is Inet4Address && !g.isAnyLocalAddress && !g.isLoopbackAddress) {
                val host = g.hostAddress
                if (host != null && ShareNetwork.isLanIpv4(host)) return host
            }
        }
        for (la in lp.linkAddresses) {
            val addr = la.address
            if (addr is Inet4Address && !addr.isLoopbackAddress) {
                val prefix = ShareNetwork.subnetPrefix(addr.hostAddress)
                if (prefix != null) {
                    val candidate = "${prefix}1"
                    if (candidate != addr.hostAddress) return candidate
                }
            }
        }
        return null
    }

    companion object {
        /**
         * Registers a lightweight callback firing when any Wi-Fi network connects/changes
         * (e.g., user scanned Wi-Fi QR via Camera / System Settings).
         */
        fun observeWifiChanges(context: Context, onChanged: (Network) -> Unit): AutoCloseable? {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    onChanged(network)
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    onChanged(network)
                }
            }
            return try {
                cm.registerNetworkCallback(request, cb)
                AutoCloseable {
                    try { cm.unregisterNetworkCallback(cb) } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {
                null
            }
        }
    }
}
