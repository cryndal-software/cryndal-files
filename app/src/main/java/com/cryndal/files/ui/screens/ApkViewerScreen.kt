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
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.PackageInfoCompat
import com.cryndal.files.R
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.PrivilegedFs
import com.cryndal.files.ui.components.CryndalTopBar
import com.cryndal.files.ui.components.PillButton
import com.cryndal.files.ui.theme.LocalCryndalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.zip.ZipFile

private data class ApkDetails(
    val appLabel: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val fileSize: Long,
    val icon: Bitmap?,
    val permissions: List<String>,
    val activities: List<String>,
    val services: List<String>,
    val receivers: List<String>,
    val providers: List<String>,
    val nativeAbis: List<String>,
    val dexCount: Int,
    val entryCount: Int,
    val certSubject: String?,
    val certSha256: String?,
    val installedVersion: String?
)

private fun drawableToBitmap(drawable: Drawable): Bitmap {
    if (drawable is BitmapDrawable && drawable.bitmap != null) {
        return drawable.bitmap
    }
    val w = drawable.intrinsicWidth.coerceAtLeast(128)
    val h = drawable.intrinsicHeight.coerceAtLeast(128)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bmp
}

@Suppress("DEPRECATION")
private fun loadApkDetails(ctx: Context, apkPath: String): ApkDetails? {
    val file = PrivilegedFs.materializeForRead(apkPath, ctx.cacheDir)
    val resolvedPath = file.absolutePath
    if (!file.exists() || file.isDirectory) return null
    val pm = ctx.packageManager

    val baseFlags = PackageManager.GET_ACTIVITIES or
        PackageManager.GET_SERVICES or
        PackageManager.GET_RECEIVERS or
        PackageManager.GET_PROVIDERS or
        PackageManager.GET_PERMISSIONS or
        PackageManager.GET_META_DATA
    val signFlag = if (Build.VERSION.SDK_INT >= 28) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        PackageManager.GET_SIGNATURES
    }

    var tempExtractedBase: File? = null
    val inspectTarget: File = try {
        if (FileUtils.isSplitBundleName(file.name)) {
            ZipFile(file).use { zf ->
                val apkEntries = ArrayList<java.util.zip.ZipEntry>()
                val en = zf.entries()
                while (en.hasMoreElements()) {
                    val e = en.nextElement()
                    if (!e.isDirectory && e.name.lowercase(Locale.US).endsWith(".apk")) {
                        apkEntries.add(e)
                    }
                }
                val baseEntry = apkEntries.firstOrNull { com.cryndal.files.data.ApkSplitSelector.isBaseApkEntry(it.name) }
                    ?: apkEntries.firstOrNull { !com.cryndal.files.data.ApkSplitSelector.isSplitFileName(it.name) }
                    ?: apkEntries.firstOrNull()
                if (baseEntry != null) {
                    val out = File(ctx.cacheDir, "inspect_base_${System.nanoTime()}.apk")
                    zf.getInputStream(baseEntry).use { inp ->
                        java.io.FileOutputStream(out).use { fos -> inp.copyTo(fos) }
                    }
                    tempExtractedBase = out
                    out
                } else file
            }
        } else file
    } catch (_: Throwable) {
        file
    }
    val inspectPath = inspectTarget.absolutePath

    val pkgInfo: PackageInfo = try {
        pm.getPackageArchiveInfo(inspectPath, baseFlags or signFlag)
    } catch (_: Throwable) {
        pm.getPackageArchiveInfo(inspectPath, baseFlags)
    } ?: run {
        try { tempExtractedBase?.delete() } catch (_: Throwable) {}
        return null
    }

    val appInfo = pkgInfo.applicationInfo
    var label = file.name
    var iconBmp: Bitmap? = null
    var minSdk = 1
    var targetSdk = 0

    if (appInfo != null) {
        appInfo.sourceDir = inspectPath
        appInfo.publicSourceDir = inspectPath
        label = try {
            appInfo.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: file.name
        } catch (_: Throwable) {
            file.name
        }
        iconBmp = try {
            appInfo.loadIcon(pm)?.let { drawableToBitmap(it) }
        } catch (_: Throwable) {
            null
        }
        minSdk = if (Build.VERSION.SDK_INT >= 24) appInfo.minSdkVersion else 1
        targetSdk = appInfo.targetSdkVersion
    }

    val installedVer = try {
        val existing = pm.getPackageInfo(pkgInfo.packageName, 0)
        "${existing.versionName ?: "?"} (${PackageInfoCompat.getLongVersionCode(existing)})"
    } catch (_: Throwable) {
        null
    }

    var certSubject: String? = null
    var certSha256: String? = null
    try {
        val rawSigBytes: ByteArray? = if (Build.VERSION.SDK_INT >= 28) {
            pkgInfo.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
                ?: pkgInfo.signingInfo?.signingCertificateHistory?.firstOrNull()?.toByteArray()
        } else {
            pkgInfo.signatures?.firstOrNull()?.toByteArray()
        }
        if (rawSigBytes != null) {
            val md = MessageDigest.getInstance("SHA-256").digest(rawSigBytes)
            certSha256 = md.joinToString(":") { String.format(Locale.US, "%02X", it) }
            val cf = CertificateFactory.getInstance("X.509")
            val cert = cf.generateCertificate(ByteArrayInputStream(rawSigBytes)) as? X509Certificate
            certSubject = cert?.subjectX500Principal?.name
        }
    } catch (_: Throwable) {
    }

    var dexCount = 0
    var entryCount = 0
    val abis = LinkedHashSet<String>()
    try {
        ZipFile(file).use { zf ->
            val en = zf.entries()
            while (en.hasMoreElements()) {
                val e = en.nextElement()
                if (e.isDirectory) continue
                entryCount++
                val n = e.name
                if (n.endsWith(".dex") && !n.contains('/')) dexCount++
                if (n.startsWith("lib/")) {
                    val parts = n.split('/')
                    if (parts.size >= 3 && parts[1].isNotEmpty()) abis.add(parts[1])
                }
            }
        }
    } catch (_: Throwable) {
    }

    try { tempExtractedBase?.delete() } catch (_: Throwable) {}
    return ApkDetails(
        appLabel = label,
        packageName = pkgInfo.packageName ?: "unknown",
        versionName = pkgInfo.versionName ?: "?",
        versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo),
        minSdk = minSdk,
        targetSdk = targetSdk,
        fileSize = file.length(),
        icon = iconBmp,
        permissions = pkgInfo.requestedPermissions?.toList()?.sorted() ?: emptyList(),
        activities = pkgInfo.activities?.map { it.name }?.sorted() ?: emptyList(),
        services = pkgInfo.services?.map { it.name }?.sorted() ?: emptyList(),
        receivers = pkgInfo.receivers?.map { it.name }?.sorted() ?: emptyList(),
        providers = pkgInfo.providers?.map { it.name }?.sorted() ?: emptyList(),
        nativeAbis = abis.toList().sorted(),
        dexCount = dexCount,
        entryCount = entryCount,
        certSubject = certSubject,
        certSha256 = certSha256,
        installedVersion = installedVer
    )
}

@Composable
fun ApkViewerScreen(
    path: String,
    name: String,
    onBack: () -> Unit,
    onBrowseContents: (path: String, name: String) -> Unit
) {
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var details by remember { mutableStateOf<ApkDetails?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Overview, 1=Permissions, 2=Components

    LaunchedEffect(path) {
        loading = true
        details = withContext(Dispatchers.IO) { loadApkDetails(ctx, path) }
        loading = false
    }

    var installingStatus by remember { mutableStateOf<String?>(null) }

    fun installApk() {
        if (installingStatus != null) return
        installingStatus = "Preparing…"
        scope.launch {
            val outcome = com.cryndal.files.data.ApkInstaller.installPackage(ctx, File(path)) { msg ->
                installingStatus = msg
            }
            installingStatus = null
            when (outcome) {
                is com.cryndal.files.data.InstallOutcome.Success ->
                    Toast.makeText(ctx, outcome.message, Toast.LENGTH_SHORT).show()
                is com.cryndal.files.data.InstallOutcome.ConfirmationLaunched ->
                    Toast.makeText(ctx, outcome.message, Toast.LENGTH_SHORT).show()
                is com.cryndal.files.data.InstallOutcome.NeedsPermission ->
                    Toast.makeText(ctx, outcome.message, Toast.LENGTH_LONG).show()
                is com.cryndal.files.data.InstallOutcome.Error ->
                    Toast.makeText(ctx, outcome.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            Column(modifier = Modifier.statusBarsPadding().background(c.bg)) {
                CryndalTopBar(
                    title = name,
                    onBack = onBack,
                    rightAction = {
                        PillButton(
                            label = "Browse APK",
                            color = c.blue,
                            onClick = { onBrowseContents(path, name) },
                            modifier = Modifier.testTag("apk_browse_button")
                        )
                    }
                )
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .navigationBarsPadding()
        ) {
            when {
                loading -> {
                    CircularProgressIndicator(
                        color = c.teal,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                details == null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Could not parse APK metadata",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary
                        )
                        Text(
                            text = "The file may be corrupted or an unsupported split bundle.",
                            fontSize = 13.sp,
                            color = c.textSecondary
                        )
                        PillButton(
                            label = "Browse archive contents",
                            color = c.teal,
                            onClick = { onBrowseContents(path, name) }
                        )
                    }
                }
                else -> {
                    val info = details!!
                    val componentCount = info.activities.size + info.services.size +
                        info.receivers.size + info.providers.size

                    Column(modifier = Modifier.fillMaxSize()) {
                        // Header card
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.card)
                                .padding(14.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (info.icon != null) {
                                    Image(
                                        bitmap = info.icon.asImageBitmap(),
                                        contentDescription = info.appLabel,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                } else {
                                    Image(
                                        painter = painterResource(R.drawable.ic_apk),
                                        contentDescription = info.appLabel,
                                        modifier = Modifier.size(56.dp)
                                    )
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = info.appLabel,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = info.packageName,
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = c.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "v${info.versionName} (${info.versionCode})  •  ${FileUtils.formatSize(info.fileSize)}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = c.teal
                                    )
                                }
                            }

                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(c.teal)
                                        .clickable { installApk() }
                                        .padding(vertical = 10.dp)
                                        .testTag("apk_install_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = installingStatus ?: if (info.installedVersion != null) "Update / Install" else "Install APK",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(c.bg)
                                        .border(1.dp, c.divider, RoundedCornerShape(12.dp))
                                        .clickable { onBrowseContents(path, name) }
                                        .padding(vertical = 10.dp)
                                        .testTag("apk_inspect_zip_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Files (${info.entryCount})",
                                        color = c.textPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        // Tabs
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ApkTabChip(
                                label = "Overview",
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                modifier = Modifier.weight(1f)
                            )
                            ApkTabChip(
                                label = "Perms (${info.permissions.size})",
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                modifier = Modifier.weight(1f)
                            )
                            ApkTabChip(
                                label = "Parts ($componentCount)",
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            when (selectedTab) {
                                0 -> {
                                    item {
                                        ApkInfoSection(title = "Package & SDK") {
                                            ApkKeyValue("Package ID", info.packageName, mono = true)
                                            ApkKeyValue("Version", "${info.versionName} (code ${info.versionCode})")
                                            ApkKeyValue("Min SDK", "API ${info.minSdk}")
                                            ApkKeyValue("Target SDK", if (info.targetSdk > 0) "API ${info.targetSdk}" else "Unknown")
                                            ApkKeyValue(
                                                "Installed on device",
                                                info.installedVersion ?: "Not installed"
                                            )
                                        }
                                    }
                                    item {
                                        ApkInfoSection(title = "Archive & Architecture") {
                                            ApkKeyValue("APK Size", "${FileUtils.formatSize(info.fileSize)} (${info.fileSize} bytes)")
                                            ApkKeyValue("Zip Entries", "${info.entryCount} files")
                                            ApkKeyValue("DEX Files", "$dexLabel ${info.dexCount}")
                                            ApkKeyValue(
                                                "Native ABIs",
                                                if (info.nativeAbis.isEmpty()) "Pure Dalvik/ART (none)"
                                                else info.nativeAbis.joinToString(", ")
                                            )
                                        }
                                    }
                                    item {
                                        ApkInfoSection(title = "Signing Certificate") {
                                            ApkKeyValue("Subject", info.certSubject ?: "Unavailable", mono = true)
                                            ApkKeyValue("SHA-256", info.certSha256 ?: "Unavailable", mono = true)
                                        }
                                    }
                                }
                                1 -> {
                                    if (info.permissions.isEmpty()) {
                                        item {
                                            Text(
                                                text = "This APK requests no permissions.",
                                                color = c.textSecondary,
                                                fontSize = 14.sp,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    } else {
                                        items(info.permissions) { perm ->
                                            val shortName = perm.substringAfterLast('.')
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(c.card)
                                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                            ) {
                                                Text(
                                                    text = shortName,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = c.textPrimary
                                                )
                                                Text(
                                                    text = perm,
                                                    fontSize = 11.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = c.textSecondary
                                                )
                                            }
                                        }
                                    }
                                }
                                2 -> {
                                    if (componentCount == 0) {
                                        item {
                                            Text(
                                                text = "No components declared.",
                                                color = c.textSecondary,
                                                fontSize = 14.sp,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                    } else {
                                        if (info.activities.isNotEmpty()) {
                                            item { ApkComponentGroup("Activities", info.activities) }
                                        }
                                        if (info.services.isNotEmpty()) {
                                            item { ApkComponentGroup("Services", info.services) }
                                        }
                                        if (info.receivers.isNotEmpty()) {
                                            item { ApkComponentGroup("Receivers", info.receivers) }
                                        }
                                        if (info.providers.isNotEmpty()) {
                                            item { ApkComponentGroup("Providers", info.providers) }
                                        }
                                    }
                                }
                            }
                            item { Spacer(Modifier.height(14.dp)) }
                        }
                    }
                }
            }
        }
    }
}

private const val dexLabel = "classes.dex count:"

@Composable
private fun ApkTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) c.teal.copy(alpha = 0.16f) else c.card)
            .border(1.dp, if (selected) c.teal else c.divider, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) c.teal else c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ApkInfoSection(title: String, content: @Composable () -> Unit) {
    val c = LocalCryndalColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.card)
            .padding(12.dp)
    ) {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = c.teal,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        content()
    }
}

@Composable
private fun ApkKeyValue(label: String, value: String, mono: Boolean = false) {
    val c = LocalCryndalColors.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(text = label, fontSize = 11.sp, color = c.textSecondary)
        Text(
            text = value,
            fontSize = 13.sp,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            color = c.textPrimary
        )
        HorizontalDivider(
            color = c.divider.copy(alpha = 0.5f),
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun ApkComponentGroup(title: String, itemsList: List<String>) {
    val c = LocalCryndalColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.card)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "$title (${itemsList.size})",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = c.teal,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        for (cls in itemsList) {
            Text(
                text = cls,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = c.textPrimary
            )
        }
    }
}
