/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import com.cryndal.files.shizuku.ShizukuManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

sealed class InstallOutcome {
    data class Success(val method: String, val message: String) : InstallOutcome()
    data class ConfirmationLaunched(val method: String, val message: String) : InstallOutcome()
    data class NeedsPermission(val message: String) : InstallOutcome()
    data class Error(val message: String) : InstallOutcome()
}

data class ApkInstallEvent(
    val sessionId: Int,
    val success: Boolean,
    val message: String
)

object ApkInstaller {

    const val ACTION_INSTALL_STATUS = "com.cryndal.files.action.APK_INSTALL_STATUS"
    const val EXTRA_TEMP_DIR = "extra_temp_dir"

    private val sessionTempDirs = ConcurrentHashMap<Int, File>()
    private val _events = MutableSharedFlow<ApkInstallEvent>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    internal fun registerTempDir(sessionId: Int, dir: File?) {
        if (dir != null) {
            sessionTempDirs[sessionId] = dir
        }
    }

    internal fun cleanupTempDir(sessionId: Int, fallbackPath: String? = null) {
        sessionTempDirs.remove(sessionId)?.let { FileUtils.deleteRec(it) }
        if (!fallbackPath.isNullOrBlank()) {
            try { FileUtils.deleteRec(File(fallbackPath)) } catch (_: Throwable) {}
        }
    }

    internal fun notifyEvent(event: ApkInstallEvent) {
        _events.tryEmit(event)
    }

    fun openUnknownSourcesSettings(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        return try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${ctx.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun installPackage(
        ctx: Context,
        target: File,
        onProgress: (String) -> Unit = {}
    ): InstallOutcome = withContext(Dispatchers.IO) {
        var tempExtractDir: File? = null
        try {
            onProgress("Preparing package…")
            val localFile = PrivilegedFs.materializeForRead(target.absolutePath, ctx.cacheDir)
            if (!localFile.exists() || localFile.length() == 0L) {
                return@withContext InstallOutcome.Error("APK file not accessible or empty")
            }

            val ext = FileUtils.ext(localFile.name)
            val useRoot = RootHelper.isRootActive()
            val useShizuku = !useRoot && ShizukuManager.isReady()

            // When using System PackageInstaller, ensure unknown-apps install permission before heavy extraction
            if (!useRoot && !useShizuku && Build.VERSION.SDK_INT >= 26) {
                if (!ctx.packageManager.canRequestPackageInstalls()) {
                    withContext(Dispatchers.Main) {
                        openUnknownSourcesSettings(ctx)
                    }
                    return@withContext InstallOutcome.NeedsPermission(
                        "Allow 'Install unknown apps' permission, then tap Install again"
                    )
                }
            }

            val apkFiles: List<File> = when {
                ext in setOf("apks", "xapk", "apkm") -> {
                    onProgress("Unpacking ${ext.uppercase(Locale.US)} splits…")
                    val unpackDir = File(ctx.cacheDir, "cryndal_install_${System.nanoTime()}").apply { mkdirs() }
                    tempExtractDir = unpackDir
                    unpackSplitBundle(ctx, localFile, unpackDir, onProgress)
                }
                ext == "apk" -> {
                    // If user taps base.apk inside an extracted *_splits folder, bundle all splits from that folder
                    val splitSiblings = resolveExtractedSplitDirIfAny(ctx, localFile)
                    splitSiblings ?: listOf(localFile)
                }
                else -> return@withContext InstallOutcome.Error("Unsupported installer file: ${localFile.name}")
            }

            if (apkFiles.isEmpty()) {
                tempExtractDir?.let { FileUtils.deleteRec(it) }
                return@withContext InstallOutcome.Error("No installable APK entries found inside bundle")
            }

            // 1) Root silent installer (single & split APKs)
            if (useRoot) {
                val (ok, msg) = RootHelper.installApkFiles(apkFiles) { status ->
                    onProgress(status)
                }
                tempExtractDir?.let { FileUtils.deleteRec(it) }
                return@withContext if (ok) {
                    InstallOutcome.Success("Root", msg)
                } else {
                    InstallOutcome.Error("Root install failed: $msg")
                }
            }

            // 2) Shizuku silent installer (single & split APKs)
            if (useShizuku) {
                val (ok, msg) = ShizukuManager.installApks(apkFiles) { status ->
                    onProgress(status)
                }
                tempExtractDir?.let { FileUtils.deleteRec(it) }
                return@withContext if (ok) {
                    InstallOutcome.Success("Shizuku", msg)
                } else {
                    InstallOutcome.Error("Shizuku install failed: $msg")
                }
            }

            // 3) System PackageInstaller session (supports both single APK and split bundles!)
            onProgress("Launching Android Package Installer…")
            val outcome = installViaSystemPackageInstaller(ctx, apkFiles, tempExtractDir, onProgress)
            if (outcome is InstallOutcome.Error) {
                tempExtractDir?.let { FileUtils.deleteRec(it) }
            }
            outcome
        } catch (t: Throwable) {
            tempExtractDir?.let { FileUtils.deleteRec(it) }
            InstallOutcome.Error(t.message ?: "APK installation failed")
        }
    }

    private fun resolveExtractedSplitDirIfAny(ctx: Context, file: File): List<File>? {
        if (!file.name.equals("base.apk", ignoreCase = true)) return null
        val parent = file.parentFile ?: return null
        val dirName = parent.name.lowercase(Locale.US)
        val siblings = parent.listFiles()
            ?.filter { it.isFile && it.name.lowercase(Locale.US).endsWith(".apk") }
            ?: return null
        if (siblings.size <= 1) return null
        val looksLikeSplitDir = dirName.endsWith("_splits") ||
            siblings.any { it.name != file.name && ApkSplitSelector.isSplitFileName(it.name) }
        if (!looksLikeSplitDir) return null

        val candidates = siblings.map { SplitApkCandidate(it.name, it.length()) }
        val chosenNames = ApkSplitSelector.selectSplitsForDevice(
            candidates = candidates,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            densityDpi = ctx.resources.displayMetrics.densityDpi
        ).map { it.entryName }.toSet()

        return siblings.filter { it.name in chosenNames }.sortedWith(
            compareBy<File>(
                { !it.name.equals("base.apk", ignoreCase = true) },
                { it.name.lowercase(Locale.US) }
            )
        )
    }

    private fun unpackSplitBundle(
        ctx: Context,
        bundleFile: File,
        unpackDir: File,
        onProgress: (String) -> Unit
    ): List<File> {
        val candidates = ArrayList<SplitApkCandidate>()
        val obbEntries = ArrayList<String>()

        ZipFile(bundleFile).use { zf ->
            val en = zf.entries()
            while (en.hasMoreElements()) {
                val entry = en.nextElement()
                if (entry.isDirectory) continue
                val norm = entry.name.replace('\\', '/')
                if (norm.contains("..")) continue
                val lower = norm.lowercase(Locale.US)
                when {
                    lower.endsWith(".apk") -> candidates.add(SplitApkCandidate(norm, entry.size))
                    lower.endsWith(".obb") -> obbEntries.add(norm)
                }
            }

            // Copy OBB data if present in .xapk
            if (obbEntries.isNotEmpty()) {
                onProgress("Copying OBB expansion data…")
                val baseStorage = FileUtils.defaultHomeDir()
                for (obbPath in obbEntries) {
                    val entry = zf.getEntry(obbPath) ?: continue
                    val idx = obbPath.indexOf("Android/obb/", ignoreCase = true)
                    val relObb = if (idx >= 0) obbPath.substring(idx) else "Android/obb/${ApkSplitSelector.extractBaseName(obbPath)}"
                    val destObb = File(baseStorage, relObb)
                    try {
                        val tempObb = File(unpackDir, "obb_${System.nanoTime()}.obb")
                        zf.getInputStream(entry).use { inp ->
                            FileOutputStream(tempObb).use { out -> inp.copyTo(out) }
                        }
                        if (destObb.parentFile?.mkdirs() != false) {
                            FileInputStream(tempObb).use { inp ->
                                FileOutputStream(destObb).use { out -> inp.copyTo(out) }
                            }
                        } else if (ShizukuManager.isReady()) {
                            ShizukuManager.mkdirs(destObb.parent ?: "")
                            ShizukuManager.copyFromLocalFile(tempObb, destObb.absolutePath)
                        } else if (RootHelper.isRootActive()) {
                            RootHelper.mkdirAsRoot(destObb.parent ?: "")
                            RootHelper.copyFromLocalFile(tempObb, destObb.absolutePath)
                        }
                        tempObb.delete()
                    } catch (_: Throwable) {
                    }
                }
            }

            val selected = ApkSplitSelector.selectSplitsForDevice(
                candidates = candidates,
                supportedAbis = Build.SUPPORTED_ABIS.toList(),
                densityDpi = ctx.resources.displayMetrics.densityDpi
            )

            val outFiles = ArrayList<File>(selected.size)
            selected.forEachIndexed { idx, cand ->
                val zipEntry = zf.getEntry(cand.entryName) ?: return@forEachIndexed
                val safeName = ApkSplitSelector.sanitizeSplitName(cand.entryName, idx)
                val outFile = File(unpackDir, "${idx}_$safeName")
                onProgress("Extracting $safeName (${idx + 1}/${selected.size})…")
                zf.getInputStream(zipEntry).use { inp ->
                    FileOutputStream(outFile).use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                        out.flush()
                    }
                }
                outFiles.add(outFile)
            }
            return outFiles
        }
    }

    private suspend fun installViaSystemPackageInstaller(
        ctx: Context,
        apkFiles: List<File>,
        tempExtractDir: File?,
        onProgress: (String) -> Unit
    ): InstallOutcome {
        val installer = ctx.packageManager.packageInstaller
        var session: PackageInstaller.Session? = null
        var sessionId = -1
        return try {
            val totalSize = apkFiles.sumOf { it.length().coerceAtLeast(0L) }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                if (totalSize > 0L) setSize(totalSize)
                if (Build.VERSION.SDK_INT >= 26) {
                    setInstallReason(PackageManager.INSTALL_REASON_USER)
                }
            }
            sessionId = installer.createSession(params)
            registerTempDir(sessionId, tempExtractDir)
            session = installer.openSession(sessionId)

            apkFiles.forEachIndexed { idx, apk ->
                val splitName = ApkSplitSelector.sanitizeSplitName(apk.name, idx)
                onProgress("Loading $splitName (${idx + 1}/${apkFiles.size})…")
                session.openWrite(splitName, 0, apk.length()).use { out ->
                    FileInputStream(apk).use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                    session.fsync(out)
                }
            }

            val callbackIntent = Intent(ctx, ApkInstallReceiver::class.java).apply {
                action = ACTION_INSTALL_STATUS
                if (tempExtractDir != null) {
                    putExtra(EXTRA_TEMP_DIR, tempExtractDir.absolutePath)
                }
            }
            val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val pendingIntent = PendingIntent.getBroadcast(ctx, sessionId, callbackIntent, piFlags)

            session.commit(pendingIntent.intentSender)
            session.close()
            session = null

            InstallOutcome.ConfirmationLaunched(
                method = "System Installer",
                message = "Confirm installation in system dialog"
            )
        } catch (t: Throwable) {
            try { session?.abandon() } catch (_: Throwable) {}
            try { if (sessionId > 0) installer.abandonSession(sessionId) } catch (_: Throwable) {}
            cleanupTempDir(sessionId, tempExtractDir?.absolutePath)

            // Graceful fallback for single plain .apk if PackageInstaller session fails on older ROMs
            if (apkFiles.size == 1 && FileUtils.ext(apkFiles[0].name) == "apk") {
                return try {
                    withContext(Dispatchers.Main) {
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(
                                FileProviderLite.uriFor(ctx, apkFiles[0]),
                                "application/vnd.android.package-archive"
                            )
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        ctx.startActivity(intent)
                    }
                    InstallOutcome.ConfirmationLaunched("Android Installer", "Opened system APK installer")
                } catch (e2: Throwable) {
                    InstallOutcome.Error(e2.message ?: t.message ?: "Installer could not start")
                }
            }

            InstallOutcome.Error(t.message ?: "Could not start package installer")
        }
    }
}

class ApkInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ApkInstaller.ACTION_INSTALL_STATUS) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val tempDir = intent.getStringExtra(ApkInstaller.EXTRA_TEMP_DIR)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    try {
                        confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(confirmIntent)
                    } catch (t: Throwable) {
                        ApkInstaller.cleanupTempDir(sessionId, tempDir)
                        val msg = "Could not open install confirmation: ${t.message}"
                        Toast.makeText(context.applicationContext, msg, Toast.LENGTH_LONG).show()
                        ApkInstaller.notifyEvent(ApkInstallEvent(sessionId, false, msg))
                    }
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                ApkInstaller.cleanupTempDir(sessionId, tempDir)
                val msg = "App installed successfully"
                Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show()
                ApkInstaller.notifyEvent(ApkInstallEvent(sessionId, true, msg))
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                ApkInstaller.cleanupTempDir(sessionId, tempDir)
                val msg = "Installation cancelled"
                Toast.makeText(context.applicationContext, msg, Toast.LENGTH_SHORT).show()
                ApkInstaller.notifyEvent(ApkInstallEvent(sessionId, false, msg))
            }

            else -> {
                ApkInstaller.cleanupTempDir(sessionId, tempDir)
                val rawErr = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                val friendly = formatInstallFailure(status, rawErr)
                Toast.makeText(context.applicationContext, friendly, Toast.LENGTH_LONG).show()
                ApkInstaller.notifyEvent(ApkInstallEvent(sessionId, false, friendly))
            }
        }
    }

    private fun formatInstallFailure(status: Int, raw: String): String {
        val upper = raw.uppercase(Locale.US)
        return when {
            upper.contains("VERSION_DOWNGRADE") -> "Install blocked: newer version already installed"
            upper.contains("UPDATE_INCOMPATIBLE") || upper.contains("SIGNATURE") ->
                "Install failed: signature mismatch with existing app"
            upper.contains("NO_MATCHING_ABIS") -> "Install failed: unsupported CPU architecture"
            upper.contains("INSUFFICIENT_STORAGE") || status == PackageInstaller.STATUS_FAILURE_STORAGE ->
                "Install failed: not enough storage space"
            status == PackageInstaller.STATUS_FAILURE_CONFLICT ->
                "Install blocked: conflicting package already installed"
            status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                "Install failed: package incompatible with this device"
            status == PackageInstaller.STATUS_FAILURE_INVALID ->
                "Install failed: invalid or corrupted APK package"
            raw.isNotBlank() -> "Install failed: $raw"
            else -> "Install failed (code $status)"
        }
    }
}
