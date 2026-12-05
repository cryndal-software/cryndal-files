/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.FileUtils
import com.cryndal.files.ui.components.FileThumbnail
import com.cryndal.files.ui.theme.LocalCryndalColors
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileBrowserContent(
    entries: List<File>,
    selectedPaths: Set<String>,
    selectionMode: Boolean,
    gridMode: Boolean,
    searchMode: Boolean,
    searchBannerText: String,
    clipboardCount: Int,
    clipboardCut: Boolean,
    onPaste: () -> Unit,
    onClearClipboard: () -> Unit,
    onCloseSearch: () -> Unit,
    onItemClick: (File) -> Unit,
    onItemLongClick: (File) -> Unit,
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
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current

    Column(modifier = modifier.fillMaxSize()) {
        if (clipboardCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.card)
                    .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${if (clipboardCut) "To move" else "Copied"} $clipboardCount items — where to paste?",
                    fontSize = 13.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onPaste, modifier = Modifier.testTag("btn_paste_here")) {
                    Text("Paste here", color = c.teal, fontSize = 13.sp)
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
                    .background(c.card)
                    .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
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

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (entries.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (searchMode) "Nothing found" else "This folder is empty",
                        fontSize = 15.sp,
                        color = c.navIcon
                    )
                }
            } else if (gridMode) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = PaddingValues(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(entries, key = { it.absolutePath }) { file ->
                        val isSel = file.absolutePath in selectedPaths
                        val isMedia = FileUtils.isImage(file) || FileUtils.isAudio(file)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSel) c.cardSel else Color.Transparent)
                                .combinedClickable(
                                    onClick = { onItemClick(file) },
                                    onLongClick = { onItemLongClick(file) }
                                )
                                .padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            FileThumbnail(
                                file = file,
                                size = if (isMedia) 72.dp else 56.dp,
                                reqPx = 160
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = file.name,
                                fontSize = 12.sp,
                                fontWeight = if (isMedia) FontWeight.Bold else FontWeight.Normal,
                                color = c.textPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(1.dp))
                            Text(
                                text = if (file.isDirectory) "Folder" else FileUtils.formatSize(file.length()),
                                fontSize = 10.sp,
                                color = c.navIcon,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(entries, key = { it.absolutePath }) { file ->
                        val isSel = file.absolutePath in selectedPaths
                        val isMedia = FileUtils.isImage(file) || FileUtils.isAudio(file)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isSel) c.cardSel else Color.Transparent)
                                .combinedClickable(
                                    onClick = { onItemClick(file) },
                                    onLongClick = { onItemLongClick(file) }
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FileThumbnail(
                                file = file,
                                size = if (isMedia) 52.dp else 40.dp,
                                reqPx = 128
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    fontSize = 15.sp,
                                    fontWeight = if (isMedia) FontWeight.Bold else FontWeight.Normal,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (file.isDirectory) "Folder"
                                    else "${FileUtils.formatSize(file.length())}  •  ${FileUtils.formatDate(file.lastModified())}",
                                    fontSize = 12.sp,
                                    color = c.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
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
                            }
                        }
                        HorizontalDivider(color = c.cardSel, thickness = 1.dp)
                    }
                }
            }
        }

        if (selectionMode) {
            val count = selectedPaths.size
            val singleFile = if (count == 1) entries.firstOrNull { it.absolutePath in selectedPaths } else null
            val canUnzip = singleFile != null && FileUtils.isZip(singleFile)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.card)
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 10.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$count selected",
                    fontSize = 13.sp,
                    color = c.textPrimary,
                    modifier = Modifier.padding(end = 8.dp)
                )
                SelAction("Copy", c.teal, true, onCopySelected)
                SelAction("Cut", c.teal, true, onCutSelected)
                SelAction("Delete", c.red, true, onDeleteSelected)
                SelAction("Rename", c.teal, count == 1, onRenameSelected)
                SelAction("Share", c.teal, true, onShareSelected)
                SelAction("Info", c.teal, count == 1, onInfoSelected)
                SelAction("Zip", c.teal, true, onZipSelected)
                SelAction("Unzip", c.teal, canUnzip, onUnzipSelected)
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
            color = if (enabled) color else color.copy(alpha = 0.4f)
        )
    }
}
