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

data class ArchiveProgress(
    val currentItem: String,
    val processedCount: Int,
    val totalCount: Int,
    val processedBytes: Long,
    val totalBytes: Long,
    val percent: Int
)

private class CountingInputStream(
    private val delegate: InputStream,
    private val onBytes: (Long) -> Unit
) : InputStream() {
    override fun read(): Int {
        val b = delegate.read()
        if (b >= 0) onBytes(1L)
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = delegate.read(b, off, len)
        if (n > 0) onBytes(n.toLong())
        return n
    }

    override fun skip(n: Long): Long {
        val s = delegate.skip(n)
        if (s > 0L) onBytes(s)
        return s
    }

    override fun available(): Int = delegate.available()
    override fun close() = delegate.close()
}

private class CountingOutputStream(
    private val delegate: OutputStream,
    private val onBytes: (Long) -> Unit
) : OutputStream() {
    override fun write(b: Int) {
        delegate.write(b)
        onBytes(1L)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        delegate.write(b, off, len)
        if (len > 0) onBytes(len.toLong())
    }

    override fun flush() = delegate.flush()
    override fun close() = delegate.close()
}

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

    private const val IO_BUFFER_SIZE = 128 * 1024
    private const val PROGRESS_INTERVAL_MS = 80L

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
    private fun safeTarget(outDir: File, rawName: String, baseCanonical: String = outDir.canonicalPath): File {
        val clean = rawName.replace('\\', '/').trimStart('/')
        if (clean.isEmpty()) throw IOException("Empty entry name")
        val target = File(outDir, clean)
        val canonical = target.canonicalPath
        if (canonical != baseCanonical && !canonical.startsWith(baseCanonical + File.separator)) {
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

    private fun isDirName(name: String): Boolean = name.endsWith("/") || name.endsWith("\\")

    private fun countFilesAndBytes(roots: List<File>, skipCanonical: String?): Pair<Int, Long> {
        var count = 0
        var bytes = 0L
        fun walk(f: File, depth: Int) {
            if (depth > 32) return
            if (skipCanonical != null) {
                val c = try { f.canonicalPath } catch (_: Throwable) { f.absolutePath }
                if (c == skipCanonical) return
            }
            if (f.isDirectory) {
                f.listFiles()?.forEach { walk(it, depth + 1) }
            } else if (f.exists()) {
                count++
                bytes += f.length().coerceAtLeast(0L)
            }
        }
        for (r in roots) walk(r, 0)
        return count to bytes
    }

    private class ProgressReporter(
        private val callback: ((ArchiveProgress) -> Unit)?,
        var totalCount: Int,
        var totalBytes: Long
    ) {
        var processedCount: Int = 0
        var processedBytes: Long = 0L
        var currentItem: String = ""
        private var lastEmitMs: Long = 0L

        fun emit(force: Boolean = false) {
            val cb = callback ?: return
            val now = System.currentTimeMillis()
            if (!force && now - lastEmitMs < PROGRESS_INTERVAL_MS) return
            lastEmitMs = now
            val pct = when {
                totalBytes > 0L -> ((processedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                totalCount > 0 -> ((processedCount * 100) / totalCount).coerceIn(0, 100)
                else -> -1
            }
            cb(
                ArchiveProgress(
                    currentItem = currentItem,
                    processedCount = processedCount,
                    totalCount = totalCount,
                    processedBytes = processedBytes,
                    totalBytes = totalBytes,
                    percent = pct
                )
            )
        }
    }

    // ---------- Archive Creation ----------

    @Throws(IOException::class)
    fun createArchive(
        files: List<File>,
        outFile: File,
        onProgress: ((ArchiveProgress) -> Unit)? = null,
        isCancelled: () -> Boolean = { false }
    ) {
        val outCanonical = try { outFile.canonicalPath } catch (_: Throwable) { outFile.absolutePath }
        val (totalFiles, totalBytes) = if (onProgress != null) {
            countFilesAndBytes(files, outCanonical)
        } else {
            0 to 0L
        }
        val reporter = ProgressReporter(onProgress, totalFiles, totalBytes)
        reporter.currentItem = files.firstOrNull()?.name ?: outFile.name
        reporter.emit(force = true)

        if (outFile.name.lowercase(Locale.US).endsWith(".7z")) {
            sevenZipFiles(files, outFile, outCanonical, reporter, isCancelled)
        } else {
            zipFiles(files, outFile, outCanonical, reporter, isCancelled)
        }
        reporter.emit(force = true)
    }

    @Throws(IOException::class)
    fun zipFiles(files: List<File>, zipOut: File) {
        val outCanonical = try { zipOut.canonicalPath } catch (_: Throwable) { zipOut.absolutePath }
        zipFiles(files, zipOut, outCanonical, ProgressReporter(null, 0, 0L)) { false }
    }

    @Throws(IOException::class)
    private fun zipFiles(
        files: List<File>,
        zipOut: File,
        outCanonical: String,
        reporter: ProgressReporter,
        isCancelled: () -> Boolean
    ) {
        val buf = ByteArray(IO_BUFFER_SIZE)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipOut), IO_BUFFER_SIZE)).use { out ->
            for (f in files) addToZip(f, "", out, outCanonical, buf, reporter, isCancelled)
        }
    }

    @Throws(IOException::class)
    fun zipFolder(dir: File, zipOut: File) {
        val outCanonical = try { zipOut.canonicalPath } catch (_: Throwable) { zipOut.absolutePath }
        val buf = ByteArray(IO_BUFFER_SIZE)
        val reporter = ProgressReporter(null, 0, 0L)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipOut), IO_BUFFER_SIZE)).use { out ->
            addToZip(dir, "", out, outCanonical, buf, reporter) { false }
        }
    }

    private fun addToZip(
        f: File,
        base: String,
        z: ZipOutputStream,
        outCanonical: String,
        buf: ByteArray,
        reporter: ProgressReporter,
        isCancelled: () -> Boolean
    ) {
        if (isCancelled()) throw IOException("Cancelled")
        val fCanonical = try { f.canonicalPath } catch (_: Throwable) { f.absolutePath }
        if (fCanonical == outCanonical) return

        val entry = if (base.isEmpty()) f.name else "$base/${f.name}"
        if (f.isDirectory) {
            z.putNextEntry(ZipEntry("$entry/"))
            z.closeEntry()
            f.listFiles()?.forEach { c -> addToZip(c, entry, z, outCanonical, buf, reporter, isCancelled) }
        } else {
            reporter.currentItem = f.name
            reporter.emit(force = true)
            z.putNextEntry(ZipEntry(entry))
            BufferedInputStream(FileInputStream(f), IO_BUFFER_SIZE).use { input ->
                copyStream(input, z, buf, isCancelled) { delta ->
                    reporter.processedBytes += delta
                    reporter.emit(force = false)
                }
            }
            z.closeEntry()
            reporter.processedCount++
            reporter.emit(force = false)
        }
    }

    @Throws(IOException::class)
    fun sevenZipFiles(files: List<File>, out7z: File) {
        val outCanonical = try { out7z.canonicalPath } catch (_: Throwable) { out7z.absolutePath }
        sevenZipFiles(files, out7z, outCanonical, ProgressReporter(null, 0, 0L)) { false }
    }

    @Throws(IOException::class)
    private fun sevenZipFiles(
        files: List<File>,
        out7z: File,
        outCanonical: String,
        reporter: ProgressReporter,
        isCancelled: () -> Boolean
    ) {
        val buf = ByteArray(IO_BUFFER_SIZE)
        SevenZOutputFile(out7z).use { sevenZ ->
            for (f in files) addToSevenZ(f, "", sevenZ, outCanonical, buf, reporter, isCancelled)
        }
    }

    private fun addToSevenZ(
        f: File,
        base: String,
        sevenZ: SevenZOutputFile,
        outCanonical: String,
        buf: ByteArray,
        reporter: ProgressReporter,
        isCancelled: () -> Boolean
    ) {
        if (isCancelled()) throw IOException("Cancelled")
        val fCanonical = try { f.canonicalPath } catch (_: Throwable) { f.absolutePath }
        if (fCanonical == outCanonical) return

        val entryName = if (base.isEmpty()) f.name else "$base/${f.name}"
        if (f.isDirectory) {
            val dirEntry = sevenZ.createArchiveEntry(f, "$entryName/")
            sevenZ.putArchiveEntry(dirEntry)
            sevenZ.closeArchiveEntry()
            f.listFiles()?.forEach { c -> addToSevenZ(c, entryName, sevenZ, outCanonical, buf, reporter, isCancelled) }
        } else {
            reporter.currentItem = f.name
            reporter.emit(force = true)
            val fileEntry = sevenZ.createArchiveEntry(f, entryName)
            sevenZ.putArchiveEntry(fileEntry)
            BufferedInputStream(FileInputStream(f), IO_BUFFER_SIZE).use { input ->
                while (true) {
                    if (isCancelled()) throw IOException("Cancelled")
                    val n = input.read(buf)
                    if (n <= 0) break
                    sevenZ.write(buf, 0, n)
                    reporter.processedBytes += n.toLong()
                    reporter.emit(force = false)
                }
            }
            sevenZ.closeArchiveEntry()
            reporter.processedCount++
            reporter.emit(force = false)
        }
    }

    // ---------- Listing Entries ----------

    @Throws(IOException::class)
    fun listEntries(archivePath: String, password: String? = null): List<ZipEntryInfo> {
        val file = File(archivePath)
        if (!file.exists()) throw IOException("Archive not found")
        val out = ArrayList<ZipEntryInfo>()

        when (val fmt = detectFormat(file)) {
            ArchiveFormat.ZIP -> {
                try {
                    ZipFile(file).use { zf ->
                        val en = zf.entries()
                        while (en.hasMoreElements()) {
                            val e = en.nextElement()
                            if (e.isDirectory || isDirName(e.name)) continue
                            out.add(makeEntryInfo(e.name, e.size, e.compressedSize, false))
                        }
                    }
                } catch (_: Exception) {
                    ZipInputStream(BufferedInputStream(FileInputStream(file), IO_BUFFER_SIZE)).use { zin ->
                        while (true) {
                            val e = zin.nextEntry ?: break
                            if (!e.isDirectory && !isDirName(e.name)) {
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
                            if (e.isDirectory || isDirName(e.name)) continue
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
                            if (fh.isDirectory || isDirName(fh.fileName)) continue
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
                openTarStream(file, fmt).use { tar ->
                    while (true) {
                        val e = tar.nextEntry ?: break
                        if (e.isDirectory || isDirName(e.name)) continue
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
        extractArchiveWithProgress(
            archive = archive,
            outDir = outDir,
            password = password,
            onProgress = onProgress?.let { cb ->
                { p -> cb(p.currentItem, p.processedCount) }
            }
        )
    }

    @Throws(IOException::class)
    fun extractArchiveWithProgress(
        archive: File,
        outDir: File,
        password: String? = null,
        onProgress: ((ArchiveProgress) -> Unit)? = null,
        isCancelled: () -> Boolean = { false }
    ) {
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw IOException("Folder could not be created")
        }
        val baseCanonical = outDir.canonicalPath
        val buf = ByteArray(IO_BUFFER_SIZE)

        when (val fmt = detectFormat(archive)) {
            ArchiveFormat.ZIP -> {
                var usedZipFile = false
                try {
                    ZipFile(archive).use { zf ->
                        usedZipFile = true
                        var totalCount = 0
                        var totalBytes = 0L
                        val metaEnum = zf.entries()
                        while (metaEnum.hasMoreElements()) {
                            val me = metaEnum.nextElement()
                            if (!me.isDirectory && !isDirName(me.name)) {
                                totalCount++
                                if (me.size > 0L) totalBytes += me.size
                            }
                        }
                        val useCompressedFallback = totalBytes <= 0L && archive.length() > 0L
                        if (useCompressedFallback) totalBytes = archive.length()
                        val reporter = ProgressReporter(onProgress, totalCount, totalBytes)
                        reporter.emit(force = true)

                        val en = zf.entries()
                        while (en.hasMoreElements()) {
                            if (isCancelled()) throw IOException("Cancelled")
                            val e = en.nextElement()
                            val target = safeTarget(outDir, e.name, baseCanonical)
                            if (e.isDirectory || isDirName(e.name)) {
                                target.mkdirs()
                            } else {
                                target.parentFile?.mkdirs()
                                reporter.currentItem = target.name
                                reporter.emit(force = false)
                                BufferedInputStream(zf.getInputStream(e), IO_BUFFER_SIZE).use { ins ->
                                    BufferedOutputStream(FileOutputStream(target), IO_BUFFER_SIZE).use { fos ->
                                        copyStream(ins, fos, buf, isCancelled) { delta ->
                                            if (!useCompressedFallback) {
                                                reporter.processedBytes += delta
                                                reporter.emit(force = false)
                                            }
                                        }
                                    }
                                }
                                if (useCompressedFallback && e.compressedSize > 0L) {
                                    reporter.processedBytes += e.compressedSize
                                }
                                reporter.processedCount++
                                reporter.emit(force = false)
                            }
                        }
                        if (reporter.totalBytes > 0L) reporter.processedBytes = reporter.totalBytes
                        reporter.emit(force = true)
                    }
                } catch (ioe: IOException) {
                    if (usedZipFile && (ioe.message == "Cancelled" || ioe.message?.startsWith("Unsafe archive entry") == true)) {
                        throw ioe
                    }
                    if (!usedZipFile) {
                        extractZipStream(archive, outDir, baseCanonical, buf, onProgress, isCancelled)
                    } else {
                        throw ioe
                    }
                }
            }

            ArchiveFormat.SEVEN_Z -> {
                try {
                    val builder = SevenZFile.builder().setFile(archive)
                    if (!password.isNullOrEmpty()) builder.setPassword(password.toCharArray())
                    builder.get().use { sz ->
                        // Header metadata only — does NOT decompress the archive
                        var totalCount = 0
                        var totalBytes = 0L
                        for (me in sz.entries) {
                            if (!me.isDirectory && !isDirName(me.name)) {
                                totalCount++
                                if (me.size > 0L) totalBytes += me.size
                            }
                        }
                        val reporter = ProgressReporter(onProgress, totalCount, totalBytes)
                        reporter.emit(force = true)

                        while (true) {
                            if (isCancelled()) throw IOException("Cancelled")
                            val e = sz.nextEntry ?: break
                            val target = safeTarget(outDir, e.name, baseCanonical)
                            if (e.isDirectory || isDirName(e.name)) {
                                target.mkdirs()
                            } else {
                                target.parentFile?.mkdirs()
                                reporter.currentItem = target.name
                                reporter.emit(force = false)
                                BufferedOutputStream(FileOutputStream(target), IO_BUFFER_SIZE).use { fos ->
                                    while (true) {
                                        if (isCancelled()) throw IOException("Cancelled")
                                        val n = sz.read(buf)
                                        if (n <= 0) break
                                        fos.write(buf, 0, n)
                                        reporter.processedBytes += n.toLong()
                                        reporter.emit(force = false)
                                    }
                                }
                                reporter.processedCount++
                                reporter.emit(force = false)
                            }
                        }
                        if (reporter.totalBytes > 0L) reporter.processedBytes = reporter.totalBytes
                        reporter.emit(force = true)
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
                        val headers = rar.fileHeaders.orEmpty()
                        var totalCount = 0
                        var totalBytes = 0L
                        for (h in headers) {
                            if (!h.isDirectory && !isDirName(h.fileName)) {
                                totalCount++
                                if (h.fullUnpackSize > 0L) totalBytes += h.fullUnpackSize
                            }
                        }
                        val reporter = ProgressReporter(onProgress, totalCount, totalBytes)
                        reporter.emit(force = true)

                        while (true) {
                            if (isCancelled()) throw IOException("Cancelled")
                            val fh = rar.nextFileHeader() ?: break
                            val target = safeTarget(outDir, fh.fileName, baseCanonical)
                            if (fh.isDirectory || isDirName(fh.fileName)) {
                                target.mkdirs()
                            } else {
                                target.parentFile?.mkdirs()
                                reporter.currentItem = target.name
                                reporter.emit(force = false)
                                BufferedOutputStream(FileOutputStream(target), IO_BUFFER_SIZE).use { bos ->
                                    val counting = CountingOutputStream(bos) { delta ->
                                        if (isCancelled()) throw IOException("Cancelled")
                                        reporter.processedBytes += delta
                                        reporter.emit(force = false)
                                    }
                                    rar.extractFile(fh, counting)
                                }
                                reporter.processedCount++
                                reporter.emit(force = false)
                            }
                        }
                        if (reporter.totalBytes > 0L) reporter.processedBytes = reporter.totalBytes
                        reporter.emit(force = true)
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
                // Single-pass extraction: track compressed bytes read vs archive file size (2x faster!)
                val archiveSize = archive.length().coerceAtLeast(0L)
                val reporter = ProgressReporter(onProgress, 0, archiveSize)
                reporter.emit(force = true)
                val countingRaw = CountingInputStream(BufferedInputStream(FileInputStream(archive), IO_BUFFER_SIZE)) { delta ->
                    reporter.processedBytes += delta
                    reporter.emit(force = false)
                }
                val decompressed = wrapCompressedStream(countingRaw, fmt)
                TarArchiveInputStream(decompressed).use { tar ->
                    while (true) {
                        if (isCancelled()) throw IOException("Cancelled")
                        val e = tar.nextEntry ?: break
                        val target = safeTarget(outDir, e.name, baseCanonical)
                        if (e.isDirectory || isDirName(e.name)) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            reporter.currentItem = target.name
                            reporter.emit(force = false)
                            BufferedOutputStream(FileOutputStream(target), IO_BUFFER_SIZE).use { fos ->
                                copyStream(tar, fos, buf, isCancelled)
                            }
                            reporter.processedCount++
                            reporter.emit(force = false)
                        }
                    }
                }
                if (archiveSize > 0L) reporter.processedBytes = archiveSize
                reporter.totalCount = reporter.processedCount
                reporter.emit(force = true)
            }

            ArchiveFormat.GZ,
            ArchiveFormat.BZ2,
            ArchiveFormat.XZ -> {
                val archiveSize = archive.length().coerceAtLeast(0L)
                val targetName = FileUtils.archiveBaseName(archive.name)
                val target = safeTarget(outDir, targetName, baseCanonical)
                target.parentFile?.mkdirs()
                val reporter = ProgressReporter(onProgress, 1, archiveSize)
                reporter.currentItem = target.name
                reporter.emit(force = true)

                val countingRaw = CountingInputStream(BufferedInputStream(FileInputStream(archive), IO_BUFFER_SIZE)) { delta ->
                    reporter.processedBytes += delta
                    reporter.emit(force = false)
                }
                wrapCompressedStream(countingRaw, fmt).use { cis ->
                    BufferedOutputStream(FileOutputStream(target), IO_BUFFER_SIZE).use { fos ->
                        copyStream(cis, fos, buf, isCancelled)
                    }
                }
                reporter.processedCount = 1
                if (archiveSize > 0L) reporter.processedBytes = archiveSize
                reporter.emit(force = true)
            }
        }
    }

    private fun extractZipStream(
        archive: File,
        outDir: File,
        baseCanonical: String,
        buf: ByteArray,
        onProgress: ((ArchiveProgress) -> Unit)?,
        isCancelled: () -> Boolean
    ) {
        val archiveSize = archive.length().coerceAtLeast(0L)
        val reporter = ProgressReporter(onProgress, 0, archiveSize)
        reporter.emit(force = true)
        val countingRaw = CountingInputStream(BufferedInputStream(FileInputStream(archive), IO_BUFFER_SIZE)) { delta ->
            reporter.processedBytes += delta
            reporter.emit(force = false)
        }
        ZipInputStream(countingRaw).use { zin ->
            while (true) {
                if (isCancelled()) throw IOException("Cancelled")
                val e = zin.nextEntry ?: break
                val target = safeTarget(outDir, e.name, baseCanonical)
                if (e.isDirectory || isDirName(e.name)) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    reporter.currentItem = target.name
                    reporter.emit(force = false)
                    BufferedOutputStream(FileOutputStream(target), IO_BUFFER_SIZE).use { fos ->
                        copyStream(zin, fos, buf, isCancelled)
                    }
                    reporter.processedCount++
                    reporter.emit(force = false)
                }
                zin.closeEntry()
            }
        }
        if (archiveSize > 0L) reporter.processedBytes = archiveSize
        reporter.totalCount = reporter.processedCount
        reporter.emit(force = true)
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
        val buf = ByteArray(IO_BUFFER_SIZE)
        destFile.parentFile?.mkdirs()

        when (val fmt = detectFormat(archive)) {
            ArchiveFormat.ZIP -> {
                try {
                    ZipFile(archive).use { zf ->
                        val en = zf.entries()
                        while (en.hasMoreElements()) {
                            val e = en.nextElement()
                            if (!e.isDirectory && normalizeEntryPath(e.name) == targetNorm) {
                                BufferedInputStream(zf.getInputStream(e), IO_BUFFER_SIZE).use { input ->
                                    BufferedOutputStream(FileOutputStream(destFile), IO_BUFFER_SIZE).use { fos ->
                                        copyStream(input, fos, buf)
                                    }
                                }
                                return true
                            }
                        }
                    }
                } catch (_: Exception) {
                    ZipInputStream(BufferedInputStream(FileInputStream(archive), IO_BUFFER_SIZE)).use { zin ->
                        while (true) {
                            val e = zin.nextEntry ?: break
                            if (!e.isDirectory && normalizeEntryPath(e.name) == targetNorm) {
                                BufferedOutputStream(FileOutputStream(destFile), IO_BUFFER_SIZE).use { fos ->
                                    copyStream(zin, fos, buf)
                                }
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
                        while (true) {
                            val e = sz.nextEntry ?: break
                            if (!e.isDirectory && normalizeEntryPath(e.name) == targetNorm) {
                                BufferedOutputStream(FileOutputStream(destFile), IO_BUFFER_SIZE).use { fos ->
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
                                BufferedOutputStream(FileOutputStream(destFile), IO_BUFFER_SIZE).use { fos ->
                                    rar.extractFile(fh, fos)
                                }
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
                            BufferedOutputStream(FileOutputStream(destFile), IO_BUFFER_SIZE).use { fos ->
                                copyStream(tar, fos, buf)
                            }
                            return true
                        }
                    }
                }
            }

            ArchiveFormat.GZ,
            ArchiveFormat.BZ2,
            ArchiveFormat.XZ -> {
                openCompressedStream(archive, fmt).use { cis ->
                    BufferedOutputStream(FileOutputStream(destFile), IO_BUFFER_SIZE).use { fos ->
                        copyStream(cis, fos, buf)
                    }
                }
                return true
            }
        }
        return false
    }

    private fun wrapCompressedStream(raw: InputStream, fmt: ArchiveFormat): InputStream {
        return when (fmt) {
            ArchiveFormat.TAR_GZ, ArchiveFormat.GZ -> GzipCompressorInputStream(raw)
            ArchiveFormat.TAR_BZ2, ArchiveFormat.BZ2 -> BZip2CompressorInputStream(raw)
            ArchiveFormat.TAR_XZ, ArchiveFormat.XZ -> XZCompressorInputStream(raw)
            else -> raw
        }
    }

    private fun openCompressedStream(file: File, fmt: ArchiveFormat): InputStream {
        val raw = BufferedInputStream(FileInputStream(file), IO_BUFFER_SIZE)
        return wrapCompressedStream(raw, fmt)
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
        val buf = ByteArray(IO_BUFFER_SIZE)
        var replaced = false

        try {
            ZipFile(srcResolved).use { zf ->
                ZipOutputStream(BufferedOutputStream(FileOutputStream(tmpZip), IO_BUFFER_SIZE)).use { zos ->
                    val en = zf.entries()
                    while (en.hasMoreElements()) {
                        val orig = en.nextElement()
                        val norm = normalizeEntryPath(orig.name)
                        if (!orig.isDirectory && norm == targetNorm) {
                            writeZipEntryFromFile(zos, orig.name, replacementFile, orig.method, buf)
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
                            BufferedInputStream(zf.getInputStream(orig), IO_BUFFER_SIZE).use { ins ->
                                copyStream(ins, zos, buf)
                            }
                            zos.closeEntry()
                        }
                    }
                    if (!replaced) {
                        writeZipEntryFromFile(zos, entryFullPath, replacementFile, ZipEntry.DEFLATED, buf)
                    }
                }
            }

            val dest = File(archivePath)
            if (dest.exists() && dest.canWrite() && !PrivilegedFs.isAndroidDataOrObb(archivePath)) {
                BufferedInputStream(FileInputStream(tmpZip), IO_BUFFER_SIZE).use { ins ->
                    BufferedOutputStream(FileOutputStream(dest), IO_BUFFER_SIZE).use { out ->
                        copyStream(ins, out, buf)
                    }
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
        preferredMethod: Int,
        buf: ByteArray
    ) {
        val entry = ZipEntry(entryName)
        if (preferredMethod == ZipEntry.STORED) {
            val crc = java.util.zip.CRC32()
            BufferedInputStream(FileInputStream(srcFile), IO_BUFFER_SIZE).use { ins ->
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
        BufferedInputStream(FileInputStream(srcFile), IO_BUFFER_SIZE).use { ins ->
            copyStream(ins, zos, buf)
        }
        zos.closeEntry()
    }

    private fun copyStream(
        input: InputStream,
        out: OutputStream,
        buf: ByteArray = ByteArray(IO_BUFFER_SIZE),
        isCancelled: () -> Boolean = { false },
        onBytes: ((Long) -> Unit)? = null
    ) {
        while (true) {
            if (isCancelled()) throw IOException("Cancelled")
            val n = input.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
            onBytes?.invoke(n.toLong())
        }
    }
}
