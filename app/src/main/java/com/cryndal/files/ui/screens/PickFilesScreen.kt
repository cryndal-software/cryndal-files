/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.FileUtils
import com.cryndal.files.ui.components.CryndalTopBar
import com.cryndal.files.ui.components.FileThumbnail
import com.cryndal.files.ui.components.PillButton
import com.cryndal.files.ui.theme.LocalCryndalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PickFilesScreen(
    preselectedPaths: List<String>,
    onBack: () -> Unit,
    onDone: (List<String>) -> Unit
) {
    val c = LocalCryndalColors.current
    val storageRoot = remember {
        Environment.getExternalStorageDirectory()?.takeIf { it.exists() }
            ?: File("/storage/emulated/0")
    }
    var currentDir by remember { mutableStateOf(storageRoot) }
    var entries by remember { mutableStateOf<List<File>>(emptyList()) }
    val picked = remember {
        mutableStateListOf<String>().apply { addAll(preselectedPaths) }
    }

    LaunchedEffect(currentDir) {
        entries = withContext(Dispatchers.IO) {
            val kids = currentDir.listFiles()?.toList() ?: emptyList()
            kids.sortedWith { a, b ->
                if (a.isDirectory != b.isDirectory) if (a.isDirectory) -1 else 1
                else a.name.compareTo(b.name, ignoreCase = true)
            }
        }
    }

    BackHandler {
        val parent = currentDir.parentFile
        if (currentDir.absolutePath != storageRoot.absolutePath && parent != null && parent.canRead()) {
            currentDir = parent
        } else {
            onBack()
        }
    }

    fun toggle(f: File) {
        val path = f.absolutePath
        if (path in picked) picked.remove(path) else picked.add(path)
    }

    val doneLabel = if (picked.isEmpty()) "Done" else "Done (${picked.size})"

    Scaffold(
        containerColor = c.bg,
        topBar = {
            Column(modifier = Modifier.statusBarsPadding().background(c.bg)) {
                CryndalTopBar(
                    title = "Choose files",
                    onBack = onBack,
                    rightAction = {
                        PillButton(
                            label = doneLabel,
                            color = c.teal,
                            onClick = { onDone(picked.toList()) },
                            modifier = Modifier.testTag("pick_done_button")
                        )
                    }
                )
                Text(
                    text = currentDir.absolutePath,
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 6.dp)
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
            items(entries, key = { it.absolutePath }) { f ->
                val isPicked = f.absolutePath in picked
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isPicked) c.cardSel else Color.Transparent)
                        .combinedClickable(
                            onClick = {
                                if (f.isDirectory) currentDir = f else toggle(f)
                            },
                            onLongClick = {
                                if (f.isDirectory) toggle(f)
                            }
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FileThumbnail(file = f, size = 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = f.name,
                            fontSize = 15.sp,
                            fontWeight = if (isPicked) FontWeight.Bold else FontWeight.Normal,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (f.isDirectory) {
                                "Folder - tap to open, hold to pick"
                            } else {
                                FileUtils.formatSize(f.length())
                            },
                            fontSize = 12.sp,
                            color = c.textSecondary,
                            maxLines = 1
                        )
                    }
                    if (isPicked) {
                        Spacer(Modifier.width(8.dp))
                        Image(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = "Selected",
                            colorFilter = ColorFilter.tint(c.teal),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
