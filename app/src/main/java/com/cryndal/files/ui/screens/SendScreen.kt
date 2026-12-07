/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.p2p.WifiP2pDevice
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cryndal.files.R
import com.cryndal.files.data.FileUtils
import com.cryndal.files.share.ShareNetwork
import com.cryndal.files.share.SharePeer
import com.cryndal.files.share.ShareQueuedItem
import com.cryndal.files.share.WifiDirectController
import com.cryndal.files.ui.components.CryndalTopBar
import com.cryndal.files.ui.components.GhostActionButton
import com.cryndal.files.ui.components.PillButton
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.cryndal.files.viewmodel.SendViewModel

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
    var showManualIpDialog by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }

    val keepScreenOn = st.sending || st.linkingHotspot || st.browserRunning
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

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showQrScanner = true
        } else {
            viewModel.showToast("Allow Camera permission to scan Receive QR")
        }
    }

    fun openQrScanner() {
        val hasCam = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (hasCam) {
            showQrScanner = true
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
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

    val totalQueueSize = remember(st.items) { st.items.sumOf { it.sizeBytes.coerceAtLeast(0L) } }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            Box(modifier = Modifier.statusBarsPadding()) {
                CryndalTopBar(
                    title = "Turbo Share",
                    onBack = onBack,
                    rightAction = {
                        PillButton(
                            label = if (st.items.isEmpty()) "+ Pick" else "${st.items.size} • + Add",
                            color = c.teal,
                            onClick = { onPickItems(st.items) },
                            modifier = Modifier.testTag("btn_add_files_top")
                        )
                    }
                )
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
            // Mode Switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.card)
                    .border(1.dp, c.divider.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val modes = listOf("Nearby", "Same Wi-Fi", "Browser")
                modes.forEachIndexed { idx, label ->
                    val active = st.mode == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) c.teal else Color.Transparent)
                            .clickable { viewModel.setMode(idx) }
                            .testTag("send_mode_$idx"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) Color.White else c.textSecondary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Active Transfer Banner
            AnimatedVisibility(visible = st.sending || st.linkingHotspot || st.waitingForAccept || st.progress != null) {
                TurboTransferProgressCard(
                    title = st.stateTitle.ifEmpty { "Transferring…" },
                    subtitle = st.statusDetail,
                    progress = st.progress,
                    indeterminate = st.sending || st.linkingHotspot,
                    onCancel = if (st.sending) {
                        { viewModel.cancelActiveTransfer() }
                    } else null,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            // Location tip for Android <= 12
            if (st.needsLocationToggle && st.mode == SendViewModel.MODE_DIRECT) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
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
                        text = "Turn Location ON so Android can discover nearby Wi-Fi devices.",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text("Enable", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.orange)
                }
            }

            // Error Banner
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
                    TurboRadarHero(
                        title = st.stateTitle.ifEmpty { "Nearby Radar" },
                        subtitle = st.statusDetail.ifEmpty { "Open Receive on the other phone" },
                        badge = if (st.scanning) "Scanning Nearby" else "Turbo Direct",
                        iconRes = R.drawable.ic_upload_w,
                        active = st.scanning || st.linkingHotspot
                    ) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PillButton(
                                label = "Scan QR",
                                color = c.teal,
                                onClick = { openQrScanner() },
                                modifier = Modifier.testTag("btn_scan_qr_direct")
                            )
                            GhostActionButton(
                                label = if (st.scanning) "Scanning…" else "Scan Nearby",
                                color = c.teal,
                                onClick = { viewModel.startDirectScan() },
                                modifier = Modifier.testTag("btn_scan_direct")
                            )
                            GhostActionButton(
                                label = "Detect Hotspot",
                                color = c.blue,
                                onClick = { viewModel.probeGatewayQuick() },
                                modifier = Modifier.testTag("btn_detect_hotspot")
                            )
                            GhostActionButton(
                                label = "Enter IP",
                                color = c.tealDark,
                                onClick = { showManualIpDialog = true },
                                modifier = Modifier.testTag("btn_manual_ip_direct")
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    st.readyDirectPeer?.let { ready ->
                        TurboPeerCard(
                            name = ready.name,
                            subtitle = "${ready.ip}:${ready.port} • Linked & ready",
                            badge = "FAST LINK",
                            accent = c.green,
                            actionLabel = "SEND",
                            onClick = { viewModel.sendToPeer(ready) },
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }

                    // LAN / Gateway peers discovered on Hotspot / Wi-Fi right alongside P2P peers
                    st.lanPeers.filter { it.ip != st.readyDirectPeer?.ip }.forEach { peer ->
                        TurboPeerCard(
                            name = peer.name,
                            subtitle = "${peer.ip}:${peer.port} • Instant TCP Stream",
                            badge = peer.source.label.uppercase(),
                            accent = c.teal,
                            actionLabel = "SEND",
                            onClick = {
                                if (st.items.isEmpty()) {
                                    viewModel.showToast("Select files or apps first")
                                    onPickItems(emptyList())
                                } else {
                                    viewModel.sendToPeer(peer)
                                }
                            },
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }

                    // Wi-Fi Direct / DNS-SD SoftAP peers (Cryndal resolved Hotspot links first)
                    val sortedP2pPeers = remember(st.p2pPeers, st.p2pServiceDetails) {
                        st.p2pPeers.sortedByDescending { dev ->
                            val svc = st.p2pServiceDetails[dev.deviceAddress]
                            when {
                                svc?.ssid != null -> 3
                                svc != null -> 2
                                dev.status == WifiP2pDevice.CONNECTED -> 1
                                else -> 0
                            }
                        }
                    }
                    sortedP2pPeers.forEach { device ->
                        val svc = st.p2pServiceDetails[device.deviceAddress]
                        val hwName = device.deviceName?.trim()?.takeIf { it.isNotEmpty() }
                            ?: device.deviceAddress ?: "Android"
                        val displayName = svc?.cryndalName ?: hwName
                        val badgeText = when {
                            svc?.ssid != null -> "HOTSPOT LINK"
                            device.status == WifiP2pDevice.CONNECTED -> "CONNECTED"
                            else -> "WI-FI DIRECT"
                        }
                        val sub = when {
                            svc?.ssid != null -> "1-tap join via ${svc.ssid} ($hwName)"
                            device.status == WifiP2pDevice.CONNECTED -> "Linked ($hwName) • Tap to send"
                            svc != null -> "Cryndal Receive ($hwName) • Tap to send"
                            else -> "Tap to link & send"
                        }
                        TurboPeerCard(
                            name = displayName,
                            subtitle = sub,
                            badge = badgeText,
                            accent = if (svc?.ssid != null) c.blue else c.teal,
                            actionLabel = "SEND",
                            onClick = {
                                if (st.items.isEmpty()) {
                                    viewModel.showToast("Select files or apps first")
                                    onPickItems(emptyList())
                                } else {
                                    viewModel.connectAndSendDirect(device)
                                }
                            },
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }

                    if (st.lanPeers.isEmpty() && st.p2pPeers.isEmpty() && st.readyDirectPeer == null) {
                        HintCard(
                            title = if (st.scanning) "Looking for Cryndal Receive…" else "No nearby phone detected yet",
                            body = "Fastest tip: Tap Scan QR and point at the QR shown on the Receive screen — links in 1 second without waiting!"
                        )
                    }
                }

                SendViewModel.MODE_LAN -> {
                    TurboRadarHero(
                        title = st.stateTitle.ifEmpty { "Same Wi-Fi / Hotspot" },
                        subtitle = st.statusDetail,
                        badge = if (st.scanning) "Scanning Network" else "Wi-Fi Stream",
                        iconRes = R.drawable.ic_upload_w,
                        active = st.scanning,
                        badgeColor = c.blue
                    ) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PillButton(
                                label = "Scan QR",
                                color = c.teal,
                                onClick = { openQrScanner() },
                                modifier = Modifier.testTag("btn_scan_qr_lan")
                            )
                            GhostActionButton(
                                label = if (st.scanning) "Scanning…" else "Scan Wi-Fi",
                                color = c.blue,
                                onClick = { viewModel.startLanScan() },
                                modifier = Modifier.testTag("btn_scan_lan")
                            )
                            GhostActionButton(
                                label = "Detect Hotspot",
                                color = c.teal,
                                onClick = { viewModel.probeGatewayQuick() },
                                modifier = Modifier.testTag("btn_probe_gateway_lan")
                            )
                            GhostActionButton(
                                label = "Enter IP",
                                color = c.tealDark,
                                onClick = { showManualIpDialog = true },
                                modifier = Modifier.testTag("btn_manual_ip_lan")
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    if (st.lanPeers.isEmpty()) {
                        HintCard(
                            title = if (st.scanning) "Searching Wi-Fi & Hotspot…" else "No receiver found on Wi-Fi",
                            body = "Connect both phones to the same Wi-Fi or Hotspot (or scan the Wi-Fi QR on Receive), or enter the Receiver IP directly."
                        )
                    } else {
                        st.lanPeers.forEach { peer ->
                            TurboPeerCard(
                                name = peer.name,
                                subtitle = "${peer.ip}:${peer.port} • ${peer.source.label}",
                                badge = "FAST LAN",
                                accent = c.blue,
                                actionLabel = "SEND",
                                onClick = {
                                    if (st.items.isEmpty()) {
                                        viewModel.showToast("Select files or apps first")
                                        onPickItems(emptyList())
                                    } else {
                                        viewModel.sendToPeer(peer)
                                    }
                                },
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                    }
                }

                SendViewModel.MODE_BROWSER -> {
                    val running = st.browserRunning && st.browserPort > 0
                    val activeIp = st.selectedInterfaceIp ?: st.localInterfaces.firstOrNull()?.ip
                    val shareUrl = if (running && activeIp != null) "http://$activeIp:${st.browserPort}" else null
                    val hotspotCreds = st.browserHotspotCreds

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(c.card)
                            .border(1.dp, c.divider.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                            .padding(16.dp)
                    ) {
                        Text(
                            text = st.stateTitle.ifEmpty { "Browser & PC Share" },
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary
                        )
                        if (st.statusDetail.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(st.statusDetail, fontSize = 12.sp, color = c.textSecondary)
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hotspotCreds == null) {
                                PillButton(
                                    label = if (st.browserHotspotBusy) "Starting Hotspot…" else "Create Offline Hotspot",
                                    color = c.teal,
                                    onClick = { viewModel.startBrowserOfflineHotspot() },
                                    modifier = Modifier.testTag("btn_browser_offline_hotspot")
                                )
                            } else {
                                PillButton(
                                    label = "Stop Hotspot",
                                    color = c.orange,
                                    onClick = { viewModel.stopBrowserHotspot() },
                                    modifier = Modifier.testTag("btn_stop_browser_hotspot")
                                )
                            }
                            if (!running) {
                                GhostActionButton(
                                    label = "Start Server",
                                    color = c.blue,
                                    onClick = { viewModel.startBrowser() },
                                    modifier = Modifier.testTag("btn_start_browser")
                                )
                            } else {
                                GhostActionButton(
                                    label = "Refresh IP",
                                    color = c.blue,
                                    onClick = { viewModel.refreshBrowserInterfaces() },
                                    modifier = Modifier.testTag("btn_refresh_browser_ip")
                                )
                                GhostActionButton(
                                    label = "Stop Web",
                                    color = c.red,
                                    onClick = { viewModel.stopBrowser() },
                                    modifier = Modifier.testTag("btn_stop_browser")
                                )
                            }
                        }

                        if (hotspotCreds != null) {
                            Spacer(Modifier.height(12.dp))
                            HotspotQrJoinCard(
                                title = "Step 1: Join This Offline Wi-Fi",
                                subtitle = "Scan with other phone's Camera or connect using password below",
                                creds = hotspotCreds,
                                qrBitmap = st.browserWifiQrBitmap,
                                accent = c.teal
                            )
                        }

                        if (shareUrl != null) {
                            Spacer(Modifier.height(12.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(c.bg)
                                    .border(1.dp, c.blue.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                                    .padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = if (hotspotCreds != null) "Step 2: Open Web Link / Scan QR" else "Open in Browser on Any Phone or PC",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.textPrimary
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = shareUrl,
                                    fontSize = 19.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = c.teal,
                                    textAlign = TextAlign.Center
                                )
                                if (st.localInterfaces.size > 1) {
                                    Spacer(Modifier.height(8.dp))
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
                                                    .background(if (sel) c.teal.copy(alpha = 0.16f) else c.card)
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
                                if (st.qrBitmap != null) {
                                    Spacer(Modifier.height(12.dp))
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
                                            modifier = Modifier.size(185.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                        label = "Open Local",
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
                                }
                            }
                        } else if (running && hotspotCreds == null) {
                            Spacer(Modifier.height(10.dp))
                            GhostActionButton(
                                label = "Open Wi-Fi / Hotspot Settings",
                                color = c.blue,
                                onClick = {
                                    try { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } catch (_: Exception) {}
                                },
                                modifier = Modifier.testTag("btn_open_wifi_settings")
                            )
                        }
                    }
                }
            }

            // Queued Items Section
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp, top = 18.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val queueSub = if (totalQueueSize > 0L) " • ${FileUtils.formatSize(totalQueueSize)}" else ""
                Text(
                    text = "SEND QUEUE (${st.items.size}$queueSub)",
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
                HintCard(
                    title = "Nothing queued yet",
                    body = "Tap \"+ Add Files / Apps\" to pick files, folders, or installed apps to share."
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

    if (showQrScanner) {
        QrScannerDialog(
            onDismiss = { showQrScanner = false },
            onScanned = { raw ->
                showQrScanner = false
                viewModel.handleScannedQr(raw)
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
private fun HintCard(title: String, body: String) {
    val c = LocalCryndalColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(c.card)
            .border(1.dp, c.divider.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.textPrimary)
        Spacer(Modifier.height(3.dp))
        Text(body, fontSize = 12.sp, color = c.textSecondary)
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
        title = { Text("Direct Receiver IP") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter the IP shown on Receive (e.g., 192.168.43.1 or 192.168.0.105).",
                    fontSize = 13.sp
                )
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    placeholder = { Text("192.168.43.1") },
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
                    onInvalid("Enter a valid IPv4 address like 192.168.43.1")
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
