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
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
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
    fun qrCode_encodesWifiCredentialsAndHttpUrl() {
        val creds = HotspotCredentials(
            ssid = "AndroidShare_4821",
            passphrase = "pass;word:123",
            ip = "192.168.144.1",
            port = 8098
        )
        val wifiQr = creds.wifiQrPayload()
        assertEquals("WIFI:T:WPA;S:AndroidShare_4821;P:pass\\;word\\:123;;", wifiQr)
        assertNotNull(QrCode.renderBitmap(wifiQr, targetSizePx = 420))

        val url = "http://192.168.144.1:8098"
        val matrix = QrCode.encode(url)
        assertNotNull(matrix)
        assertTrue(matrix!!.size >= 21)
        assertTrue(matrix.get(0, 0))
        assertTrue(matrix.get(6, 0))
        assertTrue(matrix.get(0, 6))
        assertTrue(matrix.get(3, 3))
        val bmp = QrCode.renderBitmap(url, targetSizePx = 520)
        assertNotNull(bmp)
        assertTrue(bmp!!.width >= 200 && bmp.height == bmp.width)
    }

    @Test
    fun transferServer_csh3PersistentMultiFileAndFolderRoundtrip(): Unit = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val srcFile1 = File(ctx.cacheDir, "turbo_a_${System.currentTimeMillis()}.bin")
        val payload1 = ByteArray(256 * 1024) { (it % 251).toByte() }
        srcFile1.writeBytes(payload1)

        val srcFile2 = File(ctx.cacheDir, "turbo_b_${System.currentTimeMillis()}.txt")
        val payload2Text = "Cryndal TurboShare CSH3 Multi-Item Stream!"
        srcFile2.writeText(payload2Text)

        val srcFolder = File(ctx.cacheDir, "turbo_folder_${System.currentTimeMillis()}").apply { mkdirs() }
        File(srcFolder, "inside.txt").writeText("Folder inner content")

        val savedLatch = CountDownLatch(3)
        val savedFiles = ArrayList<ReceivedShareFile>()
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
                synchronized(savedFiles) { savedFiles.add(item) }
                savedLatch.countDown()
            }
        }

        val port = server.start("TurboReceiver", 18095)
        try {
            val probed = ShareNetwork.probeReceiver(ctx, "127.0.0.1", port, timeoutMs = 2000)
            assertNotNull(probed)
            assertEquals("TurboReceiver", probed!!.name)

            val items = listOf(
                ShareQueuedItem("1", srcFile1.name, srcFile1.name, srcFile1.absolutePath, srcFile1.length(), ShareItemKind.FILE),
                ShareQueuedItem("2", srcFile2.name, srcFile2.name, srcFile2.absolutePath, srcFile2.length(), ShareItemKind.FILE),
                ShareQueuedItem("3", srcFolder.name, "${srcFolder.name}.zip", srcFolder.absolutePath, 0L, ShareItemKind.FOLDER)
            )
            var waitingTriggered = false
            val progressReports = ArrayList<TransferProgress>()

            val res = TransferClient.sendAll(
                context = ctx,
                peer = probed,
                items = items,
                senderName = "TurboSender",
                requireAcceptHandshake = true,
                onWaitingForAccept = { waitingTriggered = true },
                onItemPreparing = { _, _, _ -> },
                onProgress = { progressReports.add(it) }
            )

            assertTrue(waitingTriggered)
            assertNotNull(receivedOffer)
            assertEquals("TurboSender", receivedOffer!!.senderName)
            assertEquals(3, receivedOffer!!.itemCount)
            assertEquals(3, res.succeeded)
            assertTrue(res.failed.isEmpty())
            assertTrue(progressReports.isNotEmpty())
            assertTrue(savedLatch.await(8, TimeUnit.SECONDS))
            assertEquals(3, savedFiles.size)

            val firstSaved = savedFiles[0].file
            assertNotNull(firstSaved)
            assertArrayEquals(payload1, firstSaved!!.readBytes())
            val secondSaved = savedFiles[1].file
            assertEquals(payload2Text, secondSaved!!.readText())

            savedFiles.forEach { it.file?.delete() }
        } finally {
            server.stop()
            srcFile1.delete()
            srcFile2.delete()
            srcFolder.deleteRecursively()
        }
    }

    @Test
    fun transferServer_offerDeclinedStopsImmediately(): Unit = runBlocking {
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
    fun transferServer_cryndal3ProbeExposesHotspotCredentials() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val server = TransferServer(ctx)
        val port = server.start("CredHost", 18135)
        try {
            server.setHotspotCredentials(
                HotspotCredentials(
                    ssid = "AndroidShare_9911",
                    passphrase = "secretPass2026",
                    ip = "192.168.43.1",
                    port = port
                )
            )
            val peer = ShareNetwork.probeReceiver(ctx, "127.0.0.1", port, timeoutMs = 1500)
            assertNotNull(peer)
            assertEquals("CredHost", peer!!.name)
            assertEquals("AndroidShare_9911", peer.ssid)
            assertEquals("secretPass2026", peer.passphrase)
            assertTrue(peer.hasHotspotCredentials)
        } finally {
            server.stop()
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
            val idxConn = URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
            assertEquals(200, idxConn.responseCode)
            val html = idxConn.inputStream.bufferedReader().readText()
            assertTrue(html.contains("Cryndal Share"))
            assertTrue(html.contains(f1.name))
            assertTrue(html.contains("/download-all.zip"))

            val rangeConn = (URL("http://127.0.0.1:$port/f/0").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=0-6")
            }
            assertEquals(206, rangeConn.responseCode)
            val partial = rangeConn.inputStream.bufferedReader().readText()
            assertEquals("Cryndal", partial)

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

    @Test
    fun shareQueuedItem_kotlinxSerializationRoundtrip() {
        val original = listOf(
            ShareQueuedItem(
                id = "app:com.example.demo",
                displayName = "Demo App",
                sendFileName = "Demo_App_v2.0.apks",
                path = "/data/app/base.apk",
                sizeBytes = 1234567L,
                kind = ShareItemKind.APP,
                packageName = "com.example.demo",
                versionName = "2.0",
                splitPaths = listOf("/data/app/split_arm64.apk")
            )
        )
        val json = Json.encodeToString(original)
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString<List<ShareQueuedItem>>(json)
        assertEquals(original, decoded)
    }

    @Test
    fun qrParser_andZxingRoundtrip_parsesWifiDirectAndHttpPayloads() {
        val creds = HotspotCredentials(
            ssid = "AndroidShare_5500",
            passphrase = "pass;word\\:test",
            ip = "192.168.43.1",
            port = 8095
        )
        val payload = creds.wifiQrPayload()
        val bmp = QrCode.renderBitmap(payload, targetSizePx = 360)!!
        val pixels = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)

        val decodedQr = QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bmp.width, bmp.height, pixels)))
        ).text
        assertEquals(payload, decodedQr)

        val parsedWifi = ShareQrParser.parse(decodedQr)
        assertTrue(parsedWifi is ParsedShareQr.WifiHotspot)
        val wifi = parsedWifi as ParsedShareQr.WifiHotspot
        assertEquals("AndroidShare_5500", wifi.ssid)
        assertEquals("pass;word\\:test", wifi.passphrase)

        val directPayload = ShareQrParser.buildDirectQrPayload("Galaxy Phone", "192.168.1.42", 8095)
        val parsedDirect = ShareQrParser.parse(directPayload) as ParsedShareQr.DirectIp
        assertEquals("Galaxy Phone", parsedDirect.name)
        assertEquals("192.168.1.42", parsedDirect.ip)
        assertEquals(8095, parsedDirect.port)

        val parsedHttp = ShareQrParser.parse("http://192.168.43.1:${ShareNetwork.BROWSER_PORT}") as ParsedShareQr.DirectIp
        assertEquals("192.168.43.1", parsedHttp.ip)
        assertEquals(ShareNetwork.TRANSFER_PORT, parsedHttp.port)
        assertTrue(parsedHttp.fromBrowserPort)
    }
}
