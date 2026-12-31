/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.PrivilegedEntry
import com.cryndal.files.ui.components.FileThumbnail
import com.cryndal.files.ui.theme.LocalCryndalColors
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileBrowserContent(
    entries: List<File>,
    entryMeta: Map<String, PrivilegedEntry>,
    selectedPaths: Set<String>,
    selectionMode: Boolean,
    gridMode: Boolean,
    searchMode: Boolean,
    searchBannerText: String,
    privilegedAccessHint: String?,
    clipboardCount: Int,
    clipboardCut: Boolean,
    onPaste: () -> Unit,
    onClearClipboard: () -> Unit,
    onCloseSearch: () -> Unit,
    onConnectShizuku: () -> Unit,
    onOpenRootManager: () -> Unit,
    onItemClick: (File) -> Unit,
    onItemLongClick: (File) -> Unit,
    onThumbnailClick: (File) -> Unit,
    onCopySelected: () -> Unit,
    onCutSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onRenameSelected: () -> Unit,
    onShareSelected: () -> Unit,
    onInfoSelected: () -> Unit,
    onZipSelected: () -> Unit,
    onUnzipSelected: () -> Unit,
    onSelectAll: () -> Unit,
    onExitSelection: () -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false
) {
    val c = LocalCryndalColors.current

    Column(modifier = modifier.fillMaxSize()) {
        if (clipboardCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.teal.copy(alpha = 0.12f))
                    .border(1.dp, c.teal.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${if (clipboardCut) "Move" else "Copy"} $clipboardCount ${if (clipboardCount == 1) "item" else "items"}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onPaste, modifier = Modifier.testTag("btn_paste_here")) {
                    Text("Paste here", color = c.teal, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                TextButton(onClick = onClearClipboard, modifier = Modifier.testTag("btn_paste_cancel")) {
                    Text("Cancel", color = c.navIcon, fontSize = 13.sp)
                }
            }
        }

        if (searchMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = searchBannerText,
                    fontSize = 13.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onCloseSearch, modifier = Modifier.testTag("btn_search_close")) {
                    Text("Close", color = c.teal, fontSize = 13.sp)
                }
            }
        }

        if (privilegedAccessHint != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.orange.copy(alpha = 0.12f))
                    .border(1.dp, c.orange.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = privilegedAccessHint,
                    fontSize = 12.sp,
                    color = c.textPrimary,
                    lineHeight = 17.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.teal)
                            .clickable(onClick = onConnectShizuku)
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("btn_hint_shizuku")
                    ) {
                        Text("Connect Shizuku", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.card)
                            .border(1.dp, c.divider, RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenRootManager)
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("btn_hint_root")
                    ) {
                        Text("Root Manager", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (isLoading && entries.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = c.teal,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp)
                    )
                }
            } else if (entries.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(c.teal.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(if (searchMode) R.drawable.ic_search else R.drawable.ic_folder),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(c.teal),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (searchMode) "No matching items" else "This folder is empty",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (searchMode) "Try another keyword" else "Tap New to create a file or folder",
                        fontSize = 12.sp,
                        color = c.textSecondary
                    )
                }
            } else if (gridMode) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = PaddingValues(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        items = entries,
                        key = { it.absolutePath },
                        contentType = { if (entryMeta[it.absolutePath]?.isDirectory == true) 0 else 1 }
                    ) { file ->
                        val path = file.absolutePath
                        val name = file.name
                        val meta = entryMeta[path]
                        val isDir = meta?.isDirectory ?: false
                        val sizeBytes = meta?.size ?: 0L
                        val isSel = path in selectedPaths
                        val isMedia = remember(name, isDir) {
                            !isDir && (FileUtils.isImageName(name) || FileUtils.isAudioName(name) || FileUtils.isVideoName(name))
                        }
                        val subLabel = remember(isDir, sizeBytes) {
                            if (isDir) "Folder" else FileUtils.formatSize(sizeBytes)
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (isSel) c.cardSel else c.card)
                                .border(
                                    width = if (isSel) 1.5.dp else 1.dp,
                                    color = if (isSel) c.teal else c.cardBorder,
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .combinedClickable(
                                    onClick = { onItemClick(file) },
                                    onLongClick = { onItemLongClick(file) }
                                )
                                .padding(9.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onThumbnailClick(file) }
                                    .testTag("grid_thumb_$name"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isDir) {
                                    Image(
                                        painter = painterResource(R.drawable.ic_folder),
                                        contentDescription = name,
                                        modifier = Modifier.size(52.dp)
                                    )
                                } else {
                                    FileThumbnail(
                                        file = file,
                                        size = if (isMedia) 60.dp else 52.dp,
                                        reqPx = 160,
                                        isDirectory = false
                                    )
                                }
                                if (isSel || selectionMode) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(2.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(if (isSel) c.teal else c.bg.copy(alpha = 0.72f))
                                            .border(
                                                width = 1.5.dp,
                                                color = if (isSel) Color.White else c.textSecondary,
                                                shape = CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSel) {
                                            Image(
                                                painter = painterResource(R.drawable.ic_check_w),
                                                contentDescription = "Selected",
                                                colorFilter = ColorFilter.tint(Color.White),
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = name,
                                fontSize = 12.sp,
                                fontWeight = if (isMedia || isDir) FontWeight.SemiBold else FontWeight.Medium,
                                color = c.textPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(1.dp))
                            Text(
                                text = subLabel,
                                fontSize = 10.sp,
                                color = c.textSecondary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 6.dp)
                ) {
                    items(
                        items = entries,
                        key = { it.absolutePath },
                        contentType = { if (entryMeta[it.absolutePath]?.isDirectory == true) 0 else 1 }
                    ) { file ->
                        val path = file.absolutePath
                        val name = file.name
                        val meta = entryMeta[path]
                        val isDir = meta?.isDirectory ?: false
                        val sizeBytes = meta?.size ?: 0L
                        val mtime = meta?.lastModifiedMs ?: 0L
                        val perms = meta?.permissions?.takeIf { it.isNotEmpty() }
                        val isSel = path in selectedPaths
                        val isVideo = remember(name, isDir) { !isDir && FileUtils.isVideoName(name) }
                        val isAudio = remember(name, isDir) { !isDir && FileUtils.isAudioName(name) }
                        val isMedia = remember(name, isDir, isVideo, isAudio) {
                            !isDir && (FileUtils.isImageName(name) || isVideo || isAudio)
                        }
                        val extBadge = remember(name, isDir) {
                            if (!isDir) FileUtils.ext(name).takeIf { it.length in 2..4 }?.uppercase() else null
                        }
                        val subText = remember(isDir, sizeBytes, mtime) {
                            val dateText = if (mtime > 0L) FileUtils.formatDate(mtime) else ""
                            buildString {
                                append(if (isDir) "Folder" else FileUtils.formatSize(sizeBytes))
                                if (dateText.isNotEmpty()) append("  •  $dateText")
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 3.5.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (isSel) c.cardSel else c.card)
                                .border(
                                    width = if (isSel) 1.5.dp else 1.dp,
                                    color = if (isSel) c.teal else c.cardBorder,
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .combinedClickable(
                                    onClick = { onItemClick(file) },
                                    onLongClick = { onItemLongClick(file) }
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onThumbnailClick(file) }
                                    .testTag("list_thumb_$name"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isDir) {
                                    Image(
                                        painter = painterResource(R.drawable.ic_folder),
                                        contentDescription = name,
                                        modifier = Modifier.size(42.dp)
                                    )
                                } else {
                                    FileThumbnail(
                                        file = file,
                                        size = if (isMedia) 46.dp else 42.dp,
                                        reqPx = 128,
                                        isDirectory = false
                                    )
                                }
                                if (isSel || selectionMode) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(if (isSel) c.teal else c.bg.copy(alpha = 0.78f))
                                            .border(
                                                width = 1.5.dp,
                                                color = if (isSel) Color.White else c.textSecondary,
                                                shape = CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isSel) {
                                            Image(
                                                painter = painterResource(R.drawable.ic_check_w),
                                                contentDescription = "Selected",
                                                colorFilter = ColorFilter.tint(Color.White),
                                                modifier = Modifier.size(11.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = name,
                                    fontSize = 14.5.sp,
                                    fontWeight = if (isMedia || isDir) FontWeight.SemiBold else FontWeight.Medium,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(3.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = subText,
                                        fontSize = 11.sp,
                                        color = c.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (perms != null && meta?.fromRoot == true) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = perms,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = c.teal,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            if (isSel) {
                                Box(
                                    modifier = Modifier
                                        .padding(start = 8.dp)
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(c.teal),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        painter = painterResource(R.drawable.ic_check_w),
                                        contentDescription = "Selected",
                                        colorFilter = ColorFilter.tint(Color.White),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else if (extBadge != null && (isVideo || isAudio)) {
                                val badgeColor = if (isVideo) c.red else c.orange
                                Box(
                                    modifier = Modifier
                                        .padding(start = 8.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(badgeColor.copy(alpha = 0.14f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = extBadge,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = badgeColor
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = selectionMode,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut()
        ) {
            val count = selectedPaths.size
            val singleFile = if (count == 1) entries.firstOrNull { it.absolutePath in selectedPaths } else null
            val singleDir = singleFile?.let { entryMeta[it.absolutePath]?.isDirectory ?: it.isDirectory } == true
            val canExtract = singleFile != null && !singleDir && FileUtils.isSupportedArchive(singleFile)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.card)
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$count selected",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.teal,
                    modifier = Modifier.padding(end = 8.dp)
                )
                SelAction("Copy", c.teal, true, onCopySelected)
                SelAction("Cut", c.teal, true, onCutSelected)
                SelAction("Delete", c.red, true, onDeleteSelected)
                SelAction("Rename", c.teal, count == 1, onRenameSelected)
                SelAction("Share", c.teal, true, onShareSelected)
                SelAction("Info", c.teal, count == 1, onInfoSelected)
                SelAction("Compress", c.teal, true, onZipSelected)
                SelAction("Extract", c.teal, canExtract, onUnzipSelected)
                SelAction("All", c.teal, true, onSelectAll)
                SelAction("Close", c.navIcon, true, onExitSelection)
            }
        }
    }
}

@Composable
private fun SelAction(
    label: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.testTag("sel_${label.lowercase()}")
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) color else color.copy(alpha = 0.4f)
        )
    }
}
