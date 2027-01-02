/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Environment
import android.webkit.MimeTypeMap
import androidx.annotation.DrawableRes
import androidx.exifinterface.media.ExifInterface
import com.cryndal.files.R
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileUtils {

    private val dateFormatter = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)

    private val imageExts = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "ico")
    private val videoExts = setOf(
        "mp4", "mkv", "3gp", "3g2", "webm", "avi", "mov", "flv", "m4v",
        "ts", "m2ts", "mts", "wmv", "mpg", "mpeg", "vob", "rmvb", "asf", "ogv", "divx", "f4v"
    )
    private val audioExts = setOf(
        "mp3", "wav", "aac", "ogg", "oga", "m4a", "m4b", "flac", "opus", "amr",
        "alac", "wma", "ac3", "eac3", "dts", "ape", "aiff", "aif", "mka", "wv", "tta"
    )
    private val archiveExts = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "tbz2", "txz", "jar")
    private val apkExts = setOf("apk", "xapk", "apks", "apkm", "aab")
    private val installableApkExts = setOf("apk", "xapk", "apks", "apkm")
    private val textExts = setOf(
        "txt", "md", "markdown", "log", "csv", "tsv", "rtf", "epub", "ini", "properties",
        "text", "readme", "license", "changelog", "srt", "vtt", "lrc", "ass", "ssa"
    )
    private val codeExts = setOf(
        "java", "js", "mjs", "cjs", "jsx", "ts", "tsx", "py", "pyw", "c", "cpp", "cc", "cxx",
        "h", "hpp", "hh", "cs", "kt", "kts", "sh", "bash", "zsh", "fish", "bat", "cmd", "ps1",
        "php", "rb", "go", "rs", "swift", "dart", "scala", "groovy", "lua", "r", "pl", "pm",
        "sql", "yml", "yaml", "toml", "conf", "cfg", "env", "gradle", "pro", "proguard", "mk",
        "cmake", "vue", "svelte", "astro", "css", "scss", "sass", "less", "json", "jsonc",
        "json5", "xml", "xsl", "xsd", "svg", "html", "htm", "xhtml", "graphql", "gql", "proto",
        "textproto", "prototxt", "pbtxt", "smali", "aidl", "sf", "mf", "diff", "patch", "pom",
        "asm", "s", "ini", "properties"
    )
    private val codeFileNames = setOf(
        "makefile", "dockerfile", "readme", "license", "notice", "changelog",
        ".gitignore", ".gitattributes", ".env", ".editorconfig", "gradlew",
        "cmakelists.txt", "proguard-rules.pro", "build.gradle", "settings.gradle",
        "manifest.mf", "cert.sf"
    )
    private val docExts = setOf("txt", "doc", "docx", "md", "csv", "log", "rtf", "xls", "xlsx", "ppt", "pptx", "epub")

    fun formatSize(bytes: Long): String {
        val b = if (bytes < 0) 0L else bytes
        if (b < 1024) return "$b B"
        val k = b / 1024.0
        if (k < 1024) return String.format(Locale.US, "%.1f KB", k)
        val m = k / 1024.0
        if (m < 1024) return String.format(Locale.US, "%.1f MB", m)
        val g = m / 1024.0
        return String.format(Locale.US, "%.2f GB", g)
    }

    fun formatDate(ms: Long): String = synchronized(dateFormatter) {
        dateFormatter.format(Date(ms))
    }

    fun ext(file: File): String = ext(file.name)

    fun ext(name: String): String {
        val i = name.lastIndexOf('.')
        if (i < 0 || i == name.length - 1) return ""
        return name.substring(i + 1).lowercase(Locale.US)
    }

    fun isImage(file: File): Boolean = !file.isDirectory && ext(file) in imageExts

    fun isImageName(name: String): Boolean = ext(name) in imageExts

    fun isVideo(file: File): Boolean = !file.isDirectory && ext(file) in videoExts

    fun isVideoName(name: String): Boolean = ext(name) in videoExts

    fun isAudio(file: File): Boolean = !file.isDirectory && ext(file) in audioExts

    fun isAudioName(name: String): Boolean = ext(name) in audioExts

    fun isTextFile(file: File): Boolean = !file.isDirectory && ext(file) in textExts

    fun isCodeFile(file: File): Boolean {
        if (file.isDirectory) return false
        val lower = file.name.lowercase(Locale.US)
        return ext(file) in codeExts || lower in codeFileNames ||
            (lower.startsWith(".") && ext(file).isEmpty() && lower.length > 1)
    }

    fun isTextExt(ext: String): Boolean = ext.lowercase(Locale.US) in textExts

    fun isCodeExt(ext: String): Boolean = ext.lowercase(Locale.US) in codeExts

    fun isCodeOrTextName(name: String): Boolean {
        val e = ext(name)
        val lower = name.lowercase(Locale.US)
        return isCodeExt(e) || isTextExt(e) || lower in codeFileNames
    }

    fun isApk(file: File): Boolean = !file.isDirectory && isApkName(file.name)

    fun isApkName(name: String): Boolean = ext(name) in installableApkExts

    fun isSplitBundleName(name: String): Boolean = ext(name) in setOf("apks", "xapk", "apkm")

    fun isInspectablePackageName(name: String): Boolean = ext(name) in apkExts

    fun isZip(file: File): Boolean = !file.isDirectory && ext(file) == "zip"

    fun isSupportedArchive(file: File): Boolean = !file.isDirectory && isSupportedArchiveName(file.name)

    fun isSupportedArchiveName(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        if (lower.endsWith(".tar.gz") || lower.endsWith(".tar.bz2") || lower.endsWith(".tar.xz")) {
            return true
        }
        return ext(lower) in archiveExts
    }

    fun isZipContainerName(name: String): Boolean {
        val e = ext(name)
        return e == "zip" || e == "jar" || e in apkExts
    }

    fun archiveBaseName(name: String): String {
        val lower = name.lowercase(Locale.US)
        val compoundSuffixes = listOf(".tar.gz", ".tar.bz2", ".tar.xz")
        for (sfx in compoundSuffixes) {
            if (lower.endsWith(sfx)) return name.dropLast(sfx.length).ifEmpty { "${name}_extracted" }
        }
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) else "${name}_extracted"
    }

    fun mime(file: File): String {
        if (file.isDirectory) return "resource/folder"
        val e = ext(file)
        if (e == "apk") return "application/vnd.android.package-archive"
        if (e in setOf("apks", "xapk", "apkm")) return "application/octet-stream"
        if (e == "zip") return "application/zip"
        if (e == "7z") return "application/x-7z-compressed"
        if (e == "rar") return "application/vnd.rar"
        if (e == "tar") return "application/x-tar"
        if (e == "gz" || e == "tgz") return "application/gzip"
        if (e == "bz2" || e == "tbz2") return "application/x-bzip2"
        if (e == "xz" || e == "txz") return "application/x-xz"
        if (e in codeExts || e in textExts) return "text/plain"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(e) ?: "*/*"
    }

    @DrawableRes
    fun iconFor(file: File): Int {
        if (file.isDirectory) return R.drawable.ic_folder
        return iconForName(file.name)
    }

    @DrawableRes
    fun iconForName(name: String): Int {
        val e = ext(name)
        return when {
            e in imageExts -> R.drawable.ic_image
            e in videoExts -> R.drawable.ic_video
            e in audioExts -> R.drawable.ic_audio
            e == "pdf" -> R.drawable.ic_pdf
            e in archiveExts || isSupportedArchiveName(name) -> R.drawable.ic_zip
            e in apkExts -> R.drawable.ic_apk
            e in codeExts || name.lowercase(Locale.US) in codeFileNames -> R.drawable.ic_code
            e in docExts -> R.drawable.ic_doc
            else -> R.drawable.ic_file
        }
    }

    fun prettyPath(file: File, home: File): String {
        val p = file.absolutePath
        val h = home.absolutePath
        if (h != "/" && p.startsWith("$h/")) return "~/${p.substring(h.length + 1)}"
        return p
    }

    fun defaultHomeDir(): File {
        return Environment.getExternalStorageDirectory() ?: File("/storage/emulated/0")
    }

    fun findExternalDisk(): File? {
        val legacy = File("/storage/4E03-0CF2")
        if (legacy.exists() && legacy.isDirectory) return legacy
        val storage = File("/storage")
        val children = storage.listFiles() ?: return null
        return children.firstOrNull {
            it.isDirectory &&
                it.name != "emulated" &&
                it.name != "self" &&
                it.canRead()
        }
    }

    fun publicDir(type: String): File {
        val base = defaultHomeDir()
        val d = File(base, type)
        if (d.exists()) return d
        if (type == Environment.DIRECTORY_DOWNLOADS) {
            val alt = File(base, "Downloads")
            if (alt.exists()) return alt
        }
        if (type == Environment.DIRECTORY_DOCUMENTS) {
            val alt = File(base, "Doc")
            if (alt.exists()) return alt
        }
        return try {
            @Suppress("DEPRECATION")
            Environment.getExternalStoragePublicDirectory(type) ?: d
        } catch (_: Throwable) {
            d
        }
    }

    fun decodeBitmap(path: String, maxPx: Int): Bitmap? {
        return try {
            val probe = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, probe)
            if (probe.outWidth <= 0 || probe.outHeight <= 0) return null
            var scale = 1
            while (probe.outWidth / scale > maxPx || probe.outHeight / scale > maxPx) {
                scale *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = scale }
            BitmapFactory.decodeFile(path, opts)
        } catch (_: Throwable) {
            null
        }
    }

    fun decodeRotated(path: String, maxPx: Int): Bitmap? {
        val b = decodeBitmap(path, maxPx) ?: return null
        return try {
            val ex = ExifInterface(path)
            val o = ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            val m = Matrix()
            when (o) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    m.postScale(-1f, 1f)
                    m.postRotate(90f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    m.postScale(-1f, 1f)
                    m.postRotate(270f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
                else -> return b
            }
            val r = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
            if (r != b) b.recycle()
            r
        } catch (_: Throwable) {
            b
        }
    }

    fun deleteRec(file: File): Boolean {
        if (file.isDirectory) {
            file.listFiles()?.forEach { deleteRec(it) }
        }
        return file.delete()
    }

    @Throws(IOException::class)
    fun copyRec(src: File, dst: File) {
        val srcCanon = runCatching { src.canonicalPath }.getOrDefault(src.absolutePath)
        val dstCanon = runCatching { dst.canonicalPath }.getOrDefault(dst.absolutePath)
        if (srcCanon == dstCanon) return
        if (src.isDirectory) {
            val srcPrefix = if (srcCanon.endsWith(File.separator)) srcCanon else "$srcCanon${File.separator}"
            if (dstCanon.startsWith(srcPrefix)) {
                throw IOException("Cannot copy folder into itself")
            }
            if (!dst.exists() && !dst.mkdirs()) {
                throw IOException("mkdir ${dst.name}")
            }
            src.listFiles()?.forEach { child ->
                copyRec(child, File(dst, child.name))
            }
        } else {
            val parent = dst.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            BufferedInputStream(FileInputStream(src), 128 * 1024).use { input ->
                BufferedOutputStream(FileOutputStream(dst), 128 * 1024).use { out ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            }
            try {
                dst.setLastModified(src.lastModified())
            } catch (_: Exception) {
            }
        }
    }

    fun uniqueFile(file: File): File {
        if (!file.exists()) return file
        val name = file.name
        val lower = name.lowercase(Locale.US)
        val compoundExt = listOf(".tar.gz", ".tar.bz2", ".tar.xz").firstOrNull { lower.endsWith(it) }
        val base: String
        val ext: String
        if (compoundExt != null && name.length > compoundExt.length) {
            base = name.substring(0, name.length - compoundExt.length)
            ext = name.substring(name.length - compoundExt.length)
        } else {
            val dot = name.lastIndexOf('.')
            base = if (dot > 0) name.substring(0, dot) else name
            ext = if (dot > 0) name.substring(dot) else ""
        }
        val parent = file.parentFile
        for (i in 1 until 100_000) {
            val candidate = File(parent, "$base ($i)$ext")
            if (!candidate.exists()) return candidate
        }
        return file
    }
}
