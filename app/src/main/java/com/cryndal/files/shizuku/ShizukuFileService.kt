/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
*/
package com.cryndal.files.shizuku

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.system.exitProcess

@Keep
class ShizukuFileService : IShizukuFileService.Stub {

    @Suppress("unused")
    constructor(context: Context) : super()

    @Suppress("unused")
    constructor() : super()

    override fun destroy() {
        exitProcess(0)
    }

    override fun getUid(): Int = android.os.Process.myUid()

    override fun listEntries(dirPath: String): Array<String> {
        val dir = File(dirPath)
        val children = dir.listFiles() ?: return emptyArray()
        return children.map { f ->
            val type = if (f.isDirectory) "D" else "F"
            val size = if (f.isDirectory) 0L else f.length()
            val mtime = f.lastModified()
            val safeName = f.name.replace("|", "_")
            val rw = buildString {
                append(if (f.canRead()) 'r' else '-')
                append(if (f.canWrite()) 'w' else '-')
            }
            "$type|$safeName|$size|$mtime|$rw"
        }.toTypedArray()
    }

    override fun exists(path: String): Boolean = File(path).exists()

    override fun isDirectory(path: String): Boolean = File(path).isDirectory

    override fun mkdirs(path: String): Boolean {
        val f = File(path)
        return f.exists() || f.mkdirs()
    }

    override fun createNewFile(path: String): Boolean {
        val f = File(path)
        f.parentFile?.mkdirs()
        return f.createNewFile()
    }

    override fun deletePath(path: String): Boolean = deleteRec(File(path))

    private fun deleteRec(f: File): Boolean {
        if (f.isDirectory) {
            f.listFiles()?.forEach { deleteRec(it) }
        }
        return f.delete()
    }

    override fun renamePath(oldPath: String, newPath: String): Boolean {
        return File(oldPath).renameTo(File(newPath))
    }

    override fun copyPath(srcPath: String, dstPath: String): Boolean {
        return try {
            copyRec(File(srcPath), File(dstPath))
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun copyRec(src: File, dst: File) {
        if (src.isDirectory) {
            if (!dst.exists()) dst.mkdirs()
            src.listFiles()?.forEach { copyRec(it, File(dst, it.name)) }
        } else {
            dst.parentFile?.mkdirs()
            FileInputStream(src).use { input ->
                FileOutputStream(dst).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            }
        }
    }

    override fun openRead(path: String): ParcelFileDescriptor? {
        return try {
            val f = File(path)
            if (!f.exists() || f.isDirectory) null
            else ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (_: Throwable) {
            null
        }
    }

    override fun openWrite(path: String): ParcelFileDescriptor? {
        return try {
            val f = File(path)
            f.parentFile?.mkdirs()
            ParcelFileDescriptor.open(
                f,
                ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_WRITE_ONLY or
                    ParcelFileDescriptor.MODE_TRUNCATE
            )
        } catch (_: Throwable) {
            null
        }
    }
}
