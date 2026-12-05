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
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cryndal.files.R
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.ui.components.TextPromptDialog
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.cryndal.files.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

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
    onOpenText: (path: String, name: String, edit: Boolean) -> Unit,
    onOpenImage: (path: String, name: String) -> Unit,
    onOpenZip: (path: String, name: String) -> Unit
) {
    val st by viewModel.state.collectAsStateWithLifecycle()
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSortSubmenu by remember { mutableStateOf(false) }
    var showThemeSubmenu by remember { mutableStateOf(false) }
    var showNewMenu by remember { mutableStateOf(false) }
    var activePrompt by remember { mutableStateOf<ActivePrompt?>(null) }
    var actionTargetFile by remember { mutableStateOf<File?>(null) }
    var propertiesFile by remember { mutableStateOf<File?>(null) }
    var deleteConfirmFiles by remember { mutableStateOf<List<File>?>(null) }

    val legacyPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onResumeRefresh()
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

    fun openFileWithIntent(f: File) {
        val mime = FileUtils.mime(f)
        val uri = FileProviderLite.uriFor(ctx, f)
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                clipData = ClipData.newRawUri(f.name, uri)
            } catch (_: Exception) {}
        }
        try {
            ctx.startActivity(Intent.createChooser(i, "Open"))
        } catch (_: Exception) {
            viewModel.showToast("No app to open ($mime)")
        }
    }

    fun openFile(f: File) {
        when {
            FileUtils.isZip(f) -> onOpenZip(f.absolutePath, f.name)
            FileUtils.isImage(f) -> onOpenImage(f.absolutePath, f.name)
            FileUtils.isTextFile(f) -> onOpenText(f.absolutePath, f.name, false)
            FileUtils.isCodeFile(f) -> onOpenText(f.absolutePath, f.name, true)
            else -> openFileWithIntent(f)
        }
    }

    fun shareFiles(files: List<File>) {
        val uris = ArrayList<Uri>()
        for (f in files) {
            if (!f.isDirectory) uris.add(FileProviderLite.uriFor(ctx, f))
        }
        if (uris.isEmpty()) {
            viewModel.showToast("Folders cannot be shared")
            return
        }
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                putExtra(Intent.EXTRA_STREAM, uris[0])
                type = FileUtils.mime(files.first { !it.isDirectory })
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
                    // Main Top Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.size(48.dp).testTag("btn_menu")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_menu_w),
                                contentDescription = "Menu",
                                tint = c.iconDefault,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { scope.launch { drawerState.open() } }
                                .padding(start = 4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = st.topTitle,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.textPrimary,
                                    maxLines = 1
                                )
                                Spacer(Modifier.width(2.dp))
                                Icon(
                                    painter = painterResource(R.drawable.ic_dropdown_w),
                                    contentDescription = "Bookmarks",
                                    tint = c.iconDefault,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                text = st.topSub,
                                fontSize = 13.sp,
                                color = c.textSecondary,
                                maxLines = 1
                            )
                        }
                        IconButton(
                            onClick = {
                                val root = if (st.homeMode) st.homeDir else st.currentDir
                                activePrompt = ActivePrompt(
                                    kind = PromptKind.SEARCH,
                                    title = "Search (${root.name} inside)",
                                    initial = ""
                                )
                            },
                            modifier = Modifier.size(48.dp).testTag("btn_search_top")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_search),
                                contentDescription = "Search",
                                tint = c.iconDefault,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.size(48.dp).testTag("btn_more_top")
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_more),
                                    contentDescription = "More",
                                    tint = c.iconDefault,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            OverflowMenuDropdown(
                                expanded = showOverflowMenu,
                                sortMode = st.sortMode,
                                sortAsc = st.sortAsc,
                                gridMode = st.gridMode,
                                showHidden = st.showHidden,
                                themeMode = st.themeMode,
                                showSortSubmenu = showSortSubmenu,
                                showThemeSubmenu = showThemeSubmenu,
                                onToggleSortSubmenu = { showSortSubmenu = it },
                                onToggleThemeSubmenu = { showThemeSubmenu = it },
                                onDismiss = {
                                    showOverflowMenu = false
                                    showSortSubmenu = false
                                    showThemeSubmenu = false
                                },
                                onSelectSort = { viewModel.setSortMode(it) },
                                onToggleSortAsc = { viewModel.toggleSortOrder() },
                                onNewFolder = {
                                    activePrompt = ActivePrompt(PromptKind.NEW_FOLDER, "New folder", "")
                                },
                                onNewFile = {
                                    activePrompt = ActivePrompt(PromptKind.NEW_FILE, "New file name (e.g., note.txt)", "")
                                },
                                onToggleGrid = { viewModel.toggleGridMode(openHomeIfInHome = true) },
                                onToggleHidden = { viewModel.toggleShowHidden() },
                                onOpenBookmarks = { scope.launch { drawerState.open() } },
                                onStorageInfo = { viewModel.showStorageInfo() },
                                onAbout = { viewModel.setShowAbout(true) },
                                onStorageAccess = { openAllFilesSettings() },
                                onDebugLog = { viewModel.openDebugLog() },
                                onSendFolder = {
                                    if (st.homeMode) viewModel.showToast("Open a folder first")
                                    else onNavigateToSend(listOf(st.currentDir.absolutePath))
                                },
                                onCheckUpdates = { viewModel.checkUpdates(manual = true) },
                                onSelectTheme = { viewModel.setThemeMode(it) }
                            )
                        }
                    }

                    // Secondary breadcrumb row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .padding(horizontal = 8.dp),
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
                                contentDescription = "Back",
                                tint = c.iconDefault,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = st.crumbTitle,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { viewModel.showHome() },
                            modifier = Modifier.size(48.dp).testTag("btn_crumb_home")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_home_w),
                                contentDescription = "Home",
                                tint = c.iconDefault,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            },
            bottomBar = {
                Surface(
                    color = c.card,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .height(58.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        IconButton(
                            onClick = {
                                val root = if (st.homeMode) st.homeDir else st.currentDir
                                activePrompt = ActivePrompt(
                                    PromptKind.SEARCH,
                                    "Search (${root.name} inside)",
                                    ""
                                )
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("nav_search")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_search),
                                contentDescription = "Search",
                                tint = c.iconDefault,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.toggleGridMode() },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("nav_view")
                        ) {
                            Icon(
                                painter = painterResource(if (st.gridMode) R.drawable.ic_grid_w else R.drawable.ic_list_w),
                                contentDescription = "List or grid",
                                tint = c.iconDefault,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.showHome() },
                            modifier = Modifier.weight(1f).height(52.dp).testTag("nav_home")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_home_w),
                                contentDescription = "Home",
                                tint = c.teal,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            IconButton(
                                onClick = { showNewMenu = true },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("nav_new")
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_plus_w),
                                    contentDescription = "New folder or file",
                                    tint = c.iconDefault,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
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
                                    text = { Text("New file") },
                                    onClick = {
                                        showNewMenu = false
                                        activePrompt = ActivePrompt(PromptKind.NEW_FILE, "New file name (e.g., note.txt)", "")
                                    }
                                )
                            }
                        }
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("nav_more")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_more),
                                contentDescription = "More",
                                tint = c.iconDefault,
                                modifier = Modifier.size(22.dp)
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
                if (st.homeMode) {
                    HomeDashboard(
                        stats = st.homeStats,
                        homeDir = st.homeDir,
                        onOpenDir = { viewModel.openDir(it) },
                        onOpenRecent = { viewModel.showRecent() },
                        onOpenApps = {
                            val count = try {
                                ctx.packageManager.getInstalledApplications(0).size
                            } catch (_: Exception) {
                                0
                            }
                            viewModel.showToast("Apps: $count")
                        },
                        onOpenData = { viewModel.showToast("App data is private") },
                        onNoDisk = { viewModel.showToast("No external disk") },
                        onOpenSend = { onNavigateToSend(emptyList()) },
                        onOpenReceive = onNavigateToReceive
                    )
                } else {
                    FileBrowserContent(
                        entries = st.entries,
                        selectedPaths = st.selectedPaths,
                        selectionMode = st.selectionMode,
                        gridMode = st.gridMode,
                        searchMode = st.searchMode,
                        searchBannerText = st.searchBannerText,
                        clipboardCount = st.clipboardPaths.size,
                        clipboardCut = st.clipboardCut,
                        onPaste = { viewModel.doPaste() },
                        onClearClipboard = { viewModel.clearClipboard() },
                        onCloseSearch = { viewModel.exitSearch() },
                        onItemClick = { f ->
                            if (st.selectionMode) {
                                viewModel.toggleSelect(f)
                            } else if (f.isDirectory) {
                                viewModel.openDir(f)
                            } else {
                                openFile(f)
                            }
                        },
                        onItemLongClick = { f -> actionTargetFile = f },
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
                                    val nm = first.name
                                    val dot = nm.lastIndexOf('.')
                                    if (dot > 0 && !first.isDirectory) nm.substring(0, dot) else nm
                                } else "archive"
                                activePrompt = ActivePrompt(PromptKind.ZIP, "Zip file name", "$baseName.zip")
                            }
                        },
                        onUnzipSelected = {
                            val single = st.selectedPaths.firstOrNull()?.let { File(it) }
                            if (single != null && FileUtils.isZip(single)) {
                                val base = single.name.removeSuffix(".zip")
                                activePrompt = ActivePrompt(PromptKind.UNZIP, "Where to extract (folder name)", base, single)
                            }
                        },
                        onSelectAll = { viewModel.selectAll() },
                        onExitSelection = { viewModel.exitSelection() }
                    )
                }
            }
        }
    }

    // ---------- Dialogs ----------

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
                    PromptKind.ZIP -> viewModel.zipFiles(st.selectedPaths.map { File(it) }, text)
                    PromptKind.UNZIP -> p.targetFile?.let { zip ->
                        if (text.isNotEmpty()) {
                            val base = if (st.homeMode) st.homeDir else st.currentDir
                            viewModel.extractZip(zip, File(base, text), openAfter = true)
                        }
                    }
                    PromptKind.EXTRACT_TO -> p.targetFile?.let { zip ->
                        if (text.isNotEmpty()) {
                            val parent = zip.parentFile ?: st.homeDir
                            viewModel.extractZip(zip, File(parent, text), openAfter = false)
                        }
                    }
                }
            }
        )
    }

    actionTargetFile?.let { f ->
        FileActionsDialog(
            file = f,
            onDismiss = { actionTargetFile = null },
            onOpen = {
                if (f.isDirectory) viewModel.openDir(f) else openFile(f)
            },
            onOpenText = { edit -> onOpenText(f.absolutePath, f.name, edit) },
            onExtractHere = {
                val nm = f.name
                val base = if (nm.lowercase(Locale.US).endsWith(".zip")) nm.substring(0, nm.length - 4) else "${nm}_extracted"
                val parent = f.parentFile ?: st.homeDir
                val out = File(parent, base)
                if (out.exists()) {
                    activePrompt = ActivePrompt(PromptKind.EXTRACT_TO, "Folder already exists — extract as", "${base}_1", f)
                } else {
                    viewModel.extractZip(f, out, openAfter = false)
                }
            },
            onExtractToFolder = {
                val nm = f.name
                val base = if (nm.lowercase(Locale.US).endsWith(".zip")) nm.substring(0, nm.length - 4) else nm
                activePrompt = ActivePrompt(PromptKind.EXTRACT_TO, "Extract to folder", base, f)
            },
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
                activePrompt = ActivePrompt(PromptKind.ZIP, "Zip file name", "$base.zip")
            },
            onProperties = { propertiesFile = f }
        )
    }

    propertiesFile?.let { f ->
        FilePropertiesDialog(file = f, onDismiss = { propertiesFile = null })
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
            title = { Text("Root folder needs a rooted phone") },
            text = {
                Text(
                    "Android does not let an app read the system folders (/) without root access.\n\n" +
                        "This phone is not rooted, so there is nothing to browse here. " +
                        "If you root the phone later (Magisk or su), Cryndal Files enables root browsing automatically."
                )
            },
            dismissButton = {
                TextButton(onClick = { viewModel.toggleHideRoot() }) { Text("Hide Root") }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissNoRootDialog() }) { Text("OK") }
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
private fun OverflowMenuDropdown(
    expanded: Boolean,
    sortMode: Int,
    sortAsc: Boolean,
    gridMode: Boolean,
    showHidden: Boolean,
    themeMode: Int,
    showSortSubmenu: Boolean,
    showThemeSubmenu: Boolean,
    onToggleSortSubmenu: (Boolean) -> Unit,
    onToggleThemeSubmenu: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onSelectSort: (Int) -> Unit,
    onToggleSortAsc: () -> Unit,
    onNewFolder: () -> Unit,
    onNewFile: () -> Unit,
    onToggleGrid: () -> Unit,
    onToggleHidden: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onStorageInfo: () -> Unit,
    onAbout: () -> Unit,
    onStorageAccess: () -> Unit,
    onDebugLog: () -> Unit,
    onSendFolder: () -> Unit,
    onCheckUpdates: () -> Unit,
    onSelectTheme: (Int) -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        when {
            showSortSubmenu -> {
                DropdownMenuItem(
                    text = { Text("← Sort") },
                    onClick = { onToggleSortSubmenu(false) }
                )
                HorizontalDivider()
                listOf("By name", "By size", "By date", "By type").forEachIndexed { idx, label ->
                    DropdownMenuItem(
                        text = { Text((if (sortMode == idx) "✓ " else "") + label) },
                        onClick = {
                            onSelectSort(idx)
                            onDismiss()
                        }
                    )
                }
            }
            showThemeSubmenu -> {
                DropdownMenuItem(
                    text = { Text("← Theme") },
                    onClick = { onToggleThemeSubmenu(false) }
                )
                HorizontalDivider()
                listOf("Follow system", "Light", "Dark").forEachIndexed { idx, label ->
                    DropdownMenuItem(
                        text = { Text((if (themeMode == idx) "✓ " else "") + label) },
                        onClick = {
                            onSelectTheme(idx)
                            onDismiss()
                        }
                    )
                }
            }
            else -> {
                DropdownMenuItem(text = { Text("Sort  ▸") }, onClick = { onToggleSortSubmenu(true) })
                DropdownMenuItem(
                    text = { Text(if (sortAsc) "Order: Ascending ↑" else "Order: Descending ↓") },
                    onClick = { onToggleSortAsc(); onDismiss() }
                )
                DropdownMenuItem(text = { Text("New folder") }, onClick = { onDismiss(); onNewFolder() })
                DropdownMenuItem(text = { Text("New file") }, onClick = { onDismiss(); onNewFile() })
                DropdownMenuItem(
                    text = { Text(if (gridMode) "List view" else "Grid view") },
                    onClick = { onToggleGrid(); onDismiss() }
                )
                DropdownMenuItem(
                    text = { Text(if (showHidden) "Hide hidden files" else "Show hidden files") },
                    onClick = { onToggleHidden(); onDismiss() }
                )
                DropdownMenuItem(text = { Text("Bookmarks") }, onClick = { onDismiss(); onOpenBookmarks() })
                DropdownMenuItem(text = { Text("Storage info") }, onClick = { onDismiss(); onStorageInfo() })
                DropdownMenuItem(text = { Text("About") }, onClick = { onDismiss(); onAbout() })
                DropdownMenuItem(text = { Text("Storage access") }, onClick = { onDismiss(); onStorageAccess() })
                DropdownMenuItem(text = { Text("Debug log") }, onClick = { onDismiss(); onDebugLog() })
                DropdownMenuItem(text = { Text("Send this folder (Wi-Fi)") }, onClick = { onDismiss(); onSendFolder() })
                DropdownMenuItem(text = { Text("Check for updates") }, onClick = { onDismiss(); onCheckUpdates() })
                DropdownMenuItem(text = { Text("Theme  ▸") }, onClick = { onToggleThemeSubmenu(true) })
            }
        }
    }
}
