/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.content.Context
import com.cryndal.files.data.ArchiveHelper
import com.cryndal.files.data.PrivilegedFs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.URLEncoder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class PreparedPayload(
    val file: File,
    val sendName: String,
    val cleanupTemp: Boolean
)

data class SendBatchResult(
    val succeeded: Int,
    val failed: List<String>
)

object TransferClient {

    /**
     * Converts any ShareQueuedItem (normal file, folder, installed APK / split APKs,
     * root/Android-data file, or external shared file) into a readable File ready to stream.
     */
    fun preparePayload(context: Context, item: ShareQueuedItem): PreparedPayload {
        val shareTmpDir = File(context.cacheDir, "share_payloads").apply { mkdirs() }
        return when (item.kind) {
            ShareItemKind.FOLDER -> {
                val src = File(item.path)
                val outZip = File(shareTmpDir, "${item.displayName}_${System.currentTimeMillis()}.zip")
                ArchiveHelper.zipFolder(src, outZip)
                PreparedPayload(outZip, item.sendFileName, cleanupTemp = true)
            }
            ShareItemKind.APP -> {
                val base = File(item.path)
                if (!base.exists()) throw IllegalStateException("APK not found: ${item.displayName}")
                if (item.splitPaths.isEmpty()) {
                    PreparedPayload(base, item.sendFileName, cleanupTemp = false)
                } else {
                    val outBundle = File(shareTmpDir, "${System.currentTimeMillis()}_${item.sendFileName}")
                    ZipOutputStream(BufferedOutputStream(FileOutputStream(outBundle), 64 * 1024)).use { zos ->
                        addSingleToZip(zos, base, "base.apk")
                        item.splitPaths.forEachIndexed { idx, splitPath ->
                            val sf = File(splitPath)
                            if (sf.exists() && sf.canRead()) {
                                val entryName = sf.name.ifBlank { "split_$idx.apk" }
                                addSingleToZip(zos, sf, entryName)
                            }
                        }
                    }
                    PreparedPayload(outBundle, item.sendFileName, cleanupTemp = true)
                }
            }
            ShareItemKind.FILE, ShareItemKind.EXTERNAL -> {
                val direct = File(item.path)
                val resolved = if (direct.exists() && direct.canRead()) {
                    direct
                } else {
                    PrivilegedFs.materializeForRead(item.path, shareTmpDir)
                }
                if (!resolved.exists() || !resolved.canRead()) {
                    throw IllegalStateException("Cannot read ${item.displayName}")
                }
                val isTemp = resolved.absolutePath != direct.absolutePath
                PreparedPayload(resolved, item.sendFileName, cleanupTemp = isTemp)
            }
        }
    }

    private fun addSingleToZip(zos: ZipOutputStream, file: File, entryName: String) {
        zos.putNextEntry(ZipEntry(entryName))
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                zos.write(buf, 0, n)
            }
        }
        zos.closeEntry()
    }

    suspend fun sendAll(
        context: Context,
        peer: SharePeer,
        items: List<ShareQueuedItem>,
        onItemPreparing: (index: Int, total: Int, item: ShareQueuedItem) -> Unit,
        onProgress: (TransferProgress) -> Unit
    ): SendBatchResult {
        val locks = ShareNetwork.acquireLocks(context, "send")
        var succeeded = 0
        val failed = ArrayList<String>()

        try {
            val totalCount = items.size
            for ((idx, item) in items.withIndex()) {
                currentCoroutineContext().ensureActive()
                val itemNumber = idx + 1
                onItemPreparing(itemNumber, totalCount, item)

                var payload: PreparedPayload? = null
                try {
                    payload = preparePayload(context, item)
                    uploadSingleFile(
                        context = context,
                        peer = peer,
                        file = payload.file,
                        sendName = payload.sendName,
                        displayName = item.displayName,
                        itemIndex = itemNumber,
                        itemTotal = totalCount,
                        onProgress = onProgress
                    )
                    succeeded++
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed.add("${item.displayName} (${e.message ?: "error"})")
                } finally {
                    if (payload?.cleanupTemp == true) {
                        payload.file.delete()
                    }
                }
            }
        } finally {
            locks.release()
        }
        return SendBatchResult(succeeded, failed)
    }

    private suspend fun uploadSingleFile(
        context: Context,
        peer: SharePeer,
        file: File,
        sendName: String,
        displayName: String,
        itemIndex: Int,
        itemTotal: Int,
        onProgress: (TransferProgress) -> Unit
    ) {
        val len = file.length()
        val encodedQuery = try {
            URLEncoder.encode(sendName, "UTF-8")
        } catch (_: Throwable) {
            "file"
        }
        val b64Name = ShareNetwork.encodeNameB64(sendName)

        ShareNetwork.openSmartSocket(context, peer.ip, peer.port, 8000, 180_000).use { sock ->
            sock.sendBufferSize = 256 * 1024
            val out = BufferedOutputStream(sock.getOutputStream(), 128 * 1024)
            val headers = "POST /cryndal/upload?name=$encodedQuery HTTP/1.1\r\n" +
                "Host: ${peer.ip}:${peer.port}\r\n" +
                "Content-Type: application/octet-stream\r\n" +
                "Content-Length: $len\r\n" +
                "X-File-Name-B64: $b64Name\r\n" +
                "X-Item-Index: $itemIndex\r\n" +
                "X-Item-Total: $itemTotal\r\n" +
                "Connection: close\r\n\r\n"
            out.write(headers.toByteArray(Charsets.UTF_8))

            val startMs = System.currentTimeMillis()
            var done = 0L
            var lastPost = 0L
            val buf = ByteArray(128 * 1024)

            FileInputStream(file).use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    done += n
                    val now = System.currentTimeMillis()
                    if (now - lastPost > 120 || done == len) {
                        lastPost = now
                        val elapsed = (now - startMs).coerceAtLeast(100L)
                        val speed = (done * 1000L) / elapsed
                        onProgress(
                            TransferProgress(
                                currentName = displayName,
                                itemIndex = itemIndex,
                                itemTotal = itemTotal,
                                bytesDone = done,
                                bytesTotal = len,
                                speedBytesPerSec = speed
                            )
                        )
                    }
                }
            }
            out.flush()

            val resp = readHttpResponse(sock.getInputStream())
            if (resp.code != 200) {
                throw IllegalStateException(resp.body.ifBlank { "HTTP ${resp.code}" })
            }
        }
    }

    private data class HttpResp(val code: Int, val body: String)

    private fun readHttpResponse(input: InputStream): HttpResp {
        val statusLine = readLine(input) ?: return HttpResp(0, "No response from receiver")
        val code = statusLine.split(" ").getOrNull(1)?.toIntOrNull() ?: 0
        var contentLength = -1
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            if (line.lowercase().startsWith("content-length:")) {
                contentLength = line.substring(15).trim().toIntOrNull() ?: -1
            }
        }
        val body = if (contentLength == 0) {
            ""
        } else {
            val bo = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            var left = if (contentLength > 0) contentLength else 4096
            while (left > 0) {
                val n = input.read(buf, 0, minOf(buf.size, left))
                if (n <= 0) break
                bo.write(buf, 0, n)
                left -= n
            }
            bo.toString("UTF-8").trim()
        }
        return HttpResp(code, body)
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
}
