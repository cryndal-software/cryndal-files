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
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.ArchiveHelper
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.ZipEntryInfo
import com.cryndal.files.ui.components.CryndalTopBar
import com.cryndal.files.ui.components.PillButton
import com.cryndal.files.ui.components.TextPromptDialog
import com.cryndal.files.ui.theme.LocalCryndalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.Locale

@Composable
fun TextViewerScreen(
    path: String,
    name: String,
    edit: Boolean,
    onBack: () -> Unit
) {
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var content by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(path) {
        content = withContext(Dispatchers.IO) {
            val f = File(path)
            if (!f.exists() || f.isDirectory) {
                "(Could not read file)"
            } else if (f.length() > 2L * 1024 * 1024) {
                "(File too large to open: ${FileUtils.formatSize(f.length())})"
            } else {
                try {
                    BufferedReader(InputStreamReader(FileInputStream(f), Charsets.UTF_8)).use { r ->
                        val sb = StringBuilder()
                        var line: String?
                        while (r.readLine().also { line = it } != null) {
                            sb.append(line).append('\n')
                        }
                        sb.toString()
                    }
                } catch (e: Exception) {
                    "(Error reading file: ${e.message})"
                }
            }
        }
        loaded = true
    }

    val infoText = remember(path, name) {
        val f = File(path)
        val sz = if (f.exists()) FileUtils.formatSize(f.length()) else "?"
        "$sz  •  $name"
    }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            Column(modifier = Modifier.statusBarsPadding().background(c.bg)) {
                CryndalTopBar(
                    title = name,
                    onBack = onBack,
                    rightAction = {
                        if (edit) {
                            PillButton(
                                label = "Save",
                                color = c.teal,
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        val err = try {
                                            BufferedWriter(
                                                OutputStreamWriter(FileOutputStream(File(path)), Charsets.UTF_8)
                                            ).use { w ->
                                                w.write(content)
                                            }
                                            null
                                        } catch (e: Exception) {
                                            e.message
                                        }
                                        withContext(Dispatchers.Main) {
                                            Toast.makeText(
                                                ctx,
                                                if (err == null) "Saved: $name" else "Save failed: $err",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("text_save_button")
                            )
                        } else {
                            PillButton(
                                label = "Copy",
                                color = c.teal,
                                onClick = {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("Cryndal text", content))
                                    Toast.makeText(ctx, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.testTag("text_copy_button")
                            )
                        }
                    }
                )
                Text(
                    text = infoText,
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
                )
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .navigationBarsPadding()
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(c.card)
                .padding(16.dp)
        ) {
            if (!loaded) {
                CircularProgressIndicator(
                    color = c.teal,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else if (edit) {
                BasicTextField(
                    value = content,
                    onValueChange = { content = it },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        color = c.textPrimary
                    ),
                    cursorBrush = SolidColor(c.teal),
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .testTag("text_editor_field")
                )
            } else {
                SelectionContainer(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = content,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        color = c.textPrimary
                    )
                }
            }
        }
    }
}

@Composable
fun ImageViewerScreen(
    path: String,
    name: String,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(path) {
        loading = true
        bitmap = withContext(Dispatchers.IO) { FileUtils.decodeRotated(path, 2048) }
        loading = false
    }

    fun shareImage() {
        val f = File(path)
        if (!f.exists()) {
            Toast.makeText(ctx, "File not found", Toast.LENGTH_SHORT).show()
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_STREAM, FileProviderLite.uriFor(ctx, f))
            type = FileUtils.mime(f)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            ctx.startActivity(Intent.createChooser(send, "Share image"))
        } catch (_: Exception) {
            Toast.makeText(ctx, "Could not share", Toast.LENGTH_SHORT).show()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        when {
            loading -> {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            bitmap != null -> {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = nextScale
                                offset = if (nextScale <= 1f) Offset.Zero else offset + pan
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.2f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                }
                            )
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }
            else -> {
                Text(
                    text = "Could not open image",
                    color = Color.White,
                    fontSize = 16.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        // Translucent overlay bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0x99000000))
                .statusBarsPadding()
                .padding(start = 4.dp, top = 6.dp, end = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp).testTag("image_back_button")
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_back),
                    contentDescription = "Back",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = name,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp, end = 8.dp)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0x33FFFFFF))
                    .clickable { shareImage() }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("image_share_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Share",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
fun ZipViewerScreen(
    path: String,
    name: String,
    onBack: () -> Unit,
    onOpenText: (path: String, name: String, edit: Boolean) -> Unit,
    onOpenImage: (path: String, name: String) -> Unit
) {
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var entries by remember { mutableStateOf<List<ZipEntryInfo>>(emptyList()) }
    var summaryText by remember { mutableStateOf("Reading archive…") }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var showExtractDialog by remember { mutableStateOf(false) }

    LaunchedEffect(path) {
        try {
            val loaded = withContext(Dispatchers.IO) { ArchiveHelper.listEntries(path) }
            entries = loaded
            val total = loaded.sumOf { if (it.size > 0) it.size else 0L }
            summaryText = if (loaded.isEmpty()) {
                "This zip is empty"
            } else {
                "${loaded.size} files  •  ${FileUtils.formatSize(total)}"
            }
        } catch (e: Exception) {
            summaryText = "Could not read this zip"
            Toast.makeText(ctx, "Could not read zip: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun openEntry(entry: ZipEntryInfo) {
        busyMessage = "Opening…"
        scope.launch {
            val out = try {
                withContext(Dispatchers.IO) {
                    ArchiveHelper.extractEntryToCache(path, entry.fullPath, ctx.cacheDir)
                }
            } catch (e: Exception) {
                busyMessage = null
                Toast.makeText(ctx, "Could not open entry: ${e.message}", Toast.LENGTH_SHORT).show()
                return@launch
            }
            busyMessage = null
            if (out == null) {
                Toast.makeText(ctx, "Could not extract entry", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val ext = FileUtils.ext(out)
            when {
                FileUtils.isTextExt(ext) || FileUtils.isCodeExt(ext) -> {
                    onOpenText(out.absolutePath, entry.fullPath, false)
                }
                FileUtils.isImage(out) -> {
                    onOpenImage(out.absolutePath, entry.fullPath)
                }
                else -> {
                    val mime = FileUtils.mime(out)
                    val uri = FileProviderLite.uriFor(ctx, out)
                    val i = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, mime)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    try {
                        ctx.startActivity(Intent.createChooser(i, "Open"))
                    } catch (_: Exception) {
                        Toast.makeText(ctx, "No app to open ($mime)", Toast.LENGTH_SHORT).show()
                    }
                }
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
                            label = "Extract all",
                            color = c.teal,
                            onClick = { showExtractDialog = true },
                            modifier = Modifier.testTag("zip_extract_all_button")
                        )
                    }
                )
                Text(
                    text = summaryText,
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp)
                )
            }
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .navigationBarsPadding()
        ) {
            items(entries, key = { it.fullPath }) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { openEntry(entry) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(FileUtils.iconForName(entry.fileName)),
                        contentDescription = entry.fileName,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.fileName,
                            fontSize = 15.sp,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sizeText = if (entry.size >= 0) FileUtils.formatSize(entry.size) else ""
                        val sub = if (entry.dirPath.isEmpty()) sizeText else "$sizeText  •  ${entry.dirPath}"
                        Text(
                            text = sub,
                            fontSize = 12.sp,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    if (showExtractDialog) {
        val defaultFolder = if (name.lowercase(Locale.US).endsWith(".zip")) {
            name.dropLast(4)
        } else {
            "${name}_extracted"
        }
        TextPromptDialog(
            title = "Extract all to folder",
            initialValue = defaultFolder,
            confirmLabel = "Extract",
            onDismiss = { showExtractDialog = false },
            onConfirm = { folderName ->
                showExtractDialog = false
                if (folderName.isEmpty()) return@TextPromptDialog
                val parent = File(path).parentFile ?: FileUtils.defaultHomeDir()
                val outDir = File(parent, folderName)
                busyMessage = "Extracting…"
                scope.launch {
                    val err = try {
                        withContext(Dispatchers.IO) { ArchiveHelper.extractZip(File(path), outDir) }
                        null
                    } catch (e: Exception) {
                        e.message
                    }
                    busyMessage = null
                    if (err == null) {
                        Toast.makeText(ctx, "Extracted to ${outDir.name}", Toast.LENGTH_SHORT).show()
                        onBack()
                    } else {
                        Toast.makeText(ctx, "Failed: $err", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }

    busyMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = {},
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(color = c.teal, modifier = Modifier.size(28.dp))
                    Text(msg)
                }
            },
            confirmButton = {}
        )
    }
}
