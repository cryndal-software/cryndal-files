/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cryndal.files.R
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.share.ReceivedShareFile
import com.cryndal.files.share.WifiDirectController
import com.cryndal.files.ui.components.CryndalTopBar
import com.cryndal.files.ui.components.GhostActionButton
import com.cryndal.files.ui.components.PulseRadar
import com.cryndal.files.ui.components.TextPromptDialog
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.cryndal.files.viewmodel.ReceiveViewModel

@Composable
fun ReceiveScreen(
    onBack: () -> Unit,
    viewModel: ReceiveViewModel = viewModel()
) {
    val st by viewModel.state.collectAsStateWithLifecycle()
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var showRenameDialog by remember { mutableStateOf(false) }

    DisposableEffect(ctx) {
        val window = (ctx as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.startWifiDirect()
    }

    LaunchedEffect(st.requestPermissionNonce) {
        if (st.requestPermissionNonce > 0) {
            permLauncher.launch(WifiDirectController.requiredPermissions())
        }
    }

    LaunchedEffect(st.pendingOffer?.offerId) {
        if (st.pendingOffer != null) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                RingtoneManager.getRingtone(ctx, uri)?.play()
            } catch (_: Throwable) {}
        }
    }

    LaunchedEffect(st.toastMessage) {
        st.toastMessage?.let { msg ->
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    fun openReceived(item: ReceivedShareFile) {
        try {
            val uri = item.contentUri ?: item.file?.let { FileProviderLite.uriFor(ctx, it) }
            if (uri == null) {
                viewModel.showToast("File not found")
                return
            }
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, item.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(i, "Open"))
        } catch (_: Exception) {
            viewModel.showToast("No app to open this file")
        }
    }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            Box(modifier = Modifier.statusBarsPadding()) {
                CryndalTopBar(title = "Receive Files", onBack = onBack)
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 14.dp, end = 14.dp, bottom = 24.dp)
        ) {
            // Hero Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.card)
                    .border(1.dp, c.divider.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PulseRadar(
                    color = c.teal,
                    iconRes = R.drawable.ic_download_w,
                    size = 120.dp,
                    iconSize = 42.dp
                )
                Text(
                    text = "THIS DEVICE",
                    fontSize = 11.sp,
                    color = c.sectionHeader,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = st.deviceName,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                    textAlign = TextAlign.Center
                )
                if (st.wifiDirectStatus.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = st.wifiDirectStatus,
                        fontSize = 12.sp,
                        color = c.teal,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostActionButton(
                        label = "Rename",
                        color = c.teal,
                        onClick = { showRenameDialog = true },
                        modifier = Modifier.testTag("btn_change_device_name")
                    )
                    GhostActionButton(
                        label = "Refresh IPs",
                        color = c.blue,
                        onClick = { viewModel.refreshNetworkInfo() },
                        modifier = Modifier.testTag("btn_refresh_receive_ips")
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.bg)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-accept incoming files",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary
                        )
                        Text(
                            text = if (st.autoAccept) "Files save immediately without prompt" else "Show Accept popup before receiving",
                            fontSize = 11.sp,
                            color = c.textSecondary
                        )
                    }
                    Switch(
                        checked = st.autoAccept,
                        onCheckedChange = { viewModel.setAutoAccept(it) },
                        modifier = Modifier.testTag("switch_auto_accept")
                    )
                }
            }

            // Network Addresses Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .border(1.dp, c.divider.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Text(
                    text = st.statusText.ifEmpty { "Ready to receive" },
                    fontSize = 13.sp,
                    color = c.textPrimary,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(6.dp))
                if (st.localInterfaces.isEmpty()) {
                    Text(
                        text = "Tap here to open Wi-Fi / Hotspot settings",
                        fontSize = 12.sp,
                        color = c.teal,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            try {
                                ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                            } catch (_: Exception) {
                                viewModel.showToast("Open Settings > Wi-Fi")
                            }
                        }
                    )
                } else {
                    st.localInterfaces.forEach { iface ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(iface.label, fontSize = 12.sp, color = c.textSecondary)
                            Text(
                                text = "${iface.ip}:${st.port}",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = c.teal
                            )
                        }
                    }
                }
            }

            // Live incoming progress
            st.progress?.let { prog ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.teal.copy(alpha = 0.12f))
                        .border(1.dp, c.teal.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = st.progressLabel,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.teal
                    )
                    if (prog.bytesTotal > 0) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (prog.percent / 100f).coerceIn(0f, 1f) },
                            color = c.teal,
                            trackColor = c.progressTrack,
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                        )
                    }
                }
            }

            Text(
                text = "RECEIVED FILES (${st.receivedFiles.size})",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = c.sectionHeader,
                letterSpacing = 0.8.sp,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp)
            )

            if (st.receivedFiles.isEmpty()) {
                Text(
                    text = "Files and APKs sent to this phone will be saved in Download/CryndalShare.",
                    fontSize = 13.sp,
                    color = c.textSecondary,
                    modifier = Modifier.padding(start = 2.dp)
                )
            } else {
                st.receivedFiles.forEach { item ->
                    val isApk = item.name.endsWith(".apk", ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(c.card)
                            .border(1.dp, c.divider.copy(alpha = 0.5f), RoundedCornerShape(13.dp))
                            .clickable { openReceived(item) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.MiddleEllipsis
                            )
                            Text(
                                text = "${FileUtils.formatSize(item.size)}  •  Download/CryndalShare",
                                fontSize = 11.sp,
                                color = c.textSecondary
                            )
                        }
                        GhostActionButton(
                            label = if (isApk) "Install" else "Open",
                            color = c.teal,
                            onClick = { openReceived(item) },
                            modifier = Modifier.testTag("open_received_${item.name}")
                        )
                    }
                }
            }
        }
    }

    st.pendingOffer?.let { offer ->
        AlertDialog(
            onDismissRequest = { /* Keep prompt visible until Accept or Decline */ },
            title = {
                Text(
                    text = "${offer.senderName} wants to send ${offer.itemCount} item(s)",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (offer.totalBytes > 0L) {
                        Text(
                            text = "Total size: ${FileUtils.formatSize(offer.totalBytes)} • ${offer.remoteIp}",
                            fontSize = 12.sp,
                            color = c.textSecondary
                        )
                    }
                    if (offer.previewNames.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(c.bg)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            offer.previewNames.forEach { fileName ->
                                Text(
                                    text = "• $fileName",
                                    fontSize = 12.sp,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (offer.itemCount > offer.previewNames.size) {
                                Text(
                                    text = "+${offer.itemCount - offer.previewNames.size} more…",
                                    fontSize = 11.sp,
                                    color = c.textSecondary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.acceptPendingOffer() },
                    colors = ButtonDefaults.buttonColors(containerColor = c.teal, contentColor = Color.White),
                    modifier = Modifier.testTag("btn_accept_offer")
                ) {
                    Text("Accept", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.declinePendingOffer() },
                    modifier = Modifier.testTag("btn_decline_offer")
                ) {
                    Text("Decline", color = c.red, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    if (showRenameDialog) {
        TextPromptDialog(
            title = "Device name",
            message = "Other phones will see this name when scanning.",
            initialValue = st.deviceName,
            confirmLabel = "Save",
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName ->
                showRenameDialog = false
                viewModel.setDeviceName(newName)
            }
        )
    }
}
