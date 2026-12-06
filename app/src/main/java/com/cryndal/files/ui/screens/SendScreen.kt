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
import android.net.Uri
import android.net.wifi.p2p.WifiP2pDevice
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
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
import com.cryndal.files.data.FileUtils
import com.cryndal.files.transfer.DiscoveredDevice
import com.cryndal.files.transfer.WifiDirectManager
import com.cryndal.files.ui.components.CryndalTopBar
import com.cryndal.files.ui.components.GhostActionButton
import com.cryndal.files.ui.components.PillButton
import com.cryndal.files.ui.components.PulseRadar
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.cryndal.files.viewmodel.SendViewModel
import java.io.File

@Composable
fun SendScreen(
    initialPaths: List<String>,
    pickedPathsResult: List<String>?,
    onClearPickedResult: () -> Unit,
    onBack: () -> Unit,
    onPickFiles: (List<String>) -> Unit,
    viewModel: SendViewModel = viewModel()
) {
    val st by viewModel.state.collectAsStateWithLifecycle()
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current

    var initialized by rememberSaveable { mutableStateOf(false) }
    var autoPickedOnce by rememberSaveable { mutableStateOf(false) }
    var confirmDirectPeer by remember { mutableStateOf<WifiP2pDevice?>(null) }
    var confirmLanDevice by remember { mutableStateOf<DiscoveredDevice?>(null) }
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
        val granted = results.values.all { it }
        viewModel.onPermissionResult(granted)
    }

    LaunchedEffect(Unit) {
        if (!initialized) {
            initialized = true
            viewModel.initWithPaths(initialPaths)
            if (initialPaths.isEmpty() && !autoPickedOnce) {
                autoPickedOnce = true
                onPickFiles(emptyList())
            }
        }
    }

    LaunchedEffect(pickedPathsResult) {
        if (pickedPathsResult != null) {
            viewModel.syncPaths(pickedPathsResult)
            onClearPickedResult()
        }
    }

    LaunchedEffect(st.requestPermissionNonce) {
        if (st.requestPermissionNonce > 0) {
            permLauncher.launch(WifiDirectManager.permissions())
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
                CryndalTopBar(title = "Sent", onBack = onBack)
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 24.dp)
        ) {
            // Mode tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val modes = listOf("Wi-Fi Direct", "Wi-Fi", "Browser")
                modes.forEachIndexed { index, label ->
                    val active = st.mode == index
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(if (active) c.teal else c.card)
                            .then(
                                if (!active) Modifier.border(1.dp, c.divider, RoundedCornerShape(22.dp))
                                else Modifier
                            )
                            .clickable { viewModel.setMode(index) }
                            .testTag("send_mode_$index"),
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

            // Mode body
            when (st.mode) {
                SendViewModel.MODE_DIRECT -> {
                    SendRadarCard(
                        title = "Wi-Fi Direct",
                        stateText = st.stateText,
                        iconRes = R.drawable.ic_upload_w
                    )
                    if (st.peers.isEmpty()) {
                        InfoCard(
                            title = if (st.scanning) "Looking for phones…" else "No phone found yet.",
                            sub = "Open Cryndal Files > Received on the other phone, then tap Scan."
                        )
                        Spacer(Modifier.height(6.dp))
                        PillButton(
                            label = "Scan",
                            color = c.teal,
                            onClick = { viewModel.startDirectScan() },
                            modifier = Modifier.testTag("btn_scan_direct")
                        )
                    } else {
                        st.peers.forEach { d ->
                            val name = d.deviceName?.trim()?.takeIf { it.isNotEmpty() } ?: d.deviceAddress ?: "Phone"
                            val status = when (d.status) {
                                WifiP2pDevice.CONNECTED -> "connected"
                                WifiP2pDevice.INVITED -> "invited"
                                else -> "tap to send"
                            }
                            PeerRow(
                                name = name,
                                sub = status,
                                onClick = {
                                    if (st.sending) {
                                        viewModel.showToast("Already sending…")
                                    } else if (st.files.isEmpty()) {
                                        viewModel.showToast("Add a file first")
                                        onPickFiles(emptyList())
                                    } else {
                                        confirmDirectPeer = d
                                    }
                                }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GhostActionButton(
                                label = "Scan again",
                                color = c.teal,
                                onClick = { viewModel.startDirectScan() },
                                modifier = Modifier.testTag("btn_rescan_direct")
                            )
                            GhostActionButton(
                                label = "Enter IP manually",
                                color = c.blue,
                                onClick = { showManualIpDialog = true },
                                modifier = Modifier.testTag("btn_manual_ip_direct")
                            )
                        }
                    }
                }

                SendViewModel.MODE_LAN -> {
                    SendRadarCard(
                        title = "Same Wi-Fi",
                        stateText = st.stateText,
                        iconRes = R.drawable.ic_upload_w
                    )
                    if (st.lanDevices.isEmpty()) {
                        InfoCard(
                            title = if (st.scanning) "Looking for phones…" else "No phone found.",
                            sub = "Both phones must be on the same Wi-Fi or hotspot. " +
                                "If the other phone's name does not appear, type its IP below."
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PillButton(
                                label = if (st.scanning) "Scanning…" else "Scan again",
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
                    } else {
                        st.lanDevices.forEach { d ->
                            PeerRow(
                                name = d.name,
                                sub = "${d.ip}  •  tap to send",
                                onClick = {
                                    if (st.sending) {
                                        viewModel.showToast("Already sending…")
                                    } else if (st.files.isEmpty()) {
                                        viewModel.showToast("Add a file first")
                                        onPickFiles(emptyList())
                                    } else {
                                        confirmLanDevice = d
                                    }
                                }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GhostActionButton(
                                label = "Scan again",
                                color = c.teal,
                                onClick = { viewModel.startLanScan() },
                                modifier = Modifier.testTag("btn_rescan_lan")
                            )
                            GhostActionButton(
                                label = "Enter IP manually",
                                color = c.blue,
                                onClick = { showManualIpDialog = true },
                                modifier = Modifier.testTag("btn_manual_ip_lan_list")
                            )
                        }
                    }
                }

                SendViewModel.MODE_BROWSER -> {
                    val serverReady = st.browserRunning && st.browserPort > 0
                    val urlText = if (serverReady) {
                        "http://${st.localIp ?: "127.0.0.1"}:${st.browserPort}"
                    } else {
                        "Server not started"
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(c.card)
                            .padding(16.dp)
                    ) {
                        Text(
                            text = if (!serverReady) {
                                "PC Browser server is OFF. Tap \"Start server\" below."
                            } else {
                                "Open this address in the PC or other phone's browser, then tap a file"
                            },
                            fontSize = 13.sp,
                            color = c.textSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = urlText,
                            fontSize = 20.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = c.teal
                        )
                        if (serverReady && st.alternateUrls.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Also: ${st.alternateUrls.joinToString("  /  ")}",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = c.textSecondary
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!serverReady) {
                                PillButton(
                                    label = "Start server",
                                    color = c.teal,
                                    onClick = { viewModel.startBrowser() },
                                    modifier = Modifier.testTag("btn_start_browser")
                                )
                            } else {
                                PillButton(
                                    label = "Copy link",
                                    color = c.teal,
                                    onClick = {
                                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("share link", urlText))
                                        viewModel.showToast("Link copied")
                                    },
                                    modifier = Modifier.testTag("btn_copy_link")
                                )
                                GhostActionButton(
                                    label = "Open here",
                                    color = c.blue,
                                    onClick = {
                                        try {
                                            ctx.startActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse("http://127.0.0.1:${st.browserPort}/")
                                                )
                                            )
                                        } catch (_: Exception) {
                                            viewModel.showToast("No browser found")
                                        }
                                    },
                                    modifier = Modifier.testTag("btn_open_here")
                                )
                                PillButton(
                                    label = "Stop server",
                                    color = c.red,
                                    onClick = { viewModel.stopBrowser() },
                                    modifier = Modifier.testTag("btn_stop_browser")
                                )
                            }
                        }

                        if (serverReady && st.qrBitmap != null) {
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
                                        contentDescription = "QR Code for $urlText",
                                        modifier = Modifier.size(230.dp)
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "Scan with a phone camera to open this link",
                                    fontSize = 11.sp,
                                    color = c.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    if (st.files.isEmpty()) {
                        InfoCard(
                            title = "No files yet.",
                            sub = "Tap \"+ Add files\" below."
                        )
                    }
                }
            }

            // Files to send section
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, top = 18.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "FILES TO SEND",
                    fontSize = 12.sp,
                    color = c.sectionHeader,
                    letterSpacing = 1.sp,
                    modifier = Modifier.weight(1f)
                )
                GhostActionButton(
                    label = "+ Add files",
                    color = c.teal,
                    onClick = { onPickFiles(st.files.map { it.absolutePath }) },
                    modifier = Modifier.testTag("btn_add_files")
                )
            }

            if (st.files.isEmpty()) {
                Text(
                    text = "No files yet. Tap \"+ Add files\".",
                    fontSize = 13.sp,
                    color = c.textSecondary,
                    modifier = Modifier.padding(start = 6.dp, top = 4.dp)
                )
            } else {
                st.files.forEach { file ->
                    SendQueuedFileRow(
                        file = file,
                        onRemove = { viewModel.removeFile(file) }
                    )
                }
            }

            st.progress?.let { pct ->
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { (pct.coerceIn(0, 100)) / 100f },
                    color = c.teal,
                    trackColor = c.progressTrack,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .padding(horizontal = 4.dp)
                        .clip(RoundedCornerShape(3.dp))
                )
            }

            if (st.statusText.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = st.statusText,
                    fontSize = 13.sp,
                    color = c.textSecondary,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }

    confirmDirectPeer?.let { peer ->
        val name = peer.deviceName?.trim()?.takeIf { it.isNotEmpty() } ?: peer.deviceAddress ?: "Phone"
        AlertDialog(
            onDismissRequest = { confirmDirectPeer = null },
            title = { Text("Send to $name?") },
            text = {
                Text(
                    "Wi-Fi Direct will connect the two phones. " +
                        "Accept the connection request on the other phone if it appears."
                )
            },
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

    confirmLanDevice?.let { d ->
        AlertDialog(
            onDismissRequest = { confirmLanDevice = null },
            title = { Text("Send to ${d.name}?") },
            text = { Text("${st.files.size} item(s). Keep both screens open.") },
            confirmButton = {
                TextButton(onClick = {
                    val target = d
                    confirmLanDevice = null
                    viewModel.sendToLanDevice(target)
                }) { Text("Send") }
            },
            dismissButton = {
                TextButton(onClick = { confirmLanDevice = null }) { Text("Cancel") }
            }
        )
    }

    if (showManualIpDialog) {
        ManualIpDialog(
            onDismiss = { showManualIpDialog = false },
            onSend = { ip, port ->
                showManualIpDialog = false
                if (st.files.isEmpty()) {
                    viewModel.showToast("Add a file first")
                    onPickFiles(emptyList())
                } else {
                    viewModel.sendToManual(ip, port)
                }
            },
            onInvalid = { msg -> viewModel.showToast(msg) }
        )
    }
}

@Composable
private fun SendRadarCard(
    title: String,
    stateText: String,
    iconRes: Int
) {
    val c = LocalCryndalColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(c.card)
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PulseRadar(color = c.teal, iconRes = iconRes, size = 132.dp, iconSize = 46.dp)
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary
        )
        if (stateText.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stateText,
                fontSize = 12.sp,
                color = c.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
    }
}

@Composable
private fun InfoCard(title: String, sub: String) {
    val c = LocalCryndalColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.card)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = sub,
            fontSize = 12.sp,
            color = c.textSecondary
        )
    }
}

@Composable
private fun PeerRow(
    name: String,
    sub: String,
    onClick: () -> Unit
) {
    val c = LocalCryndalColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = sub,
                fontSize = 11.sp,
                color = c.textSecondary
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = "SEND",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = c.teal
        )
    }
}

@Composable
private fun SendQueuedFileRow(
    file: File,
    onRemove: () -> Unit
) {
    val c = LocalCryndalColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.card)
            .padding(start = 14.dp, top = 11.dp, end = 8.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = file.name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis
            )
            Text(
                text = if (file.isDirectory) "folder" else FileUtils.formatSize(file.length()),
                fontSize = 11.sp,
                color = c.textSecondary
            )
        }
        GhostActionButton(
            label = "✕",
            color = c.red,
            onClick = onRemove,
            modifier = Modifier.testTag("remove_${file.name}")
        )
    }
}

@Composable
private fun ManualIpDialog(
    onDismiss: () -> Unit,
    onSend: (String, Int) -> Unit,
    onInvalid: (String) -> Unit
) {
    var ip by remember { mutableStateOf("") }
    var portStr by remember { mutableStateOf(SendViewModel.DIRECT_PORT_BASE.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Receiver phone's IP / port") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Open Received on the other phone. Its IP and port are shown on that screen.",
                    fontSize = 13.sp
                )
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    placeholder = { Text("192.168.0.50") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual_ip_input")
                )
                OutlinedTextField(
                    value = portStr,
                    onValueChange = { portStr = it },
                    placeholder = { Text("8090") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual_port_input")
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cleanIp = ip.trim()
                val cleanPort = portStr.trim()
                if (cleanIp.isEmpty() || !cleanIp.contains(".") || cleanPort.isEmpty()) {
                    onInvalid("Enter valid IP and port like 192.168.0.50 8090")
                    return@TextButton
                }
                val port = cleanPort.toIntOrNull()
                if (port == null || port <= 0) {
                    onInvalid("Invalid port number")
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
