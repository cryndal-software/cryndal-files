/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.transfer

import android.os.Environment
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale

/**
 * Runs on the receiving phone. Answers UDP discovery broadcasts and accepts
 * files pushed via HTTP POST /upload?name=... into Download/CryndalShare.
 */
class ReceiveServer {

    interface Listener {
        fun onStatus(line: String)
        fun onProgress(name: String, done: Long, total: Long)
        fun onSaved(file: File)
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
                    server = ServerSocket(p)
                    break
                } catch (e: IOException) {
                    last = e
                }
            }
        }
        if (server == null) {
            try {
                server = ServerSocket(0)
            } catch (e: IOException) {
                throw last ?: e
            }
        }
        val srv = server!!
        srv.reuseAddress = true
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
                            try { Thread.sleep(200) } catch (_: Exception) {}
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
            s.soTimeout = 60_000
            s.tcpNoDelay = true
            val input = BufferedInputStream(s.getInputStream(), 64 * 1024)
            val requestLine = readLine(input) ?: return

            var contentLength = -1L
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                if (line.lowercase(Locale.US).startsWith("content-length:")) {
                    contentLength = line.substring(15).trim().toLongOrNull() ?: -1L
                }
            }

            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0) ?: "GET"
            val path = parts.getOrNull(1) ?: "/"

            when {
                path == "/info" -> writeText(s, "CRYNDAL|$deviceName")
                method == "POST" && path.startsWith("/upload") -> {
                    val name = queryParam(path, "name")?.takeIf { it.isNotBlank() } ?: "file"
                    receiveFile(s, input, name, contentLength)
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

    private fun receiveFile(s: Socket, input: InputStream, rawName: String, length: Long) {
        val name = safeName(rawName)
        @Suppress("DEPRECATION")
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "CryndalShare"
        )
        if (!dir.exists() && !dir.mkdirs()) {
            listener?.onStatus("Could not create Download/CryndalShare")
            writeText(s, "ERROR no storage permission", 500)
            return
        }
        var target = File(dir, name)
        if (target.exists()) target = File(dir, uniqueName(dir, name))

        listener?.onStatus("Receiving ${target.name}…")
        val fos = try {
            FileOutputStream(target)
        } catch (e: Exception) {
            listener?.onStatus("Cannot write to Download/CryndalShare: ${e.message}")
            writeText(s, "ERROR cannot write to Download/CryndalShare", 500)
            return
        }

        var done = 0L
        var lastPost = 0L
        fos.use { outStream ->
            val buf = ByteArray(64 * 1024)
            var remaining = length
            while (remaining > 0) {
                val want = minOf(buf.size.toLong(), remaining).toInt()
                val n = input.read(buf, 0, want)
                if (n <= 0) break
                outStream.write(buf, 0, n)
                done += n
                remaining -= n
                val now = System.currentTimeMillis()
                if (now - lastPost > 200) {
                    lastPost = now
                    listener?.onProgress(target.name, done, length)
                }
            }
            outStream.flush()
        }

        if (length > 0 && done < length) {
            listener?.onStatus("Partial file: ${target.name}")
        } else {
            listener?.onStatus("Received ${target.name}")
        }
        listener?.onProgress(target.name, done, if (length > 0) length else done)
        listener?.onSaved(target)

        val out = s.getOutputStream()
        val body = "OK".toByteArray(Charsets.UTF_8)
        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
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
