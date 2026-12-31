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
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.cryndal.files.data.ApkInstaller
import com.cryndal.files.data.DeviceApkEntry
import com.cryndal.files.data.DeviceApkScanner
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.InstallOutcome
import com.cryndal.files.data.RootHelper
import com.cryndal.files.share.InstalledAppEntry
import com.cryndal.files.share.InstalledAppsHelper
import com.cryndal.files.shizuku.ShizukuManager
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.cryndal.files.ui.theme.SpaceGroteskFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Composable
fun AppsManagerScreen(
    onBack: () -> Unit,
    onInspectApk: (File) -> Unit,
    onBrowseArchive: (File) -> Unit,
    onToast: (String) -> Unit
) {
    val ctx = LocalContext.current
    val c = LocalCryndalColors.current
    val scope = rememberCoroutineScope()

    BackHandler(onBack = onBack)

    // 0 = Installed Apps (left), 1 = APK & Splits on device (right)
    var activeTab by remember { mutableIntStateOf(0) }

    // Installed Apps tab state (pre-populated from RAM cache when available)
    var showSystemApps by remember { mutableStateOf(false) }
    var apps by remember {
        mutableStateOf(InstalledAppsHelper.getCachedApps(false) ?: emptyList())
    }
    var loading by remember {
        mutableStateOf(InstalledAppsHelper.getCachedApps(false) == null)
    }
    var searchQuery by remember { mutableStateOf("") }
    var sortBy by remember { mutableStateOf("name") } // "name" or "size"
    var selectedAppForAction by remember { mutableStateOf<InstalledAppEntry?>(null) }
    var extractingApp by remember { mutableStateOf<String?>(null) }

    // Device APKs & Splits tab state
    var deviceApks by remember {
        mutableStateOf(DeviceApkScanner.getCachedEntries() ?: emptyList())
    }
    var scanningApks by remember { mutableStateOf(DeviceApkScanner.getCachedEntries() == null) }
    var apkSearchQuery by remember { mutableStateOf("") }
    var apkFilterKind by remember { mutableStateOf("all") }
    var apkSortMode by remember { mutableStateOf("date") }
    var installingApkPath by remember { mutableStateOf<String?>(null) }
    var installStatusMessage by remember { mutableStateOf<String?>(null) }

    val installerModeLabel = remember(activeTab, installingApkPath) {
        when {
            RootHelper.isRootActive() -> "Root"
            ShizukuManager.isReady() -> "Shizuku"
            else -> "System"
        }
    }

    fun loadApps(includeSystem: Boolean, forceRefresh: Boolean = false) {
        val cached = if (!forceRefresh) InstalledAppsHelper.getCachedApps(includeSystem) else null
        if (cached != null) {
            apps = cached
            loading = false
        } else {
            loading = true
        }
        scope.launch(Dispatchers.IO) {
            if (cached != null && !forceRefresh) {
                kotlinx.coroutines.delay(240L)
            }
            val list = InstalledAppsHelper.listInstalledApps(ctx, includeSystem = includeSystem)
            withContext(Dispatchers.Main) {
                apps = list
                loading = false
            }
        }
    }

    fun loadDeviceApks(forceRefresh: Boolean) {
        scanningApks = deviceApks.isEmpty() || forceRefresh
        scope.launch {
            if (!forceRefresh && deviceApks.isNotEmpty()) {
                kotlinx.coroutines.delay(260L)
            }
            val list = DeviceApkScanner.scanAllApks(ctx, forceRefresh = forceRefresh)
            deviceApks = list
            scanningApks = false
        }
    }

    LaunchedEffect(showSystemApps) {
        loadApps(showSystemApps)
    }

    LaunchedEffect(Unit) {
        loadDeviceApks(forceRefresh = DeviceApkScanner.getCachedEntries() == null)
    }

    LaunchedEffect(Unit) {
        ApkInstaller.events.collect { ev ->
            if (ev.success) {
                loadApps(showSystemApps, forceRefresh = true)
            }
        }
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

    Scaffold(
        containerColor = c.bg,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.bg)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .padding(start = 6.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_apps_back")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(c.card)
                                .border(1.dp, c.cardBorder, androidx.compose.foundation.shape.CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_back),
                                contentDescription = "Back",
                                tint = c.iconDefault,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (activeTab == 0) "Apps" else "APK & Splits",
                                fontFamily = SpaceGroteskFamily,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.textPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            val modeColor = when (installerModeLabel) {
                                "Root" -> c.red
                                "Shizuku" -> c.green
                                else -> c.blue
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(modeColor.copy(alpha = 0.16f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = installerModeLabel.uppercase(Locale.US),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = modeColor
                                )
                            }
                        }
                        Text(
                            text = if (activeTab == 0) {
                                if (loading) "Loading installed packages..."
                                else "${filteredApps.size} apps ${if (showSystemApps) "(including system)" else "(user apps)"}"
                            } else {
                                if (scanningApks) "Scanning storage for APK, APKS & Split APKs..."
                                else "${deviceApks.size} installable packages found on phone"
                            },
                            fontSize = 12.sp,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            if (activeTab == 1) loadDeviceApks(forceRefresh = true)
                            else loadApps(showSystemApps, forceRefresh = true)
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_refresh_device_apks")
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh_w),
                            contentDescription = "Refresh",
                            tint = c.teal,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Segmented Tab Bar: Installed Apps (Left) | APK & Splits (Right)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.card)
                        .border(1.dp, c.cardBorder, RoundedCornerShape(12.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppsTabButton(
                        label = "Installed Apps (${apps.size})",
                        selected = activeTab == 0,
                        accent = c.blue,
                        onClick = { activeTab = 0 },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tab_installed_apps")
                    )
                    AppsTabButton(
                        label = if (scanningApks && deviceApks.isEmpty()) "APK & Splits (…)"
                        else "APK & Splits (${deviceApks.size})",
                        selected = activeTab == 1,
                        accent = c.teal,
                        onClick = { activeTab = 1 },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tab_device_apks")
                    )
                }

                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = c.divider)
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
        ) {
            if (activeTab == 1) {
                DeviceApksTab(
                    entries = deviceApks,
                    loading = scanningApks,
                    installingPath = installingApkPath,
                    installStatusMessage = installStatusMessage,
                    installerModeLabel = installerModeLabel,
                    searchQuery = apkSearchQuery,
                    onSearchQueryChange = { apkSearchQuery = it },
                    filterKind = apkFilterKind,
                    onFilterKindChange = { apkFilterKind = it },
                    sortMode = apkSortMode,
                    onSortModeChange = { apkSortMode = it },
                    onInstallApk = { entry ->
                        if (installingApkPath != null) return@DeviceApksTab
                        installingApkPath = entry.file.absolutePath
                        installStatusMessage = "Preparing ${entry.name}…"
                        scope.launch {
                            val outcome = ApkInstaller.installPackage(ctx, entry.file) { msg ->
                                installStatusMessage = msg
                            }
                            installingApkPath = null
                            installStatusMessage = null
                            when (outcome) {
                                is InstallOutcome.Success -> {
                                    onToast(outcome.message)
                                    loadApps(showSystemApps, forceRefresh = true)
                                }
                                is InstallOutcome.ConfirmationLaunched -> onToast(outcome.message)
                                is InstallOutcome.NeedsPermission -> onToast(outcome.message)
                                is InstallOutcome.Error -> onToast(outcome.message)
                            }
                        }
                    },
                    onInspectApk = { f -> onInspectApk(f) },
                    onBrowseArchive = { f -> onBrowseArchive(f) },
                    onShareApk = { f ->
                        try {
                            val uri = FileProviderLite.uriFor(ctx, f)
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = FileUtils.mime(f)
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, f.name)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(shareIntent, "Share ${f.name}"))
                        } catch (e: Exception) {
                            onToast("Share failed: ${e.message}")
                        }
                    },
                    onDeleteApk = { entry ->
                        scope.launch(Dispatchers.IO) {
                            val ok = FileUtils.deleteRec(entry.file)
                            DeviceApkScanner.invalidate()
                            val refreshed = DeviceApkScanner.scanAllApks(ctx, forceRefresh = true)
                            withContext(Dispatchers.Main) {
                                deviceApks = refreshed
                                onToast(if (ok) "Deleted ${entry.name}" else "Could not delete ${entry.name}")
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            } else {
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
                        val outFile: File = if (app.splitApkPaths.isNotEmpty()) {
                            val bundle = File(destDir, "${safeName}_v$safeVer.apks")
                            ZipOutputStream(FileOutputStream(bundle)).use { zos ->
                                val buf = ByteArray(32 * 1024)
                                zos.putNextEntry(ZipEntry("base.apk"))
                                FileInputStream(baseFile).use { inp ->
                                    while (true) {
                                        val n = inp.read(buf)
                                        if (n <= 0) break
                                        zos.write(buf, 0, n)
                                    }
                                }
                                zos.closeEntry()
                                app.splitApkPaths.forEachIndexed { idx, sp ->
                                    val sf = File(sp)
                                    if (sf.exists()) {
                                        val eName = sf.name.ifBlank { "split_$idx.apk" }
                                        zos.putNextEntry(ZipEntry(eName))
                                        FileInputStream(sf).use { inp ->
                                            while (true) {
                                                val n = inp.read(buf)
                                                if (n <= 0) break
                                                zos.write(buf, 0, n)
                                            }
                                        }
                                        zos.closeEntry()
                                    }
                                }
                            }
                            bundle
                        } else {
                            val targetApk = File(destDir, "${safeName}_v$safeVer.apk")
                            FileInputStream(baseFile).use { input ->
                                FileOutputStream(targetApk).use { output ->
                                    input.copyTo(output)
                                }
                            }
                            targetApk
                        }

                        DeviceApkScanner.invalidate()
                        val updatedList = DeviceApkScanner.scanAllApks(ctx, forceRefresh = true)

                        withContext(Dispatchers.Main) {
                            deviceApks = updatedList
                            extractingApp = null
                            onToast("Backed up to Download/Cryndal_APKs/${outFile.name}")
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
    var iconBitmap by remember(app.packageName) {
        mutableStateOf(InstalledAppsHelper.getCachedIcon(app.packageName))
    }

    LaunchedEffect(app.packageName) {
        if (iconBitmap == null) {
            iconBitmap = withContext(Dispatchers.IO) {
                InstalledAppsHelper.getAppIcon(ctx, app.packageName)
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
private fun AppsTabButton(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) accent.copy(alpha = 0.18f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, accent.copy(alpha = 0.45f)) else null,
        modifier = modifier.height(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) accent else c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun ActionRow(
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
