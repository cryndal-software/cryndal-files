/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cryndal.files.R
import com.cryndal.files.data.ApkInstaller
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.InstallOutcome
import com.cryndal.files.data.MediaCategory
import com.cryndal.files.data.PrivilegedFs
import com.cryndal.files.data.RootHelper
import com.cryndal.files.service.FileTaskManager
import com.cryndal.files.shizuku.ShizukuManager
import com.cryndal.files.ui.components.TextPromptDialog
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.cryndal.files.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class PromptKind {
    SEARCH, NEW_FOLDER, NEW_FILE, RENAME, ZIP, UNZIP, EXTRACT_TO
}

private data class ActivePrompt(
    val kind: PromptKind,
    val title: String,
    val initial: String,
    val targetFile: File? = null
)

@Composable
fun HomeAndBrowserScreen(
    viewModel: MainViewModel,
    onNavigateToSend: (List<String>) -> Unit,
    onNavigateToReceive: () -> Unit,
    onNavigateToApps: () -> Unit,
    onOpenText: (path: String, name: String, edit: Boolean) -> Unit,
    onOpenImage: (path: String, name: String) -> Unit,
    onOpenVideo: (path: String, name: String) -> Unit,
    onOpenAudio: (path: String, name: String) -> Unit,
    onOpenZip: (path: String, name: String) -> Unit,
    onOpenApk: (path: String, name: String) -> Unit
) {
    val st by viewModel.state.collectAsStateWithLifecycle()
    val activeTask by FileTaskManager.taskState.collectAsStateWithLifecycle()
    val shizukuStatus by ShizukuManager.status.collectAsStateWithLifecycle()

    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    var showMenuSheet by remember { mutableStateOf(false) }
    var showFeaturesDialog by remember { mutableStateOf(false) }
    var showNewMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var activePrompt by remember { mutableStateOf<ActivePrompt?>(null) }
    var actionTargetFile by remember { mutableStateOf<File?>(null) }
    var apkQuickTarget by remember { mutableStateOf<File?>(null) }
    var archiveQuickTarget by remember { mutableStateOf<File?>(null) }
    var checksumTarget by remember { mutableStateOf<File?>(null) }
    var propertiesFile by remember { mutableStateOf<File?>(null) }
    var deleteConfirmFiles by remember { mutableStateOf<List<File>?>(null) }

    val legacyPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onResumeRefresh()
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onResumeRefresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(st.toastMessage) {
        st.toastMessage?.let { msg ->
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    BackHandler(enabled = drawerState.isOpen || st.selectionMode || st.searchMode || !st.homeMode) {
        if (drawerState.isOpen) {
            scope.launch { drawerState.close() }
        } else {
            viewModel.goUp()
        }
    }

    fun openAllFilesSettings() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                ctx.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:${ctx.packageName}")
                    )
                )
            } catch (_: Exception) {
                try {
                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Exception) {
                    viewModel.showToast("Settings could not be opened")
                }
            }
        } else {
            legacyPermLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    fun installApkFile(f: File) {
        scope.launch {
            viewModel.showToast("Preparing ${f.name}…")
            when (val outcome = ApkInstaller.installPackage(ctx, f)) {
                is InstallOutcome.Success -> viewModel.showToast(outcome.message)
                is InstallOutcome.ConfirmationLaunched -> viewModel.showToast(outcome.message)
                is InstallOutcome.NeedsPermission -> viewModel.showToast(outcome.message)
                is InstallOutcome.Error -> viewModel.showToast(outcome.message)
            }
        }
    }

    fun openFileWithIntent(f: File) {
        scope.launch {
            val actual = withContext(Dispatchers.IO) {
                PrivilegedFs.materializeForRead(f.absolutePath, ctx.cacheDir)
            }
            val mime = FileUtils.mime(actual)
            val uri = FileProviderLite.uriFor(ctx, actual)
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    clipData = ClipData.newRawUri(actual.name, uri)
                } catch (_: Exception) {
                }
            }
            try {
                ctx.startActivity(Intent.createChooser(i, "Open"))
            } catch (_: Exception) {
                viewModel.showToast("No app to open ($mime)")
            }
        }
    }

    fun openFile(f: File) {
        val meta = st.entryMeta[f.absolutePath]
        if (meta?.isDirectory == true) {
            viewModel.openDir(f)
            return
        }
        val hexInspectExts = setOf("dex", "so", "arsc", "rsa", "dsa", "prof", "profm", "bin", "dat", "class", "o", "a", "wasm")
        when {
            FileUtils.isApk(f) -> apkQuickTarget = f
            FileUtils.isSupportedArchive(f) -> archiveQuickTarget = f
            FileUtils.isImage(f) -> {
                val galleryPaths = st.entries
                    .filter { entry ->
                        st.entryMeta[entry.absolutePath]?.isDirectory != true && FileUtils.isImage(entry)
                    }
                    .map { it.absolutePath }
                ImageGallerySession.setGallery(galleryPaths)
                onOpenImage(f.absolutePath, f.name)
            }
            FileUtils.isVideo(f) -> {
                scope.launch {
                    val actual = withContext(Dispatchers.IO) {
                        PrivilegedFs.materializeForRead(f.absolutePath, ctx.cacheDir)
                    }
                    onOpenVideo(actual.absolutePath, f.name)
                }
            }
            FileUtils.isAudio(f) -> {
                scope.launch {
                    val actual = withContext(Dispatchers.IO) {
                        PrivilegedFs.materializeForRead(f.absolutePath, ctx.cacheDir)
                    }
                    onOpenAudio(actual.absolutePath, f.name)
                }
            }
            FileUtils.isCodeFile(f) -> {
                com.cryndal.files.data.CodeEditorTargetSession.remove(f.absolutePath)
                onOpenText(f.absolutePath, f.name, true)
            }
            FileUtils.isTextFile(f) -> {
                com.cryndal.files.data.CodeEditorTargetSession.remove(f.absolutePath)
                onOpenText(f.absolutePath, f.name, false)
            }
            FileUtils.ext(f) in hexInspectExts -> {
                com.cryndal.files.data.CodeEditorTargetSession.remove(f.absolutePath)
                onOpenText(f.absolutePath, f.name, false)
            }
            else -> {
                val mime = FileUtils.mime(f)
                val probe = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(f), mime)
                val hasExternal = runCatching {
                    ctx.packageManager.queryIntentActivities(probe, 0).isNotEmpty()
                }.getOrDefault(false)
                if (hasExternal && mime != "*/*") {
                    openFileWithIntent(f)
                } else {
                    com.cryndal.files.data.CodeEditorTargetSession.remove(f.absolutePath)
                    onOpenText(f.absolutePath, f.name, false)
                }
            }
        }
    }

    fun shareFiles(files: List<File>) {
        scope.launch {
            val uris = ArrayList<Uri>()
            withContext(Dispatchers.IO) {
                for (f in files) {
                    val isDir = st.entryMeta[f.absolutePath]?.isDirectory ?: f.isDirectory
                    if (!isDir) {
                        val actual = PrivilegedFs.materializeForRead(f.absolutePath, ctx.cacheDir)
                        uris.add(FileProviderLite.uriFor(ctx, actual))
                    }
                }
            }
            if (uris.isEmpty()) {
                viewModel.showToast("Folders cannot be shared")
                return@launch
            }
            val send = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    putExtra(Intent.EXTRA_STREAM, uris[0])
                    type = FileUtils.mime(files.first())
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    type = "*/*"
                }
            }
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try {
                ctx.startActivity(Intent.createChooser(send, "Share"))
            } catch (_: Exception) {
                viewModel.showToast("Could not share")
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = c.bg,
                modifier = Modifier.width(300.dp)
            ) {
                BookmarksDrawerContent(
                    homeDir = st.homeDir,
                    diskPath = st.homeStats.diskPath,
                    hideRoot = st.hideRoot,
                    bookmarks = st.bookmarks,
                    onAddBookmark = { viewModel.addCurrentBookmark() },
                    onRemoveBookmark = { viewModel.removeBookmark(it) },
                    onClose = { scope.launch { drawerState.close() } },
                    onOpenDir = { viewModel.openDir(it) },
                    onOpenData = { viewModel.openAndroidData() },
                    onOpenObb = { viewModel.openAndroidObb() },
                    onOpenRootManager = { viewModel.setShowRootManagerDialog(true) },
                    onOpenRecent = { viewModel.showRecent() },
                    onOpenDebugLog = { viewModel.openDebugLog() },
                    onToast = { viewModel.showToast(it) }
                )
            }
        }
    ) {
        Scaffold(
            containerColor = c.bg,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.bg)
                        .statusBarsPadding()
                ) {
                    // Clean Redesigned Top Bar (No duplicate 3-dot overflow menu!)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.size(48.dp).testTag("btn_menu")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_menu_w),
                                contentDescription = "Bookmarks & Locations",
                                tint = c.iconDefault,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { scope.launch { drawerState.open() } }
                                .padding(horizontal = 4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = st.topTitle,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    painter = painterResource(R.drawable.ic_dropdown_w),
                                    contentDescription = "Locations",
                                    tint = c.iconDefault,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Text(
                                text = st.topSub,
                                fontSize = 12.sp,
                                color = c.textSecondary,
                                maxLines = 1
                            )
                        }

                        // Compact Root / Shizuku / R-O / R-W indicator pill in top bar (only on real system or restricted folders)
                        val mount = st.mountInfo
                        val isPrivilegedFolder = !st.homeMode && (
                            RootHelper.isSystemPath(st.currentDir.absolutePath) ||
                                PrivilegedFs.isAndroidDataOrObb(st.currentDir.absolutePath)
                        )
                        if (isPrivilegedFolder) {
                            val isRo = mount?.isReadOnly == true
                            val badgeText = buildString {
                                if (PrivilegedFs.isAndroidDataOrObb(st.currentDir.absolutePath) && shizukuStatus.serviceBound) {
                                    append("SHIZUKU")
                                } else if (st.rootAvailable) {
                                    append("ROOT")
                                } else {
                                    append("SYSTEM")
                                }
                                append(if (isRo) " • R/O" else " • R/W")
                            }
                            val pillColor = when {
                                isRo -> c.orange
                                st.rootAvailable || shizukuStatus.serviceBound -> c.green
                                else -> c.teal
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(pillColor.copy(alpha = 0.14f))
                                    .border(1.dp, pillColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                    .clickable { viewModel.setShowRootManagerDialog(true) }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                    .testTag("top_mount_badge")
                            ) {
                                Text(
                                    text = badgeText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = pillColor,
                                    maxLines = 1
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                        }

                        IconButton(
                            onClick = {
                                val root = if (st.homeMode) st.homeDir else st.currentDir
                                activePrompt = ActivePrompt(
                                    kind = PromptKind.SEARCH,
                                    title = "Search (${root.name.ifEmpty { "/" }})",
                                    initial = ""
                                )
                            },
                            modifier = Modifier.size(48.dp).testTag("btn_search_top")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_search),
                                contentDescription = "Search",
                                tint = c.iconDefault,
                                modifier = Modifier.size(21.dp)
                            )
                        }

                        IconButton(
                            onClick = { viewModel.toggleGridMode(openHomeIfInHome = false) },
                            modifier = Modifier.size(48.dp).testTag("btn_view_top")
                        ) {
                            Icon(
                                painter = painterResource(if (st.gridMode) R.drawable.ic_list_w else R.drawable.ic_grid_w),
                                contentDescription = if (st.gridMode) "Switch to list view" else "Switch to grid view",
                                tint = c.iconDefault,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Secondary breadcrumb row (shown cleanly when browsing)
                    if (!st.homeMode) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, end = 6.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    if (!viewModel.goUp()) {
                                        viewModel.showToast("Already at Home")
                                    }
                                },
                                modifier = Modifier.size(48.dp).testTag("btn_back_up")
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_back),
                                    contentDescription = "Up",
                                    tint = c.iconDefault,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = st.crumbTitle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                            )
                            IconButton(
                                onClick = { viewModel.refreshCurrentDir() },
                                modifier = Modifier.size(48.dp).testTag("btn_refresh")
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_refresh_w),
                                    contentDescription = "Refresh",
                                    tint = c.iconDefault,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Floating live mini progress bar when backgrounded!
                    val task = activeTask
                    AnimatedVisibility(visible = task != null && task.isRunning && task.isBackgrounded) {
                        if (task != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(c.card)
                                    .border(1.dp, c.teal.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                                    .clickable { FileTaskManager.setBackgrounded(false) }
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                                    .testTag("task_mini_bar"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${task.title} (${if (task.progressPercent >= 0) "${task.progressPercent}%" else "…"})",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    if (task.progressPercent >= 0) {
                                        LinearProgressIndicator(
                                            progress = { task.progressPercent / 100f },
                                            color = c.teal,
                                            trackColor = c.progressTrack,
                                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            color = c.teal,
                                            trackColor = c.progressTrack,
                                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                                        )
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "View",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.teal
                                )
                            }
                        }
                    }

                    // Persistent Mini Audio Player Bar when audio is active
                    MiniAudioPlayerBar(
                        onOpenFullPlayer = { p, n -> onOpenAudio(p, n) }
                    )

                    // Redesigned 5-slot Bottom Navigation & Action Dock
                    Surface(
                        color = c.card,
                        shadowElevation = 10.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(width = 0.5.dp, color = c.cardBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .height(62.dp)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            // 1. New
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                DockNavItem(
                                    label = "New",
                                    iconRes = R.drawable.ic_plus_w,
                                    active = showNewMenu,
                                    onClick = { showNewMenu = true },
                                    modifier = Modifier.fillMaxWidth().testTag("nav_new")
                                )
                                DropdownMenu(
                                    expanded = showNewMenu,
                                    onDismissRequest = { showNewMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("New folder") },
                                        onClick = {
                                            showNewMenu = false
                                            activePrompt = ActivePrompt(PromptKind.NEW_FOLDER, "New folder", "")
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("New code / text file") },
                                        onClick = {
                                            showNewMenu = false
                                            activePrompt = ActivePrompt(PromptKind.NEW_FILE, "New file name (e.g., main.kt)", "")
                                        }
                                    )
                                }
                            }

                            // 2. Sort
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                DockNavItem(
                                    label = "Sort",
                                    iconRes = R.drawable.ic_list_w,
                                    active = showSortMenu,
                                    onClick = { showSortMenu = true },
                                    modifier = Modifier.fillMaxWidth().testTag("nav_sort")
                                )
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false }
                                ) {
                                    listOf("By name", "By size", "By date", "By type").forEachIndexed { idx, lbl ->
                                        DropdownMenuItem(
                                            text = { Text((if (st.sortMode == idx) "✓ " else "") + lbl) },
                                            onClick = {
                                                viewModel.setSortMode(idx)
                                                showSortMenu = false
                                            }
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text(if (st.sortAsc) "✓ Ascending ↑" else "✓ Descending ↓") },
                                        onClick = {
                                            viewModel.toggleSortOrder()
                                            showSortMenu = false
                                        }
                                    )
                                }
                            }

                            // 3. HOME (Center button! Elevated thumb-friendly pill)
                            CenterHomeNavItem(
                                active = st.homeMode,
                                onClick = { viewModel.showHome() },
                                modifier = Modifier.weight(1.15f).testTag("nav_home")
                            )

                            // 4. Files (Directly on the right of Home!)
                            DockNavItem(
                                label = "Files",
                                iconRes = R.drawable.ic_allfiles_w,
                                active = !st.homeMode && st.categoryMode == null,
                                onClick = {
                                    if (st.homeMode || st.categoryMode != null) viewModel.openDir(st.homeDir)
                                    else viewModel.refreshCurrentDir()
                                },
                                modifier = Modifier.weight(1f).testTag("nav_files")
                            )

                            // 5. Menu
                            DockNavItem(
                                label = "Menu",
                                iconRes = R.drawable.ic_menu_w,
                                active = showMenuSheet,
                                onClick = { showMenuSheet = true },
                                modifier = Modifier.weight(1f).testTag("nav_more")
                            )
                        }
                    }
                }
            }
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                val activePage = if (st.homeMode) null else st.browserPage
                AnimatedContent(
                    targetState = activePage,
                    contentKey = { it?.transitionKey ?: "HOME" },
                    transitionSpec = {
                        val oldPage = initialState
                        val newPage = targetState
                        when {
                            oldPage == null && newPage != null -> {
                                // Home -> Storage / Category / Folder
                                (slideInHorizontally(tween(210, easing = FastOutSlowInEasing)) { it / 5 } +
                                    fadeIn(tween(190, easing = FastOutSlowInEasing))) togetherWith
                                    (slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -it / 10 } +
                                        fadeOut(tween(140)))
                            }
                            oldPage != null && newPage == null -> {
                                // Storage / Category / Folder -> Home
                                (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { -it / 8 } +
                                    fadeIn(tween(180, easing = FastOutSlowInEasing))) togetherWith
                                    (slideOutHorizontally(tween(190, easing = FastOutSlowInEasing)) { it / 4 } +
                                        fadeOut(tween(140)))
                            }
                            oldPage != null && newPage != null -> {
                                val openingDeeper = newPage.depth > oldPage.depth ||
                                    (newPage.depth == oldPage.depth && newPage.dirPath.length >= oldPage.dirPath.length)
                                if (openingDeeper) {
                                    (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { it / 4 } +
                                        fadeIn(tween(170))) togetherWith
                                        (slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -it / 6 } +
                                            fadeOut(tween(130)))
                                } else {
                                    (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { -it / 4 } +
                                        fadeIn(tween(170))) togetherWith
                                        (slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { it / 4 } +
                                            fadeOut(tween(130)))
                                }
                            }
                            else -> fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                        }
                    },
                    label = "unified_home_folder_transition"
                ) { page ->
                    if (page == null) {
                        HomeDashboard(
                            stats = st.homeStats,
                            homeDir = st.homeDir,
                            rootActive = st.rootAvailable,
                            shizukuReady = shizukuStatus.serviceBound,
                            onOpenDir = { viewModel.openDir(it) },
                            onOpenCategory = { viewModel.openCategory(it) },
                            onOpenApps = onNavigateToApps,
                            onOpenData = { viewModel.openAndroidData() },
                            onOpenObb = { viewModel.openAndroidObb() },
                            onOpenRootDir = { viewModel.openRootDir() },
                            onNoDisk = { viewModel.showToast("No external disk found") },
                            onOpenSend = { onNavigateToSend(emptyList()) },
                            onOpenReceive = onNavigateToReceive
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            val cat = page.categoryMode
                            if (cat != null) {
                                CategoryHeaderPill(
                                    category = cat,
                                    count = page.entries.size,
                                    onRefresh = { viewModel.openCategory(cat) },
                                    onClose = { viewModel.showHome() }
                                )
                            }
                            FileBrowserContent(
                                entries = page.entries,
                                entryMeta = page.entryMeta,
                                selectedPaths = st.selectedPaths,
                                selectionMode = st.selectionMode,
                                gridMode = st.gridMode,
                                searchMode = page.searchMode,
                                searchBannerText = page.searchBannerText,
                                privilegedAccessHint = page.privilegedAccessHint,
                                clipboardCount = st.clipboardPaths.size,
                                clipboardCut = st.clipboardCut,
                                isLoading = page.isLoading,
                                onPaste = {
                                    ensureNotificationPermission()
                                    viewModel.doPaste()
                                },
                                onClearClipboard = { viewModel.clearClipboard() },
                                onCloseSearch = { viewModel.exitSearch() },
                                onConnectShizuku = { viewModel.requestShizukuAccess() },
                                onOpenRootManager = { viewModel.setShowRootManagerDialog(true) },
                                onItemClick = { f ->
                                    if (st.selectionMode) {
                                        viewModel.toggleSelect(f)
                                    } else {
                                        openFile(f)
                                    }
                                },
                                onItemLongClick = { f -> actionTargetFile = f },
                                onThumbnailClick = { f -> viewModel.toggleSelect(f) },
                                onCopySelected = { viewModel.copySelected(cut = false) },
                                onCutSelected = { viewModel.copySelected(cut = true) },
                                onDeleteSelected = {
                                    deleteConfirmFiles = st.selectedPaths.map { File(it) }
                                },
                                onRenameSelected = {
                                    val single = st.selectedPaths.firstOrNull()?.let { File(it) }
                                    if (single != null) {
                                        activePrompt = ActivePrompt(PromptKind.RENAME, "Rename", single.name, single)
                                    }
                                },
                                onShareSelected = {
                                    shareFiles(st.selectedPaths.map { File(it) })
                                },
                                onInfoSelected = {
                                    val single = st.selectedPaths.firstOrNull()?.let { File(it) }
                                    if (single != null) propertiesFile = single
                                },
                                onZipSelected = {
                                    val items = st.selectedPaths.map { File(it) }
                                    if (items.isNotEmpty()) {
                                        val baseName = if (items.size == 1) {
                                            val first = items[0]
                                            val isDir = page.entryMeta[first.absolutePath]?.isDirectory ?: first.isDirectory
                                            val nm = first.name
                                            val dot = nm.lastIndexOf('.')
                                            if (dot > 0 && !isDir) nm.substring(0, dot) else nm
                                        } else "archive"
                                        activePrompt = ActivePrompt(PromptKind.ZIP, "Archive name (.zip or .7z)", "$baseName.zip")
                                    }
                                },
                                onUnzipSelected = {
                                    val single = st.selectedPaths.firstOrNull()?.let { File(it) }
                                    if (single != null && FileUtils.isSupportedArchive(single)) {
                                        val base = FileUtils.archiveBaseName(single.name)
                                        activePrompt = ActivePrompt(PromptKind.UNZIP, "Where to extract (folder name)", base, single)
                                    }
                                },
                                onSelectAll = { viewModel.selectAll() },
                                onExitSelection = { viewModel.exitSelection() },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }

    // ---------- Bottom Sheets & Dialogs ----------

    if (showMenuSheet) {
        MenuBottomSheet(
            sortMode = st.sortMode,
            sortAsc = st.sortAsc,
            gridMode = st.gridMode,
            showHidden = st.showHidden,
            themeMode = st.themeMode,
            rootActive = st.rootAvailable,
            shizukuReady = shizukuStatus.serviceBound,
            inHome = st.homeMode,
            onDismiss = { showMenuSheet = false },
            onSelectSort = { viewModel.setSortMode(it) },
            onToggleSortAsc = { viewModel.toggleSortOrder() },
            onNewFolder = { activePrompt = ActivePrompt(PromptKind.NEW_FOLDER, "New folder", "") },
            onNewFile = { activePrompt = ActivePrompt(PromptKind.NEW_FILE, "New file name (e.g., main.kt)", "") },
            onToggleGrid = { viewModel.toggleGridMode(openHomeIfInHome = true) },
            onToggleHidden = { viewModel.toggleShowHidden() },
            onOpenBookmarks = { scope.launch { drawerState.open() } },
            onOpenRootManager = { viewModel.setShowRootManagerDialog(true) },
            onOpenAndroidData = { viewModel.openAndroidData() },
            onOpenAndroidObb = { viewModel.openAndroidObb() },
            onStorageInfo = { viewModel.showStorageInfo() },
            onAbout = { viewModel.setShowAbout(true) },
            onFeatures = { showFeaturesDialog = true },
            onBugReport = { sendBugReportEmail(ctx) },
            onStorageAccess = { openAllFilesSettings() },
            onDebugLog = { viewModel.openDebugLog() },
            onSendFolder = { onNavigateToSend(listOf(st.currentDir.absolutePath)) },
            onCheckUpdates = { viewModel.checkUpdates(manual = true) },
            onSelectTheme = { viewModel.setThemeMode(it) }
        )
    }

    actionTargetFile?.let { f ->
        FileActionBottomSheet(
            file = f,
            meta = st.entryMeta[f.absolutePath],
            onDismiss = { actionTargetFile = null },
            onOpen = {
                val isDir = st.entryMeta[f.absolutePath]?.isDirectory ?: f.isDirectory
                if (isDir) viewModel.openDir(f) else openFile(f)
            },
            onOpenText = { edit -> onOpenText(f.absolutePath, f.name, edit) },
            onInstallApk = { installApkFile(f) },
            onInspectApk = { onOpenApk(f.absolutePath, f.name) },
            onOpenArchive = { onOpenZip(f.absolutePath, f.name) },
            onExtractHere = {
                ensureNotificationPermission()
                val base = FileUtils.archiveBaseName(f.name)
                val parent = f.parentFile ?: st.homeDir
                val out = File(parent, base)
                if (out.exists()) {
                    activePrompt = ActivePrompt(PromptKind.EXTRACT_TO, "Folder already exists — extract as", "${base}_1", f)
                } else {
                    viewModel.extractZip(f, out, openAfter = false)
                }
            },
            onExtractToFolder = {
                val base = FileUtils.archiveBaseName(f.name)
                activePrompt = ActivePrompt(PromptKind.EXTRACT_TO, "Extract to folder", base, f)
            },
            onChecksum = { checksumTarget = f },
            onSelect = { viewModel.enterSelection(f) },
            onCopy = { viewModel.copySingle(f, cut = false) },
            onMove = { viewModel.copySingle(f, cut = true) },
            onRename = { activePrompt = ActivePrompt(PromptKind.RENAME, "Rename", f.name, f) },
            onDelete = { deleteConfirmFiles = listOf(f) },
            onShare = { shareFiles(listOf(f)) },
            onSendOverWifi = { onNavigateToSend(listOf(f.absolutePath)) },
            onZip = {
                viewModel.enterSelection(f)
                val nm = f.name
                val dot = nm.lastIndexOf('.')
                val base = if (dot > 0) nm.substring(0, dot) else nm
                activePrompt = ActivePrompt(PromptKind.ZIP, "Archive name (.zip or .7z)", "$base.zip")
            },
            onProperties = { propertiesFile = f }
        )
    }

    apkQuickTarget?.let { f ->
        ApkQuickSheet(
            file = f,
            onDismiss = { apkQuickTarget = null },
            onInstall = { installApkFile(f) },
            onInspect = { onOpenApk(f.absolutePath, f.name) },
            onBrowseContents = { onOpenZip(f.absolutePath, f.name) },
            onShare = { shareFiles(listOf(f)) },
            onSendWifi = { onNavigateToSend(listOf(f.absolutePath)) }
        )
    }

    archiveQuickTarget?.let { f ->
        ArchiveQuickSheet(
            file = f,
            onDismiss = { archiveQuickTarget = null },
            onBrowse = { onOpenZip(f.absolutePath, f.name) },
            onExtractHere = {
                ensureNotificationPermission()
                val base = FileUtils.archiveBaseName(f.name)
                val parent = f.parentFile ?: st.homeDir
                val out = File(parent, base)
                if (out.exists()) {
                    activePrompt = ActivePrompt(PromptKind.EXTRACT_TO, "Folder already exists — extract as", "${base}_1", f)
                } else {
                    viewModel.extractZip(f, out, openAfter = false)
                }
            },
            onExtractTo = {
                val base = FileUtils.archiveBaseName(f.name)
                activePrompt = ActivePrompt(PromptKind.EXTRACT_TO, "Extract to folder", base, f)
            },
            onOpenCodeEditor = { onOpenText(f.absolutePath, f.name, true) },
            onShare = { shareFiles(listOf(f)) }
        )
    }

    checksumTarget?.let { f ->
        FileChecksumDialog(
            file = f,
            onDismiss = { checksumTarget = null },
            onCopied = { viewModel.showToast(it) }
        )
    }

    activePrompt?.let { p ->
        TextPromptDialog(
            title = p.title,
            initialValue = p.initial,
            onDismiss = { activePrompt = null },
            onConfirm = { text ->
                activePrompt = null
                when (p.kind) {
                    PromptKind.SEARCH -> viewModel.doSearch(text)
                    PromptKind.NEW_FOLDER -> viewModel.createNewFolder(text)
                    PromptKind.NEW_FILE -> viewModel.createNewFile(text)
                    PromptKind.RENAME -> p.targetFile?.let { viewModel.renameFile(it, text) }
                    PromptKind.ZIP -> {
                        ensureNotificationPermission()
                        viewModel.zipFiles(st.selectedPaths.map { File(it) }, text)
                    }
                    PromptKind.UNZIP -> p.targetFile?.let { zip ->
                        if (text.isNotEmpty()) {
                            ensureNotificationPermission()
                            val base = if (st.homeMode) st.homeDir else st.currentDir
                            viewModel.extractZip(zip, File(base, text), openAfter = true)
                        }
                    }
                    PromptKind.EXTRACT_TO -> p.targetFile?.let { zip ->
                        if (text.isNotEmpty()) {
                            ensureNotificationPermission()
                            val parent = zip.parentFile ?: st.homeDir
                            viewModel.extractZip(zip, File(parent, text), openAfter = false)
                        }
                    }
                }
            }
        )
    }

    if (st.showRootManagerDialog) {
        RootManagerDialog(
            rootEnabled = st.rootEnabled,
            rootAvailable = st.rootAvailable,
            suVariant = st.suVariant,
            mountInfo = st.mountInfo,
            shizukuStatus = shizukuStatus,
            onDismiss = { viewModel.setShowRootManagerDialog(false) },
            onToggleRootEnabled = { viewModel.toggleRootEnabled(it) },
            onTestRoot = { viewModel.testRootAccess(showSuccessToast = true) },
            onOpenRootDir = { viewModel.openDir(File("/")) },
            onRemountRw = { viewModel.remountCurrentPartition(readWrite = true) },
            onRemountRo = { viewModel.remountCurrentPartition(readWrite = false) },
            onConnectShizuku = { viewModel.requestShizukuAccess() },
            onOpenShizukuApp = { viewModel.openShizukuApp() },
            onOpenAndroidData = { viewModel.openAndroidData() },
            onOpenAndroidObb = { viewModel.openAndroidObb() }
        )
    }

    val task = activeTask
    if (task != null && task.isRunning && !task.isBackgrounded) {
        TaskProgressDialog(
            task = task,
            onToggleKeepScreenOn = { FileTaskManager.setKeepScreenOn(it) },
            onRunInBackground = {
                ensureNotificationPermission()
                FileTaskManager.setBackgrounded(true)
            },
            onCancel = { FileTaskManager.cancelCurrent() }
        )
    }

    propertiesFile?.let { f ->
        FilePropertiesDialog(file = f, meta = st.entryMeta[f.absolutePath], onDismiss = { propertiesFile = null })
    }

    deleteConfirmFiles?.let { files ->
        val msg = if (files.size == 1) {
            "'${files[0].name}' will be permanently deleted. Cannot be undone."
        } else {
            "${files.size} items will be permanently deleted. Cannot be undone."
        }
        AlertDialog(
            onDismissRequest = { deleteConfirmFiles = null },
            title = { Text("Delete?") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = {
                    val targets = files
                    deleteConfirmFiles = null
                    viewModel.deleteFiles(targets)
                }) { Text("Delete", color = c.red) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmFiles = null }) { Text("Cancel") }
            }
        )
    }

    if (st.showStoragePermissionDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissStoragePermissionDialog() },
            title = { Text("Storage permission needed") },
            text = {
                Text(
                    "File manager needs to view, copy, delete and create all files on phone. " +
                        "'Access to manage all files' permission needed.\n\nFind Cryndal Files on the next screen " +
                        "and turn 'Access to manage all files' on."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.dismissStoragePermissionDialog()
                    openAllFilesSettings()
                }) { Text("Grant permission") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissStoragePermissionDialog() }) { Text("Later") }
            }
        )
    }

    if (st.showNoRootDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissNoRootDialog() },
            title = { Text("Root access needed for /") },
            text = {
                Text(
                    "Android does not let an unprivileged app read system folders (/) without root.\n\n" +
                        "If your device is rooted (Magisk / KernelSU / APatch), open Root Manager to grant/test root. " +
                        "For Android/data & obb without root, you can use Shizuku."
                )
            },
            dismissButton = {
                TextButton(onClick = { viewModel.toggleHideRoot() }) { Text("Hide Root") }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        viewModel.dismissNoRootDialog()
                        viewModel.setShowRootManagerDialog(true)
                    }) { Text("Root Manager", color = c.teal, fontWeight = FontWeight.Bold) }
                    TextButton(onClick = { viewModel.dismissNoRootDialog() }) { Text("OK") }
                }
            }
        )
    }

    if (st.showAboutDialog) {
        AboutDialog(
            hideRoot = st.hideRoot,
            onToggleHideRoot = { viewModel.toggleHideRoot() },
            onDismiss = { viewModel.setShowAbout(false) }
        )
    }

    if (showFeaturesDialog) {
        FeaturesDialog(onDismiss = { showFeaturesDialog = false })
    }

    st.storageInfoText?.let { info ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissStorageInfo() },
            title = { Text("Storage") },
            text = { Text(info) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissStorageInfo() }) { Text("OK") }
            }
        )
    }

    st.debugLogText?.let { logText ->
        DebugLogDialog(
            logText = logText,
            onClear = { viewModel.clearDebugLog() },
            onDismiss = { viewModel.dismissDebugLog() },
            onCopied = { viewModel.showToast("Log copied") }
        )
    }

    st.pendingUpdate?.let { info ->
        UpdateAvailableDialog(
            info = info,
            onDownload = { viewModel.downloadUpdate(info) },
            onDismiss = { viewModel.dismissUpdateDialog() }
        )
    }

    st.busyMessage?.let { BusyDialog(message = it) }
    st.updateProgress?.let { BusyDialog(message = "Downloading update", progress = it) }
}

@Composable
private fun DockNavItem(
    label: String,
    @DrawableRes iconRes: Int,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    val tint = if (active) c.teal else c.navIcon
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (active) c.teal.copy(alpha = 0.14f) else Color.Transparent)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = tint,
            maxLines = 1
        )
    }
}

@Composable
private fun CenterHomeNavItem(
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (active) c.teal else c.teal.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_home_w),
                contentDescription = "Home",
                tint = if (active) Color.White else c.teal,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Home",
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) c.teal else c.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun CategoryHeaderPill(
    category: MediaCategory,
    count: Int,
    onRefresh: () -> Unit,
    onClose: () -> Unit
) {
    val c = LocalCryndalColors.current
    Surface(
        color = c.card,
        border = androidx.compose.foundation.BorderStroke(1.dp, c.divider),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(c.teal.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(
                        when (category) {
                            MediaCategory.AUDIO -> R.drawable.ic_music_w
                            MediaCategory.VIDEO -> R.drawable.ic_video_w
                            MediaCategory.IMAGE -> R.drawable.ic_image_w
                            MediaCategory.DOC -> R.drawable.ic_doc_w
                            MediaCategory.RECENT -> R.drawable.ic_clock_w
                        }
                    ),
                    contentDescription = category.label,
                    tint = c.teal,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${category.label} across All Storage & SD Card",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$count items found",
                    fontSize = 11.sp,
                    color = c.textSecondary
                )
            }
            IconButton(
                onClick = onRefresh,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh_w),
                    contentDescription = "Refresh",
                    tint = c.teal,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close_w),
                    contentDescription = "Close",
                    tint = c.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
