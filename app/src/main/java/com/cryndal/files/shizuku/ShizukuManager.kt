/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import com.cryndal.files.BuildConfig
import com.cryndal.files.data.Dbg
import com.cryndal.files.data.PrivilegedEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class ShizukuStatus(
    val installed: Boolean = false,
    val running: Boolean = false,
    val permissionGranted: Boolean = false,
    val serviceBound: Boolean = false,
    val uid: Int = -1
)

object ShizukuManager {

    private const val REQ_CODE = 11042

    private val _status = MutableStateFlow(ShizukuStatus())
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    @Volatile
    private var fileService: IShizukuFileService? = null

    @Volatile
    private var initialized = false

    @Volatile
    private var bindInProgress = false

    @Volatile
    private var lastBindAttemptMs = 0L

    private var appContext: Context? = null

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, ShizukuFileService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shizuku_files")
            .tag("CryndalShizukuFileService")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            bindInProgress = false
            if (service != null && service.pingBinder()) {
                val iface = IShizukuFileService.Stub.asInterface(service)
                fileService = iface
                val uid = try {
                    iface.uid
                } catch (_: Throwable) {
                    -1
                }
                Dbg.log("Shizuku UserService connected (uid=$uid)")
                refreshStatus(bound = true, uid = uid)
            } else {
                fileService = null
                refreshStatus(bound = false, uid = -1)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bindInProgress = false
            fileService = null
            Dbg.log("Shizuku UserService disconnected")
            refreshStatus(bound = false, uid = -1)
        }

        override fun onBindingDied(name: ComponentName?) {
            bindInProgress = false
            fileService = null
            Dbg.log("Shizuku UserService binding died")
            refreshStatus(bound = false, uid = -1)
        }

        override fun onNullBinding(name: ComponentName?) {
            bindInProgress = false
            fileService = null
            Dbg.log("Shizuku UserService returned null binding")
            refreshStatus(bound = false, uid = -1)
        }
    }

    private val binderListener by lazy {
        Shizuku.OnBinderReceivedListener {
            Dbg.log("Shizuku binder received")
            refreshStatus()
            if (hasPermission()) bindServiceIfReady()
        }
    }

    private val binderDeadListener by lazy {
        Shizuku.OnBinderDeadListener {
            bindInProgress = false
            fileService = null
            Dbg.log("Shizuku binder dead")
            refreshStatus(bound = false, uid = -1)
        }
    }

    private val permissionListener by lazy {
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQ_CODE) {
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                Dbg.log("Shizuku permission result: granted=$granted")
                refreshStatus()
                if (granted) bindServiceIfReady(force = true)
            }
        }
    }

    @Synchronized
    fun init(ctx: Context) {
        appContext = ctx.applicationContext
        if (Build.VERSION.SDK_INT < 24) return
        if (!initialized) {
            initialized = true
            try {
                Shizuku.addBinderReceivedListenerSticky(binderListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionListener)
            } catch (t: Throwable) {
                Dbg.log("Shizuku init warning: ${t.message}")
            }
        }
        refreshStatus()
        if (isRunning() && hasPermission()) {
            bindServiceIfReady()
        }
    }

    fun isInstalled(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 24) return false
        return try {
            ctx.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun isRunning(): Boolean {
        if (Build.VERSION.SDK_INT < 24) return false
        return try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
    }

    fun hasPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 24) return false
        return try {
            isRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    fun isReady(): Boolean = fileService?.asBinder()?.pingBinder() == true

    fun refreshStatus(bound: Boolean = isReady(), uid: Int = _status.value.uid) {
        val ctx = appContext
        val installed = ctx?.let { isInstalled(it) } ?: false
        val running = isRunning()
        val perm = if (running) hasPermission() else false
        val actualUid = if (bound && uid < 0) {
            try {
                fileService?.uid ?: -1
            } catch (_: Throwable) {
                -1
            }
        } else if (!bound) -1 else uid

        _status.value = ShizukuStatus(
            installed = installed || running,
            running = running,
            permissionGranted = perm,
            serviceBound = bound,
            uid = actualUid
        )
    }

    fun requestPermissionOrBind(ctx: Context): String {
        init(ctx)
        if (Build.VERSION.SDK_INT < 24) {
            return "Shizuku requires Android 7.0 or newer."
        }
        if (!isRunning()) {
            return if (isInstalled(ctx)) {
                "Shizuku is installed but not running. Start Shizuku first."
            } else {
                "Shizuku app is not installed."
            }
        }
        val preV11 = try {
            Shizuku.isPreV11()
        } catch (_: Throwable) {
            false
        }
        if (preV11) {
            return "Shizuku version is too old. Please update Shizuku."
        }
        return if (hasPermission()) {
            bindServiceIfReady(force = true)
            "Connecting to Shizuku…"
        } else {
            val permanentlyDenied = try {
                Shizuku.shouldShowRequestPermissionRationale()
            } catch (_: Throwable) {
                false
            }
            if (permanentlyDenied) {
                Dbg.log("Shizuku permission rationale=true (previously denied)")
                "Shizuku permission was denied earlier. Open Shizuku → Authorized applications and enable Cryndal Files."
            } else {
                try {
                    Shizuku.requestPermission(REQ_CODE)
                    Dbg.log("Requested Shizuku permission (code=$REQ_CODE)")
                    "Requested Shizuku permission"
                } catch (t: Throwable) {
                    Dbg.log("Shizuku requestPermission error: ${t.message}")
                    "Shizuku permission error: ${t.message}"
                }
            }
        }
    }

    fun openShizukuApp(ctx: Context): Boolean {
        val launch = ctx.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(launch)
            return true
        }
        return false
    }

    fun bindServiceIfReady(force: Boolean = false) {
        if (!isRunning() || !hasPermission()) return
        if (isReady()) {
            bindInProgress = false
            refreshStatus(bound = true)
            return
        }
        val now = System.currentTimeMillis()
        if (!force && bindInProgress && (now - lastBindAttemptMs) < 5_000L) return
        bindInProgress = true
        lastBindAttemptMs = now
        try {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
            Dbg.log("Shizuku bindUserService dispatched")
        } catch (t: Throwable) {
            bindInProgress = false
            Dbg.log("Shizuku bind error: ${t.message}")
        }
    }

    fun listEntries(dirPath: String): List<PrivilegedEntry>? {
        val svc = fileService ?: return null
        return try {
            if (!svc.asBinder().pingBinder()) return null
            val raw = svc.listEntries(dirPath) ?: return null
            raw.mapNotNull { line ->
                val parts = line.split('|', limit = 5)
                if (parts.size < 4) return@mapNotNull null
                val isDir = parts[0] == "D"
                val name = parts[1]
                val size = parts[2].toLongOrNull() ?: 0L
                val mtime = parts[3].toLongOrNull() ?: 0L
                val perms = parts.getOrNull(4) ?: ""
                val full = if (dirPath.endsWith("/")) "$dirPath$name" else "$dirPath/$name"
                PrivilegedEntry(
                    name = name,
                    path = full,
                    isDirectory = isDir,
                    size = size,
                    lastModifiedMs = mtime,
                    permissions = perms,
                    fromShizuku = true
                )
            }
        } catch (t: Throwable) {
            Dbg.log("Shizuku listEntries($dirPath) failed: ${t.message}")
            null
        }
    }

    fun copyToLocalFile(srcPath: String, localDst: File): Boolean {
        val svc = fileService ?: return false
        return try {
            val pfd = svc.openRead(srcPath) ?: return false
            pfd.use { fd ->
                localDst.parentFile?.mkdirs()
                FileInputStream(fd.fileDescriptor).use { input ->
                    FileOutputStream(localDst).use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                        out.flush()
                    }
                }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun copyFromLocalFile(localSrc: File, dstPath: String): Boolean {
        val svc = fileService ?: return false
        return try {
            val pfd = svc.openWrite(dstPath) ?: return false
            pfd.use { fd ->
                FileInputStream(localSrc).use { input ->
                    FileOutputStream(fd.fileDescriptor).use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                        out.flush()
                    }
                }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun mkdirs(path: String): Boolean = try {
        fileService?.mkdirs(path) == true
    } catch (_: Throwable) {
        false
    }

    fun createNewFile(path: String): Boolean = try {
        fileService?.createNewFile(path) == true
    } catch (_: Throwable) {
        false
    }

    fun deletePath(path: String): Boolean = try {
        fileService?.deletePath(path) == true
    } catch (_: Throwable) {
        false
    }

    fun renamePath(oldPath: String, newPath: String): Boolean = try {
        fileService?.renamePath(oldPath, newPath) == true
    } catch (_: Throwable) {
        false
    }

    fun copyPath(srcPath: String, dstPath: String): Boolean = try {
        fileService?.copyPath(srcPath, dstPath) == true
    } catch (_: Throwable) {
        false
    }

    fun installApks(
        apkFiles: List<File>,
        onProgress: ((String) -> Unit)? = null
    ): Pair<Boolean, String> {
        val svc = fileService ?: return false to "Shizuku service is not connected"
        if (apkFiles.isEmpty()) return false to "No APK files to install"
        var sessionId = -1
        return try {
            if (!svc.asBinder().pingBinder()) {
                return false to "Shizuku connection dropped"
            }
            onProgress?.invoke("Shizuku: Creating install session…")
            val totalSize = apkFiles.sumOf { it.length().coerceAtLeast(0L) }
            sessionId = svc.createInstallSession(totalSize)
            if (sessionId <= 0) {
                return false to "Shizuku could not create package install session"
            }
            apkFiles.forEachIndexed { idx, file ->
                val splitName = com.cryndal.files.data.ApkSplitSelector.sanitizeSplitName(file.name, idx)
                onProgress?.invoke("Shizuku: Writing $splitName (${idx + 1}/${apkFiles.size})…")
                val pfd = android.os.ParcelFileDescriptor.open(
                    file,
                    android.os.ParcelFileDescriptor.MODE_READ_ONLY
                )
                val res = pfd.use {
                    svc.writeInstallSession(sessionId, splitName, file.length(), it)
                }
                if (!res.startsWith("OK")) {
                    try { svc.abandonInstallSession(sessionId) } catch (_: Throwable) {}
                    return false to res.removePrefix("ERR:")
                }
            }
            onProgress?.invoke("Shizuku: Committing package…")
            val commitRes = svc.commitInstallSession(sessionId)
            if (commitRes == "OK") {
                true to "Installed via Shizuku"
            } else {
                try { svc.abandonInstallSession(sessionId) } catch (_: Throwable) {}
                false to commitRes.removePrefix("ERR:")
            }
        } catch (t: Throwable) {
            if (sessionId > 0) {
                try { svc.abandonInstallSession(sessionId) } catch (_: Throwable) {}
            }
            false to (t.message ?: "Shizuku install failed")
        }
    }
}
