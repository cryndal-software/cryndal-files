/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.cryndal.files.R
import com.cryndal.files.data.ApkQuickMeta
import com.cryndal.files.data.DeviceApkEntry
import com.cryndal.files.data.DeviceApkScanner
import com.cryndal.files.data.FileUtils
import com.cryndal.files.ui.theme.LocalCryndalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun DeviceApksTab(
    entries: List<DeviceApkEntry>,
    loading: Boolean,
    installingPath: String?,
    installStatusMessage: String?,
    installerModeLabel: String,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    filterKind: String, // "all" | "bundles" | "single"
    onFilterKindChange: (String) -> Unit,
    sortMode: String, // "date" | "name" | "size"
    onSortModeChange: (String) -> Unit,
    onInstallApk: (DeviceApkEntry) -> Unit,
    onInspectApk: (File) -> Unit,
    onBrowseArchive: (File) -> Unit,
    onShareApk: (File) -> Unit,
    onDeleteApk: (DeviceApkEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    var selectedEntry by remember { mutableStateOf<DeviceApkEntry?>(null) }
    var deleteConfirmEntry by remember { mutableStateOf<DeviceApkEntry?>(null) }

    val filtered = remember(entries, searchQuery, filterKind, sortMode) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        val afterKind = when (filterKind) {
            "bundles" -> entries.filter { it.isBundleArchive || it.isSplitPart }
            "single" -> entries.filter { !it.isBundleArchive && !it.isSplitPart }
            else -> entries
        }
        val afterQuery = if (q.isEmpty()) afterKind else {
            afterKind.filter {
                it.name.lowercase(Locale.ROOT).contains(q) ||
                    it.parentDisplayPath.lowercase(Locale.ROOT).contains(q) ||
                    it.extension.lowercase(Locale.ROOT).contains(q)
            }
        }
        when (sortMode) {
            "name" -> afterQuery.sortedBy { it.name.lowercase(Locale.ROOT) }
            "size" -> afterQuery.sortedByDescending { it.sizeBytes }
            else -> afterQuery.sortedByDescending { it.lastModifiedMs }
        }
    }

    Column(modifier = modifier) {
        AnimatedVisibility(visible = installStatusMessage != null) {
            Surface(
                color = c.teal.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, c.teal.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        color = c.teal,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = installStatusMessage ?: "",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = {
                    Text(
                        "Search APK, APKS, XAPK, APKM, split files…",
                        fontSize = 13.sp,
                        color = c.textSecondary
                    )
                },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_search),
                        contentDescription = "Search APKs",
                        tint = c.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close_w),
                                contentDescription = "Clear search",
                                tint = c.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.teal,
                    unfocusedBorderColor = c.divider,
                    focusedContainerColor = c.card,
                    unfocusedContainerColor = c.card,
                    focusedTextColor = c.textPrimary,
                    unfocusedTextColor = c.textPrimary
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("apks_search_input")
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ApkFilterChip(
                    selected = filterKind == "all",
                    label = "All (${entries.size})",
                    accent = c.teal,
                    onClick = { onFilterKindChange("all") }
                )
                ApkFilterChip(
                    selected = filterKind == "bundles",
                    label = "APKS / Splits",
                    accent = c.blue,
                    onClick = { onFilterKindChange("bundles") }
                )
                ApkFilterChip(
                    selected = filterKind == "single",
                    label = "Single APK",
                    accent = c.green,
                    onClick = { onFilterKindChange("single") }
                )
                ApkFilterChip(
                    selected = sortMode != "date",
                    label = when (sortMode) {
                        "name" -> "Sort: Name"
                        "size" -> "Sort: Size"
                        else -> "Sort: Newest"
                    },
                    accent = c.orange,
                    onClick = {
                        val next = when (sortMode) {
                            "date" -> "name"
                            "name" -> "size"
                            else -> "date"
                        }
                        onSortModeChange(next)
                    }
                )
            }
        }

        when {
            loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = c.teal,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Scanning phone storage for APKs & Split Bundles…",
                            fontSize = 13.sp,
                            color = c.textSecondary
                        )
                    }
                }
            }

            filtered.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            painter = painterResource(R.drawable.ic_apk),
                            contentDescription = null,
                            tint = c.textSecondary.copy(alpha = 0.6f),
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "No APK, APKS or split bundles found",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Supports .apk, .apks, .xapk, .apkm via $installerModeLabel",
                            fontSize = 12.sp,
                            color = c.textSecondary
                        )
                    }
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.file.absolutePath }) { entry ->
                        DeviceApkItemCard(
                            entry = entry,
                            isInstalling = installingPath == entry.file.absolutePath,
                            onCardClick = { selectedEntry = entry },
                            onInstallClick = { onInstallApk(entry) }
                        )
                    }
                    item {
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    selectedEntry?.let { entry ->
        DeviceApkActionDialog(
            entry = entry,
            installerModeLabel = installerModeLabel,
            onDismiss = { selectedEntry = null },
            onInstall = {
                selectedEntry = null
                onInstallApk(entry)
            },
            onInspect = {
                selectedEntry = null
                onInspectApk(entry.file)
            },
            onBrowse = {
                selectedEntry = null
                onBrowseArchive(entry.file)
            },
            onShare = {
                selectedEntry = null
                onShareApk(entry.file)
            },
            onDelete = {
                selectedEntry = null
                deleteConfirmEntry = entry
            }
        )
    }

    deleteConfirmEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteConfirmEntry = null },
            title = { Text("Delete APK file?") },
            text = { Text("'${entry.name}' will be permanently deleted from ${entry.parentDisplayPath}.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = entry
                        deleteConfirmEntry = null
                        onDeleteApk(target)
                    }
                ) {
                    Text("Delete", color = c.red)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmEntry = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ApkFilterChip(
    selected: Boolean,
    label: String,
    accent: Color,
    onClick: () -> Unit
) {
    val c = LocalCryndalColors.current
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 11.sp) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = accent.copy(alpha = 0.2f),
            selectedLabelColor = accent,
            containerColor = c.card,
            labelColor = c.textSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            borderColor = if (selected) accent else c.divider,
            selectedBorderColor = accent,
            enabled = true,
            selected = selected
        )
    )
}

@Composable
private fun DeviceApkItemCard(
    entry: DeviceApkEntry,
    isInstalling: Boolean,
    onCardClick: () -> Unit,
    onInstallClick: () -> Unit
) {
    val ctx = LocalContext.current
    val c = LocalCryndalColors.current
    var meta by remember(entry.file.absolutePath, entry.lastModifiedMs) {
        mutableStateOf<ApkQuickMeta?>(null)
    }

    LaunchedEffect(entry.file.absolutePath, entry.lastModifiedMs) {
        meta = withContext(Dispatchers.IO) {
            DeviceApkScanner.loadQuickMeta(ctx, entry.file)
        }
    }

    val badgeText = when {
        entry.isBundleArchive -> entry.extension
        entry.isSplitPart -> "SPLIT"
        (meta?.splitCount ?: 0) > 1 -> "SPLIT APK"
        else -> "APK"
    }
    val badgeColor = when {
        entry.isBundleArchive -> c.blue
        entry.isSplitPart || (meta?.splitCount ?: 0) > 1 -> c.orange
        else -> c.teal
    }

    Surface(
        color = c.card,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, c.divider),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCardClick)
            .testTag("device_apk_item_${entry.name}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.bg),
                contentAlignment = Alignment.Center
            ) {
                val bmp = meta?.icon
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = meta?.appLabel ?: entry.name,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_apk),
                        contentDescription = entry.name,
                        tint = badgeColor,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = meta?.appLabel ?: entry.file.nameWithoutExtension,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(badgeColor.copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(badgeText, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = badgeColor)
                    }
                    if (meta?.isInstalled == true) {
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(c.green.copy(alpha = 0.16f))
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text("INSTALLED", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = c.green)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = entry.name,
                    fontSize = 11.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis
                )
                Spacer(Modifier.height(2.dp))
                val infoRow = buildString {
                    val ver = meta?.versionText
                    if (!ver.isNullOrBlank()) {
                        append(ver)
                        append(" • ")
                    }
                    append(FileUtils.formatSize(entry.sizeBytes))
                    val splits = meta?.splitCount ?: 0
                    if (splits > 1) append(" • $splits splits")
                }
                Text(
                    text = infoRow,
                    fontSize = 11.sp,
                    color = c.teal,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = entry.parentDisplayPath,
                    fontSize = 10.sp,
                    color = c.textSecondary.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(8.dp))

            if (isInstalling) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = c.teal,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(22.dp)
                    )
                }
            } else {
                Button(
                    onClick = onInstallClick,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = c.teal.copy(alpha = 0.16f),
                        contentColor = c.teal
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("btn_install_device_apk_${entry.name}")
                ) {
                    Text(
                        text = if (meta?.isInstalled == true) "Update" else "Install",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceApkActionDialog(
    entry: DeviceApkEntry,
    installerModeLabel: String,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    onInspect: () -> Unit,
    onBrowse: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val c = LocalCryndalColors.current

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = c.card,
            border = BorderStroke(1.dp, c.divider),
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Text(
                    text = entry.name,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${entry.extension} • ${FileUtils.formatSize(entry.sizeBytes)} • ${entry.parentDisplayPath}",
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = c.divider)
                Spacer(Modifier.height(8.dp))

                ActionRow(
                    iconRes = R.drawable.ic_apk,
                    label = "Install via $installerModeLabel",
                    tint = c.teal,
                    onClick = onInstall
                )
                ActionRow(
                    iconRes = R.drawable.ic_android_w,
                    label = "Inspect APK Details",
                    tint = c.blue,
                    onClick = onInspect
                )
                ActionRow(
                    iconRes = R.drawable.ic_zip,
                    label = "Browse Package Contents",
                    tint = c.orange,
                    onClick = onBrowse
                )
                ActionRow(
                    iconRes = R.drawable.ic_upload_w,
                    label = "Share File",
                    tint = c.green,
                    onClick = onShare
                )
                ActionRow(
                    iconRes = R.drawable.ic_trash_w,
                    label = "Delete File",
                    tint = c.red,
                    onClick = onDelete
                )

                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Close",
                        color = c.textSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
