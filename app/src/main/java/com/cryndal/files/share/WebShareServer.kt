/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.content.Context
import com.cryndal.files.data.FileUtils
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Browser sharing HTTP server.
 * Works seamlessly over Offline LocalOnlyHotspot, System Hotspot, or Same Wi-Fi.
 * Serves files, folders (streamed as .zip), installed apps (.apk / .apks),
 * plus one-click "Download All (.zip)" and HTTP Range resume support.
 */
class WebShareServer(private val context: Context) {

    interface Listener {
        fun onLog(message: String)
        fun onProgress(name: String, sent: Long, total: Long, speedBytesPerSec: Long = 0L)
    }

    private val items = CopyOnWriteArrayList<ShareQueuedItem>()
    private var serverSocket: ServerSocket? = null
    private var locks: ShareLocks? = null

    @Volatile
    private var running = false
    @Volatile
    var listeningPort: Int = -1
        private set

    var listener: Listener? = null

    fun setItems(newItems: List<ShareQueuedItem>) {
        items.clear()
        items.addAll(newItems)
    }

    fun isRunning(): Boolean = running && serverSocket?.isClosed == false

    @Throws(IOException::class)
    fun start(preferredPort: Int = ShareNetwork.BROWSER_PORT): Int {
        stop()
        locks = ShareNetwork.acquireLocks(context, "web")
        var srv: ServerSocket? = null
        var lastErr: IOException? = null
        for (p in preferredPort until preferredPort + 14) {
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

        Thread({ acceptLoop() }, "Cryndal-web-accept").apply {
            isDaemon = true
            start()
        }
        listener?.onLog("Web Share ready on port $port")
        return port
    }

    fun stop() {
        running = false
        listeningPort = -1
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
        locks?.release()
        locks = null
    }

    private fun acceptLoop() {
        while (running) {
            try {
                val sock = serverSocket?.accept() ?: break
                Thread({ handleClient(sock) }, "Cryndal-web-client").apply {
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
            ShareNetwork.configureFastSocket(sock, 180_000)

            val input = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            val requestLine = input.readLine() ?: return
            var rangeHeader: String? = null
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
                if (line.lowercase(Locale.US).startsWith("range:")) {
                    rangeHeader = line.substring(6).trim()
                }
            }

            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0)?.uppercase(Locale.US) ?: "GET"
            val path = (parts.getOrNull(1) ?: "/").substringBefore('?')

            when {
                method == "OPTIONS" -> {
                    val out = sock.getOutputStream()
                    out.write(
                        "HTTP/1.1 204 No Content\r\nAccess-Control-Allow-Origin: *\r\nAccess-Control-Allow-Methods: GET, HEAD, OPTIONS\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.UTF_8)
                    )
                    out.flush()
                }
                path == "/" || path.isEmpty() -> {
                    serveIndex(sock, headOnly = method == "HEAD")
                    if (method != "HEAD") listener?.onLog("Browser connected: ${sock.inetAddress.hostAddress}")
                }
                path == "/info" || path == "/cryndal/info" -> {
                    writeText(sock, "text/plain; charset=utf-8", "CRYNDAL3|WebShare|$listeningPort||", headOnly = method == "HEAD")
                }
                path == "/download-all.zip" -> {
                    serveAllZip(sock, headOnly = method == "HEAD")
                }
                path.startsWith("/f/") -> {
                    val idx = path.removePrefix("/f/").trim('/').toIntOrNull() ?: -1
                    serveSingleItem(sock, idx, rangeHeader, headOnly = method == "HEAD")
                }
                path == "/favicon.ico" -> {
                    val out = sock.getOutputStream()
                    out.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                else -> sendError(sock, 404, "Not found")
            }
        } catch (e: Exception) {
            if (running) listener?.onLog("Browser note: ${e.message ?: e}")
        } finally {
            try { sock.close() } catch (_: Throwable) {}
        }
    }

    private fun serveIndex(sock: Socket, headOnly: Boolean) {
        val snapshot = items.toList()
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset=utf-8>")
            .append("<meta name=viewport content='width=device-width,initial-scale=1'>")
            .append("<title>Cryndal Share</title><style>")
            .append("body{font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;margin:0;background:#0b1116;color:#f0f6fc;}")
            .append("header{padding:20px 18px;background:#131b22;border-bottom:1px solid #26323f;display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:12px;}")
            .append("h1{font-size:20px;margin:0;} .sub{color:#8fa3b0;font-size:13px;margin-top:4px;}")
            .append(".btnAll{background:#009688;color:#fff;text-decoration:none;font-weight:700;font-size:13px;padding:10px 16px;border-radius:12px;}")
            .append("main{max-width:760px;margin:0 auto;padding:16px;}")
            .append(".card{display:flex;justify-content:space-between;align-items:center;gap:12px;background:#131b22;border:1px solid #26323f;border-radius:16px;padding:14px 16px;margin-bottom:10px;}")
            .append(".meta{min-width:0;flex:1;} .nm{font-weight:600;font-size:15px;word-break:break-word;}")
            .append(".tag{display:inline-block;font-size:11px;font-weight:700;color:#2dd4bf;background:rgba(45,212,191,.14);padding:2px 8px;border-radius:999px;margin-top:6px;margin-right:8px;}")
            .append(".sz{color:#8fa3b0;font-size:12px;} .dl{background:#009688;color:#fff;text-decoration:none;padding:9px 15px;border-radius:11px;font-size:13px;font-weight:700;white-space:nowrap;}")
            .append("</style></head><body><header><div><h1>Cryndal Share</h1><div class=sub>${snapshot.size} item(s) ready for fast download</div></div>")
        if (snapshot.size > 1) {
            sb.append("<a class=btnAll href='/download-all.zip'>Download All (.zip)</a>")
        }
        sb.append("</header><main>")
        if (snapshot.isEmpty()) {
            sb.append("<div class=sub>No files or apps selected yet.</div>")
        } else {
            snapshot.forEachIndexed { idx, item ->
                val badge = when (item.kind) {
                    ShareItemKind.APP -> if (item.isSplitApp) "APP BUNDLE" else "APK"
                    ShareItemKind.FOLDER -> "FOLDER ZIP"
                    ShareItemKind.EXTERNAL -> "SHARED"
                    ShareItemKind.FILE -> "FILE"
                }
                val sizeLabel = if (item.sizeBytes > 0) FileUtils.formatSize(item.sizeBytes) else "Stream"
                sb.append("<div class=card><div class=meta><div class=nm>")
                    .append(escapeHtml(item.sendFileName))
                    .append("</div><div><span class=tag>").append(badge).append("</span><span class=sz>")
                    .append(sizeLabel).append("</span></div></div>")
                    .append("<a class=dl href='/f/").append(idx).append("'>Download</a></div>")
            }
        }
        sb.append("</main></body></html>")
        writeText(sock, "text/html; charset=utf-8", sb.toString(), headOnly)
    }

    private fun serveSingleItem(sock: Socket, idx: Int, range: String?, headOnly: Boolean) {
        val snapshot = items.toList()
        if (idx < 0 || idx >= snapshot.size) {
            sendError(sock, 404, "Item not found")
            return
        }
        val item = snapshot[idx]
        var payload: PreparedPayload? = null
        try {
            payload = TransferClient.preparePayload(context, item)
            val file = payload.file
            val totalLen = file.length()
            var start = 0L
            var end = (totalLen - 1).coerceAtLeast(0L)
            var partial = false

            if (range != null && range.startsWith("bytes=") && totalLen > 0) {
                try {
                    val r = range.substring(6).substringBefore(',')
                    val dash = r.indexOf('-')
                    if (dash >= 0) {
                        val a = r.substring(0, dash).trim()
                        val b = r.substring(dash + 1).trim()
                        if (a.isNotEmpty()) start = a.toLong()
                        if (b.isNotEmpty()) end = b.toLong()
                        if (end >= totalLen) end = totalLen - 1
                        if (start < 0) start = 0
                        if (start > end) {
                            start = 0
                            end = totalLen - 1
                        } else {
                            partial = true
                        }
                    }
                } catch (_: Throwable) {
                    start = 0
                    end = totalLen - 1
                    partial = false
                }
            }

            val contentLen = if (totalLen == 0L) 0L else end - start + 1
            val rawMime = FileUtils.mime(file)
            val contentType = if (rawMime == "*/*" || rawMime.isBlank()) "application/octet-stream" else rawMime
            val encodedName = try {
                URLEncoder.encode(payload.sendName, "UTF-8").replace("+", "%20")
            } catch (_: Throwable) {
                sanitizeHeaderName(payload.sendName)
            }

            val raw = BufferedOutputStream(sock.getOutputStream(), TransferProtocol.IO_CHUNK_BYTES)
            val hdr = StringBuilder()
            hdr.append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            hdr.append("Content-Type: ").append(contentType).append("\r\n")
            hdr.append("Content-Length: ").append(contentLen).append("\r\n")
            hdr.append("Accept-Ranges: bytes\r\n")
            hdr.append("Cache-Control: no-store\r\n")
            if (partial) {
                hdr.append("Content-Range: bytes ").append(start).append("-").append(end).append("/").append(totalLen).append("\r\n")
            }
            hdr.append("Content-Disposition: attachment; filename=\"").append(sanitizeHeaderName(payload.sendName))
                .append("\"; filename*=UTF-8''").append(encodedName).append("\r\n")
            hdr.append("Connection: close\r\n\r\n")
            raw.write(hdr.toString().toByteArray(Charsets.UTF_8))

            if (!headOnly && contentLen > 0) {
                FileInputStream(file).use { fis ->
                    var skip = start
                    while (skip > 0) {
                        val n = fis.skip(skip)
                        if (n <= 0) {
                            if (fis.read() == -1) break
                            skip--
                        } else {
                            skip -= n
                        }
                    }
                    val buf = ByteArray(TransferProtocol.IO_CHUNK_BYTES)
                    var remaining = contentLen
                    var done = 0L
                    var lastPost = 0L
                    var winStart = System.currentTimeMillis()
                    var winBytes = 0L
                    var speed = 0L
                    while (remaining > 0) {
                        val n = fis.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (n <= 0) break
                        raw.write(buf, 0, n)
                        remaining -= n
                        done += n
                        winBytes += n
                        val now = System.currentTimeMillis()
                        if (now - winStart >= 450L) {
                            speed = (winBytes * 1000L) / (now - winStart).coerceAtLeast(1L)
                            winStart = now
                            winBytes = 0L
                        }
                        if (now - lastPost > 100 || remaining == 0L) {
                            lastPost = now
                            listener?.onProgress(payload.sendName, done, contentLen, speed)
                        }
                    }
                }
            }
            raw.flush()
            if (!headOnly) listener?.onLog("Sent ${payload.sendName}")
        } catch (e: Exception) {
            sendError(sock, 500, "Transfer error: ${e.message}")
        } finally {
            if (payload?.cleanupTemp == true) payload.file.delete()
        }
    }

    private fun serveAllZip(sock: Socket, headOnly: Boolean) {
        val snapshot = items.toList()
        val raw = BufferedOutputStream(sock.getOutputStream(), TransferProtocol.IO_CHUNK_BYTES)
        val hdr = "HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\n" +
            "Cache-Control: no-store\r\n" +
            "Content-Disposition: attachment; filename=\"CryndalShare.zip\"\r\n" +
            "Connection: close\r\n\r\n"
        raw.write(hdr.toByteArray(Charsets.UTF_8))
        if (!headOnly) {
            ZipOutputStream(raw).use { zos ->
                val usedNames = HashSet<String>()
                for (item in snapshot) {
                    var payload: PreparedPayload? = null
                    try {
                        payload = TransferClient.preparePayload(context, item)
                        var entryName = payload.sendName
                        if (!usedNames.add(entryName)) {
                            entryName = "${System.currentTimeMillis()}_$entryName"
                        }
                        zos.putNextEntry(ZipEntry(entryName))
                        FileInputStream(payload.file).use { fis ->
                            val buf = ByteArray(128 * 1024)
                            while (true) {
                                val n = fis.read(buf)
                                if (n <= 0) break
                                zos.write(buf, 0, n)
                            }
                        }
                        zos.closeEntry()
                    } catch (_: Throwable) {
                    } finally {
                        if (payload?.cleanupTemp == true) payload.file.delete()
                    }
                }
                zos.finish()
            }
            listener?.onLog("Sent all items as CryndalShare.zip")
        }
        raw.flush()
    }

    private fun writeText(sock: Socket, type: String, text: String, headOnly: Boolean = false) {
        val body = text.toByteArray(Charsets.UTF_8)
        val out = BufferedOutputStream(sock.getOutputStream())
        val headers = "HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        if (!headOnly) out.write(body)
        out.flush()
    }

    private fun sendError(sock: Socket, code: Int, message: String) {
        val body = message.toByteArray(Charsets.UTF_8)
        val out = sock.getOutputStream()
        val reason = when (code) {
            403 -> "Forbidden"
            404 -> "Not Found"
            else -> "Error"
        }
        out.write(
            "HTTP/1.1 $code $reason\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                .toByteArray(Charsets.UTF_8)
        )
        out.write(body)
        out.flush()
    }

    private fun sanitizeHeaderName(s: String): String = s.replace('"', '_').replace('\n', '_').replace('\r', '_')

    private fun escapeHtml(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
