/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight QR code encoder (byte mode, error correction level M, versions 1-10).
 */
object QrCode {

    class Matrix(val size: Int) {
        val modules: Array<BooleanArray> = Array(size) { BooleanArray(size) }
        fun get(x: Int, y: Int): Boolean = modules[y][x]
    }

    private const val ECL_M = 0

    private val BLOCKS_M = arrayOf(
        intArrayOf(10, 1, 16, 0, 0),
        intArrayOf(16, 1, 28, 0, 0),
        intArrayOf(26, 1, 44, 0, 0),
        intArrayOf(18, 2, 32, 0, 0),
        intArrayOf(24, 2, 43, 0, 0),
        intArrayOf(16, 4, 27, 0, 0),
        intArrayOf(18, 4, 31, 0, 0),
        intArrayOf(22, 2, 38, 2, 39),
        intArrayOf(22, 3, 36, 2, 37),
        intArrayOf(26, 4, 43, 1, 44)
    )

    private val ALIGN = arrayOf(
        intArrayOf(),
        intArrayOf(6, 18),
        intArrayOf(6, 22),
        intArrayOf(6, 26),
        intArrayOf(6, 30),
        intArrayOf(6, 34),
        intArrayOf(6, 22, 38),
        intArrayOf(6, 24, 42),
        intArrayOf(6, 26, 46),
        intArrayOf(6, 28, 50)
    )

    fun encode(text: String): Matrix? {
        val data = text.toByteArray(Charsets.UTF_8)
        var version = -1
        for (v in 1..10) {
            val countBits = if (v <= 9) 8 else 16
            val capacity = dataCodewords(v) * 8
            if (4 + countBits + data.size * 8 <= capacity) {
                version = v
                break
            }
        }
        if (version < 0) return null
        val codewords = buildCodewords(version, data)
        return buildMatrix(version, codewords)
    }

    fun renderBitmap(text: String, targetSizePx: Int = 520): Bitmap? {
        val m = encode(text) ?: return null
        val quiet = 4
        val modules = m.size + quiet * 2
        val module = max(2, targetSizePx / modules)
        val dim = modules * module
        val dark = 0xFF101418.toInt()
        val light = 0xFFFFFFFF.toInt()
        val bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
        val row = IntArray(dim)
        for (y in 0 until dim) {
            val my = y / module - quiet
            for (x in 0 until dim) {
                val mx = x / module - quiet
                val d = mx >= 0 && my >= 0 && mx < m.size && my < m.size && m.get(mx, my)
                row[x] = if (d) dark else light
            }
            bmp.setPixels(row, 0, dim, 0, y, dim, 1)
        }
        return bmp
    }

    private fun dataCodewords(version: Int): Int {
        val b = BLOCKS_M[version - 1]
        return b[1] * b[2] + b[3] * b[4]
    }

    private fun buildCodewords(version: Int, data: ByteArray): ByteArray {
        val countBits = if (version <= 9) 8 else 16
        val bb = BitBuffer()
        bb.append(0x4, 4)
        bb.append(data.size, countBits)
        for (b in data) bb.append(b.toInt() and 0xFF, 8)

        val capacityBits = dataCodewords(version) * 8
        val terminator = min(4, capacityBits - bb.length())
        bb.append(0, terminator)
        bb.append(0, (8 - bb.length() % 8) % 8)
        var pad = true
        while (bb.length() < capacityBits) {
            bb.append(if (pad) 0xEC else 0x11, 8)
            pad = !pad
        }
        val dataBytes = bb.toBytes()

        val spec = BLOCKS_M[version - 1]
        val ecLen = spec[0]
        val divisor = rsDivisor(ecLen)

        val blocks = ArrayList<ByteArray>()
        val eccs = ArrayList<ByteArray>()
        var offset = 0
        val groups = arrayOf(intArrayOf(spec[1], spec[2]), intArrayOf(spec[3], spec[4]))
        for (g in groups) {
            for (i in 0 until g[0]) {
                val block = ByteArray(g[1])
                System.arraycopy(dataBytes, offset, block, 0, g[1])
                offset += g[1]
                blocks.add(block)
                eccs.add(rsRemainder(block, divisor))
            }
        }

        val total = blocks.sumOf { it.size } + eccs.sumOf { it.size }
        val out = ByteArray(total)
        var pos = 0
        val maxData = blocks.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxData) {
            for (b in blocks) {
                if (i < b.size) out[pos++] = b[i]
            }
        }
        for (i in 0 until ecLen) {
            for (e in eccs) out[pos++] = e[i]
        }
        return out
    }

    private fun rsDivisor(degree: Int): IntArray {
        val result = IntArray(degree)
        result[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                result[j] = mul(result[j], root)
                if (j + 1 < degree) result[j] = result[j] xor result[j + 1]
            }
            root = mul(root, 0x02)
        }
        return result
    }

    private fun rsRemainder(data: ByteArray, divisor: IntArray): ByteArray {
        val result = IntArray(divisor.size)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor result[0]
            System.arraycopy(result, 1, result, 0, result.size - 1)
            result[result.size - 1] = 0
            for (i in result.indices) {
                result[i] = result[i] xor mul(divisor[i], factor)
            }
        }
        return ByteArray(result.size) { i -> result[i].toByte() }
    }

    private fun mul(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z and 0xFF
    }

    private fun buildMatrix(version: Int, codewords: ByteArray): Matrix {
        val size = version * 4 + 17
        val m = Matrix(size)
        val fn = Array(size) { BooleanArray(size) }

        for (i in 0 until size) {
            setFn(m, fn, 6, i, i % 2 == 0)
            setFn(m, fn, i, 6, i % 2 == 0)
        }
        drawFinder(m, fn, 3, 3)
        drawFinder(m, fn, size - 4, 3)
        drawFinder(m, fn, 3, size - 4)

        val pos = ALIGN[version - 1]
        val n = pos.size
        for (i in 0 until n) {
            for (j in 0 until n) {
                val skip = (i == 0 && j == 0) || (i == 0 && j == n - 1) || (i == n - 1 && j == 0)
                if (!skip) drawAlign(m, fn, pos[i], pos[j])
            }
        }

        drawFormatBits(m, fn, 0)
        if (version >= 7) drawVersion(m, fn, version)

        var i = 0
        val totalBits = codewords.size * 8
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until size) {
                for (j in 0 until 2) {
                    val x = right - j
                    val upward = ((right + 1) and 2) == 0
                    val y = if (upward) size - 1 - vert else vert
                    if (!fn[y][x] && i < totalBits) {
                        m.modules[y][x] = getBit(codewords[i ushr 3].toInt(), 7 - (i and 7))
                        i++
                    }
                }
            }
            right -= 2
        }

        var bestMask = 0
        var bestScore = Long.MAX_VALUE
        for (mask in 0 until 8) {
            applyMask(m, fn, mask)
            drawFormatBits(m, fn, mask)
            val score = penalty(m)
            if (score < bestScore) {
                bestScore = score
                bestMask = mask
            }
            applyMask(m, fn, mask)
        }
        applyMask(m, fn, bestMask)
        drawFormatBits(m, fn, bestMask)
        return m
    }

    private fun setFn(m: Matrix, fn: Array<BooleanArray>, x: Int, y: Int, dark: Boolean) {
        m.modules[y][x] = dark
        fn[y][x] = true
    }

    private fun drawFinder(m: Matrix, fn: Array<BooleanArray>, cx: Int, cy: Int) {
        for (dy in -4..4) {
            for (dx in -4..4) {
                val x = cx + dx
                val y = cy + dy
                if (x < 0 || y < 0 || x >= m.size || y >= m.size) continue
                val dist = max(abs(dx), abs(dy))
                setFn(m, fn, x, y, dist != 2 && dist != 4)
            }
        }
    }

    private fun drawAlign(m: Matrix, fn: Array<BooleanArray>, cx: Int, cy: Int) {
        for (dy in -2..2) {
            for (dx in -2..2) {
                setFn(m, fn, cx + dx, cy + dy, max(abs(dx), abs(dy)) != 1)
            }
        }
    }

    private fun drawFormatBits(m: Matrix, fn: Array<BooleanArray>, mask: Int) {
        val data = (ECL_M shl 3) or mask
        var rem = data
        for (i in 0 until 10) {
            rem = (rem shl 1) xor ((rem ushr 9) * 0x537)
        }
        val bits = ((data shl 10) or rem) xor 0x5412
        val size = m.size

        for (i in 0..5) setFn(m, fn, 8, i, getBit(bits, i))
        setFn(m, fn, 8, 7, getBit(bits, 6))
        setFn(m, fn, 8, 8, getBit(bits, 7))
        setFn(m, fn, 7, 8, getBit(bits, 8))
        for (i in 9 until 15) setFn(m, fn, 14 - i, 8, getBit(bits, i))

        for (i in 0 until 8) setFn(m, fn, size - 1 - i, 8, getBit(bits, i))
        for (i in 8 until 15) setFn(m, fn, 8, size - 15 + i, getBit(bits, i))
        setFn(m, fn, 8, size - 8, true)
    }

    private fun drawVersion(m: Matrix, fn: Array<BooleanArray>, version: Int) {
        var rem = version
        for (i in 0 until 12) {
            rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25)
        }
        val bits = (version shl 12) or rem
        for (i in 0 until 18) {
            val bit = getBit(bits, i)
            val a = m.size - 11 + i % 3
            val b = i / 3
            setFn(m, fn, a, b, bit)
            setFn(m, fn, b, a, bit)
        }
    }

    private fun applyMask(m: Matrix, fn: Array<BooleanArray>, mask: Int) {
        val size = m.size
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (fn[y][x]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }
                if (invert) m.modules[y][x] = !m.modules[y][x]
            }
        }
    }

    private fun penalty(m: Matrix): Long {
        val size = m.size
        var result = 0L

        for (y in 0 until size) {
            var color = m.modules[y][0]
            var run = 1
            for (x in 1 until size) {
                if (m.modules[y][x] == color) {
                    run++
                    if (run == 5) result += 3 else if (run > 5) result++
                } else {
                    color = m.modules[y][x]
                    run = 1
                }
            }
        }
        for (x in 0 until size) {
            var color = m.modules[0][x]
            var run = 1
            for (y in 1 until size) {
                if (m.modules[y][x] == color) {
                    run++
                    if (run == 5) result += 3 else if (run > 5) result++
                } else {
                    color = m.modules[y][x]
                    run = 1
                }
            }
        }

        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = m.modules[y][x]
                if (c == m.modules[y][x + 1] && c == m.modules[y + 1][x] && c == m.modules[y + 1][x + 1]) {
                    result += 3
                }
            }
        }

        val patterns = arrayOf(
            intArrayOf(1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0),
            intArrayOf(0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1)
        )
        for (y in 0 until size) {
            for (x in 0..size - 11) {
                for (p in patterns) {
                    var ok = true
                    for (k in 0 until 11) {
                        if (m.modules[y][x + k] != (p[k] == 1)) { ok = false; break }
                    }
                    if (ok) result += 40
                }
            }
        }
        for (x in 0 until size) {
            for (y in 0..size - 11) {
                for (p in patterns) {
                    var ok = true
                    for (k in 0 until 11) {
                        if (m.modules[y + k][x] != (p[k] == 1)) { ok = false; break }
                    }
                    if (ok) result += 40
                }
            }
        }

        var dark = 0
        for (y in 0 until size) {
            for (x in 0 until size) if (m.modules[y][x]) dark++
        }
        val total = size * size
        val k = (abs(dark * 20 - total * 10) + total - 1) / total - 1
        result += max(0, k).toLong() * 10
        return result
    }

    private fun getBit(value: Int, index: Int): Boolean = ((value ushr index) and 1) != 0

    private class BitBuffer {
        private val bits = ArrayList<Boolean>()
        fun append(value: Int, length: Int) {
            for (i in length - 1 downTo 0) {
                bits.add(((value ushr i) and 1) != 0)
            }
        }
        fun length(): Int = bits.size
        fun toBytes(): ByteArray {
            val out = ByteArray((bits.size + 7) / 8)
            for (i in bits.indices) {
                if (bits[i]) out[i ushr 3] = (out[i ushr 3].toInt() or (0x80 ushr (i and 7))).toByte()
            }
            return out
        }
    }
}
