/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import com.cryndal.files.share.InstalledAppsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/** Loads and caches image, video, APK, and Android/data app-folder thumbnails in memory. */
object ImageThumbnailCache {
    private val maxBytes: Int = (Runtime.getRuntime().maxMemory() / 8).toInt().coerceAtLeast(4 * 1024 * 1024)

    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val failedKeys: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val heavyDecodePermits = Semaphore(3)

    fun get(path: String): Bitmap? = cache.get("img:$path")

    fun getVideo(path: String): Bitmap? = cache.get("vid:$path")

    fun getApk(path: String): Bitmap? = cache.get("apk:$path")

    fun getCachedFolderAppIcon(packageName: String): Bitmap? =
        InstalledAppsHelper.getCachedIcon(packageName)

    suspend fun load(path: String, reqSizePx: Int = 160): Bitmap? {
        val key = "img:$path"
        cache.get(key)?.let { return it }
        if (key in failedKeys) return null
        return withContext(Dispatchers.IO) {
            cache.get(key)?.let { return@withContext it }
            if (key in failedKeys) return@withContext null
            val bmp = heavyDecodePermits.withPermit {
                FileUtils.decodeRotated(path, reqSizePx * 2)
            }
            if (bmp != null) {
                cache.put(key, bmp)
            } else {
                failedKeys.add(key)
            }
            bmp
        }
    }

    suspend fun loadVideo(path: String, reqSizePx: Int = 160): Bitmap? {
        val key = "vid:$path"
        cache.get(key)?.let { return it }
        if (key in failedKeys) return null
        return withContext(Dispatchers.IO) {
            cache.get(key)?.let { return@withContext it }
            if (key in failedKeys) return@withContext null
            val targetPx = (reqSizePx * 2).coerceIn(128, 360)
            val bmp = heavyDecodePermits.withPermit {
                extractVideoFrame(path, targetPx)
            }
            if (bmp != null) {
                cache.put(key, bmp)
            } else {
                failedKeys.add(key)
            }
            bmp
        }
    }

    suspend fun loadApkIcon(context: Context, file: File): Bitmap? {
        val path = file.absolutePath
        val key = "apk:$path"
        cache.get(key)?.let { return it }
        if (key in failedKeys) return null
        val appCtx = context.applicationContext
        return withContext(Dispatchers.IO) {
            cache.get(key)?.let { return@withContext it }
            if (key in failedKeys) return@withContext null
            val bmp = heavyDecodePermits.withPermit {
                runCatching { DeviceApkScanner.loadQuickMeta(appCtx, file).icon }.getOrNull()
            }
            if (bmp != null) {
                cache.put(key, bmp)
            } else {
                failedKeys.add(key)
            }
            bmp
        }
    }

    suspend fun loadFolderAppIcon(context: Context, packageName: String): Bitmap? {
        InstalledAppsHelper.getCachedIcon(packageName)?.let { return it }
        val key = "pkg:$packageName"
        if (key in failedKeys) return null
        val appCtx = context.applicationContext
        return withContext(Dispatchers.IO) {
            InstalledAppsHelper.getCachedIcon(packageName)?.let { return@withContext it }
            if (key in failedKeys) return@withContext null
            val bmp = InstalledAppsHelper.getAppIcon(appCtx, packageName)
            if (bmp == null) {
                failedKeys.add(key)
            }
            bmp
        }
    }

    fun extractAndroidPackageName(path: String): String? {
        val norm = path.replace('\\', '/').trimEnd('/')
        val prefixes = arrayOf("/Android/data/", "/Android/obb/", "/Android/media/", "/data/data/")
        for (prefix in prefixes) {
            val idx = norm.indexOf(prefix, ignoreCase = true)
            if (idx >= 0) {
                val rest = norm.substring(idx + prefix.length)
                if (rest.isNotEmpty() && !rest.contains('/') && rest.contains('.')) {
                    return rest
                }
            }
        }
        val userIdx = norm.indexOf("/data/user/", ignoreCase = true)
        if (userIdx >= 0) {
            val rest = norm.substring(userIdx + "/data/user/".length)
            val slash = rest.indexOf('/')
            if (slash > 0) {
                val userId = rest.substring(0, slash)
                val pkg = rest.substring(slash + 1)
                if (userId.all { it.isDigit() } && pkg.isNotEmpty() && !pkg.contains('/') && pkg.contains('.')) {
                    return pkg
                }
            }
        }
        return null
    }

    fun clearFailedForPath(path: String) {
        failedKeys.remove("img:$path")
        failedKeys.remove("vid:$path")
        failedKeys.remove("apk:$path")
    }

    private fun extractVideoFrame(path: String, maxPx: Int): Bitmap? {
        val f = File(path)
        if (!f.exists() || !f.canRead() || f.length() == 0L) return null
        val mmr = MediaMetadataRetriever()
        val fromRetriever = try {
            mmr.setDataSource(path)
            if (Build.VERSION.SDK_INT >= 27) {
                mmr.getScaledFrameAtTime(
                    1_000_000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    maxPx,
                    maxPx
                ) ?: mmr.getScaledFrameAtTime(
                    0L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    maxPx,
                    maxPx
                )
            } else {
                val raw = mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: mmr.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                raw?.let { scaleDown(it, maxPx) }
            }
        } catch (_: Throwable) {
            null
        } finally {
            try {
                mmr.release()
            } catch (_: Throwable) {
            }
        }
        if (fromRetriever != null) return fromRetriever

        return try {
            @Suppress("DEPRECATION")
            val raw = ThumbnailUtils.createVideoThumbnail(path, MediaStore.Video.Thumbnails.MINI_KIND)
            raw?.let { scaleDown(it, maxPx) }
        } catch (_: Throwable) {
            null
        }
    }

    private fun scaleDown(src: Bitmap, maxPx: Int): Bitmap {
        val w = src.width
        val h = src.height
        val longest = maxOf(w, h)
        if (longest <= maxPx || longest <= 0) return src
        val ratio = maxPx.toFloat() / longest.toFloat()
        val nw = (w * ratio).toInt().coerceAtLeast(1)
        val nh = (h * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, nw, nh, true)
        if (scaled != src) src.recycle()
        return scaled
    }
}
