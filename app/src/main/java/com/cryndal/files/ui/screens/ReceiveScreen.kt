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
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
import com.cryndal.files.transfer.ReceivedItem
import com.cryndal.files.transfer.WifiDirectManager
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
        viewModel.startDirect()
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

    fun openItem(item: ReceivedItem) {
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
            androidx.compose.foundation.layout.Box(modifier = Modifier.statusBarsPadding()) {
                CryndalTopBar(title = "Received", onBack = onBack)
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 20.dp)
        ) {
            // Hero card with radar + device name
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.card)
                    .padding(top = 14.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PulseRadar(
                    color = c.teal,
                    iconRes = R.drawable.ic_download_w,
                    size = 150.dp,
                    iconSize = 52.dp
                )
                Text(
                    text = "THIS PHONE",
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
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                if (st.wifiDirectState.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = st.wifiDirectState,
                        fontSize = 12.sp,
                        color = c.teal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
                GhostActionButton(
                    label = "Change name",
                    color = c.teal,
                    onClick = { showRenameDialog = true },
                    modifier = Modifier.testTag("btn_change_device_name")
                )
            }

            if (st.statusText.isNotEmpty()) {
                Text(
                    text = st.statusText,
                    fontSize = 13.sp,
                    color = c.textSecondary,
                    lineHeight = 18.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, bottom = 10.dp)
                        .then(
                            if (st.noWifi) {
                                Modifier.clickable {
                                    try {
                                        ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                                    } catch (_: Exception) {
                                        viewModel.showToast("Open Settings > Wi-Fi")
                                    }
                                }
                            } else Modifier
                        )
                )
            }

            if (st.progressText.isNotEmpty()) {
                Text(
                    text = st.progressText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.teal,
                    modifier = Modifier.padding(start = 4.dp, bottom = 10.dp)
                )
            }

            Text(
                text = "RECEIVED FILES",
                fontSize = 12.sp,
                color = c.sectionHeader,
                letterSpacing = 1.sp,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )

            if (st.receivedFiles.isEmpty()) {
                Text(
                    text = "Nothing received yet.",
                    fontSize = 13.sp,
                    color = c.textSecondary,
                    modifier = Modifier.padding(start = 6.dp, top = 4.dp)
                )
            } else {
                st.receivedFiles.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.card)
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
                            label = "Open",
                            color = c.teal,
                            onClick = { openItem(item) },
                            modifier = Modifier.testTag("open_received_${item.name}")
                        )
                    }
                }
            }
        }
    }

    if (showRenameDialog) {
        TextPromptDialog(
            title = "Phone name",
            message = "The other phone will see this name.",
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
