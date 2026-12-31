/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import com.cryndal.files.share.InstalledAppsHelper
import com.cryndal.files.shizuku.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class ApkInstallPhase {
    PREPARING,
    INSTALLING,
    NEEDS_PERMISSION,
    SUCCESS,
    ERROR
}

data class ApkInstallDialogUiState(
    val file: File,
    val displayName: String,
    val phase: ApkInstallPhase,
    val stageText: String,
    val detailText: String? = null,
    val progress: Float? = null,
    val appLabel: String,
    val packageName: String? = null,
    val appIcon: Bitmap? = null,
    val methodLabel: String = "System",
    val activeSessionId: Int = -1,
    val waitingSystemConfirm: Boolean = false,
    val canLaunchInstalledApp: Boolean = false
)

object ApkInstallController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<ApkInstallDialogUiState?>(null)
    val state: StateFlow<ApkInstallDialogUiState?> = _state.asStateFlow()

    private var installJob: Job? = null
    private var appContext: Context? = null

    init {
        scope.launch {
            ApkInstaller.events.collect { ev ->
                val cur = _state.value ?: return@collect
                if (cur.phase == ApkInstallPhase.INSTALLING &&
                    (cur.activeSessionId == ev.sessionId || cur.activeSessionId <= 0)
                ) {
                    val pkg = ev.packageName?.takeIf { it.isNotBlank() } ?: cur.packageName
                    val ctx = appContext
                    if (ev.success) {
                        DeviceApkScanner.invalidate()
                        InstalledAppsHelper.invalidateAppsCache()
                        val launchable = isLaunchable(ctx, pkg)
                        _state.update { s ->
                            s?.copy(
                                phase = ApkInstallPhase.SUCCESS,
                                stageText = "Installed successfully",
                                detailText = pkg ?: s.detailText,
                                progress = 1f,
                                packageName = pkg,
                                waitingSystemConfirm = false,
                                canLaunchInstalledApp = launchable
                            )
                        }
                    } else {
                        _state.update { s ->
                            s?.copy(
                                phase = ApkInstallPhase.ERROR,
                                stageText = ev.message,
                                detailText = pkg ?: s.detailText,
                                progress = null,
                                packageName = pkg,
                                waitingSystemConfirm = false
                            )
                        }
                    }
                }
            }
        }
    }

    fun startInstall(context: Context, file: File, displayName: String = file.name) {
        val ctx = context.applicationContext
        appContext = ctx

        val cur = _state.value
        if (cur != null &&
            (cur.phase == ApkInstallPhase.PREPARING ||
                (cur.phase == ApkInstallPhase.INSTALLING && !cur.waitingSystemConfirm))
        ) {
            // Avoid interrupting an active file write/session commit
            return
        }

        val initialMethod = when {
            RootHelper.isRootActive() -> "Root"
            ShizukuManager.isReady() -> "Shizuku"
            else -> "System"
        }

        _state.value = ApkInstallDialogUiState(
            file = file,
            displayName = displayName,
            phase = ApkInstallPhase.PREPARING,
            stageText = "Preparing $displayName…",
            detailText = if (file.exists()) FileUtils.formatSize(file.length()) else null,
            progress = 0.02f,
            appLabel = displayName.substringBeforeLast('.').ifBlank { displayName },
            methodLabel = initialMethod
        )

        installJob?.cancel()
        installJob = scope.launch {
            val outcome = ApkInstaller.installPackageWithProgress(ctx, file) { prog ->
                _state.update { curState ->
                    if (curState == null) return@update null
                    val nextPhase = when {
                        prog.stage.startsWith("Root:", ignoreCase = true) ||
                            prog.stage.startsWith("Shizuku:", ignoreCase = true) ||
                            prog.stage.startsWith("Loading ", ignoreCase = true) ||
                            prog.stage.startsWith("Prepared!", ignoreCase = true) ||
                            prog.stage.contains("Installing", ignoreCase = true) -> ApkInstallPhase.INSTALLING
                        else -> ApkInstallPhase.PREPARING
                    }
                    curState.copy(
                        phase = nextPhase,
                        stageText = prog.stage,
                        detailText = prog.detail ?: curState.detailText,
                        progress = prog.fraction ?: curState.progress,
                        appLabel = prog.appLabel?.takeIf { it.isNotBlank() } ?: curState.appLabel,
                        packageName = prog.packageName?.takeIf { it.isNotBlank() } ?: curState.packageName,
                        appIcon = prog.icon ?: curState.appIcon,
                        methodLabel = prog.methodLabel ?: curState.methodLabel
                    )
                }
            }

            when (outcome) {
                is InstallOutcome.Success -> {
                    DeviceApkScanner.invalidate()
                    InstalledAppsHelper.invalidateAppsCache()
                    val pkg = outcome.packageName ?: _state.value?.packageName
                    val launchable = isLaunchable(ctx, pkg)
                    _state.update { curState ->
                        curState?.copy(
                            phase = ApkInstallPhase.SUCCESS,
                            stageText = "Installed successfully",
                            detailText = outcome.message,
                            progress = 1f,
                            packageName = pkg,
                            waitingSystemConfirm = false,
                            canLaunchInstalledApp = launchable
                        )
                    }
                }

                is InstallOutcome.ConfirmationLaunched -> {
                    val pkg = outcome.packageName ?: _state.value?.packageName
                    val hasCallbackSession = outcome.sessionId > 0
                    _state.update { curState ->
                        curState?.copy(
                            phase = ApkInstallPhase.INSTALLING,
                            stageText = if (hasCallbackSession) {
                                "Confirm installation in system dialog…"
                            } else {
                                "Android installer opened"
                            },
                            detailText = pkg ?: outcome.method,
                            progress = null,
                            packageName = pkg,
                            activeSessionId = outcome.sessionId,
                            waitingSystemConfirm = true,
                            canLaunchInstalledApp = if (!hasCallbackSession) isLaunchable(ctx, pkg) else false
                        )
                    }
                }

                is InstallOutcome.NeedsPermission -> {
                    _state.update { curState ->
                        curState?.copy(
                            phase = ApkInstallPhase.NEEDS_PERMISSION,
                            stageText = outcome.message,
                            progress = null,
                            waitingSystemConfirm = false
                        )
                    }
                }

                is InstallOutcome.Error -> {
                    _state.update { curState ->
                        curState?.copy(
                            phase = ApkInstallPhase.ERROR,
                            stageText = outcome.message,
                            progress = null,
                            waitingSystemConfirm = false
                        )
                    }
                }
            }
        }
    }

    fun retry(context: Context) {
        val cur = _state.value ?: return
        _state.value = null
        startInstall(context, cur.file, cur.displayName)
    }

    fun openPermissionSettings(context: Context) {
        if (!ApkInstaller.openUnknownSourcesSettings(context)) {
            Toast.makeText(context, "Open Settings > Apps > Install unknown apps", Toast.LENGTH_LONG).show()
        }
    }

    fun openInstalledApp(context: Context) {
        val cur = _state.value ?: return
        val pkg = cur.packageName ?: return
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (launchIntent != null) {
            try {
                context.startActivity(launchIntent)
                dismiss()
            } catch (t: Throwable) {
                Toast.makeText(context, "Could not launch app: ${t.message}", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(context, "App has no launcher screen", Toast.LENGTH_SHORT).show()
        }
    }

    fun dismiss() {
        val cur = _state.value
        if (cur != null && cur.phase == ApkInstallPhase.PREPARING) {
            installJob?.cancel()
        }
        _state.value = null
    }

    private fun isLaunchable(ctx: Context?, pkg: String?): Boolean {
        if (ctx == null || pkg.isNullOrBlank()) return false
        return try {
            ctx.packageManager.getLaunchIntentForPackage(pkg) != null
        } catch (_: Throwable) {
            false
        }
    }
}
