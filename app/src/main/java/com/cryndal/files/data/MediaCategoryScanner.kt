/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class MediaCategory(val label: String) {
    AUDIO("Audio"),
    VIDEO("Videos"),
    IMAGE("Images"),
    DOC("Documents"),
    RECENT("Recent")
}

data class CategorySnapshot(
    val files: List<File>,
    val meta: Map<String, PrivilegedEntry>
)

object MediaCategoryScanner {

    private val memoryCache = ConcurrentHashMap<MediaCategory, CategorySnapshot>()
    private const val PREFS_NAME = "cryndal_category_cache"

    fun getMemoryCached(category: MediaCategory): CategorySnapshot? = memoryCache[category]

    suspend fun loadCachedSnapshot(context: Context, category: MediaCategory): CategorySnapshot? {
        memoryCache[category]?.let { return it }
        return withContext(Dispatchers.IO) {
            memoryCache[category]?.let { return@withContext it }
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString("cat_${category.name}", null) ?: return@withContext null
            val files = ArrayList<File>()
            val meta = HashMap<String, PrivilegedEntry>()
            for (line in raw.split('\n')) {
                if (line.isBlank()) continue
                val f = File(line)
                if (f.exists() && f.isFile) {
                    files.add(f)
                    meta[f.absolutePath] = PrivilegedEntry(
                        name = f.name,
                        path = f.absolutePath,
                        isDirectory = false,
                        size = f.length(),
                        lastModifiedMs = f.lastModified()
                    )
                }
            }
            if (files.isNotEmpty()) {
                CategorySnapshot(files, meta).also { memoryCache[category] = it }
            } else {
                null
            }
        }
    }

    private fun saveCache(context: Context, category: MediaCategory, snapshot: CategorySnapshot) {
        memoryCache[category] = snapshot
        val limitFiles = snapshot.files.take(500)
        val raw = limitFiles.joinToString("\n") { it.absolutePath }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("cat_${category.name}", raw)
            .apply()
    }

    suspend fun scanCategorySnapshot(context: Context, category: MediaCategory): CategorySnapshot =
        withContext(Dispatchers.IO) {
            val result = LinkedHashSet<File>()

            try {
                when (category) {
                    MediaCategory.IMAGE -> queryMediaStoreImages(context, result)
                    MediaCategory.VIDEO -> queryMediaStoreVideos(context, result)
                    MediaCategory.AUDIO -> queryMediaStoreAudio(context, result)
                    MediaCategory.DOC -> queryMediaStoreDocs(context, result)
                    MediaCategory.RECENT -> queryMediaStoreRecent(context, result)
                }
            } catch (_: Throwable) {
            }

            // Also do a fast scan of standard user folders across internal storage and external SD cards
            try {
                supplementFileSystemScan(category, result)
            } catch (_: Throwable) {
            }

            val existingFiles = result.filter { it.exists() && it.isFile }
            val sortedList = when (category) {
                MediaCategory.RECENT -> existingFiles.sortedByDescending { it.lastModified() }.take(200)
                else -> existingFiles.sortedWith { a, b ->
                    a.name.compareTo(b.name, ignoreCase = true)
                }
            }

            val meta = HashMap<String, PrivilegedEntry>(sortedList.size)
            for (f in sortedList) {
                meta[f.absolutePath] = PrivilegedEntry(
                    name = f.name,
                    path = f.absolutePath,
                    isDirectory = false,
                    size = f.length(),
                    lastModifiedMs = f.lastModified()
                )
            }
            CategorySnapshot(sortedList, meta).also { saveCache(context, category, it) }
        }

    suspend fun scanCategory(context: Context, category: MediaCategory): List<File> =
        scanCategorySnapshot(context, category).files

    @Suppress("DEPRECATION")
    private fun queryMediaStoreImages(context: Context, out: MutableSet<File>) {
        val uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(MediaStore.Images.Media.DATA, MediaStore.Images.Media.DATE_MODIFIED)
        val sort = "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
        context.contentResolver.query(uri, proj, null, null, sort)?.use { c ->
            val dataIdx = c.getColumnIndex(MediaStore.Images.Media.DATA)
            while (c.moveToNext()) {
                if (dataIdx >= 0) {
                    val path = c.getString(dataIdx)
                    if (!path.isNullOrBlank()) {
                        val f = File(path)
                        if (f.exists() && f.isFile) out.add(f)
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun queryMediaStoreVideos(context: Context, out: MutableSet<File>) {
        val uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(MediaStore.Video.Media.DATA, MediaStore.Video.Media.DATE_MODIFIED)
        val sort = "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
        context.contentResolver.query(uri, proj, null, null, sort)?.use { c ->
            val dataIdx = c.getColumnIndex(MediaStore.Video.Media.DATA)
            while (c.moveToNext()) {
                if (dataIdx >= 0) {
                    val path = c.getString(dataIdx)
                    if (!path.isNullOrBlank()) {
                        val f = File(path)
                        if (f.exists() && f.isFile) out.add(f)
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun queryMediaStoreAudio(context: Context, out: MutableSet<File>) {
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.DATE_MODIFIED)
        val sort = "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"
        context.contentResolver.query(uri, proj, null, null, sort)?.use { c ->
            val dataIdx = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            while (c.moveToNext()) {
                if (dataIdx >= 0) {
                    val path = c.getString(dataIdx)
                    if (!path.isNullOrBlank()) {
                        val f = File(path)
                        if (f.exists() && f.isFile) out.add(f)
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun queryMediaStoreDocs(context: Context, out: MutableSet<File>) {
        val uri = MediaStore.Files.getContentUri("external")
        val proj = arrayOf(MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.DATE_MODIFIED)
        val sort = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

        val docExtensions = listOf(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "txt", "epub", "rtf", "odt", "csv", "md", "json", "xml"
        )
        val selection = docExtensions.joinToString(" OR ") {
            "${MediaStore.Files.FileColumns.DATA} LIKE '%.${it}'"
        }

        context.contentResolver.query(uri, proj, selection, null, sort)?.use { c ->
            val dataIdx = c.getColumnIndex(MediaStore.Files.FileColumns.DATA)
            while (c.moveToNext()) {
                if (dataIdx >= 0) {
                    val path = c.getString(dataIdx)
                    if (!path.isNullOrBlank()) {
                        val f = File(path)
                        if (f.exists() && f.isFile) out.add(f)
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun queryMediaStoreRecent(context: Context, out: MutableSet<File>) {
        val uri = MediaStore.Files.getContentUri("external")
        val proj = arrayOf(MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.DATE_MODIFIED)
        val sort = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        context.contentResolver.query(uri, proj, null, null, sort)?.use { c ->
            val dataIdx = c.getColumnIndex(MediaStore.Files.FileColumns.DATA)
            var count = 0
            while (c.moveToNext() && count < 150) {
                if (dataIdx >= 0) {
                    val path = c.getString(dataIdx)
                    if (!path.isNullOrBlank()) {
                        val f = File(path)
                        if (f.exists() && f.isFile) {
                            out.add(f)
                            count++
                        }
                    }
                }
            }
        }
    }

    private fun supplementFileSystemScan(category: MediaCategory, out: MutableSet<File>) {
        val storageRoots = ArrayList<File>()
        val defaultHome = FileUtils.defaultHomeDir()
        if (defaultHome.exists()) storageRoots.add(defaultHome)
        val extDisk = FileUtils.findExternalDisk()
        if (extDisk != null && extDisk.exists()) storageRoots.add(extDisk)

        for (root in storageRoots) {
            val scanDirs = when (category) {
                MediaCategory.IMAGE -> listOf(
                    File(root, "DCIM"), File(root, "Pictures"), File(root, "Download")
                )
                MediaCategory.VIDEO -> listOf(
                    File(root, "DCIM"), File(root, "Movies"), File(root, "Download"), File(root, "Pictures")
                )
                MediaCategory.AUDIO -> listOf(
                    File(root, "Music"), File(root, "Download"), File(root, "Podcasts"), File(root, "Audiobooks"), File(root, "Recordings")
                )
                MediaCategory.DOC -> listOf(
                    File(root, "Documents"), File(root, "Download"), File(root, "Books")
                )
                MediaCategory.RECENT -> listOf(
                    File(root, "Download"), File(root, "Documents"), File(root, "Pictures"), File(root, "DCIM")
                )
            }

            for (d in scanDirs) {
                if (!d.exists() || !d.canRead()) continue
                scanDirRecursive(d, category, out, depth = 0, maxDepth = 3)
            }
        }
    }

    private fun scanDirRecursive(dir: File, category: MediaCategory, out: MutableSet<File>, depth: Int, maxDepth: Int) {
        if (depth > maxDepth) return
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (f.isDirectory) {
                val name = f.name
                if (!name.startsWith(".") && !name.equals("Android", ignoreCase = true)) {
                    scanDirRecursive(f, category, out, depth + 1, maxDepth)
                }
            } else if (f.isFile && f.canRead()) {
                if (matchesCategory(f, category)) {
                    out.add(f)
                }
            }
        }
    }

    private fun matchesCategory(file: File, category: MediaCategory): Boolean {
        val ext = FileUtils.ext(file.name).lowercase(Locale.US)
        return when (category) {
            MediaCategory.IMAGE -> FileUtils.isImage(file)
            MediaCategory.VIDEO -> ext in listOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "flv", "wmv", "m4v")
            MediaCategory.AUDIO -> ext in listOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma", "mid", "amr")
            MediaCategory.DOC -> ext in listOf(
                "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
                "txt", "epub", "rtf", "odt", "csv", "md", "json", "xml"
            )
            MediaCategory.RECENT -> {
                val sevenDaysAgo = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
                file.lastModified() > sevenDaysAgo
            }
        }
    }
}
