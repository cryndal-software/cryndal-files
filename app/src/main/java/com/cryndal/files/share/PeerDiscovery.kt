/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Multi-layer peer discovery combining:
 * 1. Android NsdManager (mDNS) service registration & discovery
 * 2. Interface-bound UDP broadcast & unicast ARP pings
 * 3. P2P reverse-announce channel (when sender becomes Group Owner)
 * 4. Parallel TCP /cryndal/info subnet sweep (AP-isolation fallback)
 */
object PeerDiscovery {

    fun registerNsd(context: Context, deviceName: String, port: Int): AutoCloseable? {
        val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
            ?: return null
        val info = NsdServiceInfo().apply {
            serviceName = "Cryndal-${ShareNetwork.cleanName(deviceName)}"
            serviceType = ShareNetwork.NSD_SERVICE_TYPE
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        return try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            AutoCloseable {
                try { nsd.unregisterService(listener) } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Started by the Receive side when it happens to join a Wi-Fi Direct group as Client
     * (not Group Owner) so the Sender (192.168.49.1) learns Receiver's exact IP and port.
     */
    fun announceP2pReceiver(
        context: Context,
        ownerIp: String,
        deviceName: String,
        transferPort: Int,
        localIpHint: String?
    ) {
        val clean = ShareNetwork.cleanName(deviceName)
        val ipPart = localIpHint ?: ShareNetwork.p2pLocalIp().orEmpty()
        val payload = "CRYNDAL_P2P_RECV|$clean|$ipPart|$transferPort"
        val bytes = payload.toByteArray(Charsets.UTF_8)

        // UDP announce
        try {
            DatagramSocket().use { sock ->
                sock.soTimeout = 1000
                sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(ownerIp), ShareNetwork.UDP_P2P_ANNOUNCE_PORT))
            }
        } catch (_: Throwable) {}

        // TCP announce
        try {
            ShareNetwork.openSmartSocket(context, ownerIp, ShareNetwork.P2P_ANNOUNCE_PORT, 1500, 1500).use { s ->
                s.getOutputStream().write((payload + "\n").toByteArray(Charsets.UTF_8))
                s.getOutputStream().flush()
            }
        } catch (_: Throwable) {}
    }

    /**
     * Started on Sender while in Wi-Fi Direct mode so if Sender becomes Group Owner,
     * Receiver can announce itself immediately without a subnet scan.
     */
    fun startP2pReverseListener(onPeer: (SharePeer) -> Unit): AutoCloseable {
        val active = AtomicBoolean(true)
        var udpSock: DatagramSocket? = null
        var tcpSrv: ServerSocket? = null

        val udpThread = Thread({
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(ShareNetwork.UDP_P2P_ANNOUNCE_PORT))
                    soTimeout = 1000
                }
                udpSock = sock
                val buf = ByteArray(512)
                while (active.get()) {
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        sock.receive(p)
                        val text = String(p.data, 0, p.length, Charsets.UTF_8).trim()
                        parseP2pAnnounce(text, p.address?.hostAddress)?.let(onPeer)
                    } catch (_: Exception) {}
                }
            } catch (_: Exception) {}
        }, "Cryndal-p2p-udp").apply { isDaemon = true; start() }

        val tcpThread = Thread({
            try {
                val srv = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), ShareNetwork.P2P_ANNOUNCE_PORT), 16)
                }
                tcpSrv = srv
                while (active.get()) {
                    try {
                        val s = srv.accept()
                        s.use { client ->
                            client.soTimeout = 1500
                            val line = client.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
                            parseP2pAnnounce(line.trim(), client.inetAddress?.hostAddress)?.let(onPeer)
                        }
                    } catch (_: Exception) {
                        if (!active.get()) break
                    }
                }
            } catch (_: Exception) {}
        }, "Cryndal-p2p-tcp").apply { isDaemon = true; start() }

        return AutoCloseable {
            active.set(false)
            try { udpSock?.close() } catch (_: Throwable) {}
            try { tcpSrv?.close() } catch (_: Throwable) {}
            udpThread.interrupt()
            tcpThread.interrupt()
        }
    }

    private fun parseP2pAnnounce(text: String, remoteIp: String?): SharePeer? {
        if (!text.startsWith("CRYNDAL_P2P_RECV|")) return null
        val parts = text.split("|", limit = 4)
        val name = ShareNetwork.cleanName(parts.getOrNull(1))
        val declaredIp = parts.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() } ?: remoteIp ?: return null
        val ip = remoteIp?.takeIf { ShareNetwork.isLanIpv4(it) } ?: declaredIp
        val port = parts.getOrNull(3)?.trim()?.toIntOrNull() ?: ShareNetwork.TRANSFER_PORT
        return SharePeer(id = "$ip:$port", name = name, ip = ip, port = port, source = PeerSource.WIFI_DIRECT)
    }

    suspend fun discoverLanPeers(
        context: Context,
        durationMs: Long = 5000L,
        onPeerFound: (SharePeer) -> Unit
    ): List<SharePeer> = withContext(Dispatchers.IO) {
        val found = ConcurrentHashMap<String, SharePeer>()
        val myIps = ShareNetwork.localIps().toSet()

        fun acceptPeer(peer: SharePeer) {
            if (peer.ip in myIps) return
            val existing = found.putIfAbsent(peer.ip, peer)
            if (existing == null) onPeerFound(peer)
        }

        val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
        var nsdListener: NsdManager.DiscoveryListener? = null
        if (nsd != null) {
            val dl = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (!serviceInfo.serviceType.contains("cryndalshare")) return
                    try {
                        @Suppress("DEPRECATION")
                        nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(si: NsdServiceInfo, err: Int) {}
                            override fun onServiceResolved(si: NsdServiceInfo) {
                                @Suppress("DEPRECATION")
                                val host = si.host?.hostAddress ?: return
                                if (!ShareNetwork.isLanIpv4(host) || host in myIps) return
                                val display = si.serviceName.removePrefix("Cryndal-").trim().ifEmpty { "Phone" }
                                acceptPeer(
                                    SharePeer(
                                        id = "$host:${si.port}",
                                        name = ShareNetwork.cleanName(display),
                                        ip = host,
                                        port = si.port,
                                        source = PeerSource.NSD
                                    )
                                )
                            }
                        })
                    } catch (_: Throwable) {}
                }
                override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            try {
                nsd.discoverServices(ShareNetwork.NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, dl)
                nsdListener = dl
            } catch (_: Throwable) {}
        }

        try {
            // Layer 2: UDP discovery across all interfaces + ARP neighbors
            udpScan(myIps, extraHosts = ShareNetwork.arpNeighborIps(), timeoutMs = 2200L) { peer ->
                acceptPeer(peer)
            }
            currentCoroutineContext().ensureActive()

            // Layer 3: Fast parallel TCP probe of ARP neighbors + active local subnets (handles AP-isolated routers)
            if (found.isEmpty()) {
                tcpSubnetScan(context, myIps, timeoutMs = (durationMs - 2000L).coerceAtLeast(2500L)) { peer ->
                    acceptPeer(peer)
                }
            } else {
                // Give NSD/UDP a tiny extra window for secondary devices
                delay(500)
            }
        } finally {
            if (nsd != null && nsdListener != null) {
                try { nsd.stopServiceDiscovery(nsdListener) } catch (_: Throwable) {}
            }
        }
        found.values.sortedBy { it.name.lowercase() }
    }

    private suspend fun udpScan(
        myIps: Set<String>,
        extraHosts: List<String>,
        timeoutMs: Long,
        onFound: (SharePeer) -> Unit
    ) = coroutineScope {
        val sockets = ArrayList<DatagramSocket>()
        try {
            DatagramSocket().apply {
                broadcast = true
                soTimeout = 180
                sockets.add(this)
            }
            for (ip in ShareNetwork.localIps()) {
                try {
                    DatagramSocket(0, InetAddress.getByName(ip)).apply {
                        broadcast = true
                        soTimeout = 180
                        sockets.add(this)
                    }
                } catch (_: Throwable) {}
            }

            val targets = ArrayList<InetAddress>(ShareNetwork.broadcastAddresses())
            for (h in extraHosts) {
                try {
                    val a = InetAddress.getByName(h)
                    if (a !in targets) targets.add(a)
                } catch (_: Throwable) {}
            }

            val msg = "CRYNDAL_V2_FIND".toByteArray(Charsets.UTF_8)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline && isActive) {
                for (sock in sockets) {
                    for (t in targets) {
                        try {
                            sock.send(DatagramPacket(msg, msg.size, t, ShareNetwork.UDP_DISCOVERY_PORT))
                        } catch (_: Throwable) {}
                    }
                }
                val roundEnd = System.currentTimeMillis() + 650L
                val buf = ByteArray(512)
                while (System.currentTimeMillis() < roundEnd && System.currentTimeMillis() < deadline && isActive) {
                    for (sock in sockets) {
                        val pkt = DatagramPacket(buf, buf.size)
                        try {
                            sock.receive(pkt)
                        } catch (_: Throwable) {
                            continue
                        }
                        val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                        if (!text.startsWith("CRYNDAL_V2_HERE|")) continue
                        val parts = text.split("|", limit = 3)
                        val name = ShareNetwork.cleanName(parts.getOrNull(1))
                        val port = parts.getOrNull(2)?.toIntOrNull() ?: continue
                        val ip = pkt.address?.hostAddress ?: continue
                        if (ip !in myIps) {
                            onFound(SharePeer("$ip:$port", name, ip, port, PeerSource.UDP))
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        } finally {
            for (s in sockets) {
                try { s.close() } catch (_: Throwable) {}
            }
        }
    }

    private fun tcpSubnetScan(
        context: Context,
        myIps: Set<String>,
        timeoutMs: Long,
        onFound: (SharePeer) -> Unit
    ) {
        val targets = LinkedHashSet<String>()
        for (arp in ShareNetwork.arpNeighborIps()) {
            if (arp !in myIps) targets.add(arp)
        }
        val prefixes = LinkedHashSet<String>()
        for (ip in ShareNetwork.localIps()) {
            ShareNetwork.subnetPrefix(ip)?.let { prefixes.add(it) }
        }
        for (p in prefixes) {
            for (host in 1..254) {
                val candidate = "$p$host"
                if (candidate !in myIps) targets.add(candidate)
            }
        }
        if (targets.isEmpty()) return

        val remaining = AtomicInteger(targets.size)
        val deadline = System.currentTimeMillis() + timeoutMs
        val pool = Executors.newFixedThreadPool(48)
        for (ip in targets) {
            pool.execute {
                try {
                    if (System.currentTimeMillis() > deadline) return@execute
                    for (port in ShareNetwork.TRANSFER_PORT..(ShareNetwork.TRANSFER_PORT + 2)) {
                        if (System.currentTimeMillis() > deadline) return@execute
                        val peer = ShareNetwork.probeReceiver(context, ip, port, timeoutMs = 450, source = PeerSource.SUBNET)
                        if (peer != null) {
                            onFound(peer)
                            return@execute
                        }
                    }
                } finally {
                    remaining.decrementAndGet()
                }
            }
        }
        while (remaining.get() > 0 && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(80) } catch (_: InterruptedException) { break }
        }
        pool.shutdownNow()
    }
}
