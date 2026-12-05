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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.UpdateChecker
import com.cryndal.files.data.UpdateInfo
import com.cryndal.files.ui.theme.LocalCryndalColors
import java.io.File

@Composable
fun FileActionsDialog(
    file: File,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onOpenText: (Boolean) -> Unit,
    onExtractHere: () -> Unit,
    onExtractToFolder: () -> Unit,
    onSelect: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onShare: () -> Unit,
    onSendOverWifi: () -> Unit,
    onZip: () -> Unit,
    onProperties: () -> Unit
) {
    val isText = FileUtils.isTextFile(file)
    val isCode = FileUtils.isCodeFile(file)
    val isZip = FileUtils.isZip(file)

    val actions = buildList {
        add("Open / View" to onOpen)
        if (isText || isCode) {
            add((if (isCode) "View" else "Edit") to { onOpenText(!isCode) })
        }
        if (isZip) {
            add("Extract here" to onExtractHere)
            add("Extract to folder…" to onExtractToFolder)
        }
        add("Select" to onSelect)
        add("Copy" to onCopy)
        add("Move" to onMove)
        add("Rename" to onRename)
        add("Delete" to onDelete)
        add("Share" to onShare)
        add("Send over Wi-Fi" to onSendOverWifi)
        add("Zip" to onZip)
        add("Properties" to onProperties)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(file.name, maxLines = 2) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                for ((label, action) in actions) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                action()
                            }
                            .padding(vertical = 12.dp, horizontal = 4.dp)
                    ) {
                        Text(label, fontSize = 15.sp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun FilePropertiesDialog(file: File, onDismiss: () -> Unit) {
    val sb = StringBuilder().apply {
        append("Name: ").append(file.name).append("\n\n")
        append("Path: ").append(file.absolutePath).append("\n\n")
        append("Type: ").append(if (file.isDirectory) "Folder" else FileUtils.mime(file)).append("\n\n")
        if (!file.isDirectory) {
            append("Size: ").append(FileUtils.formatSize(file.length()))
                .append(" (").append(file.length()).append(" bytes)\n\n")
        }
        append("Modified: ").append(FileUtils.formatDate(file.lastModified())).append("\n\n")
        append("Readable: ").append(if (file.canRead()) "Yes" else "No").append("\n")
        append("Writable: ").append(if (file.canWrite()) "Yes" else "No")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Details") },
        text = { Text(sb.toString(), fontSize = 14.sp) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    )
}

@Composable
fun AboutDialog(
    hideRoot: Boolean,
    onToggleHideRoot: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val version = UpdateChecker.currentVersion(ctx)
    val c = LocalCryndalColors.current
    val msg = """
        Cryndal Files $version

        A fast, simple file manager for Android.

        What you can do
        • Browse every folder on internal storage and SD card
        • List and grid view, sort by name, size, date or type
        • Copy, move, rename, delete and share files
        • Create, zip and extract archives
        • Search inside any folder
        • Image previews, bigger icons for pictures and audio
        • Bookmarks, recent files and storage overview
        • Dark and light theme

        Send and receive files
        • Wi-Fi Direct: two phones connect directly, no router or internet needed
        • Same Wi-Fi or hotspot: both phones on one network
        • Browser: open a link on a PC and download the files
        • Files arrive in Download/CryndalShare, with live progress on both phones
        • A file with the same name is never overwritten

        Made by Cryndal Software.
        © 2026 Cryndal

        Package: ${ctx.packageName}
    """.trimIndent()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("About") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(msg, fontSize = 14.sp, lineHeight = 20.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = {
                onToggleHideRoot()
                onDismiss()
            }) {
                Text(if (hideRoot) "SHOW ROOT" else "HIDE ROOT", color = c.teal, fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("CLOSE", color = c.teal, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
fun DebugLogDialog(
    logText: String,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
    onCopied: () -> Unit
) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Debug log") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = logText,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onClear) { Text("Clear") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Cryndal log", logText))
                onCopied()
            }) { Text("Copy") }
        }
    )
}

@Composable
fun UpdateAvailableDialog(
    info: UpdateInfo,
    onDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update available") },
        text = {
            Text(
                "Cryndal Files ${info.version} is available.\n\n" +
                    "Download the new version and install it over this one. " +
                    "Files and settings stay as they are."
            )
        },
        confirmButton = {
            TextButton(onClick = onDownload) { Text("Download") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Later") }
        }
    )
}

@Composable
fun BusyDialog(message: String, progress: Int? = null) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(message) },
        text = {
            Column {
                Spacer(Modifier.height(6.dp))
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("$progress%", fontSize = 12.sp)
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {}
    )
}
