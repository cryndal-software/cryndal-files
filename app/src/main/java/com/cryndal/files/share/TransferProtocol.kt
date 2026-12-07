/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * Cryndal TurboShare v3 (CSH3) binary framing protocol over a single persistent TCP stream.
 * Eliminates HTTP reconnect overhead, polling delays, and half-open disconnects.
 */
object TransferProtocol {

    val MAGIC = byteArrayOf('C'.code.toByte(), 'S'.code.toByte(), 'H'.code.toByte(), '3'.code.toByte())
    const val VERSION = 3
    const val IO_CHUNK_BYTES = 512 * 1024

    // Server -> Client offer control responses
    const val RESP_PING: Int = 0
    const val RESP_ACCEPT: Int = 1
    const val RESP_DECLINE: Int = 2
    const val RESP_BUSY: Int = 3

    // Client -> Server stream frames
    const val FRAME_FILE: Int = 10
    const val FRAME_DONE: Int = 12
    const val FRAME_CANCEL: Int = 14

    // Server -> Client frame acknowledgements
    const val ACK_FILE: Int = 11
    const val ACK_DONE: Int = 13
    const val ACK_ERROR: Int = 15

    fun writeUtf(out: DataOutputStream, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        if (bytes.isNotEmpty()) out.write(bytes)
    }

    fun readUtf(input: DataInputStream, maxBytes: Int = 32 * 1024): String {
        val len = input.readInt()
        if (len < 0 || len > maxBytes) {
            throw IOException("Invalid UTF frame length: $len")
        }
        if (len == 0) return ""
        val buf = ByteArray(len)
        input.readFully(buf)
        return String(buf, Charsets.UTF_8)
    }
}
