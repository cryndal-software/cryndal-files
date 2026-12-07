/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShareProtocolTest {

    @Test
    fun qrCode_encodesAndRendersValidFinderAndBitmap() {
        val url = "http://192.168.43.1:8098"
        val matrix = QrCode.encode(url)
        assertNotNull(matrix)
        assertTrue(matrix!!.size >= 21)
        // Top-left 7x7 finder corners must be dark
        assertTrue(matrix.get(0, 0))
        assertTrue(matrix.get(6, 0))
        assertTrue(matrix.get(0, 6))
        assertTrue(matrix.get(3, 3))
        val bmp = QrCode.renderBitmap(url, targetSizePx = 520)
        assertNotNull(bmp)
        assertTrue(bmp!!.width >= 200 && bmp.height == bmp.width)
    }

    @Test
    fun transferServer_offerAcceptAndUploadRoundtrip(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val srcFile = File(ctx.cacheDir, "test_payload_${System.currentTimeMillis()}.bin")
        val payloadBytes = ByteArray(128 * 1024) { (it % 251).toByte() }
        srcFile.writeBytes(payloadBytes)

        val savedLatch = CountDownLatch(1)
        var savedFile: ReceivedShareFile? = null
        var receivedOffer: IncomingTransferOffer? = null

        val server = TransferServer(ctx)
        server.listener = object : TransferServer.Listener {
            override fun onStatus(message: String) {}
            override fun onIncomingOffer(offer: IncomingTransferOffer) {
                receivedOffer = offer
                server.acceptOffer(offer.offerId)
            }
            override fun onProgress(progress: TransferProgress) {}
            override fun onFileSaved(item: ReceivedShareFile) {
                savedFile = item
                savedLatch.countDown()
            }
        }

        val port = server.start("TestReceiver", 18095)
        try {
            val probed = ShareNetwork.probeReceiver(ctx, "127.0.0.1", port, timeoutMs = 2000)
            assertNotNull(probed)
            assertEquals("TestReceiver", probed!!.name)

            val item = ShareQueuedItem(
                id = "file:${srcFile.absolutePath}",
                displayName = srcFile.name,
                sendFileName = srcFile.name,
                path = srcFile.absolutePath,
                sizeBytes = srcFile.length(),
                kind = ShareItemKind.FILE
            )
            var waitingTriggered = false
            val res = TransferClient.sendAll(
                context = ctx,
                peer = probed,
                items = listOf(item),
                senderName = "TestSender",
                requireAcceptHandshake = true,
                onWaitingForAccept = { waitingTriggered = true },
                onItemPreparing = { _, _, _ -> },
                onProgress = {}
            )

            assertTrue(waitingTriggered)
            assertNotNull(receivedOffer)
            assertEquals("TestSender", receivedOffer!!.senderName)
            assertEquals(1, res.succeeded)
            assertTrue(res.failed.isEmpty())
            assertTrue(savedLatch.await(5, TimeUnit.SECONDS))
            assertNotNull(savedFile)
            assertEquals(payloadBytes.size.toLong(), savedFile!!.size)
            savedFile!!.file?.delete()
        } finally {
            server.stop()
            srcFile.delete()
        }
    }

    @Test
    fun transferServer_offerDeclinedStopsTransfer(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val srcFile = File(ctx.cacheDir, "decline_test_${System.currentTimeMillis()}.txt")
        srcFile.writeText("hello")

        val server = TransferServer(ctx)
        server.listener = object : TransferServer.Listener {
            override fun onStatus(message: String) {}
            override fun onIncomingOffer(offer: IncomingTransferOffer) {
                server.declineOffer(offer.offerId)
            }
            override fun onProgress(progress: TransferProgress) {}
            override fun onFileSaved(item: ReceivedShareFile) {}
        }

        val port = server.start("DeclineReceiver", 18115)
        try {
            val peer = SharePeer("127.0.0.1:$port", "DeclineReceiver", "127.0.0.1", port, PeerSource.MANUAL)
            val item = ShareQueuedItem(
                id = "file:${srcFile.absolutePath}",
                displayName = srcFile.name,
                sendFileName = srcFile.name,
                path = srcFile.absolutePath,
                sizeBytes = srcFile.length(),
                kind = ShareItemKind.FILE
            )
            val res = TransferClient.sendAll(
                context = ctx,
                peer = peer,
                items = listOf(item),
                senderName = "SenderPhone",
                requireAcceptHandshake = true,
                onItemPreparing = { _, _, _ -> },
                onProgress = {}
            )
            assertTrue(res.declined)
            assertEquals(0, res.succeeded)
        } finally {
            server.stop()
            srcFile.delete()
        }
    }

    @Test
    fun webShareServer_servesIndexSingleFileRangeAndAllZip() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val f1 = File(ctx.cacheDir, "web_a_${System.currentTimeMillis()}.txt").apply {
            writeText("Cryndal WebShare Content 12345")
        }
        val f2 = File(ctx.cacheDir, "web_b_${System.currentTimeMillis()}.txt").apply {
            writeText("Second File Body")
        }

        val web = WebShareServer(ctx)
        web.setItems(
            listOf(
                ShareQueuedItem("1", f1.name, f1.name, f1.absolutePath, f1.length(), ShareItemKind.FILE),
                ShareQueuedItem("2", f2.name, f2.name, f2.absolutePath, f2.length(), ShareItemKind.FILE)
            )
        )
        val port = web.start(18098)
        try {
            // 1. Index HTML
            val idxConn = URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
            assertEquals(200, idxConn.responseCode)
            val html = idxConn.inputStream.bufferedReader().readText()
            assertTrue(html.contains("Cryndal Share"))
            assertTrue(html.contains(f1.name))
            assertTrue(html.contains("/download-all.zip"))

            // 2. Single file download with Range
            val rangeConn = (URL("http://127.0.0.1:$port/f/0").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=0-6")
            }
            assertEquals(206, rangeConn.responseCode)
            val partial = rangeConn.inputStream.bufferedReader().readText()
            assertEquals("Cryndal", partial)

            // 3. Download All ZIP
            val zipConn = URL("http://127.0.0.1:$port/download-all.zip").openConnection() as HttpURLConnection
            assertEquals(200, zipConn.responseCode)
            val entries = ArrayList<String>()
            ZipInputStream(zipConn.inputStream).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    entries.add(e.name)
                    zis.closeEntry()
                }
            }
            assertEquals(listOf(f1.name, f2.name), entries)
        } finally {
            web.stop()
            f1.delete()
            f2.delete()
        }
    }
}
