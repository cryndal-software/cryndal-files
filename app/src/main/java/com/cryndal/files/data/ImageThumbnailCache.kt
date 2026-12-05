/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Loads image thumbnails asynchronously and caches them in memory. */
object ImageThumbnailCache {
    private val maxBytes: Int = (Runtime.getRuntime().maxMemory() / 8).toInt().coerceAtLeast(2 * 1024 * 1024)

    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun get(path: String): Bitmap? = cache.get(path)

    suspend fun load(path: String, reqSizePx: Int = 160): Bitmap? {
        cache.get(path)?.let { return it }
        return withContext(Dispatchers.IO) {
            cache.get(path)?.let { return@withContext it }
            val bmp = FileUtils.decodeRotated(path, reqSizePx * 2)
            if (bmp != null) {
                cache.put(path, bmp)
            }
            bmp
        }
    }
}
