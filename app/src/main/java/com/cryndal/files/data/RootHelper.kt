/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Locale

data class PrivilegedEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val permissions: String = "",
    val symlinkTarget: String? = null,
    val fromRoot: Boolean = false,
    val fromShizuku: Boolean = false
)

data class MountInfo(
    val mountPoint: String,
    val fsType: String,
    val device: String,
    val isReadOnly: Boolean,
    val isSystemPartition: Boolean
)

/**
 * Root Manager & privileged root filesystem helper.
 * Supports su detection, Magisk/KernelSU variant detection, R/O vs R/W partition status,
 * remounting, and root file browsing/editing/copying/deletion.
 */
object RootHelper {

    private const val PREF_NAME = "cryndal_files"
    private const val KEY_ROOT_ENABLED = "root_manager_enabled"

    @Volatile
    private var cachedSuAvailable: Boolean? = null

    @Volatile
    private var rootEnabledPref: Boolean = true

    fun init(ctx: Context) {
        rootEnabledPref = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ROOT_ENABLED, true)
    }

    fun isRootEnabled(): Boolean = rootEnabledPref

    fun setRootEnabled(ctx: Context, enabled: Boolean) {
        rootEnabledPref = enabled
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ROOT_ENABLED, enabled).apply()
        if (enabled && cachedSuAvailable != true) {
            cachedSuAvailable = null
        }
    }

    @Synchronized
    fun available(forceRefresh: Boolean = false): Boolean {
        if (!forceRefresh) {
            cachedSuAvailable?.let { return it }
        }
        if (!hasSuBinary()) {
            cachedSuAvailable = false
            return false
        }
        val res = trySu()
        cachedSuAvailable = res
        return res
    }

    fun isRootActive(): Boolean = rootEnabledPref && available(forceRefresh = false)

    fun hasSuBinary(): Boolean {
        val paths = arrayOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/system/sbin/su",
            "/vendor/bin/su",
            "/debug_ramdisk/su",
            "/apex/com.android.runtime/bin/su"
        )
        return paths.any { p ->
            try {
                File(p).exists()
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun trySu(): Boolean {
        val out = runSuCommand("id", timeoutMs = 2500)
        return out != null && out.contains("uid=0")
    }

    fun suVersion(): String? {
        if (!hasSuBinary()) return null
        var p: Process? = null
        return try {
            p = Runtime.getRuntime().exec(arrayOf("su", "-v"))
            val sb = StringBuilder()
            val t = Thread {
                try {
                    BufferedReader(InputStreamReader(p.inputStream)).use { r ->
                        sb.append(r.readLine() ?: "")
                    }
                } catch (_: Throwable) {
                }
            }.apply {
                isDaemon = true
                start()
            }
            t.join(1200)
            sb.toString().trim().ifEmpty { null }
        } catch (_: Throwable) {
            null
        } finally {
            try { p?.destroy() } catch (_: Throwable) {}
        }
    }

    private fun runSuCommand(cmd: String, timeoutMs: Long = 5000): String? {
        var p: Process? = null
        return try {
            p = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            val proc = p
            val out = StringBuilder()
            val err = StringBuilder()
            val tOut = Thread {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { r ->
                        while (true) {
                            val line = r.readLine() ?: break
                            out.append(line).append('\n')
                        }
                    }
                } catch (_: Throwable) {
                }
            }.apply { isDaemon = true; start() }
            val tErr = Thread {
                try {
                    BufferedReader(InputStreamReader(proc.errorStream)).use { r ->
                        while (true) {
                            val line = r.readLine() ?: break
                            err.append(line).append('\n')
                        }
                    }
                } catch (_: Throwable) {
                }
            }.apply { isDaemon = true; start() }

            tOut.join(timeoutMs)
            tErr.join(500)
            if (tOut.isAlive) {
                try { proc.destroy() } catch (_: Throwable) {}
                return null
            }
            val code = try { proc.waitFor() } catch (_: Throwable) { -1 }
            val result = out.toString()
            if (code == 0 || result.isNotBlank()) result else null
        } catch (_: Throwable) {
            null
        } finally {
            try { p?.destroy() } catch (_: Throwable) {}
        }
    }

    fun isUserStoragePath(path: String): Boolean {
        val norm = if (path.isEmpty()) "/" else path
        if (norm.startsWith("/storage/emulated") ||
            norm.startsWith("/sdcard") ||
            norm.startsWith("/storage/self") ||
            norm.startsWith("/mnt/sdcard") ||
            norm.startsWith("/mnt/user")
        ) return true
        // External SD cards usually mount at /storage/XXXX-XXXX
        val stripped = norm.removePrefix("/storage/")
        val firstSeg = stripped.substringBefore('/')
        if (firstSeg.matches(Regex("^[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}$"))) {
            return true
        }
        return false
    }

    fun isSystemPath(path: String): Boolean {
        val norm = if (path.isEmpty()) "/" else path
        if (norm == "/") return true
        return !isUserStoragePath(norm)
    }

    fun isPathReadOnly(path: String): Boolean {
        val f = File(path)
        try {
            if (f.exists() && f.canWrite()) {
                return false
            }
        } catch (_: Throwable) {}

        try {
            val stat = android.system.Os.statvfs(path)
            val isRo = (stat.f_flag and android.system.OsConstants.ST_RDONLY.toLong()) != 0L
            if (isRo) return true
        } catch (_: Throwable) {}

        if (isRootActive()) {
            val q = quote(path)
            val out = runSuCommand("[ -w $q ] && echo WRITABLE || echo READONLY", timeoutMs = 1500)
            if (out?.contains("WRITABLE") == true) return false
            if (out?.contains("READONLY") == true) return true
        }

        return try { !f.canWrite() } catch (_: Throwable) { false }
    }

    fun getMountInfo(path: String): MountInfo? {
        val norm = if (path.isEmpty()) "/" else path
        val lines = try {
            File("/proc/mounts").readLines()
        } catch (_: Throwable) {
            if (isRootActive()) {
                runSuCommand("cat /proc/mounts", 2000)?.lines() ?: emptyList()
            } else emptyList()
        }

        var bestMatch: MountInfo? = null
        var bestLen = -1
        var bestMountRo = false
        var bestIsSys = false

        for (line in lines) {
            val parts = line.split(' ')
            if (parts.size < 4) continue
            val dev = parts[0]
            val mp = parts[1].replace("\\040", " ")
            val fs = parts[2]
            val opts = parts[3].split(',')

            if (mp == "rootfs" || fs == "rootfs") continue
            if ((mp == "/proc" || mp == "/sys" || mp == "/dev") && !norm.startsWith(mp)) continue

            val matches = norm == mp ||
                (mp != "/" && norm.startsWith(if (mp.endsWith("/")) mp else "$mp/")) ||
                (mp == "/" && norm == "/")
            if (matches && mp.length > bestLen) {
                bestLen = mp.length
                bestMountRo = opts.contains("ro") && !opts.contains("rw")
                bestIsSys = isSystemPath(norm)
                bestMatch = MountInfo(
                    mountPoint = mp,
                    fsType = fs,
                    device = dev,
                    isReadOnly = bestMountRo,
                    isSystemPartition = bestIsSys
                )
            }
        }

        if (bestMatch != null) {
            val pathRo = isPathReadOnly(norm)
            val actualRo = if (bestIsSys) (bestMountRo || pathRo) else pathRo
            bestMatch = bestMatch.copy(isReadOnly = actualRo)
        } else if (isSystemPath(norm)) {
            val ro = isPathReadOnly(norm)
            bestMatch = MountInfo(
                mountPoint = if (norm == "/") "/" else norm.substringBeforeLast('/', "/"),
                fsType = "ext4",
                device = "root",
                isReadOnly = ro,
                isSystemPartition = true
            )
        }
        return bestMatch
    }

    fun remount(mountPoint: String, readWrite: Boolean): Pair<Boolean, String> {
        if (!available(forceRefresh = true)) {
            return false to "Root access not available"
        }
        val mode = if (readWrite) "rw" else "ro"
        val qMp = quote(mountPoint)
        val cmd = "mount -o $mode,remount $qMp 2>&1 || mount -o remount,$mode $qMp 2>&1"
        val out = runSuCommand(cmd, timeoutMs = 4000)?.trim().orEmpty()
        val refreshed = getMountInfo(mountPoint)
        val ok = refreshed != null && refreshed.isReadOnly == !readWrite
        val msg = when {
            ok -> "$mountPoint mounted as ${if (readWrite) "R/W" else "R/O"}"
            out.isNotEmpty() -> out
            else -> "Remount ${if (readWrite) "R/W" else "R/O"} blocked (dm-verity / dynamic partition)"
        }
        return ok to msg
    }

    fun listAsRoot(path: String): List<String>? {
        return listEntriesAsRoot(path)?.map { it.name }
    }

    fun listEntriesAsRoot(path: String): List<PrivilegedEntry>? {
        if (!isRootActive()) return null
        val target = if (path == "/") "/" else path.trimEnd('/')
        val cmd = "ls -la ${quote(target)}"
        val raw = runSuCommand(cmd, timeoutMs = 5000) ?: return null
        val out = ArrayList<PrivilegedEntry>()
        val isoFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

        val symlinkIndices = ArrayList<Int>()
        for (line in raw.lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("total ")) continue
            val parsed = parseLsLine(trimmed, target, isoFmt) ?: continue
            if (parsed.name == "." || parsed.name == "..") continue
            if (parsed.permissions.startsWith('l')) {
                symlinkIndices.add(out.size)
            }
            out.add(parsed)
        }
        if (symlinkIndices.isNotEmpty()) {
            val sb = StringBuilder()
            for (idx in symlinkIndices) {
                sb.append("[ -d ").append(quote(out[idx].path)).append(" ] && echo ").append(idx).append("; ")
            }
            val dirIndexes = runSuCommand(sb.toString(), timeoutMs = 4000)
                ?.lineSequence()
                ?.mapNotNull { it.trim().toIntOrNull() }
                ?.toSet()
                .orEmpty()
            for (idx in dirIndexes) {
                if (idx in out.indices) {
                    val e = out[idx]
                    out[idx] = e.copy(isDirectory = true, size = 0L)
                }
            }
        }
        return out
    }

    private fun parseLsLine(line: String, parentDir: String, isoFmt: SimpleDateFormat): PrivilegedEntry? {
        // Format examples (toybox/toolbox):
        // drwxr-xr-x 2 root root 4096 2026-12-06 05:30 system
        // -rw-r--r-- 1 0    0    1234 2026-12-06 05:30 build.prop
        // lrwxrwxrwx 1 root root   11 2026-12-06 05:30 bin -> /system/bin
        // drwxr-xr-x 2 root root 4096 Dec  6 05:30 foo
        if (line.length < 10) return null
        val typeChar = line[0]
        if (typeChar !in charArrayOf('d', '-', 'l', 'c', 'b', 'p', 's')) return null

        val tokens = ArrayList<String>(8)
        var i = 0
        val n = line.length
        while (i < n && tokens.size < 7) {
            while (i < n && line[i] == ' ') i++
            if (i >= n) break
            val start = i
            while (i < n && line[i] != ' ') i++
            tokens.add(line.substring(start, i))
        }
        if (tokens.size < 6) return null
        val perms = tokens[0]

        // Locate date token index: either YYYY-MM-DD HH:MM (tokens 5 & 6) or Mon DD HH:MM/YYYY
        var nameStartIdx = i
        var size = 0L
        var mtime = 0L

        val dateIsoMatch = Regex("""\d{4}-\d{2}-\d{2}""").matches(tokens.getOrNull(5) ?: "")
        if (dateIsoMatch && tokens.size >= 7) {
            size = tokens[4].toLongOrNull() ?: 0L
            mtime = try {
                isoFmt.parse("${tokens[5]} ${tokens[6]}")?.time ?: 0L
            } catch (_: Throwable) {
                0L
            }
            nameStartIdx = i
        } else {
            // Try matching Mon DD HH:MM or Mon DD YYYY (3 tokens after size -> token index 5,6,7)
            size = tokens[4].toLongOrNull() ?: 0L
            while (nameStartIdx < n && line[nameStartIdx] == ' ') nameStartIdx++
            // advance 1 more token for 3-token dates
            var j = nameStartIdx
            while (j < n && line[j] != ' ') j++
            while (j < n && line[j] == ' ') j++
            if (j < n) nameStartIdx = j
        }

        while (nameStartIdx < n && line[nameStartIdx] == ' ') nameStartIdx++
        if (nameStartIdx >= n) return null

        var rawName = line.substring(nameStartIdx)
        var symlinkTarget: String? = null
        if (typeChar == 'l') {
            val arrow = rawName.indexOf(" -> ")
            if (arrow > 0) {
                symlinkTarget = rawName.substring(arrow + 4).trim()
                rawName = rawName.substring(0, arrow)
            }
        }
        val cleanName = rawName.trim()
        if (cleanName.isEmpty()) return null
        val fullPath = if (parentDir == "/") "/$cleanName" else "$parentDir/$cleanName"
        val isDir = typeChar == 'd'

        return PrivilegedEntry(
            name = cleanName,
            path = fullPath,
            isDirectory = isDir,
            size = if (isDir) 0L else size,
            lastModifiedMs = mtime,
            permissions = perms,
            symlinkTarget = symlinkTarget,
            fromRoot = true
        )
    }

    fun isDirectoryAsRoot(path: String): Boolean {
        if (!isRootActive()) return false
        val out = runSuCommand("test -d ${quote(path)} && echo DIR", timeoutMs = 1500)
        return out?.trim() == "DIR"
    }

    fun copyToLocalFile(srcPath: String, localDst: File): Boolean {
        if (!isRootActive()) return false
        localDst.parentFile?.mkdirs()
        val cmd = "cat ${quote(srcPath)} > ${quote(localDst.absolutePath)} && chmod 644 ${quote(localDst.absolutePath)}"
        return runSuCommand(cmd, timeoutMs = 120_000L) != null && localDst.exists()
    }

    fun copyFromLocalFile(localSrc: File, dstPath: String): Boolean {
        if (!isRootActive() || !localSrc.exists()) return false
        val cmd = "cp -f ${quote(localSrc.absolutePath)} ${quote(dstPath)} && chmod 644 ${quote(dstPath)}"
        return runSuCommand(cmd, timeoutMs = 120_000L) != null
    }

    fun copyAsRoot(srcPath: String, dstPath: String): Boolean {
        if (!isRootActive()) return false
        return runSuCommand("cp -rf ${quote(srcPath)} ${quote(dstPath)}", timeoutMs = 120_000L) != null
    }

    fun moveAsRoot(srcPath: String, dstPath: String): Boolean {
        if (!isRootActive()) return false
        return runSuCommand("mv -f ${quote(srcPath)} ${quote(dstPath)}", timeoutMs = 120_000L) != null
    }

    fun deleteAsRoot(path: String): Boolean {
        if (!isRootActive()) return false
        return runSuCommand("rm -rf ${quote(path)}", timeoutMs = 15000) != null
    }

    fun mkdirAsRoot(path: String): Boolean {
        if (!isRootActive()) return false
        return runSuCommand("mkdir -p ${quote(path)}", timeoutMs = 5000) != null
    }

    fun createFileAsRoot(path: String): Boolean {
        if (!isRootActive()) return false
        return runSuCommand("touch ${quote(path)}", timeoutMs = 5000) != null
    }

    fun renameAsRoot(oldPath: String, newPath: String): Boolean {
        if (!isRootActive()) return false
        return runSuCommand("mv ${quote(oldPath)} ${quote(newPath)}", timeoutMs = 5000) != null
    }

    fun installApkFiles(
        apkFiles: List<File>,
        onProgress: ((String) -> Unit)? = null
    ): Pair<Boolean, String> {
        if (!isRootActive()) return false to "Root access is not active"
        if (apkFiles.isEmpty()) return false to "No APK files to install"
        onProgress?.invoke("Root: Creating install session…")
        val totalSize = apkFiles.sumOf { it.length().coerceAtLeast(0L) }
        val createCmd = if (totalSize > 0L) {
            "pm install-create -r -S $totalSize 2>&1"
        } else {
            "pm install-create -r 2>&1"
        }
        val createOut = runSuCommand(createCmd, timeoutMs = 12_000).orEmpty()
        val sessionId = Regex("\\[(\\d+)]").find(createOut)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (sessionId == null || sessionId <= 0) {
            // Fallback for single APK on older Android ROMs
            if (apkFiles.size == 1) {
                val single = apkFiles[0]
                onProgress?.invoke("Root: Installing ${single.name}…")
                val fallback = runSuCommand(
                    "cat ${quote(single.absolutePath)} | pm install -r -S ${single.length()} 2>&1",
                    timeoutMs = 120_000
                ).orEmpty()
                return if (fallback.contains("Success", ignoreCase = true)) {
                    true to "Installed via Root"
                } else {
                    false to (fallback.trim().ifBlank { createOut.trim().ifBlank { "Root install failed" } })
                }
            }
            return false to (createOut.trim().ifBlank { "Could not create root install session" })
        }

        apkFiles.forEachIndexed { idx, file ->
            val splitName = ApkSplitSelector.sanitizeSplitName(file.name, idx)
            onProgress?.invoke("Root: Writing $splitName (${idx + 1}/${apkFiles.size})…")
            val timeout = (file.length() / 2048L + 45_000L).coerceIn(45_000L, 180_000L)
            val writeOut = runSuCommand(
                "cat ${quote(file.absolutePath)} | pm install-write -S ${file.length()} $sessionId $splitName - 2>&1",
                timeoutMs = timeout
            ).orEmpty()
            if (!writeOut.contains("Success", ignoreCase = true) && writeOut.isNotBlank()) {
                runSuCommand("pm install-abandon $sessionId 2>&1", timeoutMs = 5_000)
                return false to writeOut.trim()
            }
        }

        onProgress?.invoke("Root: Finalizing package…")
        val commitOut = runSuCommand("pm install-commit $sessionId 2>&1", timeoutMs = 60_000).orEmpty()
        return if (commitOut.contains("Success", ignoreCase = true)) {
            true to "Installed via Root"
        } else {
            runSuCommand("pm install-abandon $sessionId 2>&1", timeoutMs = 5_000)
            false to (commitOut.trim().ifBlank { "Root install commit failed" })
        }
    }

    private fun quote(s: String): String = "'${s.replace("'", "'\\''")}'"
}
