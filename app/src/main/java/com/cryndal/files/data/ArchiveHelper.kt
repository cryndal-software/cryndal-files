/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import com.github.junrar.Archive
import com.github.junrar.exception.RarException
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ZipEntryInfo(
    val fullPath: String,
    val fileName: String,
    val dirPath: String,
    val size: Long,
    val compressedSize: Long = -1L,
    val isDirectory: Boolean = false
)

enum class ArchiveFormat(val label: String) {
    ZIP("ZIP"),
    SEVEN_Z("7Z"),
    RAR("RAR"),
    TAR("TAR"),
    TAR_GZ("TAR.GZ"),
    TAR_BZ2("TAR.BZ2"),
    TAR_XZ("TAR.XZ"),
    GZ("GZIP"),
    BZ2("BZIP2"),
    XZ("XZ")
}

/** Create, inspect, and extract ZIP, 7Z, RAR, TAR, GZ, BZ2, and XZ archives (protected against zip-slip). */
object ArchiveHelper {

    fun detectFormat(file: File): ArchiveFormat {
        val lower = file.name.lowercase(Locale.US)
        return when {
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> ArchiveFormat.TAR_GZ
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") -> ArchiveFormat.TAR_BZ2
            lower.endsWith(".tar.xz") || lower.endsWith(".txz") -> ArchiveFormat.TAR_XZ
            lower.endsWith(".7z") -> ArchiveFormat.SEVEN_Z
            lower.endsWith(".rar") -> ArchiveFormat.RAR
            lower.endsWith(".tar") -> ArchiveFormat.TAR
            lower.endsWith(".gz") -> ArchiveFormat.GZ
            lower.endsWith(".bz2") -> ArchiveFormat.BZ2
            lower.endsWith(".xz") -> ArchiveFormat.XZ
            else -> ArchiveFormat.ZIP
        }
    }

    private fun normalizeEntryPath(raw: String): String =
        raw.replace('\\', '/').trimStart('/').trimEnd('/')

    private fun makeEntryInfo(rawPath: String, size: Long, compressedSize: Long = -1L, isDirectory: Boolean = false): ZipEntryInfo {
        val norm = normalizeEntryPath(rawPath)
        val slash = norm.lastIndexOf('/')
        val fname = if (slash >= 0) norm.substring(slash + 1) else norm
        val dir = if (slash > 0) norm.substring(0, slash) else ""
        return ZipEntryInfo(
            fullPath = norm,
            fileName = fname.ifEmpty { norm },
            dirPath = dir,
            size = size,
            compressedSize = compressedSize,
            isDirectory = isDirectory
        )
    }

    @Throws(IOException::class)
    private fun safeTarget(outDir: File, rawName: String): File {
        val clean = rawName.replace('\\', '/').trimStart('/')
        if (clean.isEmpty()) throw IOException("Empty entry name")
        val target = File(outDir, clean)
        val base = outDir.canonicalPath
        val canonical = target.canonicalPath
        if (canonical != base && !canonical.startsWith(base + File.separator)) {
            throw IOException("Unsafe archive entry: $rawName")
        }
        return target
    }

    private fun ensureNotRar5(file: File) {
        val sig = ByteArray(8)
        val read = FileInputStream(file).use { it.read(sig) }
        if (read == 8 &&
            sig[0] == 0x52.toByte() &&
            sig[1] == 0x61.toByte() &&
            sig[2] == 0x72.toByte() &&
            sig[3] == 0x21.toByte() &&
            sig[4] == 0x1A.toByte() &&
            sig[5] == 0x07.toByte() &&
            sig[6] == 0x01.toByte() &&
            sig[7] == 0x00.toByte()
        ) {
            throw IOException("RAR5 format is not supported in lightweight mode. RAR v4, 7z, ZIP, TAR, GZ, BZ2 & XZ are supported.")
        }
    }

    // ---------- Archive Creation ----------

    @Throws(IOException::class)
    fun createArchive(files: List<File>, outFile: File) {
        if (outFile.name.lowercase(Locale.US).endsWith(".7z")) {
            sevenZipFiles(files, outFile)
        } else {
            zipFiles(files, outFile)
        }
    }

    @Throws(IOException::class)
    fun zipFiles(files: List<File>, zipOut: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipOut), 64 * 1024)).use { out ->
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
                copyStream(input, z)
            }
            z.closeEntry()
        }
    }

    @Throws(IOException::class)
    fun sevenZipFiles(files: List<File>, out7z: File) {
        SevenZOutputFile(out7z).use { sevenZ ->
            for (f in files) addToSevenZ(f, "", sevenZ)
        }
    }

    private fun addToSevenZ(f: File, base: String, sevenZ: SevenZOutputFile) {
        val entryName = if (base.isEmpty()) f.name else "$base/${f.name}"
        if (f.isDirectory) {
            val dirEntry = sevenZ.createArchiveEntry(f, "$entryName/")
            sevenZ.putArchiveEntry(dirEntry)
            sevenZ.closeArchiveEntry()
            f.listFiles()?.forEach { c -> addToSevenZ(c, entryName, sevenZ) }
        } else {
            val fileEntry = sevenZ.createArchiveEntry(f, entryName)
            sevenZ.putArchiveEntry(fileEntry)
            FileInputStream(f).use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    sevenZ.write(buf, 0, n)
                }
            }
            sevenZ.closeArchiveEntry()
        }
    }

    // ---------- Listing Entries ----------

    @Throws(IOException::class)
    fun listEntries(archivePath: String, password: String? = null): List<ZipEntryInfo> {
        val file = File(archivePath)
        if (!file.exists()) throw IOException("Archive not found")
        val out = ArrayList<ZipEntryInfo>()

        when (detectFormat(file)) {
            ArchiveFormat.ZIP -> {
                try {
                    ZipFile(file).use { zf ->
                        val en = zf.entries()
                        while (en.hasMoreElements()) {
                            val e = en.nextElement()
                            if (e.isDirectory) continue
                            out.add(makeEntryInfo(e.name, e.size, e.compressedSize, false))
                        }
                    }
                } catch (_: Exception) {
                    ZipInputStream(BufferedInputStream(FileInputStream(file))).use { zin ->
                        while (true) {
                            val e = zin.nextEntry ?: break
                            if (!e.isDirectory) {
                                out.add(makeEntryInfo(e.name, e.size, e.compressedSize, false))
                            }
                            zin.closeEntry()
                        }
                    }
                }
            }

            ArchiveFormat.SEVEN_Z -> {
                try {
                    val builder = SevenZFile.builder().setFile(file)
                    if (!password.isNullOrEmpty()) builder.setPassword(password.toCharArray())
                    builder.get().use { sz ->
                        for (e in sz.entries) {
                            if (e.isDirectory) continue
                            out.add(makeEntryInfo(e.name, e.size, -1L, false))
                        }
                    }
                } catch (e: PasswordRequiredException) {
                    throw IOException("Password required to open this 7z archive", e)
                }
            }

            ArchiveFormat.RAR -> {
                ensureNotRar5(file)
                try {
                    Archive(file, password).use { rar ->
                        if (rar.isEncrypted && password.isNullOrEmpty()) {
                            throw IOException("Password required to open this RAR archive")
                        }
                        while (true) {
                            val fh = rar.nextFileHeader() ?: break
                            if (fh.isDirectory) continue
                            out.add(
                                makeEntryInfo(
                                    fh.fileName,
                                    fh.fullUnpackSize,
                                    fh.fullPackSize,
                                    false
                                )
                            )
                        }
                    }
                } catch (e: IOException) {
                    throw e
                } catch (e: RarException) {
                    if (e.javaClass.simpleName.contains("V5", ignoreCase = true)) {
                        throw IOException("RAR5 format is not supported in lightweight mode.", e)
                    }
                    throw IOException(e.message ?: "Failed to read RAR archive", e)
                } catch (e: Exception) {
                    throw IOException(e.message ?: "Failed to read RAR archive", e)
                }
            }

            ArchiveFormat.TAR,
            ArchiveFormat.TAR_GZ,
            ArchiveFormat.TAR_BZ2,
            ArchiveFormat.TAR_XZ -> {
                openTarStream(file, detectFormat(file)).use { tar ->
                    while (true) {
                        val e = tar.nextEntry ?: break
                        if (e.isDirectory) continue
                        out.add(makeEntryInfo(e.name, e.size, -1L, false))
                    }
                }
            }

            ArchiveFormat.GZ,
            ArchiveFormat.BZ2,
            ArchiveFormat.XZ -> {
                val innerName = FileUtils.archiveBaseName(file.name)
                out.add(makeEntryInfo(innerName, -1L, file.length(), false))
            }
        }
        return out
    }

    // ---------- Extraction (Full Archive) ----------

    @Throws(IOException::class)
    fun extractZip(zip: File, outDir: File) {
        extractArchive(zip, outDir)
    }

    @Throws(IOException::class)
    fun extractArchive(
        archive: File,
        outDir: File,
        password: String? = null,
        onProgress: ((String, Int) -> Unit)? = null
    ) {
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw IOException("Folder could not be created")
        }
        var count = 0
        when (val fmt = detectFormat(archive)) {
            ArchiveFormat.ZIP -> {
                ZipInputStream(BufferedInputStream(FileInputStream(archive), 64 * 1024)).use { zin ->
                    while (true) {
                        val e = zin.nextEntry ?: break
                        val target = safeTarget(outDir, e.name)
                        if (e.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            FileOutputStream(target).use { fos -> copyStream(zin, fos) }
                            count++
                            onProgress?.invoke(target.name, count)
                        }
                        zin.closeEntry()
                    }
                }
            }

            ArchiveFormat.SEVEN_Z -> {
                try {
                    val builder = SevenZFile.builder().setFile(archive)
                    if (!password.isNullOrEmpty()) builder.setPassword(password.toCharArray())
                    builder.get().use { sz ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val e = sz.nextEntry ?: break
                            val target = safeTarget(outDir, e.name)
                            if (e.isDirectory) {
                                target.mkdirs()
                            } else {
                                target.parentFile?.mkdirs()
                                FileOutputStream(target).use { fos ->
                                    while (true) {
                                        val n = sz.read(buf)
                                        if (n <= 0) break
                                        fos.write(buf, 0, n)
                                    }
                                }
                                count++
                                onProgress?.invoke(target.name, count)
                            }
                        }
                    }
                } catch (e: PasswordRequiredException) {
                    throw IOException("Password required to extract this 7z archive", e)
                }
            }

            ArchiveFormat.RAR -> {
                ensureNotRar5(archive)
                try {
                    Archive(archive, password).use { rar ->
                        if (rar.isEncrypted && password.isNullOrEmpty()) {
                            throw IOException("Password required to extract this RAR archive")
                        }
                        while (true) {
                            val fh = rar.nextFileHeader() ?: break
                            val target = safeTarget(outDir, fh.fileName)
                            if (fh.isDirectory) {
                                target.mkdirs()
                            } else {
                                target.parentFile?.mkdirs()
                                FileOutputStream(target).use { fos ->
                                    rar.extractFile(fh, fos)
                                }
                                count++
                                onProgress?.invoke(target.name, count)
                            }
                        }
                    }
                } catch (e: IOException) {
                    throw e
                } catch (e: RarException) {
                    if (e.javaClass.simpleName.contains("V5", ignoreCase = true)) {
                        throw IOException("RAR5 format is not supported in lightweight mode.", e)
                    }
                    throw IOException(e.message ?: "Failed to extract RAR archive", e)
                } catch (e: Exception) {
                    throw IOException(e.message ?: "Failed to extract RAR archive", e)
                }
            }

            ArchiveFormat.TAR,
            ArchiveFormat.TAR_GZ,
            ArchiveFormat.TAR_BZ2,
            ArchiveFormat.TAR_XZ -> {
                openTarStream(archive, fmt).use { tar ->
                    while (true) {
                        val e = tar.nextEntry ?: break
                        val target = safeTarget(outDir, e.name)
                        if (e.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            FileOutputStream(target).use { fos -> copyStream(tar, fos) }
                            count++
                            onProgress?.invoke(target.name, count)
                        }
                    }
                }
            }

            ArchiveFormat.GZ,
            ArchiveFormat.BZ2,
            ArchiveFormat.XZ -> {
                val targetName = FileUtils.archiveBaseName(archive.name)
                val target = safeTarget(outDir, targetName)
                target.parentFile?.mkdirs()
                openCompressedStream(archive, fmt).use { cis ->
                    FileOutputStream(target).use { fos -> copyStream(cis, fos) }
                }
                onProgress?.invoke(target.name, 1)
            }
        }
    }

    // ---------- Single Entry Extraction ----------

    @Throws(IOException::class)
    fun extractEntryToCache(
        archivePath: String,
        entryName: String,
        cacheDir: File,
        password: String? = null
    ): File? {
        val safeName = entryName.replace('/', '_').replace('\\', '_').ifEmpty { "entry" }
        val outFile = File(cacheDir, "arc_$safeName")
        return if (extractSingleEntry(archivePath, entryName, outFile, password)) outFile else null
    }

    @Throws(IOException::class)
    fun extractSingleEntry(
        archivePath: String,
        entryName: String,
        destFile: File,
        password: String? = null
    ): Boolean {
        val archive = File(archivePath)
        val targetNorm = normalizeEntryPath(entryName)
        destFile.parentFile?.mkdirs()

        when (val fmt = detectFormat(archive)) {
            ArchiveFormat.ZIP -> {
                try {
                    ZipFile(archive).use { zf ->
                        val en = zf.entries()
                        while (en.hasMoreElements()) {
                            val e = en.nextElement()
                            if (!e.isDirectory && normalizeEntryPath(e.name) == targetNorm) {
                                zf.getInputStream(e).use { input ->
                                    FileOutputStream(destFile).use { fos -> copyStream(input, fos) }
                                }
                                return true
                            }
                        }
                    }
                } catch (_: Exception) {
                    ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { zin ->
                        while (true) {
                            val e = zin.nextEntry ?: break
                            if (!e.isDirectory && normalizeEntryPath(e.name) == targetNorm) {
                                FileOutputStream(destFile).use { fos -> copyStream(zin, fos) }
                                zin.closeEntry()
                                return true
                            }
                            zin.closeEntry()
                        }
                    }
                }
            }

            ArchiveFormat.SEVEN_Z -> {
                try {
                    val builder = SevenZFile.builder().setFile(archive)
                    if (!password.isNullOrEmpty()) builder.setPassword(password.toCharArray())
                    builder.get().use { sz ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val e = sz.nextEntry ?: break
                            if (!e.isDirectory && normalizeEntryPath(e.name) == targetNorm) {
                                FileOutputStream(destFile).use { fos ->
                                    while (true) {
                                        val n = sz.read(buf)
                                        if (n <= 0) break
                                        fos.write(buf, 0, n)
                                    }
                                }
                                return true
                            }
                        }
                    }
                } catch (e: PasswordRequiredException) {
                    throw IOException("Password required to read this 7z entry", e)
                }
            }

            ArchiveFormat.RAR -> {
                ensureNotRar5(archive)
                try {
                    Archive(archive, password).use { rar ->
                        while (true) {
                            val fh = rar.nextFileHeader() ?: break
                            if (!fh.isDirectory && normalizeEntryPath(fh.fileName) == targetNorm) {
                                FileOutputStream(destFile).use { fos -> rar.extractFile(fh, fos) }
                                return true
                            }
                        }
                    }
                } catch (e: IOException) {
                    throw e
                } catch (e: RarException) {
                    if (e.javaClass.simpleName.contains("V5", ignoreCase = true)) {
                        throw IOException("RAR5 format is not supported in lightweight mode.", e)
                    }
                    throw IOException(e.message ?: "Failed to extract RAR entry", e)
                } catch (e: Exception) {
                    throw IOException(e.message ?: "Failed to extract RAR entry", e)
                }
            }

            ArchiveFormat.TAR,
            ArchiveFormat.TAR_GZ,
            ArchiveFormat.TAR_BZ2,
            ArchiveFormat.TAR_XZ -> {
                openTarStream(archive, fmt).use { tar ->
                    while (true) {
                        val e = tar.nextEntry ?: break
                        if (!e.isDirectory && normalizeEntryPath(e.name) == targetNorm) {
                            FileOutputStream(destFile).use { fos -> copyStream(tar, fos) }
                            return true
                        }
                    }
                }
            }

            ArchiveFormat.GZ,
            ArchiveFormat.BZ2,
            ArchiveFormat.XZ -> {
                openCompressedStream(archive, fmt).use { cis ->
                    FileOutputStream(destFile).use { fos -> copyStream(cis, fos) }
                }
                return true
            }
        }
        return false
    }

    private fun openCompressedStream(file: File, fmt: ArchiveFormat): InputStream {
        val raw = BufferedInputStream(FileInputStream(file), 64 * 1024)
        return when (fmt) {
            ArchiveFormat.TAR_GZ, ArchiveFormat.GZ -> GzipCompressorInputStream(raw)
            ArchiveFormat.TAR_BZ2, ArchiveFormat.BZ2 -> BZip2CompressorInputStream(raw)
            ArchiveFormat.TAR_XZ, ArchiveFormat.XZ -> XZCompressorInputStream(raw)
            else -> raw
        }
    }

    private fun openTarStream(file: File, fmt: ArchiveFormat): TarArchiveInputStream {
        return TarArchiveInputStream(openCompressedStream(file, fmt))
    }

    /**
     * Replaces or adds a single entry inside a ZIP/JAR/APK container archive, preserving
     * STORED alignment/compression method on untouched and replaced entries when STORED.
     */
    @Throws(IOException::class)
    fun replaceEntryInZip(
        archivePath: String,
        entryFullPath: String,
        replacementFile: File,
        cacheDir: File
    ) {
        val srcResolved = PrivilegedFs.materializeForRead(archivePath, cacheDir)
        if (!srcResolved.exists()) throw IOException("Archive not found")
        val targetNorm = normalizeEntryPath(entryFullPath)
        val tmpZip = File(cacheDir, "repack_${System.nanoTime()}.zip")
        var replaced = false

        try {
            ZipFile(srcResolved).use { zf ->
                ZipOutputStream(BufferedOutputStream(FileOutputStream(tmpZip), 64 * 1024)).use { zos ->
                    val en = zf.entries()
                    while (en.hasMoreElements()) {
                        val orig = en.nextElement()
                        val norm = normalizeEntryPath(orig.name)
                        if (!orig.isDirectory && norm == targetNorm) {
                            writeZipEntryFromFile(zos, orig.name, replacementFile, orig.method)
                            replaced = true
                        } else if (orig.isDirectory) {
                            val dirEntry = ZipEntry(orig.name)
                            zos.putNextEntry(dirEntry)
                            zos.closeEntry()
                        } else {
                            val copyEntry = ZipEntry(orig.name)
                            if (orig.method == ZipEntry.STORED) {
                                copyEntry.method = ZipEntry.STORED
                                copyEntry.size = orig.size
                                copyEntry.compressedSize = orig.size
                                copyEntry.crc = orig.crc
                            } else {
                                copyEntry.method = ZipEntry.DEFLATED
                            }
                            zos.putNextEntry(copyEntry)
                            zf.getInputStream(orig).use { ins -> copyStream(ins, zos) }
                            zos.closeEntry()
                        }
                    }
                    if (!replaced) {
                        writeZipEntryFromFile(zos, entryFullPath, replacementFile, ZipEntry.DEFLATED)
                    }
                }
            }

            val dest = File(archivePath)
            if (dest.exists() && dest.canWrite() && !PrivilegedFs.isAndroidDataOrObb(archivePath)) {
                FileInputStream(tmpZip).use { ins ->
                    FileOutputStream(dest).use { out -> copyStream(ins, out) }
                }
            } else {
                val ok = PrivilegedFs.writeBackFromFile(tmpZip, archivePath)
                if (!ok) throw IOException("Permission denied updating archive")
            }
        } finally {
            tmpZip.delete()
        }
    }

    private fun writeZipEntryFromFile(
        zos: ZipOutputStream,
        entryName: String,
        srcFile: File,
        preferredMethod: Int
    ) {
        val entry = ZipEntry(entryName)
        if (preferredMethod == ZipEntry.STORED) {
            val crc = java.util.zip.CRC32()
            val buf = ByteArray(32 * 1024)
            FileInputStream(srcFile).use { ins ->
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    crc.update(buf, 0, n)
                }
            }
            entry.method = ZipEntry.STORED
            entry.size = srcFile.length()
            entry.compressedSize = srcFile.length()
            entry.crc = crc.value
        } else {
            entry.method = ZipEntry.DEFLATED
        }
        zos.putNextEntry(entry)
        FileInputStream(srcFile).use { ins -> copyStream(ins, zos) }
        zos.closeEntry()
    }

    private fun copyStream(input: InputStream, out: OutputStream) {
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        out.flush()
    }
}
