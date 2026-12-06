/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
*/
package com.cryndal.files.data

import com.cryndal.files.shizuku.ShizukuManager
import java.io.File

/**
 * Unified filesystem facade that transparently routes restricted directories
 * (Android/data, Android/obb, and / root/system partitions) through Shizuku or Root
 * whenever direct java.io.File access is blocked by Android SELinux or scoped storage.
 */
object PrivilegedFs {

    fun isAndroidDataOrObb(path: String): Boolean {
        val norm = path.trimEnd('/')
        return norm.contains("/Android/data") || norm.contains("/Android/obb")
    }

    fun isAndroidRootDir(path: String): Boolean {
        val norm = path.trimEnd('/')
        return norm.endsWith("/Android")
    }

    fun needsPrivilegedListing(dir: File): Boolean {
        val p = dir.absolutePath
        if (RootHelper.isSystemPath(p)) return true
        if (isAndroidDataOrObb(p)) {
            val direct = try {
                dir.listFiles()
            } catch (_: Throwable) {
                null
            }
            if (direct == null) return true
            // Android 11+ returns empty or only own package on /Android/data unless privileged
            val norm = p.trimEnd('/')
            if ((norm.endsWith("/Android/data") || norm.endsWith("/Android/obb")) && direct.size <= 1) {
                return true
            }
        }
        return false
    }

    fun listEntries(dir: File, showHidden: Boolean): List<PrivilegedEntry>? {
        val p = dir.absolutePath
        val useShizuku = isAndroidDataOrObb(p) && ShizukuManager.isReady()
        val privList: List<PrivilegedEntry>? = when {
            useShizuku -> ShizukuManager.listEntries(p)
            RootHelper.isRootActive() && needsPrivilegedListing(dir) -> RootHelper.listEntriesAsRoot(p)
            else -> null
        }

        if (privList != null) {
            return privList.filter { showHidden || !it.name.startsWith(".") }
        }

        val normal = try {
            dir.listFiles()
        } catch (_: Throwable) {
            null
        } ?: return null

        return normal
            .filter { showHidden || !it.name.startsWith(".") }
            .map { f ->
                PrivilegedEntry(
                    name = f.name,
                    path = f.absolutePath,
                    isDirectory = f.isDirectory,
                    size = if (f.isDirectory) 0L else f.length(),
                    lastModifiedMs = f.lastModified(),
                    permissions = buildString {
                        append(if (f.canRead()) 'r' else '-')
                        append(if (f.canWrite()) 'w' else '-')
                    }
                )
            }
    }

    fun materializeForRead(path: String, cacheDir: File): File {
        val f = File(path)
        if (f.exists() && f.canRead() && !isAndroidDataOrObb(path) && !RootHelper.isSystemPath(path)) {
            return f
        }
        // Check direct readability first unless it fails
        if (f.exists() && f.canRead() && !isAndroidDataOrObb(path)) {
            return f
        }
        val safeName = "priv_" + f.name.replace('/', '_')
        val cached = File(cacheDir, safeName)
        if (isAndroidDataOrObb(path) && ShizukuManager.isReady()) {
            if (ShizukuManager.copyToLocalFile(path, cached)) return cached
        }
        if (RootHelper.isRootActive()) {
            if (RootHelper.copyToLocalFile(path, cached)) return cached
        }
        return f
    }

    fun writeBackFromFile(localSrc: File, targetPath: String): Boolean {
        val f = File(targetPath)
        if (f.exists() && f.canWrite() && !RootHelper.isSystemPath(targetPath)) {
            return try {
                FileUtils.copyRec(localSrc, f)
                true
            } catch (_: Throwable) {
                false
            }
        }
        if (isAndroidDataOrObb(targetPath) && ShizukuManager.isReady()) {
            if (ShizukuManager.copyFromLocalFile(localSrc, targetPath)) return true
        }
        if (RootHelper.isRootActive()) {
            if (RootHelper.copyFromLocalFile(localSrc, targetPath)) return true
        }
        return try {
            FileUtils.copyRec(localSrc, f)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun mkdirs(dirPath: String): Boolean {
        val f = File(dirPath)
        if (!RootHelper.isSystemPath(dirPath) && !isAndroidDataOrObb(dirPath) && f.mkdirs()) return true
        if (isAndroidDataOrObb(dirPath) && ShizukuManager.isReady() && ShizukuManager.mkdirs(dirPath)) return true
        if (RootHelper.isRootActive() && RootHelper.mkdirAsRoot(dirPath)) return true
        return f.mkdirs()
    }

    fun createNewFile(filePath: String): Boolean {
        val f = File(filePath)
        if (!RootHelper.isSystemPath(filePath) && !isAndroidDataOrObb(filePath)) {
            try {
                if (f.createNewFile()) return true
            } catch (_: Throwable) {
            }
        }
        if (isAndroidDataOrObb(filePath) && ShizukuManager.isReady() && ShizukuManager.createNewFile(filePath)) return true
        if (RootHelper.isRootActive() && RootHelper.createFileAsRoot(filePath)) return true
        return try {
            f.createNewFile()
        } catch (_: Throwable) {
            false
        }
    }

    fun deletePath(path: String): Boolean {
        val f = File(path)
        if (!RootHelper.isSystemPath(path) && !isAndroidDataOrObb(path) && FileUtils.deleteRec(f)) return true
        if (isAndroidDataOrObb(path) && ShizukuManager.isReady() && ShizukuManager.deletePath(path)) return true
        if (RootHelper.isRootActive() && RootHelper.deleteAsRoot(path)) return true
        return FileUtils.deleteRec(f)
    }

    fun renamePath(oldPath: String, newPath: String): Boolean {
        val f = File(oldPath)
        val dst = File(newPath)
        if (!RootHelper.isSystemPath(oldPath) && !isAndroidDataOrObb(oldPath) && f.renameTo(dst)) return true
        if (isAndroidDataOrObb(oldPath) && ShizukuManager.isReady() && ShizukuManager.renamePath(oldPath, newPath)) return true
        if (RootHelper.isRootActive() && RootHelper.renameAsRoot(oldPath, newPath)) return true
        return f.renameTo(dst)
    }
}
