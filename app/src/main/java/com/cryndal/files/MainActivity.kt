/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.cryndal.files.data.ApkInstallController
import com.cryndal.files.data.ExternalIntentRouter
import com.cryndal.files.data.ExternalOpenKind
import com.cryndal.files.service.FileTaskManager
import com.cryndal.files.share.ShareIntakeHelper
import com.cryndal.files.share.ShareQueuedItem
import com.cryndal.files.ui.components.ApkInstallPopupDialog
import com.cryndal.files.ui.navigation.AppRoute
import com.cryndal.files.ui.screens.ApkViewerScreen
import com.cryndal.files.ui.screens.AppsManagerScreen
import com.cryndal.files.ui.screens.AudioPlayerScreen
import com.cryndal.files.ui.screens.HomeAndBrowserScreen
import com.cryndal.files.ui.screens.ImageGallerySession
import com.cryndal.files.ui.screens.ImageViewerScreen
import com.cryndal.files.ui.screens.PickFilesScreen
import com.cryndal.files.ui.screens.ReceiveScreen
import com.cryndal.files.ui.screens.SendScreen
import com.cryndal.files.ui.screens.TextViewerScreen
import com.cryndal.files.ui.screens.VideoPlayerScreen
import com.cryndal.files.ui.screens.ZipViewerScreen
import com.cryndal.files.ui.theme.CryndalFilesTheme
import com.cryndal.files.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class MainActivity : ComponentActivity() {

    private val shareJson = Json { ignoreUnknownKeys = true }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val mainViewModel: MainViewModel = viewModel()
            val mainState by mainViewModel.state.collectAsStateWithLifecycle()
            val externalShareNonce by ShareIntakeHelper.pendingExternalNonce.collectAsStateWithLifecycle()
            val externalOpen by ExternalIntentRouter.pending.collectAsStateWithLifecycle()
            val apkInstallState by ApkInstallController.state.collectAsStateWithLifecycle()
            val hostCtx = LocalContext.current

            CryndalFilesTheme(themeMode = mainState.themeMode) {
                val navController = rememberNavController()

                // Auto-open SendScreen whenever another app shares files/media/APKs/text into Cryndal Share
                LaunchedEffect(externalShareNonce) {
                    if (externalShareNonce > 0L && ShareIntakeHelper.pendingExternalItems.value.isNotEmpty()) {
                        val currentRoute = navController.currentBackStackEntry?.destination?.route.orEmpty()
                        if (!currentRoute.contains("AppRoute.Send")) {
                            navController.navigate(AppRoute.Send(intakeNonce = externalShareNonce)) {
                                launchSingleTop = true
                            }
                        }
                    }
                }

                // Auto-open Cryndal Player / Image Viewer / Archive Viewer / Installer for external ACTION_VIEW intents
                LaunchedEffect(externalOpen?.nonce) {
                    val req = externalOpen ?: return@LaunchedEffect
                    ExternalIntentRouter.consumePending()
                    when (req.kind) {
                        ExternalOpenKind.VIDEO -> navController.navigate(AppRoute.VideoPlayer(req.pathOrUri, req.displayName)) {
                            launchSingleTop = true
                        }
                        ExternalOpenKind.AUDIO -> navController.navigate(AppRoute.AudioPlayer(req.pathOrUri, req.displayName)) {
                            launchSingleTop = true
                        }
                        ExternalOpenKind.IMAGE -> {
                            ImageGallerySession.clear()
                            navController.navigate(AppRoute.ImageViewer(req.pathOrUri, req.displayName)) {
                                launchSingleTop = true
                            }
                        }
                        ExternalOpenKind.ARCHIVE -> navController.navigate(AppRoute.ZipViewer(req.pathOrUri, req.displayName)) {
                            launchSingleTop = true
                        }
                        ExternalOpenKind.APK -> navController.navigate(AppRoute.ApkViewer(req.pathOrUri, req.displayName)) {
                            launchSingleTop = true
                        }
                        ExternalOpenKind.APK_INSTALLER -> {
                            ApkInstallController.startInstall(
                                context = hostCtx,
                                file = File(req.pathOrUri),
                                displayName = req.displayName
                            )
                        }
                        ExternalOpenKind.CODE_EDITOR, ExternalOpenKind.TEXT_EDITOR ->
                            navController.navigate(AppRoute.TextViewer(req.pathOrUri, req.displayName, edit = true)) {
                                launchSingleTop = true
                            }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = AppRoute.HomeBrowser,
                    enterTransition = {
                        slideInHorizontally(tween(210, easing = FastOutSlowInEasing)) { it / 4 } +
                            fadeIn(tween(180, easing = FastOutSlowInEasing))
                    },
                    exitTransition = {
                        slideOutHorizontally(tween(190, easing = FastOutSlowInEasing)) { -it / 8 } +
                            fadeOut(tween(140))
                    },
                    popEnterTransition = {
                        slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { -it / 6 } +
                            fadeIn(tween(180, easing = FastOutSlowInEasing))
                    },
                    popExitTransition = {
                        slideOutHorizontally(tween(190, easing = FastOutSlowInEasing)) { it / 4 } +
                            fadeOut(tween(140))
                    }
                ) {
                    composable<AppRoute.HomeBrowser> {
                        HomeAndBrowserScreen(
                            viewModel = mainViewModel,
                            onNavigateToSend = { paths ->
                                navController.navigate(AppRoute.Send(initialPaths = paths))
                            },
                            onNavigateToReceive = {
                                navController.navigate(AppRoute.Receive)
                            },
                            onNavigateToApps = {
                                navController.navigate(AppRoute.Apps) {
                                    launchSingleTop = true
                                }
                            },
                            onOpenText = { path, name, edit ->
                                navController.navigate(AppRoute.TextViewer(path, name, edit))
                            },
                            onOpenImage = { path, name ->
                                navController.navigate(AppRoute.ImageViewer(path, name))
                            },
                            onOpenVideo = { path, name ->
                                navController.navigate(AppRoute.VideoPlayer(path, name))
                            },
                            onOpenAudio = { path, name ->
                                navController.navigate(AppRoute.AudioPlayer(path, name))
                            },
                            onOpenZip = { path, name ->
                                navController.navigate(AppRoute.ZipViewer(path, name))
                            },
                            onOpenApk = { path, name ->
                                navController.navigate(AppRoute.ApkViewer(path, name))
                            }
                        )
                    }

                    composable<AppRoute.Apps> {
                        AppsManagerScreen(
                            onBack = { navController.popBackStack() },
                            onInspectApk = { f ->
                                navController.navigate(AppRoute.ApkViewer(f.absolutePath, f.name))
                            },
                            onBrowseArchive = { f ->
                                navController.navigate(AppRoute.ZipViewer(f.absolutePath, f.name))
                            },
                            onToast = { msg -> mainViewModel.showToast(msg) }
                        )
                    }

                    composable<AppRoute.Send> { backStackEntry ->
                        val route = backStackEntry.toRoute<AppRoute.Send>()
                        val pickedJson by backStackEntry.savedStateHandle
                            .getStateFlow<String?>("picked_items_json", null)
                            .collectAsStateWithLifecycle()

                        val pickedItems = pickedJson?.let { raw ->
                            try {
                                shareJson.decodeFromString<List<ShareQueuedItem>>(raw)
                            } catch (_: Throwable) {
                                null
                            }
                        }

                        SendScreen(
                            initialPaths = route.initialPaths,
                            intakeNonce = maxOf(route.intakeNonce, externalShareNonce),
                            pickedItemsResult = pickedItems,
                            onClearPickedResult = {
                                backStackEntry.savedStateHandle["picked_items_json"] = null
                            },
                            onBack = { navController.popBackStack() },
                            onPickItems = { preselected ->
                                val json = try {
                                    shareJson.encodeToString(preselected)
                                } catch (_: Throwable) {
                                    "[]"
                                }
                                navController.navigate(AppRoute.PickFiles(preselectedJson = json))
                            }
                        )
                    }

                    composable<AppRoute.Receive> {
                        ReceiveScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<AppRoute.PickFiles> { backStackEntry ->
                        val route = backStackEntry.toRoute<AppRoute.PickFiles>()
                        val preselected = try {
                            shareJson.decodeFromString<List<ShareQueuedItem>>(route.preselectedJson)
                        } catch (_: Throwable) {
                            emptyList()
                        }
                        PickFilesScreen(
                            preselectedItems = preselected,
                            onBack = { navController.popBackStack() },
                            onDone = { selected ->
                                val json = try {
                                    shareJson.encodeToString(selected)
                                } catch (_: Throwable) {
                                    "[]"
                                }
                                navController.previousBackStackEntry?.savedStateHandle?.set(
                                    "picked_items_json",
                                    json
                                )
                                navController.popBackStack()
                            }
                        )
                    }

                    composable<AppRoute.TextViewer> { backStackEntry ->
                        val route = backStackEntry.toRoute<AppRoute.TextViewer>()
                        TextViewerScreen(
                            path = route.path,
                            name = route.name,
                            edit = route.edit,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<AppRoute.ImageViewer> { backStackEntry ->
                        val route = backStackEntry.toRoute<AppRoute.ImageViewer>()
                        ImageViewerScreen(
                            path = route.path,
                            name = route.name,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<AppRoute.VideoPlayer> { backStackEntry ->
                        val route = backStackEntry.toRoute<AppRoute.VideoPlayer>()
                        VideoPlayerScreen(
                            path = route.path,
                            name = route.name,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<AppRoute.AudioPlayer> { backStackEntry ->
                        val route = backStackEntry.toRoute<AppRoute.AudioPlayer>()
                        AudioPlayerScreen(
                            path = route.path,
                            name = route.name,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<AppRoute.ZipViewer> { backStackEntry ->
                        val route = backStackEntry.toRoute<AppRoute.ZipViewer>()
                        ZipViewerScreen(
                            path = route.path,
                            name = route.name,
                            onBack = { navController.popBackStack() },
                            onOpenText = { p, n, edit ->
                                navController.navigate(AppRoute.TextViewer(p, n, edit))
                            },
                            onOpenImage = { p, n ->
                                navController.navigate(AppRoute.ImageViewer(p, n))
                            },
                            onOpenVideo = { p, n ->
                                navController.navigate(AppRoute.VideoPlayer(p, n))
                            },
                            onOpenAudio = { p, n ->
                                navController.navigate(AppRoute.AudioPlayer(p, n))
                            },
                            onOpenApk = { p, n ->
                                navController.navigate(AppRoute.ApkViewer(p, n))
                            },
                            onOpenArchive = { p, n ->
                                navController.navigate(AppRoute.ZipViewer(p, n))
                            }
                        )
                    }

                    composable<AppRoute.ApkViewer> { backStackEntry ->
                        val route = backStackEntry.toRoute<AppRoute.ApkViewer>()
                        ApkViewerScreen(
                            path = route.path,
                            name = route.name,
                            onBack = { navController.popBackStack() },
                            onBrowseContents = { p, n ->
                                navController.navigate(AppRoute.ZipViewer(p, n))
                            }
                        )
                    }
                }

                apkInstallState?.let { installDialogState ->
                    ApkInstallPopupDialog(
                        state = installDialogState,
                        onOpenApp = { ApkInstallController.openInstalledApp(hostCtx) },
                        onDone = { ApkInstallController.dismiss() },
                        onRetry = { ApkInstallController.retry(hostCtx) },
                        onOpenPermissionSettings = { ApkInstallController.openPermissionSettings(hostCtx) }
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        FileTaskManager.onAppForeground()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        FileTaskManager.onAppBackground()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            FileTaskManager.onAppBackground()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when {
            ShareIntakeHelper.isShareIntent(intent) -> {
                lifecycleScope.launch {
                    ShareIntakeHelper.ingestIntent(applicationContext, intent)
                }
            }
            ExternalIntentRouter.isViewIntent(intent) -> {
                lifecycleScope.launch {
                    ExternalIntentRouter.ingest(applicationContext, intent)
                }
            }
        }
    }
}
