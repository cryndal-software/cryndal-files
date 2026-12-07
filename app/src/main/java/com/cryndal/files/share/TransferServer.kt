/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.cryndal.files.data.FileUtils
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32

/**
 * High-speed TurboShare Receiver supporting:
 * - CSH3 persistent binary streaming protocol (Offer -> Accept/Decline -> multi-file/APK stream with CRC32)
 * - HTTP /cryndal/info discovery probe + backward-compatible HTTP offer/upload endpoints
 * - UDP discovery beacon + NsdManager mDNS registration
 */
class TransferServer(private val context: Context) {

    interface Listener {
        fun onStatus(message: String)
        fun onIncomingOffer(offer: IncomingTransferOffer) {}
        fun onOfferCancelled(offerId: String) {}
        fun onProgress(progress: TransferProgress)
        fun onFileSaved(item: ReceivedShareFile)
    }

    private data class OfferRecord(
        val offer: IncomingTransferOffer,
        @Volatile var decision: OfferDecision,
        @Volatile var sessionToken: String? = null,
        val createdAtMs: Long = System.currentTimeMillis()
    )

    private data class StorageTarget(
        val outStream: OutputStream,
        val targetFile: File?,
        val targetUri: Uri?,
        val displayName: String
    )

    private var serverSocket: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private var nsdHandle: AutoCloseable? = null
    private var locks: ShareLocks? = null

    private val offers = ConcurrentHashMap<String, OfferRecord>()

    @Volatile
    private var running = false
    @Volatile
    var listeningPort: Int = -1
        private set
    @Volatile
    var autoAccept: Boolean = false
    @Volatile
    private var deviceName: String = "Android"
    @Volatile
    private var hotspotCreds: HotspotCredentials? = null

    var listener: Listener? = null

    fun setHotspotCredentials(creds: HotspotCredentials?) {
        hotspotCreds = creds
    }

    fun acceptOffer(offerId: String) {
        val rec = offers[offerId] ?: return
        if (rec.decision == OfferDecision.PENDING || rec.decision == OfferDecision.ACCEPTED) {
            if (rec.sessionToken == null) rec.sessionToken = UUID.randomUUID().toString()
            rec.decision = OfferDecision.ACCEPTED
            listener?.onStatus("Accepted transfer from ${rec.offer.senderName}…")
        }
    }

    fun declineOffer(offerId: String) {
        val rec = offers[offerId] ?: return
        rec.decision = OfferDecision.DECLINED
        listener?.onStatus("Declined transfer from ${rec.offer.senderName}")
    }

    fun start(name: String, preferredPort: Int = ShareNetwork.TRANSFER_PORT): Int {
        stop()
        deviceName = ShareNetwork.cleanName(name)
        locks = ShareNetwork.acquireLocks(context, "recv")

        var srv: ServerSocket? = null
        var lastErr: IOException? = null
        for (p in preferredPort until preferredPort + 12) {
            try {
                srv = ServerSocket().apply {
                    reuseAddress = true
                    receiveBufferSize = ShareNetwork.SOCKET_BUFFER_BYTES
                    bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), p), 50)
                }
                break
            } catch (e: IOException) {
                lastErr = e
            }
        }
        if (srv == null) {
            srv = try {
                ServerSocket().apply {
                    reuseAddress = true
                    receiveBufferSize = ShareNetwork.SOCKET_BUFFER_BYTES
                    bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), 0), 50)
                }
            } catch (e: IOException) {
                locks?.release()
                locks = null
                throw lastErr ?: e
            }
        }

        serverSocket = srv
        val port = srv.localPort
        listeningPort = port
        running = true

        startUdpDiscovery(port)
        nsdHandle = PeerDiscovery.registerNsd(context, deviceName, port)

        Thread({ acceptLoop() }, "Cryndal-recv-accept").apply {
            isDaemon = true
            start()
        }
        return port
    }

    private fun startUdpDiscovery(port: Int) {
        try {
            val sock = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(ShareNetwork.UDP_DISCOVERY_PORT))
                broadcast = true
            }
            udpSocket = sock
            Thread({
                val buf = ByteArray(512)
                while (running) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                        if (text.startsWith("CRYNDAL_V2_FIND")) {
                            val creds = hotspotCreds
                            val ssidB64 = creds?.ssid?.let { ShareNetwork.encodeNameB64(it) }.orEmpty()
                            val passB64 = creds?.passphrase?.let { ShareNetwork.encodeNameB64(it) }.orEmpty()
                            val reply = "CRYNDAL_V3_HERE|$deviceName|$port|$ssidB64|$passB64".toByteArray(Charsets.UTF_8)
                            sock.send(DatagramPacket(reply, reply.size, pkt.address, pkt.port))
                        }
                    } catch (_: Exception) {
                        if (!running) break
                    }
                }
            }, "Cryndal-recv-udp").apply {
                isDaemon = true
                start()
            }
        } catch (_: Throwable) {
        }
    }

    fun stop() {
        running = false
        listeningPort = -1
        hotspotCreds = null
        offers.clear()
        try { nsdHandle?.close() } catch (_: Throwable) {}
        nsdHandle = null
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
        try { udpSocket?.close() } catch (_: Throwable) {}
        udpSocket = null
        locks?.release()
        locks = null
    }

    private fun acceptLoop() {
        while (running) {
            try {
                val sock = serverSocket?.accept() ?: break
                Thread({ handleClient(sock) }, "Cryndal-recv-client").apply {
                    isDaemon = true
                    start()
                }
            } catch (_: Exception) {
                break
            }
        }
    }

    private fun handleClient(sock: Socket) {
        try {
            ShareNetwork.configureFastSocket(sock, 120_000)
            val buffered = BufferedInputStream(sock.getInputStream(), TransferProtocol.IO_CHUNK_BYTES)
            val pushback = PushbackInputStream(buffered, 8)
            val header = ByteArray(4)
            var got = 0
            while (got < 4) {
                val n = pushback.read(header, got, 4 - got)
                if (n <= 0) break
                got += n
            }
            if (got <= 0) return
            pushback.unread(header, 0, got)

            if (got == 4 &&
                header[0] == TransferProtocol.MAGIC[0] &&
                header[1] == TransferProtocol.MAGIC[1] &&
                header[2] == TransferProtocol.MAGIC[2] &&
                header[3] == TransferProtocol.MAGIC[3]
            ) {
                handleCsh3Session(sock, pushback)
            } else {
                handleHttpRequest(sock, pushback)
            }
        } catch (e: Exception) {
            if (running && e !is EOFException) {
                listener?.onStatus("Transfer session note: ${e.message}")
            }
        } finally {
            try { sock.close() } catch (_: Throwable) {}
        }
    }

    private fun handleCsh3Session(sock: Socket, rawIn: InputStream) {
        val dis = DataInputStream(rawIn)
        val dos = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 64 * 1024))

        val magic = ByteArray(4)
        dis.readFully(magic)
        val version = dis.readInt()
        if (version != TransferProtocol.VERSION) {
            dos.writeByte(TransferProtocol.RESP_DECLINE)
            dos.flush()
            return
        }

        val senderName = ShareNetwork.cleanName(TransferProtocol.readUtf(dis))
        val offerId = TransferProtocol.readUtf(dis).ifBlank { UUID.randomUUID().toString() }
        val itemCount = dis.readInt().coerceAtLeast(1)
        val sessionTotalBytes = dis.readLong().coerceAtLeast(0L)
        val previewCount = dis.readInt().coerceIn(0, 20)
        val previews = ArrayList<String>(previewCount)
        repeat(previewCount) {
            previews.add(TransferProtocol.readUtf(dis))
        }

        cleanupExpiredOffers()
        val remoteIp = sock.inetAddress?.hostAddress ?: ""
        val offer = IncomingTransferOffer(
            offerId = offerId,
            senderName = senderName,
            remoteIp = remoteIp,
            itemCount = itemCount,
            totalBytes = sessionTotalBytes,
            previewNames = previews
        )

        if (autoAccept) {
            offers[offerId] = OfferRecord(offer, OfferDecision.ACCEPTED, UUID.randomUUID().toString())
            listener?.onStatus("Auto-accepted $itemCount item(s) from $senderName")
            dos.writeByte(TransferProtocol.RESP_ACCEPT)
            dos.flush()
        } else {
            val rec = OfferRecord(offer, OfferDecision.PENDING, null)
            offers[offerId] = rec
            listener?.onStatus("Incoming request from $senderName")
            listener?.onIncomingOffer(offer)

            val deadline = System.currentTimeMillis() + 90_000L
            var lastPingMs = System.currentTimeMillis()
            while (running && rec.decision == OfferDecision.PENDING && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(90)
                } catch (_: InterruptedException) {
                    rec.decision = OfferDecision.CANCELLED
                    break
                }
                val now = System.currentTimeMillis()
                if (now - lastPingMs >= 1000L) {
                    lastPingMs = now
                    try {
                        dos.writeByte(TransferProtocol.RESP_PING)
                        dos.flush()
                    } catch (_: IOException) {
                        rec.decision = OfferDecision.CANCELLED
                        listener?.onOfferCancelled(offerId)
                        return
                    }
                }
            }

            when (rec.decision) {
                OfferDecision.ACCEPTED -> {
                    dos.writeByte(TransferProtocol.RESP_ACCEPT)
                    dos.flush()
                }
                OfferDecision.DECLINED -> {
                    dos.writeByte(TransferProtocol.RESP_DECLINE)
                    dos.flush()
                    return
                }
                else -> {
                    rec.decision = OfferDecision.CANCELLED
                    listener?.onOfferCancelled(offerId)
                    dos.writeByte(TransferProtocol.RESP_DECLINE)
                    dos.flush()
                    return
                }
            }
        }

        // Stream all files sequentially on this single persistent TCP socket
        val buf = ByteArray(TransferProtocol.IO_CHUNK_BYTES)
        var overallDone = 0L
        val overallTotal = sessionTotalBytes
        var speedWindowStartMs = System.currentTimeMillis()
        var speedWindowBytes = 0L
        var currentSpeed = 0L

        while (running) {
            val frameType = dis.read()
            if (frameType == -1 || frameType == TransferProtocol.FRAME_CANCEL) break
            if (frameType == TransferProtocol.FRAME_DONE) {
                dos.writeByte(TransferProtocol.ACK_DONE)
                dos.flush()
                listener?.onStatus("Transfer from $senderName complete")
                break
            }
            if (frameType != TransferProtocol.FRAME_FILE) {
                dos.writeByte(TransferProtocol.ACK_ERROR)
                dos.flush()
                break
            }

            val itemIndex = dis.readInt()
            val itemTotal = dis.readInt()
            val rawName = TransferProtocol.readUtf(dis)
            val fileSize = dis.readLong()
            dis.readInt() // kind ordinal

            val safeName = sanitizeFileName(rawName)
            val target = openStorageTarget(safeName)
            if (target == null) {
                listener?.onStatus("Storage write blocked for $safeName")
                dos.writeByte(TransferProtocol.ACK_ERROR)
                dos.flush()
                return
            }

            listener?.onStatus("Receiving $safeName…")
            val crc = CRC32()
            var itemDone = 0L
            var lastUiMs = 0L

            try {
                target.outStream.use { dest ->
                    var remaining = fileSize
                    while (remaining > 0L) {
                        val want = minOf(buf.size.toLong(), remaining).toInt()
                        val n = dis.read(buf, 0, want)
                        if (n <= 0) throw IOException("Stream truncated at $itemDone / $fileSize")
                        dest.write(buf, 0, n)
                        crc.update(buf, 0, n)
                        itemDone += n
                        overallDone += n
                        speedWindowBytes += n
                        remaining -= n

                        val now = System.currentTimeMillis()
                        if (now - speedWindowStartMs >= 450L) {
                            val winMs = (now - speedWindowStartMs).coerceAtLeast(1L)
                            currentSpeed = (speedWindowBytes * 1000L) / winMs
                            speedWindowStartMs = now
                            speedWindowBytes = 0L
                        }
                        if (now - lastUiMs >= 90L || remaining == 0L) {
                            lastUiMs = now
                            val effTotal = maxOf(overallTotal, overallDone)
                            val eta = if (currentSpeed > 0L && effTotal > overallDone) {
                                (effTotal - overallDone) / currentSpeed
                            } else -1L
                            listener?.onProgress(
                                TransferProgress(
                                    currentName = target.displayName,
                                    itemIndex = itemIndex,
                                    itemTotal = itemTotal,
                                    bytesDone = itemDone,
                                    bytesTotal = fileSize,
                                    speedBytesPerSec = currentSpeed,
                                    overallBytesDone = overallDone,
                                    overallBytesTotal = effTotal,
                                    etaSeconds = eta
                                )
                            )
                        }
                    }
                    dest.flush()
                }

                val expectedCrc = dis.readLong()
                if (expectedCrc != -1L && crc.value != expectedCrc) {
                    throw IOException("Integrity check mismatch for ${target.displayName}")
                }

                finalizeTarget(target)
                val mime = if (target.targetFile != null) FileUtils.mime(target.targetFile) else guessedMime(target.displayName)
                listener?.onFileSaved(
                    ReceivedShareFile(
                        name = target.displayName,
                        size = itemDone,
                        file = target.targetFile,
                        contentUri = target.targetUri,
                        mimeType = mime
                    )
                )
                dos.writeByte(TransferProtocol.ACK_FILE)
                dos.flush()
            } catch (e: Exception) {
                abortTarget(target)
                listener?.onStatus("Receive failed: ${e.message}")
                try {
                    dos.writeByte(TransferProtocol.ACK_ERROR)
                    dos.flush()
                } catch (_: Throwable) {}
                throw e
            }
        }
    }

    private fun handleHttpRequest(sock: Socket, input: InputStream) {
        val requestLine = readLine(input) ?: return
        var contentLength = -1L
        var chunked = false
        var encodedNameB64: String? = null
        var senderNameB64: String? = null
        var offerIdHeader: String? = null
        var previewB64: String? = null
        var itemCount = 1
        var totalBytes = 0L
        var itemIndex = 1
        var itemTotal = 1

        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substring(0, colon).trim().lowercase(Locale.US)
            val value = line.substring(colon + 1).trim()
            when (key) {
                "content-length" -> contentLength = value.toLongOrNull() ?: -1L
                "transfer-encoding" -> if (value.lowercase(Locale.US).contains("chunked")) chunked = true
                "x-file-name-b64" -> encodedNameB64 = value
                "x-sender-name-b64" -> senderNameB64 = value
                "x-offer-id" -> offerIdHeader = value
                "x-items-preview-b64" -> previewB64 = value
                "x-item-count" -> itemCount = value.toIntOrNull() ?: 1
                "x-total-bytes" -> totalBytes = value.toLongOrNull() ?: 0L
                "x-item-index" -> itemIndex = value.toIntOrNull() ?: 1
                "x-item-total" -> itemTotal = value.toIntOrNull() ?: 1
            }
        }

        val parts = requestLine.split(" ")
        val method = parts.getOrNull(0)?.uppercase(Locale.US) ?: "GET"
        val rawPath = parts.getOrNull(1) ?: "/"

        when {
            rawPath.startsWith("/cryndal/info") -> {
                val creds = hotspotCreds
                val ssidB64 = creds?.ssid?.let { ShareNetwork.encodeNameB64(it) }.orEmpty()
                val passB64 = creds?.passphrase?.let { ShareNetwork.encodeNameB64(it) }.orEmpty()
                writeResponse(sock, 200, "CRYNDAL3|$deviceName|$listeningPort|$ssidB64|$passB64")
            }
            method == "POST" && rawPath.startsWith("/cryndal/offer/cancel") -> {
                drainSmallBody(input, contentLength)
                val id = queryParam(rawPath, "id") ?: offerIdHeader.orEmpty()
                offers[id]?.let {
                    it.decision = OfferDecision.CANCELLED
                    listener?.onOfferCancelled(id)
                }
                writeResponse(sock, 200, "OK")
            }
            rawPath.startsWith("/cryndal/offer/status") -> {
                val id = queryParam(rawPath, "id") ?: offerIdHeader.orEmpty()
                val rec = offers[id]
                val reply = when (rec?.decision) {
                    OfferDecision.PENDING -> "PENDING"
                    OfferDecision.ACCEPTED -> "ACCEPTED|${rec.sessionToken.orEmpty()}"
                    OfferDecision.DECLINED -> "DECLINED"
                    OfferDecision.CANCELLED, null -> "CANCELLED"
                }
                writeResponse(sock, 200, reply)
            }
            method == "POST" && rawPath.startsWith("/cryndal/offer") -> {
                drainSmallBody(input, contentLength)
                cleanupExpiredOffers()
                val offerId = offerIdHeader?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
                val senderName = ShareNetwork.cleanName(senderNameB64?.let { ShareNetwork.decodeNameB64(it) })
                val previews = previewB64?.let { ShareNetwork.decodeNameB64(it) }
                    ?.split("\n")
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?: emptyList()
                val remoteIp = sock.inetAddress?.hostAddress ?: ""
                val offer = IncomingTransferOffer(
                    offerId = offerId,
                    senderName = senderName,
                    remoteIp = remoteIp,
                    itemCount = itemCount.coerceAtLeast(1),
                    totalBytes = totalBytes.coerceAtLeast(0L),
                    previewNames = previews
                )
                if (autoAccept) {
                    val token = UUID.randomUUID().toString()
                    offers[offerId] = OfferRecord(offer, OfferDecision.ACCEPTED, token)
                    listener?.onStatus("Auto-accepted $itemCount item(s) from $senderName")
                    writeResponse(sock, 200, "ACCEPTED|$token")
                } else {
                    offers[offerId] = OfferRecord(offer, OfferDecision.PENDING, null)
                    listener?.onStatus("Incoming request from $senderName")
                    listener?.onIncomingOffer(offer)
                    writeResponse(sock, 200, "PENDING|$offerId")
                }
            }
            method == "POST" && (rawPath.startsWith("/cryndal/upload") || rawPath.startsWith("/upload")) -> {
                val linkedRec = offerIdHeader?.let { offers[it] }
                if (linkedRec != null && (linkedRec.decision == OfferDecision.DECLINED || linkedRec.decision == OfferDecision.CANCELLED)) {
                    writeResponse(sock, 403, "DECLINED")
                    return
                }
                val rawName = encodedNameB64?.let { ShareNetwork.decodeNameB64(it) }
                    ?: queryParam(rawPath, "name")
                    ?: "received_file"
                receiveHttpStream(sock, input, rawName, contentLength, chunked, itemIndex, itemTotal)
            }
            rawPath == "/" -> {
                writeResponse(sock, 200, "Cryndal Share Receiver ($deviceName)")
            }
            else -> {
                writeResponse(sock, 404, "Not Found")
            }
        }
    }

    private fun openStorageTarget(safeFileName: String): StorageTarget? {
        @Suppress("DEPRECATION")
        val shareDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "CryndalShare"
        )

        try {
            if (shareDir.exists() || shareDir.mkdirs()) {
                val dest = uniqueFile(shareDir, safeFileName)
                return StorageTarget(
                    outStream = BufferedOutputStream(FileOutputStream(dest), TransferProtocol.IO_CHUNK_BYTES),
                    targetFile = dest,
                    targetUri = null,
                    displayName = dest.name
                )
            }
        } catch (_: Throwable) {}

        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val resolver = context.contentResolver
                val mime = guessedMime(safeFileName)
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeFileName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/CryndalShare")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    val os = resolver.openOutputStream(uri)
                    if (os != null) {
                        return StorageTarget(
                            outStream = BufferedOutputStream(os, TransferProtocol.IO_CHUNK_BYTES),
                            targetFile = null,
                            targetUri = uri,
                            displayName = safeFileName
                        )
                    } else {
                        resolver.delete(uri, null, null)
                    }
                }
            } catch (_: Throwable) {}
        }
        return null
    }

    private fun finalizeTarget(target: StorageTarget) {
        if (target.targetUri != null && Build.VERSION.SDK_INT >= 29) {
            try {
                val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                context.contentResolver.update(target.targetUri, values, null, null)
            } catch (_: Throwable) {}
        }
    }

    private fun abortTarget(target: StorageTarget) {
        if (target.targetUri != null && Build.VERSION.SDK_INT >= 29) {
            try { context.contentResolver.delete(target.targetUri, null, null) } catch (_: Throwable) {}
        }
        target.targetFile?.delete()
    }

    private fun drainSmallBody(input: InputStream, contentLength: Long) {
        if (contentLength <= 0L) return
        var left = minOf(contentLength, 64L * 1024L)
        val buf = ByteArray(1024)
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n <= 0) break
            left -= n
        }
    }

    private fun cleanupExpiredOffers() {
        val cutoff = System.currentTimeMillis() - 10L * 60L * 1000L
        val it = offers.entries.iterator()
        while (it.hasNext()) {
            if (it.next().value.createdAtMs < cutoff) it.remove()
        }
    }

    private fun receiveHttpStream(
        sock: Socket,
        input: InputStream,
        rawName: String,
        length: Long,
        chunked: Boolean,
        itemIndex: Int,
        itemTotal: Int
    ) {
        val safeFileName = sanitizeFileName(rawName)
        val target = openStorageTarget(safeFileName)
        if (target == null) {
            listener?.onStatus("Storage write blocked for $safeFileName")
            writeResponse(sock, 500, "ERROR storage permission denied")
            return
        }

        listener?.onStatus("Receiving ${target.displayName}…")
        var done = 0L
        var lastPost = 0L
        val startMs = System.currentTimeMillis()
        val buf = ByteArray(128 * 1024)

        try {
            target.outStream.use { dest ->
                when {
                    chunked -> {
                        while (true) {
                            val sizeLine = readLine(input) ?: break
                            val chunkSize = sizeLine.substringBefore(';').trim().toLongOrNull(16) ?: break
                            if (chunkSize <= 0L) {
                                while (true) {
                                    val tr = readLine(input) ?: break
                                    if (tr.isEmpty()) break
                                }
                                break
                            }
                            var left = chunkSize
                            while (left > 0) {
                                val want = minOf(buf.size.toLong(), left).toInt()
                                val n = input.read(buf, 0, want)
                                if (n <= 0) throw IOException("Stream truncated")
                                dest.write(buf, 0, n)
                                done += n
                                left -= n
                                val now = System.currentTimeMillis()
                                if (now - lastPost > 120) {
                                    lastPost = now
                                    val elapsed = ((now - startMs).coerceAtLeast(100L))
                                    val speed = (done * 1000L) / elapsed
                                    listener?.onProgress(TransferProgress(target.displayName, itemIndex, itemTotal, done, -1L, speed))
                                }
                            }
                            readLine(input)
                        }
                    }
                    length >= 0L -> {
                        var remaining = length
                        while (remaining > 0L) {
                            val want = minOf(buf.size.toLong(), remaining).toInt()
                            val n = input.read(buf, 0, want)
                            if (n <= 0) throw IOException("Stream truncated at $done / $length")
                            dest.write(buf, 0, n)
                            done += n
                            remaining -= n
                            val now = System.currentTimeMillis()
                            if (now - lastPost > 120 || remaining == 0L) {
                                lastPost = now
                                val elapsed = ((now - startMs).coerceAtLeast(100L))
                                val speed = (done * 1000L) / elapsed
                                listener?.onProgress(TransferProgress(target.displayName, itemIndex, itemTotal, done, length, speed))
                            }
                        }
                    }
                    else -> {
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            dest.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastPost > 120) {
                                lastPost = now
                                val elapsed = ((now - startMs).coerceAtLeast(100L))
                                val speed = (done * 1000L) / elapsed
                                listener?.onProgress(TransferProgress(target.displayName, itemIndex, itemTotal, done, -1L, speed))
                            }
                        }
                    }
                }
                dest.flush()
            }
            finalizeTarget(target)
        } catch (e: Exception) {
            abortTarget(target)
            listener?.onStatus("Receive failed: ${e.message}")
            writeResponse(sock, 500, "ERROR ${e.message}")
            return
        }

        val mime = if (target.targetFile != null) FileUtils.mime(target.targetFile) else guessedMime(target.displayName)
        listener?.onStatus("Saved ${target.displayName}")
        listener?.onFileSaved(
            ReceivedShareFile(
                name = target.displayName,
                size = done,
                file = target.targetFile,
                contentUri = target.targetUri,
                mimeType = mime
            )
        )
        writeResponse(sock, 200, "OK")
    }

    private fun writeResponse(sock: Socket, status: Int, bodyText: String) {
        val reason = when (status) {
            200 -> "OK"
            403 -> "Forbidden"
            404 -> "Not Found"
            else -> "Internal Server Error"
        }
        val body = bodyText.toByteArray(Charsets.UTF_8)
        val out = sock.getOutputStream()
        out.write(
            "HTTP/1.1 $status $reason\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                .toByteArray(Charsets.UTF_8)
        )
        out.write(body)
        out.flush()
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

    private fun queryParam(path: String, key: String): String? {
        val q = path.indexOf('?')
        if (q < 0) return null
        for (pair in path.substring(q + 1).split("&")) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            if (pair.substring(0, eq) != key) continue
            return try {
                URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
            } catch (_: Throwable) {
                pair.substring(eq + 1)
            }
        }
        return null
    }

    private fun guessedMime(name: String): String {
        val m = FileUtils.mime(File(name))
        return if (m == "*/*" || m.isBlank()) "application/octet-stream" else m
    }

    private fun sanitizeFileName(raw: String): String {
        var n = raw.replace('/', '_').replace('\\', '_').replace('\n', ' ').replace('\r', ' ').trim()
        if (n.isEmpty()) n = "file"
        if (n.startsWith(".")) n = "file$n"
        return n
    }

    private fun uniqueFile(dir: File, name: String): File {
        val first = File(dir, name)
        if (!first.exists()) return first
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        for (i in 1..999) {
            val candidate = File(dir, "$base ($i)$ext")
            if (!candidate.exists()) return candidate
        }
        return File(dir, "${System.currentTimeMillis()}_$name")
    }
}
