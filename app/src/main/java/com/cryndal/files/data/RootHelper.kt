/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

/**
 * Root detection. Android refuses to list "/" for a normal app (SELinux).
 * Checks whether `su -c id` answers with uid=0 and lists "/" via su when available.
 */
object RootHelper {

    @Volatile
    private var cached: Boolean? = null

    @Synchronized
    fun available(): Boolean {
        cached?.let { return it }
        if (!hasSuBinary()) {
            cached = false
            return false
        }
        val res = trySu()
        cached = res
        return res
    }

    private fun hasSuBinary(): Boolean {
        val paths = arrayOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/system/sbin/su",
            "/vendor/bin/su"
        )
        return paths.any { p ->
            try {
                File(p).exists()
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun trySu(): Boolean {
        var p: Process? = null
        return try {
            p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val proc = p
            val done = booleanArrayOf(false)
            val t = Thread {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { r ->
                        val line = r.readLine()
                        done[0] = line != null && line.contains("uid=0")
                    }
                } catch (_: Throwable) {
                }
            }.apply {
                isDaemon = true
                start()
            }
            t.join(1800)
            if (t.isAlive) {
                try { p.destroy() } catch (_: Throwable) {}
                false
            } else {
                done[0]
            }
        } catch (_: Throwable) {
            false
        } finally {
            try { p?.destroy() } catch (_: Throwable) {}
        }
    }

    fun listAsRoot(path: String): List<String>? {
        if (!available()) return null
        var p: Process? = null
        return try {
            p = Runtime.getRuntime().exec(arrayOf("su", "-c", "ls -a ${quote(path)}"))
            p.waitFor()
            val out = ArrayList<String>()
            BufferedReader(InputStreamReader(p.inputStream)).use { r ->
                while (true) {
                    val line = r.readLine() ?: break
                    if (line.isNotEmpty() && line != "." && line != "..") out.add(line)
                }
            }
            if (out.isEmpty()) null else out
        } catch (_: Throwable) {
            null
        } finally {
            try { p?.destroy() } catch (_: Throwable) {}
        }
    }

    private fun quote(s: String): String = "'${s.replace("'", "'\\''")}'"
}
