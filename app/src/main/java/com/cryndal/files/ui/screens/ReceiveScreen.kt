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
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cryndal.files.R
import com.cryndal.files.data.ApkInstaller
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.InstallOutcome
import com.cryndal.files.share.ReceivedShareFile
import com.cryndal.files.share.WifiDirectController
import com.cryndal.files.ui.components.CryndalTopBar
import com.cryndal.files.ui.components.GhostActionButton
import kotlinx.coroutines.launch
import com.cryndal.files.ui.components.PillButton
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
    val scope = rememberCoroutineScope()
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
        viewModel.startDiscoveryAndHotspot()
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
        val localFile = item.file
        if (localFile != null && localFile.exists() && FileUtils.isApkName(item.name)) {
            scope.launch {
                viewModel.showToast("Preparing ${item.name}…")
                when (val outcome = ApkInstaller.installPackage(ctx, localFile)) {
                    is InstallOutcome.Success -> viewModel.showToast(outcome.message)
                    is InstallOutcome.ConfirmationLaunched -> viewModel.showToast(outcome.message)
                    is InstallOutcome.NeedsPermission -> viewModel.showToast(outcome.message)
                    is InstallOutcome.Error -> viewModel.showToast(outcome.message)
                }
            }
            return
        }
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
                .padding(start = 14.dp, end = 14.dp, bottom = 28.dp)
        ) {
            // Animated Receiver Hero
            TurboRadarHero(
                title = st.deviceName,
                subtitle = st.wifiDirectStatus.ifEmpty { st.statusText },
                badge = if (st.hotspotActive) "Offline Hotspot Active" else "Ready to Receive",
                iconRes = R.drawable.ic_download_w,
                active = true,
                badgeColor = c.teal
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        label = when {
                            st.hotspotBusy -> "Starting…"
                            st.hotspotActive -> "Hotspot ON"
                            else -> "Start Hotspot"
                        },
                        color = if (st.hotspotActive) c.green else c.teal,
                        onClick = { viewModel.toggleOfflineHotspot() },
                        modifier = Modifier.testTag("btn_toggle_hotspot")
                    )
                    GhostActionButton(
                        label = "Rename",
                        color = c.teal,
                        onClick = { showRenameDialog = true },
                        modifier = Modifier.testTag("btn_change_device_name")
                    )
                    GhostActionButton(
                        label = "Refresh",
                        color = c.blue,
                        onClick = { viewModel.refreshNetworkInfo() },
                        modifier = Modifier.testTag("btn_refresh_receive_ips")
                    )
                }
            }

            if (st.needsLocationToggle) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.orange.copy(alpha = 0.14f))
                        .border(1.dp, c.orange.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .clickable {
                            try { ctx.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } catch (_: Exception) {}
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Turn Location ON to enable Offline Hotspot & Wi-Fi Direct on this Android version.",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text("Enable", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.orange)
                }
            }

            // Live incoming transfer banner
            AnimatedVisibility(visible = st.progress != null) {
                st.progress?.let { prog ->
                    Spacer(Modifier.height(12.dp))
                    TurboTransferProgressCard(
                        title = "Receiving ${prog.currentName}",
                        subtitle = "Item ${prog.itemIndex} / ${prog.itemTotal}",
                        progress = prog,
                        indeterminate = false
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Instant Wi-Fi QR & Credentials (so any Sender can join in 1 second via Scan QR!)
            val creds = st.hotspotCreds
            if (creds != null) {
                HotspotQrJoinCard(
                    title = "Instant Wi-Fi Direct / Hotspot",
                    subtitle = st.hotspotHint ?: "Tap Scan QR on Send screen for instant connect",
                    creds = creds,
                    qrBitmap = st.wifiQrBitmap,
                    accent = c.teal,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            } else if (st.fallbackDirectQrBitmap != null && st.localInterfaces.isNotEmpty()) {
                val primary = st.localInterfaces.first()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(c.card)
                        .border(1.dp, c.blue.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                        .padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Instant Connect QR",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "Tap Scan QR on Sender (Same Wi-Fi) for instant pairing",
                        fontSize = 12.sp,
                        color = c.textSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White)
                            .padding(10.dp)
                    ) {
                        Image(
                            bitmap = st.fallbackDirectQrBitmap!!.asImageBitmap(),
                            contentDescription = "Direct connect QR for ${primary.ip}",
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.size(154.dp)
                        )
                    }
                }
            }

            // Auto-accept toggle card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .border(1.dp, c.divider.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-accept incoming transfers",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary
                    )
                    Text(
                        text = if (st.autoAccept) "Files save immediately without prompt" else "Show Accept popup before saving",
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

            // Active Network IPs card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .border(1.dp, c.divider.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Text(
                    text = st.statusText.ifEmpty { "Listening on port ${st.port}" },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary
                )
                Spacer(Modifier.height(6.dp))
                if (st.localInterfaces.isEmpty()) {
                    Text(
                        text = "Tap to open Wi-Fi / Hotspot settings",
                        fontSize = 12.sp,
                        color = c.teal,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            try { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } catch (_: Exception) {}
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
                    text = "Files and APKs sent to this phone are saved in Download/CryndalShare.",
                    fontSize = 13.sp,
                    color = c.textSecondary,
                    modifier = Modifier.padding(start = 2.dp)
                )
            } else {
                st.receivedFiles.forEach { item ->
                    val isApk = FileUtils.isApkName(item.name)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.card)
                            .border(1.dp, c.divider.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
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
                                text = "${FileUtils.formatSize(item.size)} • Download/CryndalShare",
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
