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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class PreparedPayload(
    val file: File,
    val sendName: String,
    val cleanupTemp: Boolean
)

data class SendBatchResult(
    val succeeded: Int,
    val failed: List<String>,
    val declined: Boolean = false,
    val timedOutWaitingAccept: Boolean = false
)

/**
 * High-speed persistent TCP client implementing the CSH3 binary framing stream.
 */
object TransferClient {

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
        senderName: String = ShareNetwork.deviceName(context),
        requireAcceptHandshake: Boolean = true,
        onWaitingForAccept: () -> Unit = {},
        onItemPreparing: (index: Int, total: Int, item: ShareQueuedItem) -> Unit,
        onProgress: (TransferProgress) -> Unit
    ): SendBatchResult {
        if (items.isEmpty()) return SendBatchResult(0, emptyList())
        val locks = ShareNetwork.acquireLocks(context, "send")
        var succeeded = 0
        val failed = ArrayList<String>()

        try {
            val offerId = UUID.randomUUID().toString()
            val estimatedTotalBytes = items.sumOf { it.sizeBytes.coerceAtLeast(0L) }
            val previews = items.take(6).map { it.displayName }

            val sock = try {
                ShareNetwork.openSmartSocket(
                    context = context,
                    host = peer.ip,
                    port = peer.port,
                    connectTimeoutMs = 7000,
                    readTimeoutMs = 15_000,
                    preferredNetwork = peer.boundNetwork
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return SendBatchResult(0, listOf("Could not reach ${peer.name} (${e.message ?: "connection failed"})"))
            }

            sock.use { conn ->
                val dis = DataInputStream(BufferedInputStream(conn.getInputStream(), 16 * 1024))
                val dos = DataOutputStream(BufferedOutputStream(conn.getOutputStream(), TransferProtocol.IO_CHUNK_BYTES))

                // 1) Send CSH3 HELLO + Offer metadata
                dos.write(TransferProtocol.MAGIC)
                dos.writeInt(TransferProtocol.VERSION)
                TransferProtocol.writeUtf(dos, ShareNetwork.cleanName(senderName))
                TransferProtocol.writeUtf(dos, offerId)
                dos.writeInt(items.size)
                dos.writeLong(estimatedTotalBytes)
                dos.writeInt(previews.size)
                for (p in previews) TransferProtocol.writeUtf(dos, p)
                dos.flush()

                // 2) Wait directly on the open socket for Accept/Decline/Ping (zero polling latency!)
                if (requireAcceptHandshake) {
                    onWaitingForAccept()
                }
                val acceptDeadline = System.currentTimeMillis() + 92_000L
                var accepted = false
                while (!accepted) {
                    currentCoroutineContext().ensureActive()
                    if (System.currentTimeMillis() > acceptDeadline) {
                        return SendBatchResult(0, emptyList(), timedOutWaitingAccept = true)
                    }
                    val resp = try {
                        dis.read()
                    } catch (e: IOException) {
                        return SendBatchResult(0, listOf("Connection lost while waiting for ${peer.name}"))
                    }
                    when (resp) {
                        TransferProtocol.RESP_PING -> continue
                        TransferProtocol.RESP_ACCEPT -> accepted = true
                        TransferProtocol.RESP_DECLINE -> return SendBatchResult(0, emptyList(), declined = true)
                        TransferProtocol.RESP_BUSY -> return SendBatchResult(0, listOf("${peer.name} is busy with another transfer"))
                        -1 -> return SendBatchResult(0, emptyList(), declined = true)
                    }
                }

                // Extend timeout for large files once accepted
                conn.soTimeout = 120_000

                // 3) Stream all items sequentially over the same persistent socket
                var overallDone = 0L
                var overallTotal = estimatedTotalBytes
                var speedWindowStartMs = System.currentTimeMillis()
                var speedWindowBytes = 0L
                var currentSpeed = 0L
                val buf = ByteArray(TransferProtocol.IO_CHUNK_BYTES)
                val totalCount = items.size

                for ((idx, item) in items.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    val itemNumber = idx + 1
                    onItemPreparing(itemNumber, totalCount, item)

                    var payload: PreparedPayload? = null
                    try {
                        payload = preparePayload(context, item)
                        val fileLen = payload.file.length()
                        if (item.sizeBytes <= 0L) {
                            overallTotal += fileLen
                        } else if (fileLen > item.sizeBytes) {
                            overallTotal += (fileLen - item.sizeBytes)
                        }

                        dos.writeByte(TransferProtocol.FRAME_FILE)
                        dos.writeInt(itemNumber)
                        dos.writeInt(totalCount)
                        TransferProtocol.writeUtf(dos, payload.sendName)
                        dos.writeLong(fileLen)
                        dos.writeInt(item.kind.ordinal)

                        val crc = CRC32()
                        var itemDone = 0L
                        var lastUiMs = 0L

                        FileInputStream(payload.file).use { fis ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = fis.read(buf)
                                if (n <= 0) break
                                dos.write(buf, 0, n)
                                crc.update(buf, 0, n)
                                itemDone += n
                                overallDone += n
                                speedWindowBytes += n

                                val now = System.currentTimeMillis()
                                if (now - speedWindowStartMs >= 450L) {
                                    val winMs = (now - speedWindowStartMs).coerceAtLeast(1L)
                                    currentSpeed = (speedWindowBytes * 1000L) / winMs
                                    speedWindowStartMs = now
                                    speedWindowBytes = 0L
                                }
                                if (now - lastUiMs >= 90L || itemDone == fileLen) {
                                    lastUiMs = now
                                    val effTotal = maxOf(overallTotal, overallDone)
                                    val eta = if (currentSpeed > 0L && effTotal > overallDone) {
                                        (effTotal - overallDone) / currentSpeed
                                    } else -1L
                                    onProgress(
                                        TransferProgress(
                                            currentName = item.displayName,
                                            itemIndex = itemNumber,
                                            itemTotal = totalCount,
                                            bytesDone = itemDone,
                                            bytesTotal = fileLen,
                                            speedBytesPerSec = currentSpeed,
                                            overallBytesDone = overallDone,
                                            overallBytesTotal = effTotal,
                                            etaSeconds = eta
                                        )
                                    )
                                }
                            }
                        }

                        dos.writeLong(crc.value)
                        dos.flush()

                        val ack = dis.read()
                        if (ack != TransferProtocol.ACK_FILE) {
                            throw IOException("Receiver could not save ${item.displayName}")
                        }
                        succeeded++
                    } catch (ce: CancellationException) {
                        try {
                            dos.writeByte(TransferProtocol.FRAME_CANCEL)
                            dos.flush()
                        } catch (_: Throwable) {}
                        throw ce
                    } catch (e: Exception) {
                        failed.add("${item.displayName} (${e.message ?: "error"})")
                        break // Stream framing would desync on partial payload read failure
                    } finally {
                        if (payload?.cleanupTemp == true) {
                            payload.file.delete()
                        }
                    }
                }

                if (failed.isEmpty()) {
                    try {
                        dos.writeByte(TransferProtocol.FRAME_DONE)
                        dos.flush()
                        dis.read()
                    } catch (_: Throwable) {}
                }
            }
        } finally {
            locks.release()
        }
        return SendBatchResult(succeeded, failed)
    }
}
