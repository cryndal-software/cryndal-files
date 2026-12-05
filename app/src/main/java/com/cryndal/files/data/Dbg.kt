/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tiny in-app logger. Keeps the last 300 lines in memory and appends them to a
 * file the user can inspect from the Debug log dialog.
 */
object Dbg {
    private val lines = ArrayList<String>()
    private var logFile: File? = null
    private var inited = false
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun init(context: Context) {
        if (inited) return
        inited = true
        logFile = try {
            context.getExternalFilesDir(null)?.let { File(it, "cryndal-debug.log") }
        } catch (_: Throwable) {
            null
        }
        log("---- app started ----")
    }

    @Synchronized
    fun log(msg: String) {
        val time = timeFormat.format(Date())
        val line = "$time  $msg"
        Log.d("CryndalFiles", msg)
        lines.add(line)
        while (lines.size > 300) {
            lines.removeAt(0)
        }
        logFile?.let { file ->
            try {
                FileWriter(file, true).use { w ->
                    w.write("$line\n")
                }
            } catch (_: Throwable) {
                // logging must never crash the app
            }
        }
    }

    fun logError(where: String, t: Throwable) {
        log("ERROR in $where: $t")
        for (e in t.stackTrace) {
            log("    at $e")
        }
        t.cause?.let { log("  caused by: $it") }
    }

    @Synchronized
    fun dump(): String {
        val sb = StringBuilder()
        for (l in lines) sb.append(l).append('\n')
        if (sb.isEmpty()) {
            val f = logFile
            if (f != null && f.exists()) {
                try {
                    sb.append(f.readText())
                } catch (_: Throwable) {
                }
            }
        }
        return if (sb.isEmpty()) "(log is empty)" else sb.toString()
    }

    @Synchronized
    fun clear() {
        lines.clear()
        try {
            if (logFile?.exists() == true) logFile?.delete()
        } catch (_: Throwable) {
        }
        log("---- log cleared ----")
    }
}
