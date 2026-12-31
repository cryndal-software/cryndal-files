/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.net.Uri
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks optional write-back targets (external content:// URIs, archive entries, or explicit mode)
 * for files opened in Code / Text Editor.
 */
data class CodeEditorTargetInfo(
    val sourceUri: Uri? = null,
    val archivePath: String? = null,
    val archiveEntryPath: String? = null,
    val archiveOriginalSize: Long = -1L,
    val forceTextModeLabel: String? = null
)

object CodeEditorTargetSession {
    private val map = ConcurrentHashMap<String, CodeEditorTargetInfo>()

    fun put(path: String, info: CodeEditorTargetInfo) {
        map[path] = info
    }

    fun get(path: String): CodeEditorTargetInfo? = map[path]

    fun remove(path: String) {
        map.remove(path)
    }
}

/**
 * Lightweight paged Hex <-> ASCII formatter & parser + partial file byte patcher.
 * Enables instant loading and lag-free byte editing of huge binaries (DEX, SO, ARSC, RSA, PROF).
 */
object BinaryHexCodec {

    const val HEX_PAGE_SIZE = 16 * 1024 // 16 KB per hex page = 2048 compact lines

    fun looksBinary(sample: ByteArray, length: Int = sample.size): Boolean {
        val n = length.coerceIn(0, sample.size)
        if (n == 0) return false
        var weird = 0
        for (i in 0 until n) {
            val v = sample[i].toInt() and 0xFF
            if (v == 0) return true
            if (v < 0x09 || (v in 0x0E..0x1F) || v == 0x7F) weird++
        }
        return weird * 100 / n > 12
    }

    fun formatPage(bytes: ByteArray, baseOffset: Long, bytesPerRow: Int = 8): String {
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder(bytes.size * 5)
        var i = 0
        while (i < bytes.size) {
            val rowLen = minOf(bytesPerRow, bytes.size - i)
            sb.append(String.format(Locale.US, "%08X: ", baseOffset + i))
            for (c in 0 until bytesPerRow) {
                if (c < rowLen) {
                    sb.append(String.format(Locale.US, "%02X ", bytes[i + c].toInt() and 0xFF))
                } else {
                    sb.append("   ")
                }
            }
            sb.append("| ")
            for (c in 0 until rowLen) {
                val b = bytes[i + c].toInt() and 0xFF
                sb.append(if (b in 0x20..0x7E) b.toChar() else '.')
            }
            i += bytesPerRow
            if (i < bytes.size) sb.append('\n')
        }
        return sb.toString()
    }

    /**
     * Parses edited hex dump lines back into bytes. Supports optional "OFFSET: " prefix and " | ascii" suffix.
     * Throws IllegalArgumentException with line number on invalid hex token.
     */
    fun parseHexText(hexText: String): ByteArray {
        val out = java.io.ByteArrayOutputStream(hexText.length / 3)
        val lines = hexText.split('\n')
        for ((idx, rawLine) in lines.withIndex()) {
            var body = rawLine.trim()
            if (body.isEmpty()) continue
            val pipeIdx = body.indexOf('|')
            if (pipeIdx >= 0) body = body.substring(0, pipeIdx)
            val colonIdx = body.indexOf(':')
            if (colonIdx >= 0) body = body.substring(colonIdx + 1)
            val compact = buildString(body.length) {
                for (ch in body) {
                    if (!ch.isWhitespace()) append(ch)
                }
            }
            if (compact.isEmpty()) continue
            if (compact.length % 2 != 0) {
                throw IllegalArgumentException("Line ${idx + 1}: odd number of hex digits")
            }
            var j = 0
            while (j < compact.length) {
                val hi = Character.digit(compact[j], 16)
                val lo = Character.digit(compact[j + 1], 16)
                if (hi < 0 || lo < 0) {
                    throw IllegalArgumentException("Line ${idx + 1}: invalid hex byte '${compact.substring(j, j + 2)}'")
                }
                out.write((hi shl 4) or lo)
                j += 2
            }
        }
        return out.toByteArray()
    }

    fun readFileSlice(file: File, offset: Long, maxLen: Int): ByteArray {
        val len = file.length()
        if (offset >= len || maxLen <= 0) return ByteArray(0)
        val toRead = minOf(maxLen.toLong(), len - offset).toInt()
        val buf = ByteArray(toRead)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            var read = 0
            while (read < toRead) {
                val n = raf.read(buf, read, toRead - read)
                if (n <= 0) break
                read += n
            }
            return if (read == toRead) buf else buf.copyOf(read)
        }
    }

    /**
     * Replaces byte slice [offset, offset + oldSliceLen) with [replacement] in [src] -> [dst].
     */
    fun patchByteSliceToFile(src: File, dst: File, offset: Long, oldSliceLen: Int, replacement: ByteArray) {
        val buf = ByteArray(64 * 1024)
        java.io.FileInputStream(src).use { input ->
            java.io.FileOutputStream(dst).use { output ->
                // Copy prefix before offset
                var rem = offset
                while (rem > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    rem -= n
                }
                // Write patched slice
                output.write(replacement)
                // Skip original slice bytes
                var toSkip = oldSliceLen.toLong()
                while (toSkip > 0) {
                    val skipped = input.skip(toSkip)
                    if (skipped > 0) {
                        toSkip -= skipped
                    } else {
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), toSkip).toInt())
                        if (n <= 0) break
                        toSkip -= n
                    }
                }
                // Copy suffix
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                }
                output.flush()
            }
        }
    }
}
