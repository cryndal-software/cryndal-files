/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.wifi.p2p.WifiP2pDevice
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cryndal.files.R
import com.cryndal.files.data.FileUtils
import com.cryndal.files.share.InstalledAppsHelper
import com.cryndal.files.share.ShareItemKind
import com.cryndal.files.share.ShareNetwork
import com.cryndal.files.share.SharePeer
import com.cryndal.files.share.ShareQueuedItem
import com.cryndal.files.share.WifiDirectController
import com.cryndal.files.ui.components.CryndalTopBar
import com.cryndal.files.ui.components.FileThumbnail
import com.cryndal.files.ui.components.GhostActionButton
import com.cryndal.files.ui.components.PillButton
import com.cryndal.files.ui.components.PulseRadar
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.cryndal.files.viewmodel.SendViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun SendScreen(
    initialPaths: List<String>,
    intakeNonce: Long,
    pickedItemsResult: List<ShareQueuedItem>?,
    onClearPickedResult: () -> Unit,
    onBack: () -> Unit,
    onPickItems: (List<ShareQueuedItem>) -> Unit,
    viewModel: SendViewModel = viewModel()
) {
    val st by viewModel.state.collectAsStateWithLifecycle()
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current

    var initialized by rememberSaveable { mutableStateOf(false) }
    var autoPickedOnce by rememberSaveable { mutableStateOf(false) }
    var confirmDirectPeer by remember { mutableStateOf<WifiP2pDevice?>(null) }
    var confirmLanPeer by remember { mutableStateOf<SharePeer?>(null) }
    var showManualIpDialog by remember { mutableStateOf(false) }

    val keepScreenOn = st.sending || st.browserRunning
    DisposableEffect(ctx, keepScreenOn) {
        val window = (ctx as? Activity)?.window
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.onPermissionResult(results.values.all { it })
    }

    LaunchedEffect(Unit) {
        if (!initialized) {
            initialized = true
            viewModel.initialize(initialPaths)
            if (initialPaths.isEmpty() && st.items.isEmpty() && intakeNonce == 0L && !autoPickedOnce) {
                autoPickedOnce = true
                onPickItems(emptyList())
            }
        }
    }

    LaunchedEffect(intakeNonce) {
        if (intakeNonce > 0L) {
            viewModel.consumeExternalIntakeIfAny()
        }
    }

    LaunchedEffect(pickedItemsResult) {
        if (pickedItemsResult != null) {
            viewModel.replaceItems(pickedItemsResult)
            onClearPickedResult()
        }
    }

    LaunchedEffect(st.requestPermissionNonce) {
        if (st.requestPermissionNonce > 0) {
            permLauncher.launch(WifiDirectController.requiredPermissions())
        }
    }

    LaunchedEffect(st.toastMessage) {
        st.toastMessage?.let { msg ->
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearToast()
        }
    }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            Box(modifier = Modifier.statusBarsPadding()) {
                CryndalTopBar(title = "Cryndal Share", onBack = onBack)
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
            // Mode Switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val modes = listOf("Wi-Fi Direct", "Same Wi-Fi", "Browser")
                modes.forEachIndexed { idx, label ->
                    val active = st.mode == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (active) c.teal else c.card)
                            .border(1.dp, if (active) c.teal else c.divider, RoundedCornerShape(14.dp))
                            .clickable { viewModel.setMode(idx) }
                            .testTag("send_mode_$idx"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) Color.White else c.textPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Active Transfer / Waiting for Accept Banner (shown in any mode)
            if (st.sending || st.waitingForAccept || st.progress != null) {
                val prog = st.progress
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.teal.copy(alpha = 0.14f))
                        .border(1.dp, c.teal.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = st.stateTitle.ifEmpty { "Transferring…" },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (st.statusDetail.isNotEmpty()) {
                                Text(
                                    text = st.statusDetail,
                                    fontSize = 12.sp,
                                    color = c.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (st.sending) {
                            GhostActionButton(
                                label = "Cancel",
                                color = c.red,
                                onClick = { viewModel.cancelActiveTransfer() },
                                modifier = Modifier.testTag("btn_cancel_transfer")
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (prog != null) {
                        LinearProgressIndicator(
                            progress = { (prog.percent / 100f).coerceIn(0f, 1f) },
                            color = c.teal,
                            trackColor = c.progressTrack,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    } else if (st.sending) {
                        LinearProgressIndicator(
                            color = c.teal,
                            trackColor = c.progressTrack,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    }
                }
            }

            // Clear Transfer Error Banner
            st.lastError?.let { err ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.red.copy(alpha = 0.12f))
                        .border(1.dp, c.red.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = err,
                        fontSize = 12.sp,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    GhostActionButton(
                        label = "Dismiss",
                        color = c.red,
                        onClick = { viewModel.clearError() }
                    )
                }
            }

            when (st.mode) {
                SendViewModel.MODE_DIRECT -> {
                    RadarStatusCard(
                        title = st.stateTitle.ifEmpty { "Wi-Fi Direct" },
                        detail = st.statusDetail,
                        iconRes = R.drawable.ic_upload_w
                    )

                    st.readyDirectPeer?.let { ready ->
                        PeerActionRow(
                            name = "${ready.name} (Linked)",
                            sub = "${ready.ip}:${ready.port} • Tap to send immediately",
                            accent = c.teal,
                            onClick = { viewModel.sendToPeer(ready) }
                        )
                    }

                    if (st.p2pPeers.isEmpty()) {
                        EmptyPeerCard(
                            title = if (st.scanning) "Scanning nearby phones…" else "No Wi-Fi Direct phone found yet",
                            sub = "Open Cryndal Files → Receive on the other phone, then tap Scan."
                        )
                    } else {
                        st.p2pPeers.forEach { device ->
                            val svcName = st.p2pServiceNames[device.deviceAddress]?.first
                            val hwName = device.deviceName?.trim()?.takeIf { it.isNotEmpty() }
                                ?: device.deviceAddress ?: "Android"
                            val displayName = svcName ?: hwName
                            val status = when (device.status) {
                                WifiP2pDevice.CONNECTED -> "Connected ($hwName) • Tap to send"
                                WifiP2pDevice.INVITED -> "Invited ($hwName)…"
                                else -> if (svcName != null) "Cryndal Share ($hwName) • Tap to send" else "Tap to connect & send"
                            }
                            PeerActionRow(
                                name = displayName,
                                sub = status,
                                accent = c.teal,
                                onClick = {
                                    if (st.items.isEmpty()) {
                                        viewModel.showToast("Select files or apps first")
                                        onPickItems(emptyList())
                                    } else {
                                        confirmDirectPeer = device
                                    }
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton(
                            label = if (st.scanning) "Scanning…" else "Scan Nearby",
                            color = c.teal,
                            onClick = { viewModel.startDirectScan() },
                            modifier = Modifier.testTag("btn_scan_direct")
                        )
                        GhostActionButton(
                            label = "Enter IP",
                            color = c.blue,
                            onClick = { showManualIpDialog = true },
                            modifier = Modifier.testTag("btn_manual_ip_direct")
                        )
                    }
                }

                SendViewModel.MODE_LAN -> {
                    RadarStatusCard(
                        title = st.stateTitle.ifEmpty { "Same Wi-Fi / Hotspot" },
                        detail = st.statusDetail,
                        iconRes = R.drawable.ic_upload_w
                    )

                    if (st.lanPeers.isEmpty()) {
                        EmptyPeerCard(
                            title = if (st.scanning) "Searching local network…" else "No receiver detected yet",
                            sub = "Connect both phones to the same Wi-Fi or Hotspot, open Receive on the other phone, or enter its IP below."
                        )
                    } else {
                        st.lanPeers.forEach { peer ->
                            PeerActionRow(
                                name = peer.name,
                                sub = "${peer.ip}:${peer.port}  •  ${peer.source.label}",
                                accent = c.teal,
                                onClick = {
                                    if (st.items.isEmpty()) {
                                        viewModel.showToast("Select files or apps first")
                                        onPickItems(emptyList())
                                    } else {
                                        confirmLanPeer = peer
                                    }
                                }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton(
                            label = if (st.scanning) "Scanning…" else "Scan Wi-Fi",
                            color = c.teal,
                            onClick = { viewModel.startLanScan() },
                            modifier = Modifier.testTag("btn_scan_lan")
                        )
                        GhostActionButton(
                            label = "Enter IP",
                            color = c.blue,
                            onClick = { showManualIpDialog = true },
                            modifier = Modifier.testTag("btn_manual_ip_lan")
                        )
                    }
                }

                SendViewModel.MODE_BROWSER -> {
                    val running = st.browserRunning && st.browserPort > 0
                    val activeIp = st.selectedInterfaceIp ?: st.localInterfaces.firstOrNull()?.ip
                    val shareUrl = if (running && activeIp != null) "http://$activeIp:${st.browserPort}" else null

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(c.card)
                            .border(1.dp, c.divider.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
                            .padding(16.dp)
                    ) {
                        Text(
                            text = when {
                                !running -> "Start Web Share to let any browser download these files & apps."
                                shareUrl != null -> "Open this address in any PC or phone browser:"
                                else -> "Turn on Mobile Hotspot or connect both phones to the same Wi-Fi:"
                            },
                            fontSize = 13.sp,
                            color = c.textSecondary
                        )
                        Spacer(Modifier.height(6.dp))
                        if (shareUrl != null) {
                            Text(
                                text = shareUrl,
                                fontSize = 20.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = c.teal
                            )
                        } else if (running) {
                            Text(
                                text = "Waiting for Wi-Fi or Hotspot IP…",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.red
                            )
                        }

                        if (st.localInterfaces.size > 1 && running) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                st.localInterfaces.forEach { iface ->
                                    val sel = iface.ip == activeIp
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (sel) c.teal.copy(alpha = 0.16f) else c.bg)
                                            .border(1.dp, if (sel) c.teal else c.divider, RoundedCornerShape(10.dp))
                                            .clickable { viewModel.selectBrowserInterface(iface.ip) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "${iface.label}: ${iface.ip}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (sel) c.teal else c.textPrimary
                                        )
                                    }
                                }
                            }
                        }

                        if (st.statusDetail.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(st.statusDetail, fontSize = 12.sp, color = c.textSecondary)
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!running) {
                                PillButton(
                                    label = "Start Web Share",
                                    color = c.teal,
                                    onClick = { viewModel.startBrowser() },
                                    modifier = Modifier.testTag("btn_start_browser")
                                )
                            } else if (shareUrl == null) {
                                PillButton(
                                    label = "Hotspot / Wi-Fi",
                                    color = c.teal,
                                    onClick = {
                                        try {
                                            ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                                        } catch (_: Exception) {
                                            viewModel.showToast("Open Settings > Network & Internet")
                                        }
                                    },
                                    modifier = Modifier.testTag("btn_open_wifi_settings")
                                )
                                GhostActionButton(
                                    label = "Refresh IP",
                                    color = c.blue,
                                    onClick = { viewModel.refreshBrowserInterfaces() },
                                    modifier = Modifier.testTag("btn_refresh_browser_ip")
                                )
                                PillButton(
                                    label = "Stop",
                                    color = c.red,
                                    onClick = { viewModel.stopBrowser() },
                                    modifier = Modifier.testTag("btn_stop_browser")
                                )
                            } else {
                                PillButton(
                                    label = "Copy Link",
                                    color = c.teal,
                                    onClick = {
                                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Cryndal Share URL", shareUrl))
                                        viewModel.showToast("Link copied")
                                    },
                                    modifier = Modifier.testTag("btn_copy_link")
                                )
                                GhostActionButton(
                                    label = "Test Local",
                                    color = c.blue,
                                    onClick = {
                                        try {
                                            ctx.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:${st.browserPort}/"))
                                            )
                                        } catch (_: Exception) {
                                            viewModel.showToast("No browser found")
                                        }
                                    },
                                    modifier = Modifier.testTag("btn_open_here")
                                )
                                PillButton(
                                    label = "Stop",
                                    color = c.red,
                                    onClick = { viewModel.stopBrowser() },
                                    modifier = Modifier.testTag("btn_stop_browser")
                                )
                            }
                        }

                        if (running && shareUrl != null && st.qrBitmap != null) {
                            Spacer(Modifier.height(14.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.White)
                                        .padding(10.dp)
                                ) {
                                    Image(
                                        bitmap = st.qrBitmap!!.asImageBitmap(),
                                        contentDescription = "QR code for $shareUrl",
                                        filterQuality = FilterQuality.None,
                                        modifier = Modifier.size(210.dp)
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Scan QR while both phones share the same Wi-Fi or Hotspot",
                                    fontSize = 11.sp,
                                    color = c.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            // Queued Files & Apps section
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp, top = 18.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "QUEUE (${st.items.size})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.sectionHeader,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.weight(1f)
                )
                GhostActionButton(
                    label = "+ Add Files / Apps",
                    color = c.teal,
                    onClick = { onPickItems(st.items) },
                    modifier = Modifier.testTag("btn_add_files")
                )
            }

            if (st.items.isEmpty()) {
                EmptyPeerCard(
                    title = "Nothing selected yet",
                    sub = "Tap \"+ Add Files / Apps\" to pick files, folders, or any installed app."
                )
            } else {
                st.items.forEach { item ->
                    QueuedShareItemRow(
                        item = item,
                        onRemove = { viewModel.removeItem(item) }
                    )
                }
            }
        }
    }

    confirmDirectPeer?.let { peer ->
        val name = st.p2pServiceNames[peer.deviceAddress]?.first
            ?: peer.deviceName?.trim()?.takeIf { it.isNotEmpty() }
            ?: peer.deviceAddress ?: "Device"
        AlertDialog(
            onDismissRequest = { confirmDirectPeer = null },
            title = { Text("Send ${st.items.size} item(s) to $name?") },
            text = { Text("Cryndal will link via Wi-Fi Direct and send a transfer request to $name.") },
            confirmButton = {
                TextButton(onClick = {
                    val p = peer
                    confirmDirectPeer = null
                    viewModel.connectAndSendDirect(p)
                }) { Text("Send") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDirectPeer = null }) { Text("Cancel") }
            }
        )
    }

    confirmLanPeer?.let { peer ->
        AlertDialog(
            onDismissRequest = { confirmLanPeer = null },
            title = { Text("Send ${st.items.size} item(s) to ${peer.name}?") },
            text = { Text("Target: ${peer.ip}:${peer.port}") },
            confirmButton = {
                TextButton(onClick = {
                    val target = peer
                    confirmLanPeer = null
                    viewModel.sendToPeer(target)
                }) { Text("Send") }
            },
            dismissButton = {
                TextButton(onClick = { confirmLanPeer = null }) { Text("Cancel") }
            }
        )
    }

    if (showManualIpDialog) {
        val suggestedPrefix = remember(st.localInterfaces) {
            st.localInterfaces.firstOrNull()?.ip?.let { ip ->
                val dot = ip.lastIndexOf('.')
                if (dot > 0) ip.substring(0, dot + 1) else "192.168."
            } ?: "192.168."
        }
        ManualIpPromptDialog(
            initialIpPrefix = suggestedPrefix,
            onDismiss = { showManualIpDialog = false },
            onSend = { ip, port ->
                showManualIpDialog = false
                if (st.items.isEmpty()) {
                    viewModel.showToast("Add files or apps first")
                    onPickItems(emptyList())
                } else {
                    viewModel.sendToManualIp(ip, port)
                }
            },
            onInvalid = { viewModel.showToast(it) }
        )
    }
}

@Composable
private fun RadarStatusCard(title: String, detail: String, iconRes: Int) {
    val c = LocalCryndalColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(c.card)
            .border(1.dp, c.divider.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
            .padding(vertical = 14.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PulseRadar(color = c.teal, iconRes = iconRes, size = 112.dp, iconSize = 40.dp)
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary,
            textAlign = TextAlign.Center
        )
        if (detail.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = detail,
                fontSize = 12.sp,
                color = c.textSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun EmptyPeerCard(title: String, sub: String) {
    val c = LocalCryndalColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.card)
            .border(1.dp, c.divider.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.textPrimary)
        Spacer(Modifier.height(3.dp))
        Text(sub, fontSize = 12.sp, color = c.textSecondary)
    }
}

@Composable
private fun PeerActionRow(name: String, sub: String, accent: Color, onClick: () -> Unit) {
    val c = LocalCryndalColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.card)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 12.sp, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.14f))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text("SEND", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}

@Composable
private fun QueuedShareItemRow(item: ShareQueuedItem, onRemove: () -> Unit) {
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    var appIcon by remember(item.packageName) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(item.packageName) {
        val pkg = item.packageName
        if (item.kind == ShareItemKind.APP && !pkg.isNullOrBlank()) {
            appIcon = withContext(Dispatchers.IO) { InstalledAppsHelper.getAppIcon(ctx, pkg) }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(c.card)
            .border(1.dp, c.divider.copy(alpha = 0.45f), RoundedCornerShape(13.dp))
            .padding(start = 12.dp, top = 10.dp, end = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            item.kind == ShareItemKind.APP && appIcon != null -> {
                Image(
                    bitmap = appIcon!!.asImageBitmap(),
                    contentDescription = item.displayName,
                    modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp))
                )
            }
            item.kind == ShareItemKind.APP -> {
                Icon(
                    painter = painterResource(R.drawable.ic_apk),
                    contentDescription = item.displayName,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(36.dp)
                )
            }
            else -> {
                FileThumbnail(file = File(item.path), size = 36.dp)
            }
        }

        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.displayName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
                val badge = when (item.kind) {
                    ShareItemKind.APP -> if (item.isSplitApp) "APP BUNDLE" else "APP"
                    ShareItemKind.FOLDER -> "FOLDER"
                    ShareItemKind.EXTERNAL -> "SHARED"
                    ShareItemKind.FILE -> null
                }
                if (badge != null) {
                    Text(
                        text = badge,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.teal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(c.teal.copy(alpha = 0.14f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Text(
                text = if (item.kind == ShareItemKind.FOLDER) "Folder (will send as .zip)"
                else FileUtils.formatSize(item.sizeBytes),
                fontSize = 11.sp,
                color = c.textSecondary
            )
        }
        GhostActionButton(
            label = "✕",
            color = c.red,
            onClick = onRemove,
            modifier = Modifier.testTag("remove_${item.id}")
        )
    }
}

@Composable
private fun ManualIpPromptDialog(
    initialIpPrefix: String,
    onDismiss: () -> Unit,
    onSend: (String, Int) -> Unit,
    onInvalid: (String) -> Unit
) {
    var ip by remember { mutableStateOf(initialIpPrefix) }
    var portStr by remember { mutableStateOf(ShareNetwork.TRANSFER_PORT.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Receiver IP & Port") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Open Receive on the other phone and enter any IP shown there.",
                    fontSize = 13.sp
                )
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    placeholder = { Text("192.168.0.105") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual_ip_input")
                )
                OutlinedTextField(
                    value = portStr,
                    onValueChange = { portStr = it },
                    placeholder = { Text("8095") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual_port_input")
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cleanIp = ip.trim()
                val port = portStr.trim().toIntOrNull()
                if (cleanIp.count { it == '.' } != 3) {
                    onInvalid("Enter a valid IPv4 address like 192.168.0.105")
                    return@TextButton
                }
                if (port == null || port !in 1..65535) {
                    onInvalid("Enter a valid port")
                    return@TextButton
                }
                onSend(cleanIp, port)
            }) { Text("Send") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
