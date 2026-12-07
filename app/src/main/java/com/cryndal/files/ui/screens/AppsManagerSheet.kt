/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.share.InstalledAppEntry
import com.cryndal.files.share.InstalledAppsHelper
import com.cryndal.files.ui.theme.LocalCryndalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsManagerSheet(
    onDismiss: () -> Unit,
    onInspectApk: (File) -> Unit,
    onToast: (String) -> Unit
) {
    val ctx = LocalContext.current
    val c = LocalCryndalColors.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var apps by remember { mutableStateOf<List<InstalledAppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var showSystemApps by remember { mutableStateOf(false) }
    var sortBy by remember { mutableStateOf("name") } // "name" or "size"
    var selectedAppForAction by remember { mutableStateOf<InstalledAppEntry?>(null) }
    var extractingApp by remember { mutableStateOf<String?>(null) }

    fun loadApps(includeSystem: Boolean) {
        loading = true
        scope.launch(Dispatchers.IO) {
            val list = InstalledAppsHelper.listInstalledApps(ctx, includeSystem = includeSystem)
            withContext(Dispatchers.Main) {
                apps = list
                loading = false
            }
        }
    }

    LaunchedEffect(showSystemApps) {
        loadApps(showSystemApps)
    }

    val filteredApps = remember(apps, searchQuery, sortBy) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        var res = if (q.isEmpty()) apps else apps.filter {
            it.label.lowercase(Locale.ROOT).contains(q) || it.packageName.lowercase(Locale.ROOT).contains(q)
        }
        res = if (sortBy == "size") {
            res.sortedByDescending { it.totalSizeBytes }
        } else {
            res.sortedBy { it.label.lowercase(Locale.ROOT) }
        }
        res
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.bg,
        dragHandle = null,
        modifier = Modifier.fillMaxHeight(0.92f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.blue.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_apps_w),
                        contentDescription = "Apps",
                        tint = c.blue,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Installed Apps",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = if (loading) "Loading installed packages..."
                        else "${filteredApps.size} applications ${if (showSystemApps) "(including system)" else "(user apps)"}",
                        fontSize = 12.sp,
                        color = c.textSecondary
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close_w),
                        contentDescription = "Close",
                        tint = c.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            HorizontalDivider(color = c.divider)

            // Search and filters
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search by app name or package...", fontSize = 13.sp, color = c.textSecondary) },
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_search),
                            contentDescription = "Search",
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_close_w),
                                    contentDescription = "Clear",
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
                        .testTag("apps_search_input")
                )

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = showSystemApps,
                        onClick = { showSystemApps = !showSystemApps },
                        label = { Text(if (showSystemApps) "System apps: ON" else "User apps only", fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.teal.copy(alpha = 0.2f),
                            selectedLabelColor = c.teal,
                            containerColor = c.card,
                            labelColor = c.textSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            borderColor = if (showSystemApps) c.teal else c.divider,
                            selectedBorderColor = c.teal,
                            enabled = true,
                            selected = showSystemApps
                        )
                    )

                    FilterChip(
                        selected = sortBy == "size",
                        onClick = { sortBy = if (sortBy == "size") "name" else "size" },
                        label = { Text(if (sortBy == "size") "Sorted by Size" else "Sorted by Name", fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.blue.copy(alpha = 0.2f),
                            selectedLabelColor = c.blue,
                            containerColor = c.card,
                            labelColor = c.textSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            borderColor = if (sortBy == "size") c.blue else c.divider,
                            selectedBorderColor = c.blue,
                            enabled = true,
                            selected = sortBy == "size"
                        )
                    )
                }
            }

            if (loading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = c.teal, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("Reading installed packages...", fontSize = 13.sp, color = c.textSecondary)
                    }
                }
            } else if (filteredApps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No applications found", fontSize = 14.sp, color = c.textSecondary)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        AppListItemCard(
                            app = app,
                            isExtracting = extractingApp == app.packageName,
                            onClick = { selectedAppForAction = app }
                        )
                    }
                    item {
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    // Action dialog for selected app
    selectedAppForAction?.let { app ->
        AppActionDialog(
            app = app,
            onDismiss = { selectedAppForAction = null },
            onOpen = {
                selectedAppForAction = null
                val pm = ctx.packageManager
                val intent = pm.getLaunchIntentForPackage(app.packageName)
                if (intent != null) {
                    try {
                        ctx.startActivity(intent)
                    } catch (e: Exception) {
                        onToast("Failed to launch: ${e.message}")
                    }
                } else {
                    onToast("No launcher activity for ${app.label}")
                }
            },
            onAppInfo = {
                selectedAppForAction = null
                try {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${app.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(intent)
                } catch (e: Exception) {
                    onToast("Failed to open app info: ${e.message}")
                }
            },
            onInspectApk = {
                selectedAppForAction = null
                onDismiss()
                onInspectApk(File(app.baseApkPath))
            },
            onExtractApk = {
                selectedAppForAction = null
                extractingApp = app.packageName
                scope.launch(Dispatchers.IO) {
                    try {
                        val baseFile = File(app.baseApkPath)
                        if (!baseFile.exists()) {
                            withContext(Dispatchers.Main) {
                                extractingApp = null
                                onToast("Base APK not found")
                            }
                            return@launch
                        }
                        val destDir = File(FileUtils.publicDir(android.os.Environment.DIRECTORY_DOWNLOADS), "Cryndal_APKs")
                        if (!destDir.exists()) destDir.mkdirs()

                        val safeName = app.label.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").trim('_').ifEmpty { app.packageName }
                        val safeVer = app.versionName.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").ifEmpty { "1.0" }
                        val targetApk = File(destDir, "${safeName}_v$safeVer.apk")

                        FileInputStream(baseFile).use { input ->
                            FileOutputStream(targetApk).use { output ->
                                input.copyTo(output)
                            }
                        }

                        // Also extract splits if present
                        if (app.splitApkPaths.isNotEmpty()) {
                            val splitsDir = File(destDir, "${safeName}_splits")
                            splitsDir.mkdirs()
                            app.splitApkPaths.forEach { sp ->
                                val sf = File(sp)
                                if (sf.exists()) {
                                    val outSf = File(splitsDir, sf.name)
                                    sf.inputStream().use { inp -> outSf.outputStream().use { outp -> inp.copyTo(outp) } }
                                }
                            }
                        }

                        withContext(Dispatchers.Main) {
                            extractingApp = null
                            onToast("Backed up to Download/Cryndal_APKs/${targetApk.name}")
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            extractingApp = null
                            onToast("Extraction failed: ${e.message}")
                        }
                    }
                }
            },
            onShareApk = {
                selectedAppForAction = null
                try {
                    val baseFile = File(app.baseApkPath)
                    if (!baseFile.exists()) {
                        onToast("Base APK not found")
                        return@AppActionDialog
                    }
                    val uri = FileProviderLite.uriFor(ctx, baseFile)
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/vnd.android.package-archive"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, app.label)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    ctx.startActivity(Intent.createChooser(shareIntent, "Share ${app.label} APK"))
                } catch (e: Exception) {
                    onToast("Share failed: ${e.message}")
                }
            },
            onUninstall = {
                selectedAppForAction = null
                try {
                    val uninstallIntent = Intent(Intent.ACTION_DELETE).apply {
                        data = Uri.parse("package:${app.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(uninstallIntent)
                } catch (e: Exception) {
                    onToast("Uninstall failed: ${e.message}")
                }
            }
        )
    }
}

@Composable
private fun AppListItemCard(
    app: InstalledAppEntry,
    isExtracting: Boolean,
    onClick: () -> Unit
) {
    val ctx = LocalContext.current
    val c = LocalCryndalColors.current
    var iconBitmap by remember(app.packageName) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(app.packageName) {
        withContext(Dispatchers.IO) {
            val bmp = InstalledAppsHelper.getAppIcon(ctx, app.packageName)
            withContext(Dispatchers.Main) {
                iconBitmap = bmp
            }
        }
    }

    Surface(
        color = c.card,
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, c.divider),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("app_item_${app.packageName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Icon
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.bg),
                contentAlignment = Alignment.Center
            ) {
                if (iconBitmap != null) {
                    Image(
                        bitmap = iconBitmap!!.asImageBitmap(),
                        contentDescription = app.label,
                        modifier = Modifier.size(38.dp)
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_apps_w),
                        contentDescription = app.label,
                        tint = c.teal,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = app.label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (app.splitApkPaths.isNotEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(c.blue.copy(alpha = 0.15f))
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text("APKS", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = c.blue)
                        }
                    }
                    if (app.isSystemApp) {
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(c.orange.copy(alpha = 0.15f))
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text("SYSTEM", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = c.orange)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = app.packageName,
                    fontSize = 11.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "v${app.versionName}",
                        fontSize = 11.sp,
                        color = c.textSecondary
                    )
                    Text(
                        text = "•",
                        fontSize = 11.sp,
                        color = c.textSecondary
                    )
                    Text(
                        text = FileUtils.formatSize(app.totalSizeBytes),
                        fontSize = 11.sp,
                        color = c.teal,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            if (isExtracting) {
                CircularProgressIndicator(
                    color = c.teal,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_more),
                    contentDescription = "Options",
                    tint = c.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun AppActionDialog(
    app: InstalledAppEntry,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onAppInfo: () -> Unit,
    onInspectApk: () -> Unit,
    onExtractApk: () -> Unit,
    onShareApk: () -> Unit,
    onUninstall: () -> Unit
) {
    val c = LocalCryndalColors.current

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = c.card,
            border = androidx.compose.foundation.BorderStroke(1.dp, c.divider),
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
                    text = app.label,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${app.packageName} • v${app.versionName} • ${FileUtils.formatSize(app.totalSizeBytes)}",
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = c.divider)
                Spacer(Modifier.height(8.dp))

                ActionRow(iconRes = R.drawable.ic_file, label = "Launch App", tint = c.teal, onClick = onOpen)
                ActionRow(iconRes = R.drawable.ic_puzzle_w, label = "Inspect APK Contents", tint = c.blue, onClick = onInspectApk)
                ActionRow(iconRes = R.drawable.ic_download_w, label = "Backup / Extract APK", tint = c.green, onClick = onExtractApk)
                ActionRow(iconRes = R.drawable.ic_upload_w, label = "Share APK File", tint = c.teal, onClick = onShareApk)
                ActionRow(iconRes = R.drawable.ic_code, label = "System App Info", tint = c.beige, onClick = onAppInfo)
                ActionRow(iconRes = R.drawable.ic_trash_w, label = "Uninstall Application", tint = c.red, onClick = onUninstall)

                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Close", color = c.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun ActionRow(
    @DrawableRes iconRes: Int,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    val c = LocalCryndalColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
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
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            fontSize = 14.sp,
            color = c.textPrimary,
            fontWeight = FontWeight.Medium
        )
    }
}
