/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
*/
package com.cryndal.files.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.cryndal.files.MainActivity
import com.cryndal.files.R
import com.cryndal.files.data.ArchiveHelper
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.PrivilegedFs
import com.cryndal.files.data.RootHelper
import com.cryndal.files.shizuku.ShizukuManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.coroutineContext

enum class FileTaskKind(val verb: String) {
    COPY("Copying"),
    MOVE("Moving"),
    EXTRACT("Extracting"),
    COMPRESS("Compressing")
}

data class FileTaskState(
    val id: Long = 0L,
    val kind: FileTaskKind = FileTaskKind.COPY,
    val title: String = "",
    val currentItem: String = "",
    val processedCount: Int = 0,
    val totalCount: Int = 0,
    val processedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val progressPercent: Int = -1,
    val isRunning: Boolean = false,
    val isBackgrounded: Boolean = false,
    val keepScreenOn: Boolean = false
)

data class FileTaskEvent(
    val kind: FileTaskKind,
    val success: Boolean,
    val message: String,
    val openDirAfter: File? = null
)

sealed interface PendingTaskSpec {
    data class CopyOrMove(
        val sources: List<File>,
        val destDir: File,
        val isMove: Boolean
    ) : PendingTaskSpec

    data class ExtractArchive(
        val archive: File,
        val outDir: File,
        val password: String? = null,
        val openAfter: Boolean = false
    ) : PendingTaskSpec

    data class CompressFiles(
        val sources: List<File>,
        val outFile: File
    ) : PendingTaskSpec
}

object FileTaskManager {
    private val _taskState = MutableStateFlow<FileTaskState?>(null)
    val taskState: StateFlow<FileTaskState?> = _taskState.asStateFlow()

    private val _events = MutableSharedFlow<FileTaskEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<FileTaskEvent> = _events.asSharedFlow()

    @Volatile
    internal var pendingSpec: PendingTaskSpec? = null

    @Volatile
    internal var activeJob: Job? = null

    @Volatile
    internal var isAppInForeground: Boolean = true

    @Volatile
    internal var activeService: FileOperationService? = null

    fun shouldShowNotification(): Boolean {
        val st = _taskState.value
        return !isAppInForeground || (st?.isBackgrounded == true)
    }

    fun onAppForeground() {
        isAppInForeground = true
        val st = _taskState.value
        if (st != null && st.isRunning && !st.isBackgrounded) {
            activeService?.demoteToSilent()
        } else if (st == null) {
            activeService?.cancelAllNotifications()
        }
    }

    fun onAppBackground() {
        isAppInForeground = false
        if (_taskState.value?.isRunning == true) {
            activeService?.promoteToForeground()
        }
    }

    fun setBackgrounded(bg: Boolean) {
        _taskState.update { it?.copy(isBackgrounded = bg) }
        if (bg) {
            if (_taskState.value?.isRunning == true) {
                activeService?.promoteToForeground()
            }
        } else if (isAppInForeground) {
            activeService?.demoteToSilent()
        }
    }

    fun setKeepScreenOn(on: Boolean) {
        _taskState.update { it?.copy(keepScreenOn = on) }
    }

    fun cancelCurrent() {
        activeJob?.cancel()
    }

    fun startCopyOrMove(ctx: Context, sources: List<File>, destDir: File, isMove: Boolean) {
        if (sources.isEmpty()) return
        val kind = if (isMove) FileTaskKind.MOVE else FileTaskKind.COPY
        val initial = FileTaskState(
            id = System.currentTimeMillis(),
            kind = kind,
            title = "${kind.verb} ${sources.size} ${if (sources.size == 1) "item" else "items"}",
            currentItem = sources.first().name,
            totalCount = sources.size,
            progressPercent = 0,
            isRunning = true,
            isBackgrounded = false,
            keepScreenOn = _taskState.value?.keepScreenOn ?: false
        )
        launchService(ctx, PendingTaskSpec.CopyOrMove(sources, destDir, isMove), initial)
    }

    fun startExtract(
        ctx: Context,
        archive: File,
        outDir: File,
        password: String? = null,
        openAfter: Boolean = false
    ) {
        val initial = FileTaskState(
            id = System.currentTimeMillis(),
            kind = FileTaskKind.EXTRACT,
            title = "Extracting ${archive.name}",
            currentItem = archive.name,
            progressPercent = -1,
            isRunning = true,
            isBackgrounded = false,
            keepScreenOn = _taskState.value?.keepScreenOn ?: false
        )
        launchService(
            ctx,
            PendingTaskSpec.ExtractArchive(archive, outDir, password, openAfter),
            initial
        )
    }

    fun startCompress(ctx: Context, sources: List<File>, outFile: File) {
        if (sources.isEmpty()) return
        val initial = FileTaskState(
            id = System.currentTimeMillis(),
            kind = FileTaskKind.COMPRESS,
            title = "Creating ${outFile.name}",
            currentItem = sources.first().name,
            totalCount = sources.size,
            progressPercent = -1,
            isRunning = true,
            isBackgrounded = false,
            keepScreenOn = _taskState.value?.keepScreenOn ?: false
        )
        launchService(ctx, PendingTaskSpec.CompressFiles(sources, outFile), initial)
    }

    private fun launchService(ctx: Context, spec: PendingTaskSpec, initial: FileTaskState) {
        if (_taskState.value?.isRunning == true) {
            _events.tryEmit(
                FileTaskEvent(
                    kind = initial.kind,
                    success = false,
                    message = "Another file operation is already running"
                )
            )
            return
        }
        pendingSpec = spec
        _taskState.value = initial
        val appCtx = ctx.applicationContext
        val intent = Intent(appCtx, FileOperationService::class.java).apply {
            action = FileOperationService.ACTION_START
        }
        if (isAppInForeground) {
            try {
                appCtx.startService(intent)
            } catch (_: Throwable) {
                intent.putExtra(FileOperationService.EXTRA_MUST_FOREGROUND, true)
                ContextCompat.startForegroundService(appCtx, intent)
            }
        } else {
            intent.putExtra(FileOperationService.EXTRA_MUST_FOREGROUND, true)
            ContextCompat.startForegroundService(appCtx, intent)
        }
    }

    internal fun updateProgress(transform: (FileTaskState) -> FileTaskState) {
        _taskState.update { cur -> cur?.let(transform) }
    }

    internal fun finish(event: FileTaskEvent) {
        _taskState.value = null
        _events.tryEmit(event)
    }
}

class FileOperationService : Service() {

    companion object {
        const val ACTION_START = "com.cryndal.files.action.START_FILE_OP"
        const val ACTION_CANCEL = "com.cryndal.files.action.CANCEL_FILE_OP"
        const val EXTRA_MUST_FOREGROUND = "extra_must_foreground"
        private const val CHANNEL_PROGRESS_ID = "cryndal_file_ops"
        private const val CHANNEL_DONE_ID = "cryndal_file_ops_done"
        private const val NOTIF_ID = 4201
        private const val DONE_NOTIF_ID = 4202
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastNotifUpdateMs = 0L
    private var lastUiUpdateMs = 0L
    private var speedWindowStartMs = 0L
    private var speedWindowBytes = 0L
    private var smoothedSpeedBps = 0L

    @Volatile
    private var isForegroundActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        FileTaskManager.activeService = this
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (FileTaskManager.activeJob?.isActive == true) {
            promoteToForeground()
        }
    }

    internal fun promoteToForeground() {
        val snap = FileTaskManager.taskState.value ?: return
        if (!snap.isRunning) return
        try {
            val notif = buildProgressNotification(snap)
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            isForegroundActive = true
        } catch (_: Throwable) {
            try {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIF_ID, buildProgressNotification(snap))
            } catch (_: Throwable) {
            }
        }
    }

    internal fun demoteToSilent() {
        if (isForegroundActive) {
            try {
                if (Build.VERSION.SDK_INT >= 24) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
            } catch (_: Throwable) {
            }
            isForegroundActive = false
        }
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIF_ID)
        } catch (_: Throwable) {
        }
    }

    internal fun cancelAllNotifications() {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIF_ID)
            nm.cancel(DONE_NOTIF_ID)
        } catch (_: Throwable) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            FileTaskManager.cancelCurrent()
            return START_NOT_STICKY
        }

        val mustForeground = intent?.getBooleanExtra(EXTRA_MUST_FOREGROUND, false) == true
        // Only show the foreground notification if required by OS or app is backgrounded / user tapped Background
        if (mustForeground || FileTaskManager.shouldShowNotification()) {
            promoteToForeground()
            if (mustForeground && !FileTaskManager.shouldShowNotification()) {
                demoteToSilent()
            }
        }

        val spec = FileTaskManager.pendingSpec
        FileTaskManager.pendingSpec = null
        if (spec == null) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        FileTaskManager.activeJob?.cancel()
        FileTaskManager.activeJob = serviceScope.launch {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            val wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CryndalFiles::FileOp")
            try {
                wakeLock?.acquire(60 * 60 * 1000L)
                when (spec) {
                    is PendingTaskSpec.CopyOrMove -> executeCopyOrMove(spec)
                    is PendingTaskSpec.ExtractArchive -> executeExtract(spec)
                    is PendingTaskSpec.CompressFiles -> executeCompress(spec)
                }
            } catch (_: CancellationException) {
                val notify = FileTaskManager.shouldShowNotification()
                val kind = FileTaskManager.taskState.value?.kind ?: FileTaskKind.COPY
                FileTaskManager.finish(FileTaskEvent(kind, false, "${kind.verb} cancelled"))
                if (notify) {
                    postCompletionNotification("Operation cancelled", "${kind.verb} was cancelled")
                }
            } catch (t: Throwable) {
                val notify = FileTaskManager.shouldShowNotification()
                val kind = FileTaskManager.taskState.value?.kind ?: FileTaskKind.COPY
                val msg = t.message ?: "Operation failed"
                FileTaskManager.finish(FileTaskEvent(kind, false, "Failed: $msg"))
                if (notify) {
                    postCompletionNotification("Operation failed", msg)
                }
            } finally {
                try {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                } catch (_: Throwable) {
                }
                FileTaskManager.activeJob = null
                stopSelfCleanly()
            }
        }

        return START_NOT_STICKY
    }

    private suspend fun executeCopyOrMove(spec: PendingTaskSpec.CopyOrMove) {
        val kind = if (spec.isMove) FileTaskKind.MOVE else FileTaskKind.COPY
        resetSpeedTracker()
        val stats = computeTreeStats(spec.sources)
        val totalBytes = stats.second
        val totalFiles = stats.first.coerceAtLeast(spec.sources.size)

        FileTaskManager.updateProgress {
            it.copy(
                totalCount = totalFiles,
                totalBytes = totalBytes,
                speedBytesPerSec = 0L,
                progressPercent = if (totalBytes > 0L || totalFiles > 0) 0 else -1
            )
        }

        var doneBytes = 0L
        var doneFiles = 0
        var okRoots = 0
        var failRoots = 0

        val destCanonical = try { spec.destDir.canonicalPath } catch (_: Throwable) { spec.destDir.absolutePath }

        for (src in spec.sources) {
            coroutineContext.ensureActive()
            val srcCanonical = try { src.canonicalPath } catch (_: Throwable) { src.absolutePath }
            val srcParentCanonical = try { src.parentFile?.canonicalPath } catch (_: Throwable) { src.parentFile?.absolutePath }
            val sameDir = srcParentCanonical == destCanonical

            // Prevent copying/moving a folder into itself or its own descendant
            if (src.isDirectory && (destCanonical == srcCanonical || destCanonical.startsWith(srcCanonical + File.separator))) {
                failRoots++
                continue
            }
            // Moving into the exact same folder is a safe no-op
            if (spec.isMove && sameDir) {
                okRoots++
                continue
            }

            val target = FileUtils.uniqueFile(File(spec.destDir, src.name))
            try {
                val privInvolved = PrivilegedFs.isAndroidDataOrObb(src.absolutePath) ||
                    PrivilegedFs.isAndroidDataOrObb(target.absolutePath) ||
                    RootHelper.isSystemPath(src.absolutePath) ||
                    RootHelper.isSystemPath(target.absolutePath)

                if (spec.isMove && !sameDir && !privInvolved && src.renameTo(target)) {
                    val sz = treeBytes(target)
                    doneBytes += sz
                    recordSpeedBytes(sz)
                    doneFiles++
                    val pct = when {
                        totalBytes > 0L -> ((doneBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        totalFiles > 0 -> ((doneFiles * 100) / totalFiles).coerceIn(0, 100)
                        else -> 100
                    }
                    publishProgress(src.name, doneFiles, totalFiles, doneBytes, totalBytes, pct, forceUi = true)
                    okRoots++
                } else {
                    copyTreeWithProgress(
                        src = src,
                        dst = target,
                        onFileStarted = { fname ->
                            val pct = if (totalBytes > 0L) ((doneBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else -1
                            publishProgress(fname, doneFiles, totalFiles, doneBytes, totalBytes, pct, forceUi = true)
                        },
                        onChunk = { delta ->
                            doneBytes += delta
                            recordSpeedBytes(delta)
                            val pct = if (totalBytes > 0L) ((doneBytes * 100L) / totalBytes).toInt().coerceIn(0, 100) else -1
                            publishProgress(null, doneFiles, totalFiles, doneBytes, totalBytes, pct, forceUi = false)
                        },
                        onFileCompleted = {
                            doneFiles++
                        }
                    )
                    if (spec.isMove) {
                        PrivilegedFs.deletePath(src.absolutePath)
                    }
                    okRoots++
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                failRoots++
            }
        }

        val notify = FileTaskManager.shouldShowNotification()
        val verb = if (spec.isMove) "moved" else "copied"
        val msg = if (failRoots == 0) "$okRoots items $verb" else "$okRoots succeeded, $failRoots failed"
        FileTaskManager.finish(FileTaskEvent(kind, failRoots == 0, msg))
        if (notify) {
            postCompletionNotification(
                if (failRoots == 0) "${kind.verb} complete" else "${kind.verb} finished with errors",
                msg
            )
        }
    }

    private suspend fun copyTreeWithProgress(
        src: File,
        dst: File,
        onFileStarted: (String) -> Unit,
        onChunk: (Long) -> Unit,
        onFileCompleted: () -> Unit
    ) {
        coroutineContext.ensureActive()
        val srcPath = src.absolutePath
        val dstPath = dst.absolutePath
        val srcPriv = PrivilegedFs.isAndroidDataOrObb(srcPath) || RootHelper.isSystemPath(srcPath)
        val dstPriv = PrivilegedFs.isAndroidDataOrObb(dstPath) || RootHelper.isSystemPath(dstPath)

        // Check if directory (including via Shizuku/Root)
        val isDir = when {
            src.isDirectory -> true
            srcPriv && ShizukuManager.isReady() -> {
                val list = ShizukuManager.listEntries(srcPath)
                list != null
            }
            srcPriv && RootHelper.isRootActive() -> RootHelper.isDirectoryAsRoot(srcPath)
            else -> false
        }

        if (isDir) {
            PrivilegedFs.mkdirs(dstPath)
            val children = PrivilegedFs.listEntries(src, showHidden = true)
                ?: throw IOException("Cannot list ${src.name}")
            for (child in children) {
                copyTreeWithProgress(
                    src = File(child.path),
                    dst = File(dst, child.name),
                    onFileStarted = onFileStarted,
                    onChunk = onChunk,
                    onFileCompleted = onFileCompleted
                )
            }
            return
        }

        onFileStarted(src.name)
        val localSrc = if (srcPriv) PrivilegedFs.materializeForRead(srcPath, cacheDir) else src
        if (dstPriv) {
            val tmpOut = File(cacheDir, "op_tmp_${System.nanoTime()}")
            streamCopy(localSrc, tmpOut, onChunk)
            if (!PrivilegedFs.writeBackFromFile(tmpOut, dstPath)) {
                tmpOut.delete()
                throw IOException("Write failed: ${dst.name}")
            }
            tmpOut.delete()
        } else {
            dst.parentFile?.mkdirs()
            streamCopy(localSrc, dst, onChunk)
        }
        onFileCompleted()
    }

    private suspend fun streamCopy(src: File, dst: File, onChunk: (Long) -> Unit) {
        java.io.BufferedInputStream(FileInputStream(src), 128 * 1024).use { input ->
            java.io.BufferedOutputStream(FileOutputStream(dst), 128 * 1024).use { out ->
                val buf = ByteArray(128 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    onChunk(n.toLong())
                }
            }
        }
    }

    private suspend fun executeExtract(spec: PendingTaskSpec.ExtractArchive) {
        resetSpeedTracker()
        val localArchive = if (PrivilegedFs.isAndroidDataOrObb(spec.archive.absolutePath) ||
            RootHelper.isSystemPath(spec.archive.absolutePath)
        ) {
            PrivilegedFs.materializeForRead(spec.archive.absolutePath, cacheDir)
        } else {
            spec.archive
        }

        val archiveBytes = localArchive.length().coerceAtLeast(0L)
        FileTaskManager.updateProgress {
            it.copy(
                totalBytes = archiveBytes,
                speedBytesPerSec = 0L,
                progressPercent = if (archiveBytes > 0L) 0 else -1
            )
        }

        var lastBytes = 0L
        try {
            ArchiveHelper.extractArchiveWithProgress(
                archive = localArchive,
                outDir = spec.outDir,
                password = spec.password,
                onProgress = { prog ->
                    val delta = (prog.processedBytes - lastBytes).coerceAtLeast(0L)
                    lastBytes = prog.processedBytes
                    if (delta > 0L) recordSpeedBytes(delta)
                    publishProgress(
                        itemName = prog.currentItem.ifEmpty { spec.archive.name },
                        count = prog.processedCount,
                        totalCount = prog.totalCount,
                        bytes = prog.processedBytes,
                        totalBytes = prog.totalBytes,
                        pct = prog.percent,
                        forceUi = true
                    )
                },
                isCancelled = { FileTaskManager.activeJob?.isActive == false }
            )
        } catch (ioe: IOException) {
            if (ioe.message == "Cancelled" || FileTaskManager.activeJob?.isActive == false) {
                throw CancellationException("Cancelled")
            }
            throw ioe
        }

        val notify = FileTaskManager.shouldShowNotification()
        val msg = "Extracted to ${spec.outDir.name}"
        FileTaskManager.finish(
            FileTaskEvent(
                kind = FileTaskKind.EXTRACT,
                success = true,
                message = msg,
                openDirAfter = if (spec.openAfter) spec.outDir else null
            )
        )
        if (notify) {
            postCompletionNotification("Extraction complete", msg)
        }
    }

    private suspend fun executeCompress(spec: PendingTaskSpec.CompressFiles) {
        coroutineContext.ensureActive()
        resetSpeedTracker()
        var lastBytes = 0L
        try {
            ArchiveHelper.createArchive(
                files = spec.sources,
                outFile = spec.outFile,
                onProgress = { prog ->
                    val delta = (prog.processedBytes - lastBytes).coerceAtLeast(0L)
                    lastBytes = prog.processedBytes
                    if (delta > 0L) recordSpeedBytes(delta)
                    publishProgress(
                        itemName = prog.currentItem.ifEmpty { spec.outFile.name },
                        count = prog.processedCount,
                        totalCount = prog.totalCount,
                        bytes = prog.processedBytes,
                        totalBytes = prog.totalBytes,
                        pct = prog.percent,
                        forceUi = true
                    )
                },
                isCancelled = { FileTaskManager.activeJob?.isActive == false }
            )
        } catch (ioe: IOException) {
            if (ioe.message == "Cancelled" || FileTaskManager.activeJob?.isActive == false) {
                spec.outFile.delete()
                throw CancellationException("Cancelled")
            }
            throw ioe
        }
        val notify = FileTaskManager.shouldShowNotification()
        val msg = "Created ${spec.outFile.name}"
        FileTaskManager.finish(FileTaskEvent(FileTaskKind.COMPRESS, true, msg))
        if (notify) {
            postCompletionNotification("Compression complete", msg)
        }
    }

    private fun resetSpeedTracker() {
        lastUiUpdateMs = 0L
        speedWindowStartMs = System.currentTimeMillis()
        speedWindowBytes = 0L
        smoothedSpeedBps = 0L
    }

    private fun recordSpeedBytes(delta: Long) {
        if (delta <= 0L) return
        speedWindowBytes += delta
        val now = System.currentTimeMillis()
        val elapsed = now - speedWindowStartMs
        if (elapsed >= 350L) {
            val instantBps = (speedWindowBytes * 1000L) / elapsed
            smoothedSpeedBps = if (smoothedSpeedBps <= 0L) {
                instantBps
            } else {
                ((smoothedSpeedBps * 6L) + (instantBps * 4L)) / 10L
            }
            speedWindowStartMs = now
            speedWindowBytes = 0L
        }
    }

    private fun computeTreeStats(roots: List<File>): Pair<Int, Long> {
        var count = 0
        var bytes = 0L
        fun walk(f: File, depth: Int) {
            if (depth > 25) return
            val path = f.absolutePath
            val isPriv = PrivilegedFs.isAndroidDataOrObb(path) || RootHelper.isSystemPath(path)
            if (isPriv) {
                val entries = PrivilegedFs.listEntries(f, showHidden = true)
                if (entries != null) {
                    for (e in entries) {
                        if (e.isDirectory) walk(File(e.path), depth + 1)
                        else {
                            count++
                            bytes += e.size.coerceAtLeast(0L)
                        }
                    }
                    return
                }
            }
            if (f.isDirectory) {
                f.listFiles()?.forEach { walk(it, depth + 1) }
            } else {
                count++
                bytes += f.length()
            }
        }
        for (r in roots) walk(r, 0)
        return count to bytes
    }

    private fun treeBytes(f: File): Long {
        if (!f.isDirectory) return f.length()
        var sum = 0L
        f.listFiles()?.forEach { sum += treeBytes(it) }
        return sum
    }

    private fun publishProgress(
        itemName: String?,
        count: Int,
        totalCount: Int,
        bytes: Long,
        totalBytes: Long,
        pct: Int,
        forceUi: Boolean
    ) {
        val now = System.currentTimeMillis()
        if (forceUi || now - lastUiUpdateMs >= 80L || pct == 100) {
            lastUiUpdateMs = now
            FileTaskManager.updateProgress { cur ->
                cur.copy(
                    currentItem = itemName ?: cur.currentItem,
                    processedCount = count,
                    totalCount = if (totalCount > 0) totalCount else cur.totalCount,
                    processedBytes = bytes,
                    totalBytes = if (totalBytes > 0) totalBytes else cur.totalBytes,
                    speedBytesPerSec = smoothedSpeedBps,
                    progressPercent = pct
                )
            }
        }
        if (!FileTaskManager.shouldShowNotification()) return
        if (now - lastNotifUpdateMs >= 250L || pct == 100) {
            lastNotifUpdateMs = now
            val snap = FileTaskManager.taskState.value ?: return
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildProgressNotification(snap))
        }
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_PROGRESS_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_PROGRESS_ID,
                        "File operations",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Shows progress for copying, moving, and extracting files"
                    }
                )
            }
            if (nm.getNotificationChannel(CHANNEL_DONE_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_DONE_ID,
                        "Completed file operations",
                        NotificationManager.IMPORTANCE_DEFAULT
                    )
                )
            }
        }
    }

    private fun buildProgressNotification(st: FileTaskState): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, FileOperationService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPending = PendingIntent.getService(
            this,
            1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val subText = buildString {
            if (st.progressPercent >= 0) append("${st.progressPercent}%")
            if (st.totalBytes > 0) {
                if (isNotEmpty()) append(" • ")
                append("${FileUtils.formatSize(st.processedBytes)} / ${FileUtils.formatSize(st.totalBytes)}")
            } else if (st.totalCount > 0) {
                if (isNotEmpty()) append(" • ")
                append("${st.processedCount} / ${st.totalCount}")
            }
            if (st.speedBytesPerSec > 0L) {
                if (isNotEmpty()) append(" • ")
                append("${FileUtils.formatSize(st.speedBytesPerSec)}/s")
            }
        }.ifEmpty { "Working…" }

        return NotificationCompat.Builder(this, CHANNEL_PROGRESS_ID)
            .setSmallIcon(R.drawable.ic_folder)
            .setContentTitle(st.title)
            .setContentText(st.currentItem.ifEmpty { subText })
            .setSubText(subText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, st.progressPercent.coerceIn(0, 100), st.progressPercent < 0)
            .setContentIntent(openPending)
            .addAction(0, "Cancel", cancelPending)
            .build()
    }

    private fun postCompletionNotification(title: String, text: String) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            2,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = NotificationCompat.Builder(this, CHANNEL_DONE_ID)
            .setSmallIcon(R.drawable.ic_check_w)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()
        nm.notify(DONE_NOTIF_ID, notif)
    }

    private fun stopSelfCleanly() {
        demoteToSilent()
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (FileTaskManager.activeService === this) {
            FileTaskManager.activeService = null
        }
        serviceScope.cancel()
    }
}
