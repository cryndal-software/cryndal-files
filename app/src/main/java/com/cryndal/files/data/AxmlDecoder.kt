/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Pure-Kotlin Android Binary XML (AXML) decompiler so compiled APK manifests
 * and XML resources open as readable indented UTF-8 XML instead of garbled bytes.
 */
object AxmlDecoder {

    private const val CHUNK_STRING_POOL = 0x0001
    private const val CHUNK_XML_TREE = 0x0003
    private const val CHUNK_XML_START_NS = 0x0100
    private const val CHUNK_XML_END_NS = 0x0101
    private const val CHUNK_XML_START_TAG = 0x0102
    private const val CHUNK_XML_END_TAG = 0x0103
    private const val CHUNK_XML_CDATA = 0x0104
    private const val CHUNK_XML_RESOURCE_MAP = 0x0180

    private const val FLAG_UTF8 = 1 shl 8

    private const val TYPE_NULL = 0x00
    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_ATTRIBUTE = 0x02
    private const val TYPE_STRING = 0x03
    private const val TYPE_FLOAT = 0x04
    private const val TYPE_DIMENSION = 0x05
    private const val TYPE_FRACTION = 0x06
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12
    private const val TYPE_FIRST_COLOR = 0x1c
    private const val TYPE_LAST_COLOR = 0x1f

    fun isBinaryXml(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        val bb = ByteBuffer.wrap(bytes, 0, 8).order(ByteOrder.LITTLE_ENDIAN)
        val chunkType = bb.short.toInt() and 0xFFFF
        val headerSize = bb.short.toInt() and 0xFFFF
        return chunkType == CHUNK_XML_TREE && headerSize >= 8
    }

    fun decode(bytes: ByteArray): String? {
        if (!isBinaryXml(bytes)) return null
        return try {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            bb.short // chunkType
            val treeHeaderSize = bb.short.toInt() and 0xFFFF
            val fileSize = bb.int.coerceAtMost(bytes.size)
            var offset = treeHeaderSize.coerceAtLeast(8)

            var strings: List<String> = emptyList()
            val nsStack = LinkedHashMap<String, String>() // uri -> prefix
            val pendingNs = LinkedHashMap<String, String>() // prefix -> uri
            val sb = StringBuilder(bytes.size * 2)
            sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
            var indent = 0
            var decodedTagCount = 0

            while (offset + 8 <= fileSize) {
                val chunkType = u16(bytes, offset)
                val headerSize = u16(bytes, offset + 2)
                val chunkSize = i32(bytes, offset + 4)
                if (chunkSize < 8 || offset + chunkSize > fileSize) break

                when (chunkType) {
                    CHUNK_STRING_POOL -> {
                        strings = parseStringPool(bytes, offset, headerSize, offset + chunkSize)
                    }

                    CHUNK_XML_RESOURCE_MAP -> {
                        // Optional attribute resource ID table; attribute names still resolve via string pool
                    }

                    CHUNK_XML_START_NS -> {
                        if (offset + headerSize + 8 <= offset + chunkSize) {
                            val base = offset + headerSize
                            val prefixIdx = i32(bytes, base)
                            val uriIdx = i32(bytes, base + 4)
                            val prefix = strings.getOrNull(prefixIdx).orEmpty().ifBlank { "ns" }
                            val uri = strings.getOrNull(uriIdx).orEmpty()
                            if (uri.isNotBlank()) {
                                nsStack[uri] = prefix
                                pendingNs[prefix] = uri
                            }
                        }
                    }

                    CHUNK_XML_END_NS -> {
                        if (offset + headerSize + 8 <= offset + chunkSize) {
                            val base = offset + headerSize
                            val uriIdx = i32(bytes, base + 4)
                            val uri = strings.getOrNull(uriIdx)
                            if (uri != null) nsStack.remove(uri)
                        }
                    }

                    CHUNK_XML_START_TAG -> {
                        if (offset + headerSize + 20 <= offset + chunkSize) {
                            decodedTagCount++
                            val base = offset + headerSize
                            val nsIdx = i32(bytes, base)
                            val nameIdx = i32(bytes, base + 4)
                            val attrStart = u16(bytes, base + 8)
                            val attrSize = u16(bytes, base + 10).coerceAtLeast(20)
                            val attrCount = u16(bytes, base + 12)

                            val rawName = strings.getOrNull(nameIdx).orEmpty().ifBlank { "tag" }
                            val tagNsPrefix = resolvePrefix(nsIdx, strings, nsStack)
                            val tagName = if (tagNsPrefix.isNotEmpty()) "$tagNsPrefix:$rawName" else rawName

                            appendIndent(sb, indent)
                            sb.append('<').append(tagName)

                            if (pendingNs.isNotEmpty()) {
                                for ((p, u) in pendingNs) {
                                    sb.append(" xmlns:").append(p).append("=\"").append(escapeXml(u)).append('"')
                                }
                                pendingNs.clear()
                            }

                            var attrOffset = base + attrStart
                            val limit = offset + chunkSize
                            for (a in 0 until attrCount) {
                                if (attrOffset + 20 > limit) break
                                val aNsIdx = i32(bytes, attrOffset)
                                val aNameIdx = i32(bytes, attrOffset + 4)
                                val aRawValIdx = i32(bytes, attrOffset + 8)
                                val aDataType = bytes[attrOffset + 15].toInt() and 0xFF
                                val aData = i32(bytes, attrOffset + 16)

                                val aName = strings.getOrNull(aNameIdx).orEmpty().ifBlank { "attr_$a" }
                                val aPrefix = resolvePrefix(aNsIdx, strings, nsStack)
                                val fullAttrName = if (aPrefix.isNotEmpty()) "$aPrefix:$aName" else aName
                                val valueStr = formatValue(aDataType, aData, aRawValIdx, strings)

                                if (attrCount > 2) {
                                    sb.append('\n')
                                    appendIndent(sb, indent + 1)
                                } else {
                                    sb.append(' ')
                                }
                                sb.append(fullAttrName).append("=\"").append(escapeXml(valueStr)).append('"')
                                attrOffset += attrSize
                            }

                            sb.append(">\n")
                            indent++
                        }
                    }

                    CHUNK_XML_END_TAG -> {
                        if (offset + headerSize + 8 <= offset + chunkSize) {
                            indent = (indent - 1).coerceAtLeast(0)
                            val base = offset + headerSize
                            val nsIdx = i32(bytes, base)
                            val nameIdx = i32(bytes, base + 4)
                            val rawName = strings.getOrNull(nameIdx).orEmpty().ifBlank { "tag" }
                            val tagPrefix = resolvePrefix(nsIdx, strings, nsStack)
                            val tagName = if (tagPrefix.isNotEmpty()) "$tagPrefix:$rawName" else rawName
                            appendIndent(sb, indent)
                            sb.append("</").append(tagName).append(">\n")
                        }
                    }

                    CHUNK_XML_CDATA -> {
                        if (offset + headerSize + 12 <= offset + chunkSize) {
                            val dataIdx = i32(bytes, offset + headerSize)
                            val txt = strings.getOrNull(dataIdx).orEmpty()
                            if (txt.isNotEmpty()) {
                                appendIndent(sb, indent)
                                sb.append(escapeXml(txt)).append('\n')
                            }
                        }
                    }
                }
                offset += chunkSize
            }
            if (decodedTagCount == 0) null else sb.toString()
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseStringPool(
        bytes: ByteArray,
        chunkOffset: Int,
        headerSize: Int,
        chunkEnd: Int
    ): List<String> {
        if (chunkOffset + 28 > chunkEnd) return emptyList()
        val stringCount = i32(bytes, chunkOffset + 8).coerceIn(0, 100_000)
        val flags = i32(bytes, chunkOffset + 16)
        val stringsStart = i32(bytes, chunkOffset + 20)
        val isUtf8 = (flags and FLAG_UTF8) != 0

        val offsetsBase = chunkOffset + headerSize
        val dataBase = chunkOffset + stringsStart
        if (dataBase < offsetsBase || dataBase > chunkEnd) return emptyList()

        val result = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val idxPos = offsetsBase + i * 4
            if (idxPos + 4 > dataBase) {
                result.add("")
                continue
            }
            val relOff = i32(bytes, idxPos)
            var p = dataBase + relOff
            if (p < dataBase || p >= chunkEnd) {
                result.add("")
                continue
            }
            val decoded = if (isUtf8) {
                // Skip UTF-16 length (1 or 2 bytes)
                val u16Len1 = bytes[p++].toInt() and 0xFF
                if ((u16Len1 and 0x80) != 0 && p < chunkEnd) p++
                // Read UTF-8 byte length (1 or 2 bytes)
                if (p >= chunkEnd) "" else {
                    var byteLen = bytes[p++].toInt() and 0xFF
                    if ((byteLen and 0x80) != 0 && p < chunkEnd) {
                        byteLen = ((byteLen and 0x7F) shl 8) or (bytes[p++].toInt() and 0xFF)
                    }
                    val safeLen = byteLen.coerceIn(0, chunkEnd - p)
                    String(bytes, p, safeLen, Charsets.UTF_8)
                }
            } else {
                if (p + 2 > chunkEnd) "" else {
                    var charLen = u16(bytes, p)
                    p += 2
                    if ((charLen and 0x8000) != 0 && p + 2 <= chunkEnd) {
                        charLen = ((charLen and 0x7FFF) shl 16) or u16(bytes, p)
                        p += 2
                    }
                    val byteLen = (charLen * 2).coerceIn(0, chunkEnd - p)
                    String(bytes, p, byteLen, Charsets.UTF_16LE)
                }
            }
            result.add(decoded)
        }
        return result
    }

    private fun resolvePrefix(nsIdx: Int, strings: List<String>, nsStack: Map<String, String>): String {
        if (nsIdx < 0) return ""
        val uri = strings.getOrNull(nsIdx) ?: return ""
        return nsStack[uri] ?: if (uri.contains("schemas.android.com/apk/res/android")) "android" else ""
    }

    private fun formatValue(
        type: Int,
        data: Int,
        rawStrIdx: Int,
        strings: List<String>
    ): String {
        if (rawStrIdx >= 0) {
            strings.getOrNull(rawStrIdx)?.let { return it }
        }
        return when (type) {
            TYPE_NULL -> ""
            TYPE_STRING -> strings.getOrNull(data).orEmpty()
            TYPE_REFERENCE -> String.format(Locale.US, "@0x%08x", data)
            TYPE_ATTRIBUTE -> String.format(Locale.US, "?0x%08x", data)
            TYPE_FLOAT -> java.lang.Float.intBitsToFloat(data).toString()
            TYPE_INT_DEC -> data.toString()
            TYPE_INT_HEX -> String.format(Locale.US, "0x%x", data)
            TYPE_INT_BOOLEAN -> if (data != 0) "true" else "false"
            TYPE_DIMENSION -> decodeComplex(data, isFraction = false)
            TYPE_FRACTION -> decodeComplex(data, isFraction = true)
            in TYPE_FIRST_COLOR..TYPE_LAST_COLOR -> String.format(Locale.US, "#%08x", data)
            else -> String.format(Locale.US, "0x%x", data)
        }
    }

    private fun decodeComplex(data: Int, isFraction: Boolean): String {
        val radixShifts = intArrayOf(23, 16, 8, 0)
        val mantissa = (data and -256).toFloat()
        val radix = (data ushr 4) and 0x3
        val value = mantissa * (1.0f / (1 shl radixShifts[radix]))
        val unitIdx = data and 0xF
        val unit = if (isFraction) {
            when (unitIdx) {
                0 -> "%"
                1 -> "%p"
                else -> ""
            }
        } else {
            when (unitIdx) {
                0 -> "px"
                1 -> "dp"
                2 -> "sp"
                3 -> "pt"
                4 -> "in"
                5 -> "mm"
                else -> ""
            }
        }
        val cleanNum = if (value == value.toLong().toFloat()) value.toLong().toString() else String.format(Locale.US, "%.2f", value)
        return "$cleanNum$unit"
    }

    private fun escapeXml(s: String): String {
        if (!s.contains('&') && !s.contains('<') && !s.contains('>') && !s.contains('"')) return s
        return buildString(s.length + 8) {
            for (ch in s) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    else -> append(ch)
                }
            }
        }
    }

    private fun appendIndent(sb: StringBuilder, indent: Int) {
        repeat(indent) { sb.append("    ") }
    }

    private fun u16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun i32(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)
}
