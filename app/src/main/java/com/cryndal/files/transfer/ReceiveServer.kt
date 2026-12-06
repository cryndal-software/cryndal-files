/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.transfer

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
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale

data class ReceivedItem(
    val name: String,
    val size: Long,
    val file: File? = null,
    val contentUri: Uri? = null,
    val mimeType: String = "*/*"
)

/**
 * Runs on the receiving phone. Answers UDP discovery broadcasts and accepts
 * files pushed via HTTP POST /upload?name=... into Download/CryndalShare.
 */
class ReceiveServer(private val context: Context) {

    interface Listener {
        fun onStatus(line: String)
        fun onProgress(name: String, done: Long, total: Long)
        fun onSaved(item: ReceivedItem)
    }

    private var server: ServerSocket? = null
    private var udp: DatagramSocket? = null
    @Volatile
    private var running = false
    var listener: Listener? = null
    private var deviceName = "Phone"

    fun isRunning(): Boolean = running

    @Throws(IOException::class)
    fun start(name: String, preferredPort: Int = 0): Int {
        deviceName = NetHelper.clean(name)
        server = null
        var last: IOException? = null
        if (preferredPort > 0) {
            for (p in preferredPort until preferredPort + 10) {
                try {
                    server = ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(p), 50)
                    }
                    break
                } catch (e: IOException) {
                    last = e
                }
            }
        }
        if (server == null) {
            try {
                server = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(0), 50)
                }
            } catch (e: IOException) {
                throw last ?: e
            }
        }
        val srv = server!!
        val httpPort = srv.localPort
        running = true

        startDiscovery(httpPort)

        Thread({ acceptLoop() }, "ReceiveServer-accept").apply {
            isDaemon = true
            start()
        }
        return httpPort
    }

    private fun startDiscovery(httpPort: Int) {
        try {
            val sock = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(NetHelper.DISCOVERY_PORT))
                broadcast = true
            }
            udp = sock
            Thread({
                val buf = ByteArray(512)
                while (running) {
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        sock.receive(p)
                        val text = String(p.data, 0, p.length, Charsets.UTF_8)
                        if (!text.startsWith("CRYNDAL_FIND")) continue
                        val reply = "CRYNDAL_HERE|$deviceName|$httpPort".toByteArray(Charsets.UTF_8)
                        sock.send(DatagramPacket(reply, reply.size, p.address, p.port))
                    } catch (_: Exception) {
                        if (running) {
                            try { Thread.sleep(150) } catch (_: Exception) {}
                        }
                    }
                }
            }, "ReceiveServer-discovery").apply {
                isDaemon = true
                start()
            }
        } catch (e: Exception) {
            listener?.onStatus("Discovery unavailable: ${e.message}")
        }
    }

    fun stop() {
        running = false
        try { server?.close() } catch (_: Exception) {}
        try { udp?.close() } catch (_: Exception) {}
        server = null
        udp = null
    }

    private fun acceptLoop() {
        while (running) {
            try {
                val s = server?.accept() ?: break
                Thread({ handle(s) }, "ReceiveServer-client").apply {
                    isDaemon = true
                    start()
                }
            } catch (_: Exception) {
                break
            }
        }
    }

    private fun handle(s: Socket) {
        try {
            s.soTimeout = 120_000
            s.tcpNoDelay = true
            val input = BufferedInputStream(s.getInputStream(), 64 * 1024)
            val requestLine = readLine(input) ?: return

            var contentLength = -1L
            var chunked = false
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val lower = line.lowercase(Locale.US)
                if (lower.startsWith("content-length:")) {
                    contentLength = line.substring(15).trim().toLongOrNull() ?: -1L
                } else if (lower.startsWith("transfer-encoding:") && lower.contains("chunked")) {
                    chunked = true
                }
            }

            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0)?.uppercase(Locale.US) ?: "GET"
            val path = parts.getOrNull(1) ?: "/"

            when {
                path == "/info" -> writeText(s, "CRYNDAL|$deviceName")
                method == "POST" && path.startsWith("/upload") -> {
                    val name = queryParam(path, "name")?.takeIf { it.isNotBlank() } ?: "file"
                    receiveFile(s, input, name, contentLength, chunked)
                }
                path == "/" || path.startsWith("/?") -> {
                    writeText(
                        s,
                        "Cryndal Files - $deviceName\nOpen the Sent screen on the other phone and tap this name."
                    )
                }
                else -> {
                    val out = s.getOutputStream()
                    val body = "Not found".toByteArray(Charsets.UTF_8)
                    out.write("HTTP/1.1 404 Not Found\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                    out.write(body)
                    out.flush()
                }
            }
        } catch (e: Exception) {
            listener?.onStatus("Connection error: ${e.message}")
        } finally {
            try { s.close() } catch (_: Exception) {}
        }
    }

    private fun receiveFile(
        s: Socket,
        input: InputStream,
        rawName: String,
        length: Long,
        chunked: Boolean
    ) {
        val name = safeName(rawName)
        var targetFile: File? = null
        var targetUri: Uri? = null
        var displayName = name
        var outStream: OutputStream? = null

        // 1) Try direct Download/CryndalShare file write first
        @Suppress("DEPRECATION")
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "CryndalShare"
        )
        try {
            if (dir.exists() || dir.mkdirs()) {
                var candidate = File(dir, name)
                if (candidate.exists()) candidate = File(dir, uniqueName(dir, name))
                outStream = FileOutputStream(candidate)
                targetFile = candidate
                displayName = candidate.name
            }
        } catch (_: Exception) {
            outStream = null
            targetFile = null
        }

        // 2) Fallback to MediaStore.Downloads on Android 10+ (works without All Files Access!)
        if (outStream == null && Build.VERSION.SDK_INT >= 29) {
            try {
                val resolver = context.contentResolver
                val mime = guessedMime(name)
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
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
            } catch (_: Exception) {
                outStream = null
                targetUri = null
            }
        }

        if (outStream == null) {
            listener?.onStatus("Storage permission needed to save into Download/CryndalShare")
            writeText(s, "ERROR no storage permission", 500)
            return
        }

        listener?.onStatus("Receiving $displayName…")
        var done = 0L
        var lastPost = 0L

        try {
            outStream.use { dest ->
                val buf = ByteArray(64 * 1024)
                if (chunked) {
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
                            if (n <= 0) break
                            dest.write(buf, 0, n)
                            done += n
                            left -= n
                            val now = System.currentTimeMillis()
                            if (now - lastPost > 150) {
                                lastPost = now
                                listener?.onProgress(displayName, done, -1L)
                            }
                        }
                        readLine(input) // trailing CRLF after chunk
                    }
                } else if (length >= 0) {
                    var remaining = length
                    while (remaining > 0) {
                        val want = minOf(buf.size.toLong(), remaining).toInt()
                        val n = input.read(buf, 0, want)
                        if (n <= 0) break
                        dest.write(buf, 0, n)
                        done += n
                        remaining -= n
                        val now = System.currentTimeMillis()
                        if (now - lastPost > 150) {
                            lastPost = now
                            listener?.onProgress(displayName, done, length)
                        }
                    }
                } else {
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        dest.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastPost > 150) {
                            lastPost = now
                            listener?.onProgress(displayName, done, -1L)
                        }
                    }
                }
                dest.flush()
            }

            if (targetUri != null && Build.VERSION.SDK_INT >= 29) {
                try {
                    val doneValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    context.contentResolver.update(targetUri, doneValues, null, null)
                } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            if (targetUri != null && Build.VERSION.SDK_INT >= 29) {
                try { context.contentResolver.delete(targetUri, null, null) } catch (_: Exception) {}
            }
            listener?.onStatus("Write error: ${e.message}")
            writeText(s, "ERROR ${e.message}", 500)
            return
        }

        if (length > 0 && done < length) {
            listener?.onStatus("Partial file: $displayName")
        } else {
            listener?.onStatus("Received $displayName")
        }
        val finalTotal = if (length > 0) length else done
        listener?.onProgress(displayName, done, finalTotal)
        val mime = if (targetFile != null) FileUtils.mime(targetFile) else guessedMime(displayName)
        listener?.onSaved(
            ReceivedItem(
                name = displayName,
                size = done,
                file = targetFile,
                contentUri = targetUri,
                mimeType = mime
            )
        )

        val out = s.getOutputStream()
        val body = "OK".toByteArray(Charsets.UTF_8)
        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
    }

    private fun guessedMime(name: String): String {
        val m = FileUtils.mime(File(name))
        return if (m == "*/*" || m.isBlank()) "application/octet-stream" else m
    }

    private fun writeText(s: Socket, text: String, status: Int = 200) {
        val body = text.toByteArray(Charsets.UTF_8)
        val out = s.getOutputStream()
        val reason = when (status) {
            200 -> "OK"
            500 -> "Internal Server Error"
            else -> "Error"
        }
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
            if (c == -1) {
                return if (bo.size() == 0) null else bo.toString("UTF-8")
            }
            if (c == '\n'.code) break
            if (c != '\r'.code) bo.write(c)
            if (bo.size() > 8192) break
        }
        return bo.toString("UTF-8")
    }

    private fun queryParam(path: String, key: String): String? {
        val q = path.indexOf('?')
        if (q < 0) return null
        val query = path.substring(q + 1)
        for (pair in query.split("&")) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            if (pair.substring(0, eq) != key) continue
            return try {
                URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
            } catch (_: Exception) {
                pair.substring(eq + 1)
            }
        }
        return null
    }

    private fun safeName(name: String): String {
        var n = name.replace('/', '_').replace('\\', '_').replace('\n', ' ').replace('\r', ' ').trim()
        if (n.isEmpty()) n = "file"
        if (n.startsWith(".")) n = "file$n"
        return n
    }

    private fun uniqueName(dir: File, name: String): String {
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        for (i in 1 until 1000) {
            val candidate = "$base ($i)$ext"
            if (!File(dir, candidate).exists()) return candidate
        }
        return name
    }
}
