/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cryndal.files.ui.theme.SpaceGroteskFamily
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import com.cryndal.files.R
import com.cryndal.files.data.ArchiveHelper
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.MountInfo
import com.cryndal.files.data.PrivilegedEntry
import com.cryndal.files.data.PrivilegedFs
import com.cryndal.files.data.UpdateChecker
import com.cryndal.files.data.UpdateInfo
import com.cryndal.files.service.FileTaskState
import com.cryndal.files.shizuku.ShizukuStatus
import com.cryndal.files.ui.components.FileThumbnail
import com.cryndal.files.ui.theme.LocalCryndalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuBottomSheet(
    sortMode: Int,
    sortAsc: Boolean,
    gridMode: Boolean,
    showHidden: Boolean,
    themeMode: Int,
    rootActive: Boolean,
    shizukuReady: Boolean,
    inHome: Boolean,
    onDismiss: () -> Unit,
    onSelectSort: (Int) -> Unit,
    onToggleSortAsc: () -> Unit,
    onNewFolder: () -> Unit,
    onNewFile: () -> Unit,
    onToggleGrid: () -> Unit,
    onToggleHidden: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenRootManager: () -> Unit,
    onOpenAndroidData: () -> Unit,
    onOpenAndroidObb: () -> Unit,
    onStorageInfo: () -> Unit,
    onAbout: () -> Unit,
    onFeatures: () -> Unit,
    onBugReport: () -> Unit,
    onStorageAccess: () -> Unit,
    onDebugLog: () -> Unit,
    onSendFolder: () -> Unit,
    onCheckUpdates: () -> Unit,
    onSelectTheme: (Int) -> Unit
) {
    val c = LocalCryndalColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.bg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Menu & Tools",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary
            )

            // Quick View & Theme controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "VIEW & SORT",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.sectionHeader,
                    letterSpacing = 1.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SheetChip(
                        label = if (gridMode) "Grid View" else "List View",
                        active = gridMode,
                        onClick = { onToggleGrid(); onDismiss() },
                        modifier = Modifier.weight(1f)
                    )
                    SheetChip(
                        label = if (showHidden) "Hidden: ON" else "Hidden: OFF",
                        active = showHidden,
                        onClick = { onToggleHidden(); onDismiss() },
                        modifier = Modifier.weight(1f)
                    )
                    SheetChip(
                        label = if (sortAsc) "Order ↑" else "Order ↓",
                        active = true,
                        onClick = { onToggleSortAsc(); onDismiss() },
                        modifier = Modifier.weight(0.9f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Name", "Size", "Date", "Type").forEachIndexed { idx, label ->
                        SheetChip(
                            label = label,
                            active = sortMode == idx,
                            onClick = { onSelectSort(idx); onDismiss() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Theme",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textSecondary,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    listOf("System", "Light", "Dark").forEachIndexed { idx, label ->
                        SheetChip(
                            label = label,
                            active = themeMode == idx,
                            onClick = { onSelectTheme(idx); onDismiss() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Create & Transfer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "ACTIONS",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.sectionHeader,
                    letterSpacing = 1.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SheetActionTile(
                        title = "New folder",
                        iconRes = R.drawable.ic_folder,
                        tint = c.teal,
                        onClick = { onDismiss(); onNewFolder() },
                        modifier = Modifier.weight(1f)
                    )
                    SheetActionTile(
                        title = "New file",
                        iconRes = R.drawable.ic_code,
                        tint = c.blue,
                        onClick = { onDismiss(); onNewFile() },
                        modifier = Modifier.weight(1f)
                    )
                    SheetActionTile(
                        title = "Bookmarks",
                        iconRes = R.drawable.ic_bookmark_w,
                        tint = c.orange,
                        onClick = { onDismiss(); onOpenBookmarks() },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (!inHome) {
                    SheetMenuRow(
                        title = "Send this folder (Wi-Fi)",
                        subtitle = "Share current directory over Wi-Fi or hotspot",
                        iconRes = R.drawable.ic_upload_w,
                        badge = null,
                        badgeColor = c.teal,
                        onClick = { onDismiss(); onSendFolder() }
                    )
                }
            }

            // Root & Android/data/obb Access
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "PRIVILEGED ACCESS",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.sectionHeader,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                SheetMenuRow(
                    title = "Root Manager",
                    subtitle = "Browse /, check R/O vs R/W mount, remount system",
                    iconRes = R.drawable.ic_hash_w,
                    badge = if (rootActive) "ACTIVE" else "SETUP",
                    badgeColor = if (rootActive) c.green else c.orange,
                    onClick = { onDismiss(); onOpenRootManager() }
                )
                HorizontalDivider(color = c.divider.copy(alpha = 0.45f))
                SheetMenuRow(
                    title = "Android/data",
                    subtitle = "App private data folders (Shizuku / Root)",
                    iconRes = R.drawable.ic_android_w,
                    badge = if (shizukuReady) "SHIZUKU" else if (rootActive) "ROOT" else null,
                    badgeColor = c.teal,
                    onClick = { onDismiss(); onOpenAndroidData() }
                )
                HorizontalDivider(color = c.divider.copy(alpha = 0.45f))
                SheetMenuRow(
                    title = "Android/obb",
                    subtitle = "Game OBB expansion files (Shizuku / Root)",
                    iconRes = R.drawable.ic_puzzle_w,
                    badge = if (shizukuReady) "SHIZUKU" else if (rootActive) "ROOT" else null,
                    badgeColor = c.blue,
                    onClick = { onDismiss(); onOpenAndroidObb() }
                )
            }

            // System & Info
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "SYSTEM & APP",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.sectionHeader,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                SheetMenuRow(
                    title = "Storage access settings",
                    subtitle = "Manage All Files permission",
                    iconRes = R.drawable.ic_phone_w,
                    onClick = { onDismiss(); onStorageAccess() }
                )
                SheetMenuRow(
                    title = "Storage info",
                    subtitle = "Capacity & free space breakdown",
                    iconRes = R.drawable.ic_sd_w,
                    onClick = { onDismiss(); onStorageInfo() }
                )
                SheetMenuRow(
                    title = "Debug log",
                    subtitle = "Inspect diagnostics & Shizuku/Root status",
                    iconRes = R.drawable.ic_doc_w,
                    onClick = { onDismiss(); onDebugLog() }
                )
                SheetMenuRow(
                    title = "App features in detail",
                    subtitle = "All tools, capabilities & specifications",
                    iconRes = R.drawable.ic_puzzle_w,
                    badge = "DETAILS",
                    badgeColor = c.teal,
                    onClick = { onDismiss(); onFeatures() }
                )
                SheetMenuRow(
                    title = "Report a bug",
                    subtitle = "Email report.cryndal@gmail.com",
                    iconRes = R.drawable.ic_code,
                    badge = "SUPPORT",
                    badgeColor = c.orange,
                    onClick = { onDismiss(); onBugReport() }
                )
                SheetMenuRow(
                    title = "Check for updates",
                    subtitle = "GitHub releases",
                    iconRes = R.drawable.ic_refresh_w,
                    onClick = { onDismiss(); onCheckUpdates() }
                )
                SheetMenuRow(
                    title = "About Cryndal Files",
                    subtitle = "Cryndal Software • Mamun M.",
                    iconRes = R.drawable.ic_more,
                    onClick = { onDismiss(); onAbout() }
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileActionBottomSheet(
    file: File,
    meta: PrivilegedEntry?,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onOpenText: (Boolean) -> Unit,
    onInstallApk: () -> Unit,
    onInspectApk: () -> Unit,
    onOpenArchive: () -> Unit,
    onExtractHere: () -> Unit,
    onExtractToFolder: () -> Unit,
    onChecksum: () -> Unit,
    onSelect: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onSendOverWifi: () -> Unit,
    onZip: () -> Unit,
    onProperties: () -> Unit
) {
    val c = LocalCryndalColors.current
    val isDir = meta?.isDirectory ?: file.isDirectory
    val isArchive = !isDir && FileUtils.isSupportedArchive(file)
    val isApk = !isDir && FileUtils.isApk(file)
    val sizeBytes = meta?.size ?: file.length()
    val perms = meta?.permissions?.takeIf { it.isNotEmpty() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.bg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Rich File Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isDir) {
                    Image(
                        painter = painterResource(R.drawable.ic_folder),
                        contentDescription = file.name,
                        modifier = Modifier.size(46.dp)
                    )
                } else {
                    FileThumbnail(file = file, size = 46.dp, reqPx = 128)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    val infoLine = buildString {
                        append(if (isDir) "Folder" else FileUtils.formatSize(sizeBytes))
                        if (perms != null) append("  •  $perms")
                    }
                    Text(
                        text = infoLine,
                        fontSize = 12.sp,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 4 Quick Primary Tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SheetActionTile(
                    title = "Open",
                    iconRes = if (isDir) R.drawable.ic_folder else R.drawable.ic_allfiles_w,
                    tint = c.teal,
                    onClick = { onDismiss(); onOpen() },
                    modifier = Modifier.weight(1f)
                )
                SheetActionTile(
                    title = "Copy",
                    iconRes = R.drawable.ic_doc_w,
                    tint = c.blue,
                    onClick = { onDismiss(); onCopy() },
                    modifier = Modifier.weight(1f)
                )
                SheetActionTile(
                    title = "Move",
                    iconRes = R.drawable.ic_upload_w,
                    tint = c.orange,
                    onClick = { onDismiss(); onMove() },
                    modifier = Modifier.weight(1f)
                )
                SheetActionTile(
                    title = "Wi-Fi",
                    iconRes = R.drawable.ic_refresh_w,
                    tint = c.green,
                    onClick = { onDismiss(); onSendOverWifi() },
                    modifier = Modifier.weight(1f)
                )
            }

            // Specialized Actions (Code Editor / APK / Archive)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (!isDir) {
                    SheetMenuRow(
                        title = "Open in Code Editor",
                        subtitle = "Syntax highlighting, find/replace & editing",
                        iconRes = R.drawable.ic_code,
                        badge = "EDIT",
                        badgeColor = c.teal,
                        onClick = { onDismiss(); onOpenText(true) }
                    )
                }
                if (isApk) {
                    SheetMenuRow(
                        title = "Install APK",
                        subtitle = "Launch Android package installer",
                        iconRes = R.drawable.ic_apk,
                        badge = "INSTALL",
                        badgeColor = c.green,
                        onClick = { onDismiss(); onInstallApk() }
                    )
                    SheetMenuRow(
                        title = "Inspect APK Details",
                        subtitle = "Manifest, permissions, components & SHA-256",
                        iconRes = R.drawable.ic_android_w,
                        onClick = { onDismiss(); onInspectApk() }
                    )
                    SheetMenuRow(
                        title = "Browse APK Contents",
                        subtitle = "View res/, assets/, classes.dex inside package",
                        iconRes = R.drawable.ic_zip,
                        onClick = { onDismiss(); onOpenArchive() }
                    )
                }
                if (isArchive) {
                    val fmt = ArchiveHelper.detectFormat(file).label
                    SheetMenuRow(
                        title = "Browse $fmt Archive",
                        subtitle = "Explore files, preview code/images, extract entries",
                        iconRes = R.drawable.ic_zip,
                        badge = fmt,
                        badgeColor = c.blue,
                        onClick = { onDismiss(); onOpenArchive() }
                    )
                    SheetMenuRow(
                        title = "Extract here",
                        subtitle = "Extract directly to folder with progress",
                        iconRes = R.drawable.ic_download_w,
                        onClick = { onDismiss(); onExtractHere() }
                    )
                    SheetMenuRow(
                        title = "Extract to folder…",
                        subtitle = "Choose target folder name",
                        iconRes = R.drawable.ic_folder,
                        onClick = { onDismiss(); onExtractToFolder() }
                    )
                }
                if (!isDir) {
                    SheetMenuRow(
                        title = "Checksum (MD5 / SHA-256)",
                        subtitle = "Verify file integrity hash",
                        iconRes = R.drawable.ic_hash_w,
                        onClick = { onDismiss(); onChecksum() }
                    )
                }
                SheetMenuRow(
                    title = "Compress (.zip / .7z)",
                    subtitle = "Create compressed archive",
                    iconRes = R.drawable.ic_archive_w,
                    onClick = { onDismiss(); onZip() }
                )
            }

            // Management Actions
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SheetMenuRow(
                    title = "Select multiple",
                    iconRes = R.drawable.ic_check_w,
                    onClick = { onDismiss(); onSelect() }
                )
                SheetMenuRow(
                    title = "Share via Android",
                    iconRes = R.drawable.ic_upload_w,
                    onClick = { onDismiss(); onShare() }
                )
                SheetMenuRow(
                    title = "Rename",
                    iconRes = R.drawable.ic_doc_w,
                    onClick = { onDismiss(); onRename() }
                )
                SheetMenuRow(
                    title = "Properties",
                    iconRes = R.drawable.ic_more,
                    onClick = { onDismiss(); onProperties() }
                )
                HorizontalDivider(color = c.divider.copy(alpha = 0.45f))
                SheetMenuRow(
                    title = "Delete",
                    subtitle = "Permanently remove item",
                    iconRes = R.drawable.ic_trash_w,
                    titleColor = c.red,
                    iconTint = c.red,
                    onClick = { onDismiss(); onDelete() }
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkQuickSheet(
    file: File,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    onInspect: () -> Unit,
    onBrowseContents: () -> Unit,
    onShare: () -> Unit,
    onSendWifi: () -> Unit
) {
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var appName by remember(file.absolutePath) { mutableStateOf(file.name) }
    var pkgName by remember(file.absolutePath) { mutableStateOf("Reading APK…") }
    var versionText by remember(file.absolutePath) { mutableStateOf(FileUtils.formatSize(file.length())) }
    var iconBmp by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(file.absolutePath) {
        val meta = withContext(Dispatchers.IO) {
            val actual = PrivilegedFs.materializeForRead(file.absolutePath, ctx.cacheDir)
            com.cryndal.files.data.DeviceApkScanner.loadQuickMeta(ctx, actual)
        }
        appName = meta.appLabel
        pkgName = meta.packageName
        versionText = buildString {
            append(meta.versionText)
            if (meta.splitCount > 1) append(" • ${meta.splitCount} splits")
            append(" • ")
            append(FileUtils.formatSize(file.length()))
        }
        iconBmp = meta.icon
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.bg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val bmp = iconBmp
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = appName,
                        modifier = Modifier.size(54.dp).clip(RoundedCornerShape(12.dp))
                    )
                } else {
                    Image(
                        painter = painterResource(R.drawable.ic_apk),
                        contentDescription = appName,
                        modifier = Modifier.size(54.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(appName, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(pkgName, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    Text(versionText, fontSize = 12.sp, color = c.teal, fontWeight = FontWeight.Medium)
                }
            }

            val installButtonLabel = when {
                com.cryndal.files.data.RootHelper.isRootActive() -> "Install (Root)"
                com.cryndal.files.shizuku.ShizukuManager.isReady() -> "Install (Shizuku)"
                FileUtils.isSplitBundleName(file.name) -> "Install Split APK"
                else -> "Install APK"
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.teal)
                        .clickable { onDismiss(); onInstall() }
                        .padding(vertical = 13.dp)
                        .testTag("apk_sheet_install"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(installButtonLabel, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.blue)
                        .clickable { onDismiss(); onInspect() }
                        .padding(vertical = 13.dp)
                        .testTag("apk_sheet_inspect"),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Inspect APK", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SheetMenuRow(
                    title = "Browse APK contents",
                    subtitle = "Explore Manifest, res/, assets/ & dex files",
                    iconRes = R.drawable.ic_zip,
                    onClick = { onDismiss(); onBrowseContents() }
                )
                SheetMenuRow(
                    title = "Send over Wi-Fi",
                    subtitle = "Transfer APK directly to another device",
                    iconRes = R.drawable.ic_upload_w,
                    onClick = { onDismiss(); onSendWifi() }
                )
                SheetMenuRow(
                    title = "Share",
                    subtitle = "Share via Android share sheet",
                    iconRes = R.drawable.ic_refresh_w,
                    onClick = { onDismiss(); onShare() }
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveQuickSheet(
    file: File,
    onDismiss: () -> Unit,
    onBrowse: () -> Unit,
    onExtractHere: () -> Unit,
    onExtractTo: () -> Unit,
    onOpenCodeEditor: () -> Unit,
    onShare: () -> Unit
) {
    val c = LocalCryndalColors.current
    val fmt = remember(file.name) { ArchiveHelper.detectFormat(file).label }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.bg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_zip),
                    contentDescription = file.name,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(file.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "$fmt Archive  •  ${FileUtils.formatSize(file.length())}",
                        fontSize = 12.sp,
                        color = c.teal,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.teal)
                        .clickable { onDismiss(); onBrowse() }
                        .padding(vertical = 13.dp)
                        .testTag("arc_sheet_browse"),
                    contentAlignment = Alignment.Center
                ) {
                    Text("View Contents", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.blue)
                        .clickable { onDismiss(); onExtractHere() }
                        .padding(vertical = 13.dp)
                        .testTag("arc_sheet_extract_here"),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Extract Here", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SheetMenuRow(
                    title = "Extract to folder…",
                    subtitle = "Specify custom output folder name",
                    iconRes = R.drawable.ic_folder,
                    onClick = { onDismiss(); onExtractTo() }
                )
                SheetMenuRow(
                    title = "Share archive",
                    subtitle = "Send file via other apps",
                    iconRes = R.drawable.ic_upload_w,
                    onClick = { onDismiss(); onShare() }
                )
                SheetMenuRow(
                    title = "Inspect raw in Code Editor",
                    iconRes = R.drawable.ic_code,
                    onClick = { onDismiss(); onOpenCodeEditor() }
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
fun RootManagerDialog(
    rootEnabled: Boolean,
    rootAvailable: Boolean,
    suVariant: String?,
    mountInfo: MountInfo?,
    shizukuStatus: ShizukuStatus,
    onDismiss: () -> Unit,
    onToggleRootEnabled: (Boolean) -> Unit,
    onTestRoot: () -> Unit,
    onOpenRootDir: () -> Unit,
    onRemountRw: () -> Unit,
    onRemountRo: () -> Unit,
    onConnectShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onOpenAndroidData: () -> Unit,
    onOpenAndroidObb: () -> Unit
) {
    val c = LocalCryndalColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Root & Shizuku Manager", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Root Access Section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.bg)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Root Mode (su)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.textPrimary)
                            Text(
                                text = when {
                                    rootAvailable -> "Granted (${suVariant ?: "uid=0"})"
                                    rootEnabled -> "Not granted / No su binary"
                                    else -> "Disabled by user"
                                },
                                fontSize = 12.sp,
                                color = if (rootAvailable) c.green else c.orange
                            )
                        }
                        Switch(
                            checked = rootEnabled,
                            onCheckedChange = onToggleRootEnabled,
                            colors = SwitchDefaults.colors(checkedTrackColor = c.teal)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetChip(
                            label = "Test / Grant Root",
                            active = true,
                            onClick = onTestRoot,
                            modifier = Modifier.weight(1f)
                        )
                        SheetChip(
                            label = "Browse /",
                            active = rootAvailable,
                            onClick = { onDismiss(); onOpenRootDir() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Partition Mount Info
                if (mountInfo != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.bg)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Partition: ${mountInfo.mountPoint}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (mountInfo.isReadOnly) c.red.copy(alpha = 0.16f) else c.green.copy(alpha = 0.16f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (mountInfo.isReadOnly) "READ-ONLY (R/O)" else "READ-WRITE (R/W)",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (mountInfo.isReadOnly) c.red else c.green
                                )
                            }
                        }
                        Text(
                            text = "FS: ${mountInfo.fsType}  •  Device: ${mountInfo.device}",
                            fontSize = 11.sp,
                            color = c.textSecondary
                        )
                        if (rootAvailable) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SheetChip(
                                    label = "Mount R/W",
                                    active = !mountInfo.isReadOnly,
                                    onClick = onRemountRw,
                                    modifier = Modifier.weight(1f)
                                )
                                SheetChip(
                                    label = "Mount R/O",
                                    active = mountInfo.isReadOnly,
                                    onClick = onRemountRo,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Shizuku Access Section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.bg)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Shizuku (Android/data & obb)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.textPrimary)
                    val shizukuText = when {
                        shizukuStatus.serviceBound -> "Connected (UID ${shizukuStatus.uid}) — Full Android/data & obb access active"
                        shizukuStatus.permissionGranted -> "Permission granted — binding service…"
                        shizukuStatus.running -> "Shizuku running — tap Connect to authorize"
                        shizukuStatus.installed -> "Shizuku installed, service not started"
                        else -> "Shizuku not installed (Root can still be used)"
                    }
                    Text(
                        text = shizukuText,
                        fontSize = 12.sp,
                        color = if (shizukuStatus.serviceBound) c.green else c.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetChip(
                            label = if (shizukuStatus.serviceBound) "Connected" else "Connect Shizuku",
                            active = shizukuStatus.serviceBound || shizukuStatus.running,
                            onClick = onConnectShizuku,
                            modifier = Modifier.weight(1f)
                        )
                        SheetChip(
                            label = "Open Shizuku",
                            onClick = onOpenShizukuApp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetChip(
                            label = "Android/data",
                            onClick = { onDismiss(); onOpenAndroidData() },
                            modifier = Modifier.weight(1f)
                        )
                        SheetChip(
                            label = "Android/obb",
                            onClick = { onDismiss(); onOpenAndroidObb() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done", color = c.teal, fontWeight = FontWeight.Bold) }
        }
    )
}

@Composable
fun TaskProgressDialog(
    task: FileTaskState,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onRunInBackground: () -> Unit,
    onCancel: () -> Unit
) {
    val c = LocalCryndalColors.current
    val view = LocalView.current

    DisposableEffect(task.keepScreenOn) {
        val prev = view.keepScreenOn
        if (task.keepScreenOn) {
            view.keepScreenOn = true
        }
        onDispose {
            view.keepScreenOn = prev
        }
    }

    AlertDialog(
        onDismissRequest = onRunInBackground,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = task.title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (task.progressPercent >= 0) {
                    Text(
                        text = "${task.progressPercent}%",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.teal
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = task.currentItem.ifEmpty { "Working…" },
                    fontSize = 13.sp,
                    color = c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (task.progressPercent >= 0) {
                    LinearProgressIndicator(
                        progress = { task.progressPercent / 100f },
                        color = c.teal,
                        trackColor = c.progressTrack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        color = c.teal,
                        trackColor = c.progressTrack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }

                val sub = buildString {
                    if (task.totalBytes > 0L) {
                        append("${FileUtils.formatSize(task.processedBytes)} / ${FileUtils.formatSize(task.totalBytes)}")
                    } else if (task.processedBytes > 0L) {
                        append(FileUtils.formatSize(task.processedBytes))
                    }
                    if (task.totalCount > 0) {
                        if (isNotEmpty()) append("  •  ")
                        append("${task.processedCount} / ${task.totalCount} files")
                    } else if (task.processedCount > 0) {
                        if (isNotEmpty()) append("  •  ")
                        append("${task.processedCount} files")
                    }
                }
                if (sub.isNotEmpty() || task.speedBytesPerSec > 0L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = sub,
                            fontSize = 12.sp,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (task.speedBytesPerSec > 0L) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${FileUtils.formatSize(task.speedBytesPerSec)}/s",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.teal
                            )
                        }
                    }
                }

                HorizontalDivider(color = c.divider.copy(alpha = 0.5f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Keep screen on",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary
                        )
                        Text(
                            text = "Prevent display sleep during transfer",
                            fontSize = 11.sp,
                            color = c.textSecondary
                        )
                    }
                    Switch(
                        checked = task.keepScreenOn,
                        onCheckedChange = onToggleKeepScreenOn,
                        colors = SwitchDefaults.colors(checkedTrackColor = c.teal),
                        modifier = Modifier.testTag("task_keep_screen_on")
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.testTag("task_cancel_button")
            ) {
                Text("Cancel", color = c.red)
            }
        },
        confirmButton = {
            TextButton(
                onClick = onRunInBackground,
                modifier = Modifier.testTag("task_background_button")
            ) {
                Text("Background", color = c.teal, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
fun FileChecksumDialog(file: File, onDismiss: () -> Unit, onCopied: (String) -> Unit) {
    val ctx = LocalContext.current
    val c = LocalCryndalColors.current
    var loading by remember { mutableStateOf(true) }
    var md5 by remember { mutableStateOf("") }
    var sha256 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        loading = true
        val res = withContext(Dispatchers.IO) {
            try {
                val target = PrivilegedFs.materializeForRead(file.absolutePath, ctx.cacheDir)
                val dMd5 = MessageDigest.getInstance("MD5")
                val dSha = MessageDigest.getInstance("SHA-256")
                FileInputStream(target).use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        dMd5.update(buf, 0, n)
                        dSha.update(buf, 0, n)
                    }
                }
                val h1 = dMd5.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
                val h2 = dSha.digest().joinToString("") { String.format(Locale.US, "%02x", it) }
                Triple(h1, h2, null as String?)
            } catch (e: Exception) {
                Triple("", "", e.message ?: "Failed")
            }
        }
        md5 = res.first
        sha256 = res.second
        error = res.third
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Checksums", maxLines = 1) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(file.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (error != null) {
                    Text(error ?: "Error", color = c.red)
                } else {
                    Text("MD5", fontSize = 11.sp, color = c.textSecondary)
                    Text(md5, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(4.dp))
                    Text("SHA-256", fontSize = 11.sp, color = c.textSecondary)
                    Text(sha256, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        },
        dismissButton = {
            if (!loading && error == null) {
                TextButton(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("SHA-256", sha256))
                    onCopied("SHA-256 copied")
                }) { Text("Copy SHA-256", color = c.teal) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun FilePropertiesDialog(file: File, meta: PrivilegedEntry? = null, onDismiss: () -> Unit) {
    val isDir = meta?.isDirectory ?: file.isDirectory
    val size = meta?.size ?: file.length()
    val mtime = meta?.lastModifiedMs?.takeIf { it > 0L } ?: file.lastModified()
    val perms = meta?.permissions?.takeIf { it.isNotEmpty() }
    val sb = StringBuilder().apply {
        append("Name: ").append(file.name).append("\n\n")
        append("Path: ").append(file.absolutePath).append("\n\n")
        append("Type: ").append(if (isDir) "Folder" else FileUtils.mime(file)).append("\n\n")
        if (!isDir) {
            append("Size: ").append(FileUtils.formatSize(size))
                .append(" (").append(size).append(" bytes)\n\n")
        }
        if (perms != null) {
            append("Permissions: ").append(perms).append("\n\n")
        }
        if (meta?.symlinkTarget != null) {
            append("Symlink -> ").append(meta.symlinkTarget).append("\n\n")
        }
        append("Modified: ").append(if (mtime > 0L) FileUtils.formatDate(mtime) else "Unknown").append("\n\n")
        append("Readable: ").append(if (file.canRead() || meta != null) "Yes" else "No").append("\n")
        append("Writable: ").append(if (file.canWrite()) "Yes" else "No / Privileged")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Details") },
        text = { Text(sb.toString(), fontSize = 14.sp) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    )
}

@Composable
fun AboutDialog(
    hideRoot: Boolean,
    onToggleHideRoot: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val c = LocalCryndalColors.current
    val version = "2.0"
    val packageName = ctx.packageName

    fun openUrl(url: String) {
        try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(i)
        } catch (_: Exception) {}
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = null,
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(4.dp))
                // App Logo Badge
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.teal.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_allfiles_w),
                        contentDescription = "Cryndal Files",
                        tint = c.teal,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Cryndal Files",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary
                )
                Text(
                    text = "Version $version (Build 200) • Android 5.0+",
                    fontSize = 12.sp,
                    color = c.textSecondary
                )

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = c.divider)
                Spacer(Modifier.height(12.dp))

                // Copyright & Developer Information
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.bg)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Copyright © 2026 Cryndal Software",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary
                    )
                    Text(
                        text = "Developed by Cryndal Software",
                        fontSize = 12.sp,
                        color = c.textSecondary
                    )
                    Text(
                        text = "Mamun M. — Developer",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.teal
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "License: Mozilla Public License 2.0 (MPL-2.0)",
                        fontSize = 11.sp,
                        color = c.textSecondary
                    )
                    Text(
                        text = "Package: $packageName",
                        fontSize = 11.sp,
                        color = c.textSecondary
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Interactive Links & Contacts
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.bg)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AboutLinkRow(
                        title = "Main Website",
                        value = "cryndal.pages.dev",
                        iconRes = R.drawable.ic_phone_w,
                        onClick = { openUrl("https://cryndal.pages.dev") }
                    )
                    HorizontalDivider(color = c.divider.copy(alpha = 0.5f))
                    AboutLinkRow(
                        title = "Source Code",
                        value = "github.com/cryndal-software/cryndal-files",
                        iconRes = R.drawable.ic_code,
                        onClick = { openUrl("https://github.com/cryndal-software/cryndal-files") }
                    )
                    HorizontalDivider(color = c.divider.copy(alpha = 0.5f))
                    AboutLinkRow(
                        title = "Cryndal Software Org",
                        value = "github.com/cryndal-software",
                        iconRes = R.drawable.ic_apps_w,
                        onClick = { openUrl("https://github.com/cryndal-software") }
                    )
                    HorizontalDivider(color = c.divider.copy(alpha = 0.5f))
                    AboutLinkRow(
                        title = "Contact Email",
                        value = "contact.cryndal@gmail.com",
                        iconRes = R.drawable.ic_doc_w,
                        onClick = { openEmailClient(ctx, "contact.cryndal@gmail.com", "Inquiry - Cryndal Files", "") }
                    )
                    HorizontalDivider(color = c.divider.copy(alpha = 0.5f))
                    AboutLinkRow(
                        title = "Bug Reports",
                        value = "report.cryndal@gmail.com",
                        iconRes = R.drawable.ic_more,
                        onClick = { sendBugReportEmail(ctx) }
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                onToggleHideRoot()
                onDismiss()
            }) {
                Text(if (hideRoot) "SHOW ROOT" else "HIDE ROOT", color = c.teal, fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("CLOSE", color = c.teal, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun AboutLinkRow(
    title: String,
    value: String,
    @DrawableRes iconRes: Int,
    onClick: () -> Unit
) {
    val c = LocalCryndalColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(c.teal.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = title,
                tint = c.teal,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 11.sp, color = c.textSecondary)
            Text(value, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.teal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            painter = painterResource(R.drawable.ic_dropdown_w),
            contentDescription = "Open",
            tint = c.textSecondary,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
fun FeaturesDialog(onDismiss: () -> Unit) {
    val c = LocalCryndalColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(c.teal.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_puzzle_w),
                        contentDescription = "Features",
                        tint = c.teal,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Cryndal Files Features",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FeatureItemCard(
                    title = "Root File Manager",
                    desc = "Direct rootfs (/) browsing, system partition inspection, dynamic R/W vs R/O detection, remounting, and su detection (Magisk, KernelSU, APatch).",
                    iconRes = R.drawable.ic_hash_w,
                    tint = c.red
                )
                FeatureItemCard(
                    title = "Android/data & Android/obb",
                    desc = "Complete scoped storage bypass via Shizuku IPC or direct Root fallback to manage private app data and game OBB files on Android 11 to 15+.",
                    iconRes = R.drawable.ic_android_w,
                    tint = c.green
                )
                FeatureItemCard(
                    title = "Fast Wi-Fi File Sharing",
                    desc = "High-speed peer-to-peer file & app transfers over Wi-Fi Direct, Local LAN with instant QR code discovery, and modern Web Browser download mode for PC & iPhone.",
                    iconRes = R.drawable.ic_upload_w,
                    tint = c.teal
                )
                FeatureItemCard(
                    title = "Built-in Code Editor",
                    desc = "Syntax highlighting for Kotlin, Java, Python, C++, HTML, JS, JSON, XML, Markdown & Shell. Real-time search/replace, line numbers, and fast saving.",
                    iconRes = R.drawable.ic_code,
                    tint = c.blue
                )
                FeatureItemCard(
                    title = "Powerful Archive Extractor & Viewer",
                    desc = "Extract and browse ZIP, 7z, RAR, TAR, GZ, BZ2, XZ without decompressing. Full APK Inspector for manifest, components, certificates, and dex files.",
                    iconRes = R.drawable.ic_archive_w,
                    tint = c.orange
                )
                FeatureItemCard(
                    title = "Installed Apps Manager",
                    desc = "View all user and system apps, search instantly, launch, view system app info, extract/backup APK (and split APKS) to Downloads, share, or uninstall.",
                    iconRes = R.drawable.ic_apps_w,
                    tint = c.blue
                )
                FeatureItemCard(
                    title = "All-Storage Media Categories",
                    desc = "Instant scan for Audio, Video, Images, Docs, and Recent files across Internal Storage and external SD cards with fast persistent caching.",
                    iconRes = R.drawable.ic_music_w,
                    tint = c.orange
                )
                FeatureItemCard(
                    title = "Background Operations & Notification",
                    desc = "Copy, move, delete, and archive tasks continue in background with real-time status bar notifications and Keep Screen On toggle.",
                    iconRes = R.drawable.ic_clock_w,
                    tint = c.teal
                )
                FeatureItemCard(
                    title = "Lightweight & Privacy First",
                    desc = "Under 2.5 MB APK size, zero bloat, zero tracking, battery friendly, compatible with Android 5.0 (API 21) up to Android 15/16.",
                    iconRes = R.drawable.ic_phone_w,
                    tint = c.beige
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("CLOSE", color = c.teal, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun FeatureItemCard(
    title: String,
    desc: String,
    @DrawableRes iconRes: Int,
    tint: Color
) {
    val c = LocalCryndalColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(c.bg)
            .padding(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = title,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = desc,
                fontSize = 11.sp,
                color = c.textSecondary,
                lineHeight = 16.sp
            )
        }
    }
}

fun sendBugReportEmail(ctx: Context) {
    val version = UpdateChecker.currentVersion(ctx)
    val device = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})"
    val subject = "[Bug Report] Cryndal Files v$version"
    val body = """
        Device: $device
        App: Cryndal Files v$version (${ctx.packageName})
        -------------------------------------------
        Please describe the bug or issue you encountered:
        
    """.trimIndent()
    openEmailClient(ctx, "report.cryndal@gmail.com", subject, body)
}

private fun openEmailClient(ctx: Context, email: String, subject: String, body: String) {
    val mailtoUri = Uri.parse("mailto:$email?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}")
    // 1) Try launching Gmail directly if available
    try {
        val gmailIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
            setPackage("com.google.android.gm")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(gmailIntent)
        return
    } catch (_: Exception) {
    }
    // 2) Try default mailto handler
    try {
        val mailIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(mailIntent)
        return
    } catch (_: Exception) {
    }
    // 3) Fallback to generic SEND chooser or copy email
    try {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "message/rfc822"
            putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(Intent.createChooser(sendIntent, "Send Email").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    } catch (_: Exception) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Email", email))
        android.widget.Toast.makeText(ctx, "No email app found. Copied $email", android.widget.Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun DebugLogDialog(
    logText: String,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
    onCopied: () -> Unit
) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Debug log") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = logText,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onClear) { Text("Clear") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Cryndal log", logText))
                onCopied()
            }) { Text("Copy") }
        }
    )
}

@Composable
fun UpdateAvailableDialog(
    info: UpdateInfo,
    onDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    val currentVer = remember(ctx) { UpdateChecker.currentVersion(ctx) }
    val changelogLines = remember(info.changelog) {
        info.changelog?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.split('\n')
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = c.card,
            border = BorderStroke(1.dp, c.cardBorder),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("update_available_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.teal.copy(alpha = 0.14f))
                            .border(1.dp, c.teal.copy(alpha = 0.30f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh_w),
                            contentDescription = "Update available",
                            tint = c.teal,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Update available",
                            fontFamily = SpaceGroteskFamily,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.teal.copy(alpha = 0.14f))
                                .border(1.dp, c.teal.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "v$currentVer → v${info.version}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.teal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = c.bg,
                    border = BorderStroke(1.dp, c.divider),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "WHAT'S NEW",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            color = c.sectionHeader
                        )
                        Spacer(Modifier.height(8.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (changelogLines == null) {
                                Text(
                                    text = "No release notes provided for this version.",
                                    fontSize = 13.sp,
                                    color = c.textSecondary,
                                    lineHeight = 19.sp
                                )
                            } else {
                                changelogLines.forEach { rawLine ->
                                    val line = rawLine.trim()
                                    if (line.isEmpty()) {
                                        Spacer(Modifier.height(3.dp))
                                    } else if (line.startsWith("• ")) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .padding(top = 7.dp, end = 8.dp)
                                                    .size(5.dp)
                                                    .clip(CircleShape)
                                                    .background(c.teal)
                                            )
                                            Text(
                                                text = line.removePrefix("• ").trim(),
                                                fontSize = 13.sp,
                                                color = c.textPrimary,
                                                lineHeight = 19.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = line,
                                            fontSize = 13.sp,
                                            fontWeight = if (line.length <= 42 && !line.endsWith('.')) FontWeight.SemiBold else FontWeight.Normal,
                                            color = c.textPrimary,
                                            lineHeight = 19.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Text(
                    text = "Download and install over the current version — files and settings stay safe.",
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    lineHeight = 17.sp
                )

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, c.divider),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("update_later_button")
                    ) {
                        Text(
                            text = "Later",
                            color = c.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Button(
                        onClick = onDownload,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.teal,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("update_download_button")
                    ) {
                        Text(
                            text = "Download",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BusyDialog(message: String, progress: Int? = null) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(message) },
        text = {
            Column {
                Spacer(Modifier.height(6.dp))
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("$progress%", fontSize = 12.sp)
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {}
    )
}

// ---------- Shared Sheet Primitives ----------

@Composable
private fun SheetChip(
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) c.teal.copy(alpha = 0.16f) else c.bg)
            .border(1.dp, if (active) c.teal else c.divider, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) c.teal else c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SheetActionTile(
    title: String,
    @DrawableRes iconRes: Int,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(c.bg)
            .border(1.dp, c.divider.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = title,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = title,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SheetMenuRow(
    title: String,
    subtitle: String? = null,
    @DrawableRes iconRes: Int,
    badge: String? = null,
    badgeColor: Color = LocalCryndalColors.current.teal,
    titleColor: Color = LocalCryndalColors.current.textPrimary,
    iconTint: Color = LocalCryndalColors.current.iconDefault,
    onClick: () -> Unit
) {
    val c = LocalCryndalColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = title,
            tint = iconTint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = titleColor
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (badge != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(badgeColor.copy(alpha = 0.15f))
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = badge,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeColor
                )
            }
        }
    }
}
