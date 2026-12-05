/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ZipEntryInfo(
    val fullPath: String,
    val fileName: String,
    val dirPath: String,
    val size: Long
)

/** Create and extract zip archives (protected against zip-slip). */
object ArchiveHelper {

    @Throws(IOException::class)
    fun zipFiles(files: List<File>, zipOut: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipOut))).use { out ->
            for (f in files) addToZip(f, "", out)
        }
    }

    @Throws(IOException::class)
    fun zipFolder(dir: File, zipOut: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipOut), 64 * 1024)).use { out ->
            addToZip(dir, "", out)
        }
    }

    private fun addToZip(f: File, base: String, z: ZipOutputStream) {
        val entry = if (base.isEmpty()) f.name else "$base/${f.name}"
        if (f.isDirectory) {
            z.putNextEntry(ZipEntry("$entry/"))
            z.closeEntry()
            f.listFiles()?.forEach { c -> addToZip(c, entry, z) }
        } else {
            z.putNextEntry(ZipEntry(entry))
            FileInputStream(f).use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    z.write(buf, 0, n)
                }
            }
            z.closeEntry()
        }
    }

    @Throws(IOException::class)
    fun extractZip(zip: File, outDir: File) {
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw IOException("Folder could not be created")
        }
        val base = outDir.canonicalPath
        ZipInputStream(BufferedInputStream(FileInputStream(zip))).use { zin ->
            val buf = ByteArray(8192)
            while (true) {
                val e = zin.nextEntry ?: break
                val target = File(outDir, e.name)
                val canonical = target.canonicalPath
                if (canonical != base && !canonical.startsWith(base + File.separator)) {
                    throw IOException("Unsafe entry: ${e.name}")
                }
                if (e.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { fos ->
                        while (true) {
                            val n = zin.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                        }
                    }
                }
                zin.closeEntry()
            }
        }
    }

    @Throws(IOException::class)
    fun listEntries(zipPath: String): List<ZipEntryInfo> {
        val out = ArrayList<ZipEntryInfo>()
        ZipFile(zipPath).use { zf ->
            val en = zf.entries()
            while (en.hasMoreElements()) {
                val e = en.nextElement()
                if (e.isDirectory) continue
                val full = e.name
                val slash = full.lastIndexOf('/')
                val fname = if (slash >= 0) full.substring(slash + 1) else full
                val dir = if (slash > 0) full.substring(0, slash) else ""
                out.add(ZipEntryInfo(full, fname, dir, e.size))
            }
        }
        return out
    }

    @Throws(IOException::class)
    fun extractEntryToCache(zipPath: String, entryName: String, cacheDir: File): File? {
        ZipInputStream(BufferedInputStream(FileInputStream(zipPath))).use { zin ->
            while (true) {
                val e = zin.nextEntry ?: break
                if (e.name == entryName && !e.isDirectory) {
                    val safe = entryName.replace('/', '_').replace('\\', '_').ifEmpty { "entry" }
                    val cache = File(cacheDir, safe)
                    cache.parentFile?.mkdirs()
                    FileOutputStream(cache).use { fos ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = zin.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                        }
                    }
                    zin.closeEntry()
                    return cache
                }
                zin.closeEntry()
            }
        }
        return null
    }
}
