/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class EditorSupportTest {

    @Test
    fun hexRoundTripAndSlicePatch() {
        val sample = byteArrayOf(0x64, 0x65, 0x78, 0x0A, 0x30, 0x33, 0x35, 0x00, 0x7F, -1)
        val dumped = BinaryHexCodec.formatPage(sample, 0L)
        assertTrue(dumped.contains("00000000:"))
        assertTrue(dumped.contains("64 65 78 0A"))
        val parsed = BinaryHexCodec.parseHexText(dumped)
        assertArrayEquals(sample, parsed)

        val dir = createTempDirCompat()
        try {
            val src = File(dir, "sample.bin")
            val dst = File(dir, "patched.bin")
            src.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
            BinaryHexCodec.patchByteSliceToFile(src, dst, 2L, 3, byteArrayOf(99, 100, 101))
            assertArrayEquals(byteArrayOf(1, 2, 99, 100, 101, 6, 7, 8), dst.readBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun recognizesApkMetaAndProtoTextFiles() {
        assertTrue(FileUtils.isCodeOrTextName("MANIFEST.MF"))
        assertTrue(FileUtils.isCodeOrTextName("CERT.SF"))
        assertTrue(FileUtils.isCodeOrTextName("version-control-info.textproto"))
        assertTrue(FileUtils.isCodeOrTextName("Main.kt"))
        assertTrue(FileUtils.isZipContainerName("app-release.apk"))
    }

    @Test
    fun decodesMinimalAxmlBinaryXml() {
        // Construct minimal valid AXML with UTF-16LE string pool + <manifest package="com.test"/>
        val strs = listOf("manifest", "package", "com.test")
        val poolBytes = ByteArrayOutputStream()
        val strOffsets = IntArray(strs.size)
        for (i in strs.indices) {
            strOffsets[i] = poolBytes.size()
            val s = strs[i]
            poolBytes.write(s.length and 0xFF)
            poolBytes.write((s.length ushr 8) and 0xFF)
            for (ch in s) {
                poolBytes.write(ch.code and 0xFF)
                poolBytes.write((ch.code ushr 8) and 0xFF)
            }
            poolBytes.write(0)
            poolBytes.write(0)
        }
        while (poolBytes.size() % 4 != 0) poolBytes.write(0)
        val rawPool = poolBytes.toByteArray()
        val spHeaderSize = 28
        val stringsStart = spHeaderSize + strs.size * 4
        val spChunkSize = stringsStart + rawPool.size

        val sp = ByteBuffer.allocate(spChunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0001)
            putShort(spHeaderSize.toShort())
            putInt(spChunkSize)
            putInt(strs.size)
            putInt(0) // styleCount
            putInt(0) // flags (UTF-16LE)
            putInt(stringsStart)
            putInt(0) // stylesStart
            for (off in strOffsets) putInt(off)
            put(rawPool)
        }.array()

        // START_ELEMENT: header 16 + body 20 + 1 attr * 20 = 56 bytes
        val startTagSize = 56
        val st = ByteBuffer.allocate(startTagSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0102)
            putShort(16)
            putInt(startTagSize)
            putInt(1) // lineNumber
            putInt(-1) // comment
            putInt(-1) // ns
            putInt(0) // "manifest"
            putShort(20) // attrStart
            putShort(20) // attrSize
            putShort(1) // attrCount
            putShort(0); putShort(0); putShort(0)
            // Attr: package="com.test"
            putInt(-1) // ns
            putInt(1) // "package"
            putInt(2) // rawVal "com.test"
            putShort(8); put(0); put(0x03) // TYPE_STRING
            putInt(2)
        }.array()

        val endTagSize = 24
        val et = ByteBuffer.allocate(endTagSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0103)
            putShort(16)
            putInt(endTagSize)
            putInt(1)
            putInt(-1)
            putInt(-1)
            putInt(0)
        }.array()

        val total = 8 + sp.size + st.size + et.size
        val tree = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0003)
            putShort(8)
            putInt(total)
            put(sp); put(st); put(et)
        }.array()

        assertTrue(AxmlDecoder.isBinaryXml(tree))
        val xml = AxmlDecoder.decode(tree)
        assertNotNull(xml)
        assertTrue(xml!!.contains("<manifest package=\"com.test\">"))
        assertTrue(xml.contains("</manifest>"))
    }

    private fun createTempDirCompat(): File {
        val f = File.createTempFile("cryndal_test_", "")
        f.delete()
        f.mkdirs()
        return f
    }
}
