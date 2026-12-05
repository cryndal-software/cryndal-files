/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.transfer

import com.cryndal.files.data.FileUtils
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Browser mode: small HTTP server so a PC or phone browser can open http://IP:PORT
 * and download the shared files (folders are zipped on the fly).
 */
class ShareServer {

    interface Listener {
        fun onLog(line: String)
        fun onProgress(name: String, sent: Long, total: Long)
    }

    data class Item(
        val name: String,
        val file: File?,
        val dir: File?,
        val size: Long
    )

    private val items = ArrayList<Item>()
    private var server: ServerSocket? = null
    @Volatile
    private var running = false
    var listener: Listener? = null

    fun add(f: File?) {
        if (f == null || !f.exists()) return
        for (i in items) {
            val have = i.file ?: i.dir
            if (have != null && have.absolutePath == f.absolutePath) return
        }
        if (f.isDirectory) {
            items.add(Item("${f.name}.zip", null, f, -1L))
        } else {
            items.add(Item(f.name, f, null, f.length()))
        }
    }

    fun isRunning(): Boolean = running && server?.isClosed == false

    @Throws(IOException::class)
    fun start(): Int {
        var last: IOException? = null
        server = try {
            ServerSocket(0, 50, InetAddress.getByName("0.0.0.0"))
        } catch (e: IOException) {
            last = e
            try {
                ServerSocket(0)
            } catch (e2: IOException) {
                throw last ?: e2
            }
        }
        val srv = server!!
        srv.reuseAddress = true
        running = true
        Thread({ acceptLoop() }, "ShareServer-accept").apply {
            isDaemon = true
            start()
        }
        val port = srv.localPort
        log("ShareServer listening on port $port")
        return port
    }

    fun stop() {
        running = false
        try { server?.close() } catch (_: Exception) {}
        server = null
    }

    private fun acceptLoop() {
        while (running) {
            try {
                val s = server?.accept() ?: break
                log("ShareServer accepted connection from ${s.inetAddress.hostAddress}")
                Thread({ handle(s) }, "ShareServer-client").apply {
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
            val input = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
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
            val path = if (parts.size >= 2) parts[1] else "/"

            when {
                path == "/" || path.startsWith("/?") -> {
                    sendIndex(s)
                    log("browser GET / from ${s.inetAddress.hostAddress}")
                }
                path == "/info" -> {
                    write(s, "text/plain; charset=utf-8", "CRYNDAL|ShareServer".toByteArray(Charsets.UTF_8))
                }
                path.startsWith("/f/") -> {
                    sendItem(s, path.substring(3).trim().toIntOrNull() ?: -1, rangeHeader)
                }
                path == "/favicon.ico" -> {
                    val out = s.getOutputStream()
                    out.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                else -> send404(s)
            }
        } catch (e: Exception) {
            log("browser error: $e")
        } finally {
            try { s.close() } catch (_: Exception) {}
        }
    }

    private fun sendIndex(s: Socket) {
        val sb = StringBuilder()
        sb.append("<!doctype html><html><head><meta charset=utf-8>")
            .append("<meta name=viewport content='width=device-width,initial-scale=1'>")
            .append("<title>Cryndal Files</title><style>")
            .append("body{font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;margin:0;background:#0f1115;color:#e8eaed;}")
            .append("header{padding:24px 20px;background:#161a20;border-bottom:1px solid #232a33;}")
            .append("h1{font-size:22px;margin:0 0 4px;} .sub{color:#9aa4b2;font-size:13px;}")
            .append("ul{list-style:none;margin:0;padding:14px 16px;max-width:760px;}")
            .append("li{margin:8px 0;}")
            .append("a.card{display:flex;justify-content:space-between;align-items:center;gap:12px;text-decoration:none;color:#e8eaed;background:#1b2027;border:1px solid #232a33;border-radius:14px;padding:16px 18px;}")
            .append("a.card:hover{background:#232a33;} .nm{font-weight:600;word-break:break-word;} .sz{color:#9aa4b2;font-size:12px;white-space:nowrap;}")
            .append(".hint{color:#9aa4b2;font-size:12px;padding:0 20px 18px;}")
            .append("</style></head><body>")
            .append("<header><h1>Cryndal Files</h1><div class=sub>Offline share - click a file to download</div></header><ul>")
        items.forEachIndexed { idx, it ->
            val sz = if (it.size >= 0) FileUtils.formatSize(it.size) else "folder"
            sb.append("<li><a class=card href='/f/").append(idx)
                .append("'><span class=nm>").append(escape(it.name))
                .append("</span><span class=sz>").append(sz).append("</span></a></li>")
        }
        if (items.isEmpty()) sb.append("<li><div class=sub>Nothing is shared yet.</div></li>")
        sb.append("</ul><div class=hint>Keep the phone screen open while downloading.</div>")
            .append("</body></html>")
        write(s, "text/html; charset=utf-8", sb.toString().toByteArray(Charsets.UTF_8))
    }

    private fun write(s: Socket, type: String, body: ByteArray) {
        val out = BufferedOutputStream(s.getOutputStream())
        val headers = "HTTP/1.1 200 OK\r\nContent-Type: $type\r\n" +
            "Content-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
    }

    private fun sendItem(s: Socket, idx: Int, range: String?) {
        if (idx < 0 || idx >= items.size) {
            send404(s)
            return
        }
        val it = items[idx]
        val raw = BufferedOutputStream(s.getOutputStream(), 64 * 1024)
        if (it.file != null) {
            val f = it.file
            val length = f.length()
            var start = 0L
            var end = (length - 1).coerceAtLeast(0L)
            var partial = false
            if (range != null && range.startsWith("bytes=") && length > 0) {
                try {
                    val r = range.substring(6)
                    val dash = r.indexOf('-')
                    val a = r.substring(0, dash).trim()
                    val b = r.substring(dash + 1).trim()
                    if (a.isNotEmpty()) start = a.toLong()
                    if (b.isNotEmpty()) end = b.toLong()
                    if (end >= length) end = length - 1
                    if (start < 0) start = 0
                    if (start > end) {
                        start = 0
                        end = length - 1
                    } else {
                        partial = true
                    }
                } catch (_: Exception) {
                    start = 0
                    end = length - 1
                    partial = false
                }
            }
            val len = if (length == 0L) 0L else end - start + 1
            val h = StringBuilder()
            h.append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            h.append("Content-Type: ").append(FileUtils.mime(f)).append("\r\n")
            h.append("Content-Length: ").append(len).append("\r\n")
            h.append("Accept-Ranges: bytes\r\n")
            if (partial) {
                h.append("Content-Range: bytes ").append(start).append("-").append(end).append("/").append(length).append("\r\n")
            }
            h.append("Content-Disposition: attachment; filename=\"").append(sanitize(it.name)).append("\"\r\nConnection: close\r\n\r\n")
            raw.write(h.toString().toByteArray(Charsets.UTF_8))

            if (len > 0) {
                FileInputStream(f).use { fis ->
                    var skip = start
                    while (skip > 0) {
                        val n = fis.skip(skip)
                        if (n <= 0) break
                        skip -= n
                    }
                    val buf = ByteArray(64 * 1024)
                    var remaining = len
                    var done = 0L
                    while (remaining > 0) {
                        val n = fis.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (n <= 0) break
                        raw.write(buf, 0, n)
                        remaining -= n
                        done += n
                        listener?.onProgress(it.name, done, len)
                    }
                }
            }
            raw.flush()
            log("downloaded ${it.name} (${FileUtils.formatSize(len)})")
        } else if (it.dir != null) {
            val hdr = "HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\n" +
                "Content-Disposition: attachment; filename=\"${sanitize(it.name)}\"\r\nConnection: close\r\n\r\n"
            raw.write(hdr.toByteArray(Charsets.UTF_8))
            ZipOutputStream(raw).use { zos ->
                addDir(it.dir, it.dir.name, zos)
                zos.finish()
            }
            raw.flush()
            log("downloaded folder ${it.name}")
        }
    }

    private fun addDir(dir: File, base: String, zos: ZipOutputStream) {
        val kids = dir.listFiles() ?: return
        for (c in kids) {
            val entry = "$base/${c.name}"
            if (c.isDirectory) {
                addDir(c, entry, zos)
            } else {
                zos.putNextEntry(ZipEntry(entry))
                FileInputStream(c).use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        zos.write(buf, 0, n)
                    }
                }
                zos.closeEntry()
            }
        }
    }

    private fun send404(s: Socket) {
        val body = "Not found".toByteArray(Charsets.UTF_8)
        val out = s.getOutputStream()
        out.write("HTTP/1.1 404 Not Found\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
    }

    private fun log(line: String) {
        listener?.onLog(line)
    }

    private fun sanitize(s: String): String = s.replace('"', '_').replace('\n', '_').replace('\r', '_')

    private fun escape(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
