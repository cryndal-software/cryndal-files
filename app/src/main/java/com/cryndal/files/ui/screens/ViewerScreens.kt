/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.ArchiveHelper
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.PrivilegedFs
import com.cryndal.files.data.ZipEntryInfo
import com.cryndal.files.service.FileTaskKind
import com.cryndal.files.service.FileTaskManager
import com.cryndal.files.ui.components.CryndalTopBar
import com.cryndal.files.ui.components.PillButton
import com.cryndal.files.ui.components.TextPromptDialog
import com.cryndal.files.ui.theme.LocalCryndalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun TextViewerScreen(
    path: String,
    name: String,
    edit: Boolean,
    onBack: () -> Unit
) {
    CodeEditorScreen(
        path = path,
        name = name,
        initialEdit = edit,
        onBack = onBack
    )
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

    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(path) {
        loading = true
        bitmap = withContext(Dispatchers.IO) {
            val localFile = PrivilegedFs.materializeForRead(path, ctx.cacheDir)
            FileUtils.decodeRotated(localFile.absolutePath, 2048)
        }
        loading = false
    }

    fun shareImage() {
        scope.launch {
            val f = withContext(Dispatchers.IO) { PrivilegedFs.materializeForRead(path, ctx.cacheDir) }
            if (!f.exists()) {
                Toast.makeText(ctx, "File not found", Toast.LENGTH_SHORT).show()
                return@launch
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

private sealed interface ArchiveListRow {
    data class FolderRow(
        val folderName: String,
        val fullDirPath: String,
        val childCount: Int
    ) : ArchiveListRow

    data class FileRow(val entry: ZipEntryInfo) : ArchiveListRow
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ZipViewerScreen(
    path: String,
    name: String,
    onBack: () -> Unit,
    onOpenText: (path: String, name: String, edit: Boolean) -> Unit,
    onOpenImage: (path: String, name: String) -> Unit,
    onOpenApk: (path: String, name: String) -> Unit = { _, _ -> },
    onOpenArchive: (path: String, name: String) -> Unit = { _, _ -> }
) {
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var localArchivePath by remember(path) { mutableStateOf(path) }
    var format by remember(path) { mutableStateOf(ArchiveHelper.detectFormat(File(path))) }
    var entries by remember { mutableStateOf<List<ZipEntryInfo>>(emptyList()) }
    var currentFolder by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var archivePassword by remember { mutableStateOf<String?>(null) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var summaryText by remember { mutableStateOf("Reading ${format.label} archive…") }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var showExtractDialog by remember { mutableStateOf(false) }
    var selectedEntryMenu by remember { mutableStateOf<ZipEntryInfo?>(null) }
    val taskState by FileTaskManager.taskState.collectAsState()

    fun loadArchive(password: String?) {
        scope.launch {
            loadError = null
            val resolved = withContext(Dispatchers.IO) {
                PrivilegedFs.materializeForRead(path, ctx.cacheDir)
            }
            localArchivePath = resolved.absolutePath
            val detected = ArchiveHelper.detectFormat(resolved)
            format = detected
            summaryText = "Reading ${detected.label} archive…"
            try {
                val loaded = withContext(Dispatchers.IO) {
                    ArchiveHelper.listEntries(resolved.absolutePath, password)
                }
                entries = loaded
                val total = loaded.sumOf { if (it.size > 0) it.size else 0L }
                summaryText = if (loaded.isEmpty()) {
                    "${detected.label}  •  Archive is empty"
                } else {
                    "${detected.label}  •  ${loaded.size} files  •  ${FileUtils.formatSize(total)}"
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not read archive"
                if (msg.contains("Password required", ignoreCase = true)) {
                    showPasswordDialog = true
                    summaryText = "${detected.label}  •  Password protected"
                } else {
                    loadError = msg
                    summaryText = "${detected.label}  •  Could not open"
                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LaunchedEffect(path) {
        currentFolder = ""
        searchQuery = ""
        archivePassword = null
        loadArchive(null)
    }

    LaunchedEffect(Unit) {
        FileTaskManager.events.collect { ev ->
            if (ev.kind == FileTaskKind.EXTRACT) {
                Toast.makeText(ctx, ev.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    BackHandler(enabled = currentFolder.isNotEmpty() && searchQuery.isEmpty()) {
        val slash = currentFolder.lastIndexOf('/')
        currentFolder = if (slash > 0) currentFolder.substring(0, slash) else ""
    }

    val displayedRows by remember(entries, currentFolder, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase(Locale.US)
            if (q.isNotEmpty()) {
                entries
                    .filter { it.fullPath.lowercase(Locale.US).contains(q) }
                    .sortedBy { it.fileName.lowercase(Locale.US) }
                    .map { ArchiveListRow.FileRow(it) }
            } else {
                val folders = LinkedHashMap<String, Int>()
                val directFiles = ArrayList<ZipEntryInfo>()
                val prefix = if (currentFolder.isEmpty()) "" else "$currentFolder/"

                for (e in entries) {
                    if (prefix.isNotEmpty() && !e.fullPath.startsWith(prefix)) continue
                    val rel = if (prefix.isEmpty()) e.fullPath else e.fullPath.substring(prefix.length)
                    val slash = rel.indexOf('/')
                    if (slash > 0) {
                        val subName = rel.substring(0, slash)
                        folders[subName] = (folders[subName] ?: 0) + 1
                    } else if (rel.isNotEmpty()) {
                        directFiles.add(e)
                    }
                }
                buildList<ArchiveListRow> {
                    folders.keys.sortedBy { it.lowercase(Locale.US) }.forEach { folderName ->
                        val fullDir = if (currentFolder.isEmpty()) folderName else "$currentFolder/$folderName"
                        add(ArchiveListRow.FolderRow(folderName, fullDir, folders[folderName] ?: 0))
                    }
                    directFiles.sortedBy { it.fileName.lowercase(Locale.US) }.forEach {
                        add(ArchiveListRow.FileRow(it))
                    }
                }
            }
        }
    }

    fun openEntry(entry: ZipEntryInfo, forceCodeEditor: Boolean = false) {
        busyMessage = "Extracting ${entry.fileName}…"
        scope.launch {
            val out = try {
                withContext(Dispatchers.IO) {
                    ArchiveHelper.extractEntryToCache(localArchivePath, entry.fullPath, ctx.cacheDir, archivePassword)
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
            when {
                forceCodeEditor || FileUtils.isCodeOrTextName(entry.fileName) -> {
                    onOpenText(out.absolutePath, entry.fileName, !forceCodeEditor && FileUtils.isCodeExt(FileUtils.ext(entry.fileName)))
                }
                FileUtils.isImage(out) -> {
                    onOpenImage(out.absolutePath, entry.fullPath)
                }
                FileUtils.isApk(out) -> {
                    onOpenApk(out.absolutePath, entry.fileName)
                }
                FileUtils.isSupportedArchive(out) -> {
                    onOpenArchive(out.absolutePath, entry.fileName)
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

    fun extractSingleToStorage(entry: ZipEntryInfo) {
        val parent = File(path).parentFile ?: FileUtils.defaultHomeDir()
        val target = FileUtils.uniqueFile(File(parent, entry.fileName))
        busyMessage = "Extracting ${entry.fileName}…"
        scope.launch {
            val err = try {
                withContext(Dispatchers.IO) {
                    val ok = ArchiveHelper.extractSingleEntry(localArchivePath, entry.fullPath, target, archivePassword)
                    if (!ok) throw java.io.IOException("Entry not found")
                }
                null
            } catch (e: Exception) {
                e.message ?: "Failed"
            }
            busyMessage = null
            if (err == null) {
                Toast.makeText(ctx, "Saved to ${target.name}", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(ctx, "Extract failed: $err", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            Column(modifier = Modifier.statusBarsPadding().background(c.bg)) {
                CryndalTopBar(
                    title = name,
                    onBack = {
                        if (currentFolder.isNotEmpty() && searchQuery.isEmpty()) {
                            val slash = currentFolder.lastIndexOf('/')
                            currentFolder = if (slash > 0) currentFolder.substring(0, slash) else ""
                        } else {
                            onBack()
                        }
                    },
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
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search inside archive…", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("archive_search_input")
                )
                if (currentFolder.isNotEmpty() && searchQuery.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val slash = currentFolder.lastIndexOf('/')
                                currentFolder = if (slash > 0) currentFolder.substring(0, slash) else ""
                            }
                            .padding(horizontal = 18.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "←  /$currentFolder",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.teal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .navigationBarsPadding()
        ) {
            if (loadError != null) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = loadError ?: "Error reading archive",
                        fontSize = 14.sp,
                        color = c.red
                    )
                    PillButton(
                        label = "Retry",
                        color = c.teal,
                        onClick = { loadArchive(archivePassword) }
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(
                        items = displayedRows,
                        key = { row ->
                            when (row) {
                                is ArchiveListRow.FolderRow -> "dir:${row.fullDirPath}"
                                is ArchiveListRow.FileRow -> "file:${row.entry.fullPath}"
                            }
                        }
                    ) { row ->
                        when (row) {
                            is ArchiveListRow.FolderRow -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { currentFolder = row.fullDirPath }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Image(
                                        painter = painterResource(R.drawable.ic_folder),
                                        contentDescription = row.folderName,
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = row.folderName,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = c.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${row.childCount} files",
                                            fontSize = 12.sp,
                                            color = c.textSecondary
                                        )
                                    }
                                }
                                HorizontalDivider(color = c.divider.copy(alpha = 0.45f))
                            }
                            is ArchiveListRow.FileRow -> {
                                val entry = row.entry
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = { openEntry(entry) },
                                            onLongClick = { selectedEntryMenu = entry }
                                        )
                                        .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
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
                                        val sizeText = if (entry.size >= 0) FileUtils.formatSize(entry.size) else "Unknown size"
                                        val sub = if (searchQuery.isNotEmpty() && entry.dirPath.isNotEmpty()) {
                                            "$sizeText  •  ${entry.dirPath}"
                                        } else {
                                            sizeText
                                        }
                                        Text(
                                            text = sub,
                                            fontSize = 12.sp,
                                            color = c.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, c.divider, RoundedCornerShape(10.dp))
                                            .clickable { extractSingleToStorage(entry) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                            .testTag("archive_extract_single"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Image(
                                                painter = painterResource(R.drawable.ic_download_w),
                                                contentDescription = "Extract file",
                                                colorFilter = ColorFilter.tint(c.teal),
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = "Extract",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = c.teal
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider(color = c.divider.copy(alpha = 0.45f))
                            }
                        }
                    }
                }
            }
        }
    }

    selectedEntryMenu?.let { entry ->
        AlertDialog(
            onDismissRequest = { selectedEntryMenu = null },
            title = { Text(entry.fileName, maxLines = 2) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedEntryMenu = null
                                openEntry(entry, forceCodeEditor = false)
                            }
                            .padding(vertical = 12.dp)
                    ) { Text("Open", fontSize = 15.sp) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedEntryMenu = null
                                openEntry(entry, forceCodeEditor = true)
                            }
                            .padding(vertical = 12.dp)
                    ) { Text("Open in Code Editor", fontSize = 15.sp) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedEntryMenu = null
                                extractSingleToStorage(entry)
                            }
                            .padding(vertical = 12.dp)
                    ) { Text("Extract this file", fontSize = 15.sp) }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { selectedEntryMenu = null }) { Text("Cancel") }
            }
        )
    }

    if (showPasswordDialog) {
        TextPromptDialog(
            title = "Archive password",
            initialValue = archivePassword ?: "",
            confirmLabel = "Unlock",
            message = "Enter password for $name",
            onDismiss = { showPasswordDialog = false },
            onConfirm = { pw ->
                showPasswordDialog = false
                archivePassword = pw
                loadArchive(pw)
            }
        )
    }

    if (showExtractDialog) {
        val defaultFolder = FileUtils.archiveBaseName(name)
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
                FileTaskManager.startExtract(
                    ctx = ctx,
                    archive = File(localArchivePath),
                    outDir = outDir,
                    password = archivePassword,
                    openAfter = false
                )
            }
        )
    }

    taskState?.let { t ->
        if (!t.isBackgrounded) {
            TaskProgressDialog(
                task = t,
                onToggleKeepScreenOn = { FileTaskManager.setKeepScreenOn(it) },
                onRunInBackground = { FileTaskManager.setBackgrounded(true) },
                onCancel = { FileTaskManager.cancelCurrent() }
            )
        }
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
                    Text(msg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            },
            confirmButton = {}
        )
    }
}
