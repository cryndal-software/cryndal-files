/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import java.io.File

data class InstalledAppEntry(
    val packageName: String,
    val label: String,
    val versionName: String,
    val baseApkPath: String,
    val splitApkPaths: List<String>,
    val totalSizeBytes: Long,
    val isSystemApp: Boolean
) {
    fun toShareItem(): ShareQueuedItem {
        val safeName = label
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .trim('_')
            .ifEmpty { packageName }
        val safeVer = versionName.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").ifEmpty { "1.0" }
        val ext = if (splitApkPaths.isEmpty()) "apk" else "apks"
        return ShareQueuedItem(
            id = "app:$packageName",
            displayName = label,
            sendFileName = "${safeName}_v$safeVer.$ext",
            path = baseApkPath,
            sizeBytes = totalSizeBytes,
            kind = ShareItemKind.APP,
            packageName = packageName,
            versionName = versionName,
            splitPaths = splitApkPaths
        )
    }
}

object InstalledAppsHelper {

    private val iconCache = object : LruCache<String, Bitmap>(160) {}
    @Volatile private var cachedUserApps: List<InstalledAppEntry>? = null
    @Volatile private var cachedAllApps: List<InstalledAppEntry>? = null

    fun getCachedApps(includeSystem: Boolean): List<InstalledAppEntry>? =
        if (includeSystem) cachedAllApps else cachedUserApps

    fun getCachedIcon(packageName: String): Bitmap? = iconCache.get(packageName)

    fun invalidateAppsCache() {
        cachedUserApps = null
        cachedAllApps = null
    }

    fun listInstalledApps(context: Context, includeSystem: Boolean = false): List<InstalledAppEntry> {
        val pm = context.packageManager
        val byPkg = LinkedHashMap<String, ApplicationInfo>()

        // 1) Query launcher activities (Play-compliant via <queries> in AndroidManifest.xml)
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }
        } catch (_: Throwable) {
            emptyList()
        }
        for (ri in resolved) {
            val ai = ri.activityInfo?.applicationInfo ?: continue
            byPkg.putIfAbsent(ai.packageName, ai)
        }

        // 2) Also check getInstalledApplications for any additionally visible packages
        val extraApps = try {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
        } catch (_: Throwable) {
            emptyList()
        }
        for (ai in extraApps) {
            byPkg.putIfAbsent(ai.packageName, ai)
        }

        val out = ArrayList<InstalledAppEntry>(byPkg.size)
        for (ai in byPkg.values) {
            val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isUpdatedSystem = (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            if (!includeSystem && isSystem && !isUpdatedSystem) continue

            val basePath = ai.publicSourceDir ?: ai.sourceDir ?: continue
            val baseFile = File(basePath)
            if (!baseFile.exists() || !baseFile.canRead()) continue

            val splits = (ai.splitPublicSourceDirs ?: ai.splitSourceDirs)
                ?.filter { p -> val f = File(p); f.exists() && f.canRead() }
                ?: emptyList()
            val totalSize = baseFile.length() + splits.sumOf { File(it).length() }

            val label = try {
                pm.getApplicationLabel(ai)?.toString()?.trim()?.ifEmpty { ai.packageName } ?: ai.packageName
            } catch (_: Throwable) {
                ai.packageName
            }

            val verName = try {
                val pi = if (Build.VERSION.SDK_INT >= 33) {
                    pm.getPackageInfo(ai.packageName, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(ai.packageName, 0)
                }
                pi.versionName ?: "1.0"
            } catch (_: Throwable) {
                "1.0"
            }

            out.add(
                InstalledAppEntry(
                    packageName = ai.packageName,
                    label = label,
                    versionName = verName,
                    baseApkPath = basePath,
                    splitApkPaths = splits,
                    totalSizeBytes = totalSize,
                    isSystemApp = isSystem
                )
            )
        }
        val sorted = out.sortedBy { it.label.lowercase() }
        if (includeSystem) cachedAllApps = sorted else cachedUserApps = sorted
        return sorted
    }

    fun getAppIcon(context: Context, packageName: String): Bitmap? {
        iconCache.get(packageName)?.let { return it }
        return try {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val bmp = drawableToBitmap(drawable)
            iconCache.put(packageName, bmp)
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bmp
    }
}
