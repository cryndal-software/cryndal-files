/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipFile

data class DeviceApkEntry(
    val file: File,
    val name: String,
    val extension: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val parentDisplayPath: String,
    val isBundleArchive: Boolean,
    val isSplitPart: Boolean
)

data class ApkQuickMeta(
    val appLabel: String,
    val packageName: String,
    val versionText: String,
    val icon: Bitmap?,
    val splitCount: Int,
    val isInstalled: Boolean,
    val installedVersion: String?
)

object DeviceApkScanner {

    private val metaCache = object : LruCache<String, ApkQuickMeta>(120) {}

    @Volatile
    private var cachedEntries: List<DeviceApkEntry>? = null

    fun getCachedEntries(): List<DeviceApkEntry>? = cachedEntries?.filter { it.file.exists() }

    fun invalidate() {
        cachedEntries = null
    }

    suspend fun scanAllApks(context: Context, forceRefresh: Boolean = false): List<DeviceApkEntry> =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                cachedEntries?.let { existing ->
                    val valid = existing.filter { it.file.exists() }
                    if (valid.isNotEmpty()) return@withContext valid
                }
            }

            val found = LinkedHashMap<String, File>()

            // 1) MediaStore query across entire external storage (picks up .apk, .apks, .xapk, .apkm)
            try {
                queryMediaStoreApks(context, found)
            } catch (_: Throwable) {
            }

            // 2) Direct storage tree scan across internal storage and external SD card
            try {
                scanStorageRoots(found)
            } catch (_: Throwable) {
            }

            val homePath = FileUtils.defaultHomeDir().absolutePath
            val entries = found.values
                .asSequence()
                .filter { it.exists() && it.isFile && it.length() > 0L }
                .map { f ->
                    val ext = FileUtils.ext(f.name)
                    val parentRaw = f.parentFile?.absolutePath.orEmpty()
                    val parentPretty = if (homePath != "/" && parentRaw.startsWith(homePath)) {
                        "~${parentRaw.removePrefix(homePath)}".ifEmpty { "~" }
                    } else {
                        parentRaw
                    }
                    DeviceApkEntry(
                        file = f,
                        name = f.name,
                        extension = ext.uppercase(Locale.US),
                        sizeBytes = f.length(),
                        lastModifiedMs = f.lastModified(),
                        parentDisplayPath = parentPretty.ifBlank { "/" },
                        isBundleArchive = ext in setOf("apks", "xapk", "apkm"),
                        isSplitPart = ext == "apk" && ApkSplitSelector.isSplitFileName(f.name)
                    )
                }
                .sortedByDescending { it.lastModifiedMs }
                .toList()

            cachedEntries = entries
            entries
        }

    @Suppress("DEPRECATION")
    private fun queryMediaStoreApks(context: Context, out: MutableMap<String, File>) {
        val uri = MediaStore.Files.getContentUri("external")
        val proj = arrayOf(MediaStore.Files.FileColumns.DATA)
        val selection = listOf("apk", "apks", "xapk", "apkm").joinToString(" OR ") {
            "${MediaStore.Files.FileColumns.DATA} LIKE '%.$it'"
        }
        val sort = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        context.contentResolver.query(uri, proj, selection, null, sort)?.use { cursor ->
            val idx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
            while (cursor.moveToNext()) {
                if (idx < 0) continue
                val path = cursor.getString(idx) ?: continue
                val f = File(path)
                if (f.exists() && f.isFile) {
                    out.putIfAbsent(f.absolutePath, f)
                }
            }
        }
    }

    private fun scanStorageRoots(out: MutableMap<String, File>) {
        val roots = ArrayList<File>()
        val home = FileUtils.defaultHomeDir()
        if (home.exists() && home.canRead()) roots.add(home)
        val extDisk = FileUtils.findExternalDisk()
        if (extDisk != null && extDisk.exists() && extDisk.canRead()) roots.add(extDisk)

        for (root in roots) {
            walkApkDir(root, out, depth = 0, maxDepth = 5, isRootLevel = true)
        }
    }

    private fun walkApkDir(
        dir: File,
        out: MutableMap<String, File>,
        depth: Int,
        maxDepth: Int,
        isRootLevel: Boolean = false
    ) {
        if (depth > maxDepth) return
        val children = dir.listFiles() ?: return
        for (f in children) {
            val name = f.name
            if (f.isDirectory) {
                if (name.startsWith(".")) continue
                val lower = name.lowercase(Locale.US)
                if (isRootLevel && lower == "android") {
                    // Only inspect Android/media if present, skip Android/data and Android/obb
                    val androidMedia = File(f, "media")
                    if (androidMedia.exists() && androidMedia.canRead()) {
                        walkApkDir(androidMedia, out, depth + 1, maxDepth)
                    }
                    continue
                }
                if (lower == "node_modules" || lower == ".thumbnails" || lower == "cache") continue
                walkApkDir(f, out, depth + 1, maxDepth)
            } else if (f.isFile && f.canRead()) {
                if (FileUtils.isApkName(name)) {
                    out.putIfAbsent(f.absolutePath, f)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun loadQuickMeta(context: Context, file: File): ApkQuickMeta {
        val cacheKey = "${file.absolutePath}|${file.lastModified()}|${file.length()}"
        metaCache.get(cacheKey)?.let { return it }

        val pm = context.packageManager
        val ext = FileUtils.ext(file.name)

        val meta = if (ext in setOf("apks", "xapk", "apkm")) {
            readBundleMeta(context, pm, file)
        } else {
            val siblingSplitCount = countSiblingSplitsIfBase(file)
            readSingleApkMeta(pm, file, splitCount = siblingSplitCount)
        }

        metaCache.put(cacheKey, meta)
        return meta
    }

    private fun countSiblingSplitsIfBase(file: File): Int {
        if (!file.name.equals("base.apk", ignoreCase = true)) return 0
        val siblings = file.parentFile?.listFiles() ?: return 0
        val apks = siblings.count { it.isFile && it.name.lowercase(Locale.US).endsWith(".apk") }
        return if (apks > 1) apks else 0
    }

    @Suppress("DEPRECATION")
    private fun readSingleApkMeta(pm: PackageManager, apkFile: File, splitCount: Int): ApkQuickMeta {
        return try {
            val info = if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_META_DATA.toLong())
                )
            } else {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_META_DATA)
            }
            if (info == null) {
                ApkQuickMeta(
                    appLabel = apkFile.nameWithoutExtension,
                    packageName = "Android Package",
                    versionText = FileUtils.formatSize(apkFile.length()),
                    icon = null,
                    splitCount = splitCount,
                    isInstalled = false,
                    installedVersion = null
                )
            } else {
                val ai = info.applicationInfo
                var label = apkFile.nameWithoutExtension
                var icon: Bitmap? = null
                if (ai != null) {
                    ai.sourceDir = apkFile.absolutePath
                    ai.publicSourceDir = apkFile.absolutePath
                    label = try {
                        ai.loadLabel(pm)?.toString()?.trim()?.ifEmpty { apkFile.nameWithoutExtension }
                            ?: apkFile.nameWithoutExtension
                    } catch (_: Throwable) {
                        apkFile.nameWithoutExtension
                    }
                    icon = try {
                        ai.loadIcon(pm)?.let { drawableToBitmap(it) }
                    } catch (_: Throwable) {
                        null
                    }
                }
                val pkg = info.packageName ?: "unknown"
                val installedVer = try {
                    val existing = pm.getPackageInfo(pkg, 0)
                    existing.versionName ?: PackageInfoCompat.getLongVersionCode(existing).toString()
                } catch (_: Throwable) {
                    null
                }
                val verCode = PackageInfoCompat.getLongVersionCode(info)
                val verStr = "v${info.versionName ?: "?"} ($verCode)"
                ApkQuickMeta(
                    appLabel = label,
                    packageName = pkg,
                    versionText = verStr,
                    icon = icon,
                    splitCount = splitCount,
                    isInstalled = installedVer != null,
                    installedVersion = installedVer
                )
            }
        } catch (_: Throwable) {
            ApkQuickMeta(
                appLabel = apkFile.nameWithoutExtension,
                packageName = "Android Package",
                versionText = FileUtils.formatSize(apkFile.length()),
                icon = null,
                splitCount = splitCount,
                isInstalled = false,
                installedVersion = null
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun readBundleMeta(context: Context, pm: PackageManager, bundleFile: File): ApkQuickMeta {
        var splitCount = 0
        var manifestLabel: String? = null
        var manifestPkg: String? = null
        var manifestVer: String? = null
        val tempBase = File(context.cacheDir, "apk_meta_probe_${System.nanoTime()}.apk")

        try {
            ZipFile(bundleFile).use { zf ->
                val apkEntries = ArrayList<java.util.zip.ZipEntry>()
                var manifestEntry: java.util.zip.ZipEntry? = null
                val en = zf.entries()
                while (en.hasMoreElements()) {
                    val e = en.nextElement()
                    if (e.isDirectory) continue
                    val lower = e.name.lowercase(Locale.US)
                    if (lower.endsWith(".apk")) apkEntries.add(e)
                    else if (lower == "manifest.json") manifestEntry = e
                }
                splitCount = apkEntries.size

                if (manifestEntry != null) {
                    try {
                        val txt = zf.getInputStream(manifestEntry).bufferedReader().use { it.readText() }
                        val obj = JSONObject(txt)
                        manifestLabel = obj.optString("name").takeIf { it.isNotBlank() }
                        manifestPkg = obj.optString("package_name").takeIf { it.isNotBlank() }
                        manifestVer = obj.optString("version_name").takeIf { it.isNotBlank() }
                    } catch (_: Throwable) {
                    }
                }

                // Prefer base.apk / base-master.apk, otherwise smallest non-config apk
                val baseEntry = apkEntries.firstOrNull { ApkSplitSelector.isBaseApkEntry(it.name) }
                    ?: apkEntries.firstOrNull { !ApkSplitSelector.isSplitFileName(it.name) }
                    ?: apkEntries.firstOrNull()

                if (baseEntry != null) {
                    zf.getInputStream(baseEntry).use { input ->
                        FileOutputStream(tempBase).use { out ->
                            input.copyTo(out)
                        }
                    }
                    val parsed = readSingleApkMeta(pm, tempBase, splitCount = splitCount)
                    val resolvedLabel = manifestLabel
                        ?: parsed.appLabel.takeIf { it != tempBase.nameWithoutExtension }
                        ?: bundleFile.nameWithoutExtension
                    return parsed.copy(
                        appLabel = resolvedLabel,
                        packageName = if (parsed.packageName != "Android Package") parsed.packageName else (manifestPkg ?: "Split Bundle"),
                        splitCount = splitCount
                    )
                }
            }
        } catch (_: Throwable) {
        } finally {
            try { tempBase.delete() } catch (_: Throwable) {}
        }

        val installedVer = if (!manifestPkg.isNullOrBlank()) {
            try {
                pm.getPackageInfo(manifestPkg!!, 0).versionName ?: "installed"
            } catch (_: Throwable) {
                null
            }
        } else null

        return ApkQuickMeta(
            appLabel = manifestLabel ?: bundleFile.nameWithoutExtension,
            packageName = manifestPkg ?: "${FileUtils.ext(bundleFile.name).uppercase(Locale.US)} Bundle",
            versionText = manifestVer?.let { "v$it" } ?: "$splitCount splits",
            icon = null,
            splitCount = splitCount,
            isInstalled = installedVer != null,
            installedVersion = installedVer
        )
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val w = drawable.intrinsicWidth.coerceIn(64, 128)
        val h = drawable.intrinsicHeight.coerceIn(64, 128)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bmp
    }
}
