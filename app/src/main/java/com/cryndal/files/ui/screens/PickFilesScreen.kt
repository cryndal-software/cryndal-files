/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.graphics.Bitmap
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.FileUtils
import com.cryndal.files.share.InstalledAppEntry
import com.cryndal.files.share.InstalledAppsHelper
import com.cryndal.files.share.ShareItemKind
import com.cryndal.files.share.ShareQueuedItem
import com.cryndal.files.ui.components.CryndalTopBar
import com.cryndal.files.ui.components.FileThumbnail
import com.cryndal.files.ui.components.PillButton
import com.cryndal.files.ui.theme.LocalCryndalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PickFilesScreen(
    preselectedItems: List<ShareQueuedItem>,
    onBack: () -> Unit,
    onDone: (List<ShareQueuedItem>) -> Unit
) {
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    val storageRoot = remember {
        Environment.getExternalStorageDirectory()?.takeIf { it.exists() }
            ?: File("/storage/emulated/0")
    }

    var activeTab by remember { mutableIntStateOf(0) } // 0=Files, 1=Apps
    var currentDir by remember { mutableStateOf(storageRoot) }
    var searchQuery by remember { mutableStateOf("") }
    var fileEntries by remember { mutableStateOf<List<File>>(emptyList()) }
    var appsLoading by remember { mutableStateOf(false) }
    var showSystemApps by remember { mutableStateOf(false) }
    var installedApps by remember { mutableStateOf<List<InstalledAppEntry>>(emptyList()) }

    val selectedMap = remember {
        mutableStateMapOf<String, ShareQueuedItem>().apply {
            preselectedItems.forEach { put(it.id, it) }
        }
    }

    LaunchedEffect(currentDir, searchQuery) {
        fileEntries = withContext(Dispatchers.IO) {
            val kids = currentDir.listFiles()?.toList() ?: emptyList()
            val q = searchQuery.trim()
            kids.filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
                .sortedWith { a, b ->
                    if (a.isDirectory != b.isDirectory) if (a.isDirectory) -1 else 1
                    else a.name.compareTo(b.name, ignoreCase = true)
                }
        }
    }

    LaunchedEffect(activeTab, showSystemApps) {
        if (activeTab == 1) {
            appsLoading = true
            installedApps = withContext(Dispatchers.IO) {
                InstalledAppsHelper.listInstalledApps(ctx, includeSystem = showSystemApps)
            }
            appsLoading = false
        }
    }

    BackHandler {
        if (activeTab == 0) {
            val parent = currentDir.parentFile
            if (currentDir.absolutePath != storageRoot.absolutePath && parent != null && parent.canRead()) {
                currentDir = parent
            } else {
                onBack()
            }
        } else {
            onBack()
        }
    }

    fun toggleFile(f: File) {
        val id = if (f.isDirectory) "dir:${f.absolutePath}" else "file:${f.absolutePath}"
        if (selectedMap.containsKey(id)) {
            selectedMap.remove(id)
        } else {
            selectedMap[id] = ShareQueuedItem(
                id = id,
                displayName = f.name,
                sendFileName = if (f.isDirectory) "${f.name}.zip" else f.name,
                path = f.absolutePath,
                sizeBytes = if (f.isDirectory) 0L else f.length(),
                kind = if (f.isDirectory) ShareItemKind.FOLDER else ShareItemKind.FILE
            )
        }
    }

    fun toggleApp(app: InstalledAppEntry) {
        val item = app.toShareItem()
        if (selectedMap.containsKey(item.id)) {
            selectedMap.remove(item.id)
        } else {
            selectedMap[item.id] = item
        }
    }

    val totalSelectedBytes = selectedMap.values.sumOf { it.sizeBytes.coerceAtLeast(0L) }
    val doneLabel = if (selectedMap.isEmpty()) "Done" else "Next (${selectedMap.size})"

    Scaffold(
        containerColor = c.bg,
        topBar = {
            Column(modifier = Modifier.statusBarsPadding().background(c.bg)) {
                CryndalTopBar(
                    title = "Select Files & Apps",
                    onBack = onBack,
                    rightAction = {
                        PillButton(
                            label = doneLabel,
                            color = c.teal,
                            onClick = { onDone(selectedMap.values.toList()) },
                            modifier = Modifier.testTag("pick_done_button")
                        )
                    }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.card)
                        .border(1.dp, c.divider.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val tabs = listOf("Files & Folders", "Installed Apps")
                    tabs.forEachIndexed { idx, label ->
                        val active = activeTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) c.teal else Color.Transparent)
                                .clickable { activeTab = idx }
                                .testTag("pick_tab_$idx"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) Color.White else c.textSecondary
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            if (activeTab == 0) "Search in current folder…" else "Search installed apps…",
                            fontSize = 13.sp
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .testTag("pick_search_input")
                )

                if (activeTab == 0) {
                    val quickDirs = remember(storageRoot) {
                        listOf(
                            "Storage" to storageRoot,
                            "Downloads" to File(storageRoot, "Download"),
                            "DCIM" to File(storageRoot, "DCIM"),
                            "Pictures" to File(storageRoot, "Pictures"),
                            "Movies" to File(storageRoot, "Movies"),
                            "Documents" to File(storageRoot, "Documents"),
                            "Music" to File(storageRoot, "Music")
                        ).filter { it.second.exists() }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickDirs.forEach { (label, dir) ->
                            val isHere = currentDir.absolutePath == dir.absolutePath
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isHere) c.teal.copy(alpha = 0.16f) else c.card)
                                    .border(1.dp, if (isHere) c.teal else c.divider, RoundedCornerShape(10.dp))
                                    .clickable { currentDir = dir }
                                    .padding(horizontal = 11.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isHere) c.teal else c.textPrimary
                                )
                            }
                        }
                    }
                    Text(
                        text = currentDir.absolutePath,
                        fontSize = 11.sp,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${installedApps.size} apps • Tap to share APK/APKS",
                            fontSize = 12.sp,
                            color = c.textSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (showSystemApps) c.teal.copy(alpha = 0.16f) else c.card)
                                .border(1.dp, if (showSystemApps) c.teal else c.divider, RoundedCornerShape(10.dp))
                                .clickable { showSystemApps = !showSystemApps }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                .testTag("toggle_system_apps")
                        ) {
                            Text(
                                text = if (showSystemApps) "System: ON" else "System: OFF",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (showSystemApps) c.teal else c.textSecondary
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (selectedMap.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.card)
                        .border(1.dp, c.divider.copy(alpha = 0.6f))
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "${selectedMap.size} item(s) selected",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary
                        )
                        if (totalSelectedBytes > 0L) {
                            Text(
                                text = FileUtils.formatSize(totalSelectedBytes),
                                fontSize = 12.sp,
                                color = c.textSecondary
                            )
                        }
                    }
                    PillButton(
                        label = "Send (${selectedMap.size})",
                        color = c.teal,
                        onClick = { onDone(selectedMap.values.toList()) },
                        modifier = Modifier.testTag("pick_bottom_send_button")
                    )
                }
            }
        }
    ) { paddingValues ->
        if (activeTab == 0) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .navigationBarsPadding()
            ) {
                items(fileEntries, key = { it.absolutePath }) { f ->
                    val id = if (f.isDirectory) "dir:${f.absolutePath}" else "file:${f.absolutePath}"
                    val isPicked = selectedMap.containsKey(id)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 3.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isPicked) c.cardSel else c.card)
                            .border(
                                1.dp,
                                if (isPicked) c.teal else c.divider.copy(alpha = 0.45f),
                                RoundedCornerShape(14.dp)
                            )
                            .combinedClickable(
                                onClick = {
                                    if (f.isDirectory) {
                                        searchQuery = ""
                                        currentDir = f
                                    } else {
                                        toggleFile(f)
                                    }
                                },
                                onLongClick = { toggleFile(f) }
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FileThumbnail(file = f, size = 38.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = f.name,
                                fontSize = 14.sp,
                                fontWeight = if (isPicked) FontWeight.Bold else FontWeight.Medium,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (f.isDirectory) {
                                    "Folder • tap to open, hold to select"
                                } else {
                                    FileUtils.formatSize(f.length())
                                },
                                fontSize = 12.sp,
                                color = c.textSecondary,
                                maxLines = 1
                            )
                        }
                        if (isPicked) {
                            Spacer(Modifier.width(8.dp))
                            Image(
                                painter = painterResource(R.drawable.ic_check),
                                contentDescription = "Selected",
                                colorFilter = ColorFilter.tint(c.teal),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        } else {
            val filteredApps = remember(installedApps, searchQuery) {
                val q = searchQuery.trim()
                if (q.isEmpty()) installedApps
                else installedApps.filter {
                    it.label.contains(q, ignoreCase = true) ||
                        it.packageName.contains(q, ignoreCase = true)
                }
            }
            if (appsLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = c.teal)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .navigationBarsPadding()
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val itemId = "app:${app.packageName}"
                        val isPicked = selectedMap.containsKey(itemId)
                        var iconBmp by remember(app.packageName) { mutableStateOf<Bitmap?>(null) }
                        LaunchedEffect(app.packageName) {
                            iconBmp = withContext(Dispatchers.IO) {
                                InstalledAppsHelper.getAppIcon(ctx, app.packageName)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 3.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isPicked) c.cardSel else c.card)
                                .border(
                                    1.dp,
                                    if (isPicked) c.teal else c.divider.copy(alpha = 0.45f),
                                    RoundedCornerShape(14.dp)
                                )
                                .clickable { toggleApp(app) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val bmp = iconBmp
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = app.label,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                            } else {
                                Icon(
                                    painter = painterResource(R.drawable.ic_apk),
                                    contentDescription = app.label,
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(40.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = app.label,
                                        fontSize = 14.sp,
                                        fontWeight = if (isPicked) FontWeight.Bold else FontWeight.Medium,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (app.splitApkPaths.isNotEmpty()) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "APKS",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = c.blue,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(c.blue.copy(alpha = 0.14f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "v${app.versionName} • ${FileUtils.formatSize(app.totalSizeBytes)}",
                                    fontSize = 12.sp,
                                    color = c.textSecondary,
                                    maxLines = 1
                                )
                            }
                            if (isPicked) {
                                Spacer(Modifier.width(8.dp))
                                Image(
                                    painter = painterResource(R.drawable.ic_check),
                                    contentDescription = "Selected",
                                    colorFilter = ColorFilter.tint(c.teal),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
