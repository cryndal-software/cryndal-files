/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.FileUtils
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.cryndal.files.viewmodel.HomeStats
import java.io.File

@Composable
fun HomeDashboard(
    stats: HomeStats,
    homeDir: File,
    onOpenDir: (File) -> Unit,
    onOpenRecent: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenData: () -> Unit,
    onNoDisk: () -> Unit,
    onOpenSend: () -> Unit,
    onOpenReceive: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        SectionHeader("STORAGE")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StorageCard(
                title = stats.diskName,
                sub = stats.diskSub,
                iconRes = R.drawable.ic_sd_w,
                iconBg = c.teal,
                onClick = {
                    val dp = stats.diskPath
                    if (dp != null && File(dp).exists()) onOpenDir(File(dp))
                    else onNoDisk()
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("card_external_disk")
            )
            StorageCard(
                title = "Internal storage",
                sub = stats.internalSub,
                iconRes = R.drawable.ic_phone_w,
                iconBg = c.teal,
                onClick = { onOpenDir(homeDir) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("card_internal_storage")
            )
        }

        SectionHeader("CATEGORIES", topPadding = 16.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CategoryTile(
                title = "App",
                sub = stats.appSub,
                iconRes = R.drawable.ic_apps_w,
                iconBg = c.blue,
                onClick = onOpenApps,
                modifier = Modifier.weight(1f).testTag("tile_app")
            )
            CategoryTile(
                title = "Audio",
                sub = stats.audioSub,
                iconRes = R.drawable.ic_music_w,
                iconBg = c.orange,
                onClick = { onOpenDir(FileUtils.publicDir(android.os.Environment.DIRECTORY_MUSIC)) },
                modifier = Modifier.weight(1f).testTag("tile_audio")
            )
            CategoryTile(
                title = "Document",
                sub = stats.docSub,
                iconRes = R.drawable.ic_doc_w,
                iconBg = c.beige,
                onClick = { onOpenDir(FileUtils.publicDir(android.os.Environment.DIRECTORY_DOCUMENTS)) },
                modifier = Modifier.weight(1f).testTag("tile_document")
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CategoryTile(
                title = "Image",
                sub = stats.imageSub,
                iconRes = R.drawable.ic_image_w,
                iconBg = c.teal,
                onClick = { onOpenDir(FileUtils.publicDir(android.os.Environment.DIRECTORY_PICTURES)) },
                modifier = Modifier.weight(1f).testTag("tile_image")
            )
            CategoryTile(
                title = "Recent",
                sub = stats.recentSub,
                iconRes = R.drawable.ic_clock_w,
                iconBg = c.green,
                onClick = onOpenRecent,
                modifier = Modifier.weight(1f).testTag("tile_recent")
            )
            CategoryTile(
                title = "Video",
                sub = stats.videoSub,
                iconRes = R.drawable.ic_video_w,
                iconBg = c.red,
                onClick = { onOpenDir(FileUtils.publicDir(android.os.Environment.DIRECTORY_MOVIES)) },
                modifier = Modifier.weight(1f).testTag("tile_video")
            )
        }

        SectionHeader("SHORTCUT", topPadding = 16.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StorageCard(
                title = "Data",
                sub = "<dir>",
                iconRes = R.drawable.ic_bookmark_w,
                iconBg = c.teal,
                onClick = onOpenData,
                modifier = Modifier.weight(1f).testTag("card_data")
            )
            StorageCard(
                title = "Download",
                sub = stats.downloadSub,
                iconRes = R.drawable.ic_bookmark_w,
                iconBg = c.teal,
                onClick = { onOpenDir(FileUtils.publicDir(android.os.Environment.DIRECTORY_DOWNLOADS)) },
                modifier = Modifier.weight(1f).testTag("card_download")
            )
        }

        SectionHeader("SHARE OVER WI-FI", topPadding = 16.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ShareCard(
                title = "Sent",
                sub = "send files",
                iconRes = R.drawable.ic_upload_w,
                iconBg = c.teal,
                onClick = onOpenSend,
                modifier = Modifier.weight(1f).testTag("card_send")
            )
            ShareCard(
                title = "Received",
                sub = "get files",
                iconRes = R.drawable.ic_download_w,
                iconBg = c.blue,
                onClick = onOpenReceive,
                modifier = Modifier.weight(1f).testTag("card_receive")
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SectionHeader(title: String, topPadding: androidx.compose.ui.unit.Dp = 12.dp) {
    val c = LocalCryndalColors.current
    Text(
        text = title,
        fontSize = 13.sp,
        color = c.sectionHeader,
        letterSpacing = 1.2.sp,
        modifier = Modifier.padding(top = topPadding, bottom = 8.dp)
    )
}

@Composable
private fun StorageCard(
    title: String,
    sub: String,
    @DrawableRes iconRes: Int,
    iconBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    Row(
        modifier = modifier
            .height(84.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.card)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = title,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = sub,
                fontSize = 11.sp,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CategoryTile(
    title: String,
    sub: String,
    @DrawableRes iconRes: Int,
    iconBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(c.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = title,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = sub,
            fontSize = 10.sp,
            color = c.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ShareCard(
    title: String,
    sub: String,
    @DrawableRes iconRes: Int,
    iconBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    Column(
        modifier = modifier
            .height(112.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.card)
            .clickable(onClick = onClick)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = title,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary,
            maxLines = 1
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = sub,
            fontSize = 11.sp,
            color = c.textSecondary,
            maxLines = 1
        )
    }
}

data class DrawerEntry(
    val title: String,
    val sub: String,
    @DrawableRes val iconRes: Int,
    val iconBg: Color,
    val isBookmark: Boolean = false,
    val bookmarkPath: String? = null,
    val onClick: () -> Unit
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BookmarksDrawerContent(
    homeDir: File,
    diskPath: String?,
    hideRoot: Boolean,
    bookmarks: List<String>,
    onAddBookmark: () -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onClose: () -> Unit,
    onOpenDir: (File) -> Unit,
    onOpenRecent: () -> Unit,
    onOpenDebugLog: () -> Unit,
    onToast: (String) -> Unit
) {
    val c = LocalCryndalColors.current
    val itemsList = buildList {
        add(DrawerEntry("Home", homeDir.absolutePath, R.drawable.ic_home_w, c.teal) { onOpenDir(homeDir) })
        add(DrawerEntry("Internal storage", homeDir.absolutePath, R.drawable.ic_phone_w, c.teal) { onOpenDir(homeDir) })
        if (diskPath != null) {
            val diskFile = File(diskPath)
            add(DrawerEntry(diskFile.name, diskPath, R.drawable.ic_sd_w, c.teal) { onOpenDir(diskFile) })
        }
        if (!hideRoot) {
            add(DrawerEntry("Root", "/", R.drawable.ic_hash_w, c.teal) { onOpenDir(File("/")) })
        }
        add(DrawerEntry("Download", "Download", R.drawable.ic_download_w, c.teal) {
            onOpenDir(FileUtils.publicDir(android.os.Environment.DIRECTORY_DOWNLOADS))
        })
        add(DrawerEntry("Audio", "Music", R.drawable.ic_music_w, c.orange) {
            onOpenDir(FileUtils.publicDir(android.os.Environment.DIRECTORY_MUSIC))
        })
        add(DrawerEntry("Video", "Movies", R.drawable.ic_video_w, c.red) {
            onOpenDir(FileUtils.publicDir(android.os.Environment.DIRECTORY_MOVIES))
        })
        add(DrawerEntry("Image", "Pictures", R.drawable.ic_image_w, c.teal) {
            onOpenDir(FileUtils.publicDir(android.os.Environment.DIRECTORY_PICTURES))
        })
        add(DrawerEntry("Document", "Documents", R.drawable.ic_doc_w, c.beige) {
            onOpenDir(FileUtils.publicDir(android.os.Environment.DIRECTORY_DOCUMENTS))
        })
        add(DrawerEntry("All Files", homeDir.absolutePath, R.drawable.ic_allfiles_w, c.grayBlue) { onOpenDir(homeDir) })
        add(DrawerEntry("Recent", "Last 7 days", R.drawable.ic_clock_w, c.green) { onOpenRecent() })
        add(DrawerEntry("Recycle bin", "Empty", R.drawable.ic_trash_w, c.tan) { onToast("Recycle bin is empty") })
        add(DrawerEntry("WhatsApp", "Not available", R.drawable.ic_whatsapp_w, c.green) { onToast("WhatsApp not found") })
        add(DrawerEntry("Debug log", "Tap to see what happens", R.drawable.ic_doc_w, c.grayBlue) { onOpenDebugLog() })
        for (p in bookmarks) {
            val f = File(p)
            add(
                DrawerEntry(
                    title = f.name.ifEmpty { p },
                    sub = p,
                    iconRes = R.drawable.ic_bookmark_w,
                    iconBg = c.teal,
                    isBookmark = true,
                    bookmarkPath = p,
                    onClick = { onOpenDir(f) }
                )
            )
        }
    }

    Column(
        modifier = Modifier
            .width(300.dp)
            .fillMaxHeight()
            .background(c.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Bookmarks",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onAddBookmark,
                modifier = Modifier.size(48.dp).testTag("drawer_add_bookmark")
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_plus_w),
                    contentDescription = "Add bookmark",
                    tint = c.iconDefault,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(48.dp).testTag("drawer_close")
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close_w),
                    contentDescription = "Close",
                    tint = c.iconDefault,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(itemsList, key = { "${it.title}_${it.sub}_${it.isBookmark}" }) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {
                                onClose()
                                entry.onClick()
                            },
                            onLongClick = {
                                if (entry.isBookmark && entry.bookmarkPath != null) {
                                    onRemoveBookmark(entry.bookmarkPath)
                                }
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(entry.iconBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(entry.iconRes),
                            contentDescription = entry.title,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = entry.sub,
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
}
