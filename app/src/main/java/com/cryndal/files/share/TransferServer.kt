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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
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

/**
 * High-speed receiving HTTP server supporting:
 * - Incoming transfer offer handshake (/cryndal/offer, /cryndal/offer/status, /cryndal/offer/cancel)
 * - Raw binary streaming & chunked uploads (/cryndal/upload)
 * - Base64 UTF-8 filenames
 * - UDP discovery replies and NsdManager mDNS registration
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
    private var deviceName: String = "Android"

    var listener: Listener? = null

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
                    receiveBufferSize = 256 * 1024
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
                    receiveBufferSize = 256 * 1024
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
                            val reply = "CRYNDAL_V2_HERE|$deviceName|$port".toByteArray(Charsets.UTF_8)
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
            sock.soTimeout = 180_000
            sock.tcpNoDelay = true
            sock.receiveBufferSize = 256 * 1024

            val input = BufferedInputStream(sock.getInputStream(), 128 * 1024)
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
                    writeResponse(sock, 200, "CRYNDAL2|$deviceName|$listeningPort")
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
                    receiveStream(sock, input, rawName, contentLength, chunked, itemIndex, itemTotal)
                }
                rawPath == "/" -> {
                    writeResponse(sock, 200, "Cryndal Share Receiver ($deviceName)")
                }
                else -> {
                    writeResponse(sock, 404, "Not Found")
                }
            }
        } catch (e: Exception) {
            if (running) listener?.onStatus("Connection error: ${e.message}")
        } finally {
            try { sock.close() } catch (_: Throwable) {}
        }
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

    private fun receiveStream(
        sock: Socket,
        input: InputStream,
        rawName: String,
        length: Long,
        chunked: Boolean,
        itemIndex: Int,
        itemTotal: Int
    ) {
        val safeFileName = sanitizeFileName(rawName)
        var targetFile: File? = null
        var targetUri: Uri? = null
        var displayName = safeFileName
        var outStream: OutputStream? = null

        @Suppress("DEPRECATION")
        val shareDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "CryndalShare"
        )

        try {
            if (shareDir.exists() || shareDir.mkdirs()) {
                val dest = uniqueFile(shareDir, safeFileName)
                outStream = FileOutputStream(dest)
                targetFile = dest
                displayName = dest.name
            }
        } catch (_: Throwable) {
            outStream = null
            targetFile = null
        }

        if (outStream == null && Build.VERSION.SDK_INT >= 29) {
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
                        outStream = os
                        targetUri = uri
                    } else {
                        resolver.delete(uri, null, null)
                    }
                }
            } catch (_: Throwable) {
                outStream = null
                targetUri = null
            }
        }

        if (outStream == null) {
            listener?.onStatus("Storage write blocked for $displayName")
            writeResponse(sock, 500, "ERROR storage permission denied")
            return
        }

        listener?.onStatus("Receiving $displayName…")
        var done = 0L
        var lastPost = 0L
        val startMs = System.currentTimeMillis()
        val buf = ByteArray(128 * 1024)

        try {
            outStream.use { dest ->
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
                                    listener?.onProgress(TransferProgress(displayName, itemIndex, itemTotal, done, -1L, speed))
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
                                listener?.onProgress(TransferProgress(displayName, itemIndex, itemTotal, done, length, speed))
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
                                listener?.onProgress(TransferProgress(displayName, itemIndex, itemTotal, done, -1L, speed))
                            }
                        }
                    }
                }
                dest.flush()
            }

            if (targetUri != null && Build.VERSION.SDK_INT >= 29) {
                try {
                    val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    context.contentResolver.update(targetUri, values, null, null)
                } catch (_: Throwable) {}
            }
        } catch (e: Exception) {
            if (targetUri != null && Build.VERSION.SDK_INT >= 29) {
                try { context.contentResolver.delete(targetUri, null, null) } catch (_: Throwable) {}
            }
            targetFile?.delete()
            listener?.onStatus("Receive failed: ${e.message}")
            writeResponse(sock, 500, "ERROR ${e.message}")
            return
        }

        val mime = if (targetFile != null) FileUtils.mime(targetFile) else guessedMime(displayName)
        listener?.onStatus("Saved $displayName")
        listener?.onFileSaved(
            ReceivedShareFile(
                name = displayName,
                size = done,
                file = targetFile,
                contentUri = targetUri,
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
