/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.cryndal.files.ui.navigation.AppRoute
import com.cryndal.files.ui.screens.ApkViewerScreen
import com.cryndal.files.ui.screens.HomeAndBrowserScreen
import com.cryndal.files.ui.screens.ImageViewerScreen
import com.cryndal.files.ui.screens.PickFilesScreen
import com.cryndal.files.ui.screens.ReceiveScreen
import com.cryndal.files.ui.screens.SendScreen
import com.cryndal.files.ui.screens.TextViewerScreen
import com.cryndal.files.ui.screens.ZipViewerScreen
import com.cryndal.files.ui.theme.CryndalFilesTheme
import com.cryndal.files.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val mainViewModel: MainViewModel = viewModel()
            val mainState by mainViewModel.state.collectAsStateWithLifecycle()

            CryndalFilesTheme(themeMode = mainState.themeMode) {
                val navController = rememberNavController()
                NavHost(
                    navController = navController,
                    startDestination = AppRoute.HomeBrowser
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
                            onOpenText = { path, name, edit ->
                                navController.navigate(AppRoute.TextViewer(path, name, edit))
                            },
                            onOpenImage = { path, name ->
                                navController.navigate(AppRoute.ImageViewer(path, name))
                            },
                            onOpenZip = { path, name ->
                                navController.navigate(AppRoute.ZipViewer(path, name))
                            },
                            onOpenApk = { path, name ->
                                navController.navigate(AppRoute.ApkViewer(path, name))
                            }
                        )
                    }

                    composable<AppRoute.Send> { backStackEntry ->
                        val route = backStackEntry.toRoute<AppRoute.Send>()
                        val pickedPaths by backStackEntry.savedStateHandle
                            .getStateFlow<ArrayList<String>?>("picked_paths", null)
                            .collectAsStateWithLifecycle()

                        SendScreen(
                            initialPaths = route.initialPaths,
                            pickedPathsResult = pickedPaths,
                            onClearPickedResult = {
                                backStackEntry.savedStateHandle["picked_paths"] = null
                            },
                            onBack = { navController.popBackStack() },
                            onPickFiles = { preselected ->
                                navController.navigate(AppRoute.PickFiles(preselected))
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
                        PickFilesScreen(
                            preselectedPaths = route.preselectedPaths,
                            onBack = { navController.popBackStack() },
                            onDone = { selected ->
                                navController.previousBackStackEntry?.savedStateHandle?.set(
                                    "picked_paths",
                                    ArrayList(selected)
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
            }
        }
    }
}
