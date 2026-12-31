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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.MediaCategory
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.cryndal.files.ui.theme.SpaceGroteskFamily
import com.cryndal.files.viewmodel.HomeStats
import java.io.File

@Composable
fun HomeDashboard(
    stats: HomeStats,
    homeDir: File,
    rootActive: Boolean,
    shizukuReady: Boolean,
    onOpenDir: (File) -> Unit,
    onOpenCategory: (MediaCategory) -> Unit,
    onOpenApps: () -> Unit,
    onOpenData: () -> Unit,
    onOpenObb: () -> Unit,
    onOpenRootDir: () -> Unit,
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
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        // Hero Storage Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(c.heroStart, c.heroEnd)
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
                .padding(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "STORAGE OVERVIEW",
                            fontFamily = SpaceGroteskFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF8EF5E7),
                            letterSpacing = 1.4.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (stats.internalRatio > 0f) {
                                "${(stats.internalRatio * 100).toInt()}% internal used"
                            } else {
                                "Ready to explore"
                            },
                            fontFamily = SpaceGroteskFamily,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_phone_w),
                            contentDescription = "Storage",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Internal + External cards nested inside sleek glassmorphic strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HeroStorageTile(
                        title = "Internal",
                        sub = stats.internalSub,
                        usedRatio = stats.internalRatio,
                        iconRes = R.drawable.ic_phone_w,
                        accent = Color(0xFF2EE8D4),
                        onClick = { onOpenDir(homeDir) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("card_internal_storage")
                    )
                    HeroStorageTile(
                        title = stats.diskName,
                        sub = stats.diskSub,
                        usedRatio = stats.diskRatio,
                        iconRes = R.drawable.ic_sd_w,
                        accent = Color(0xFF7CB4FF),
                        onClick = {
                            val dp = stats.diskPath
                            if (dp != null && File(dp).exists()) onOpenDir(File(dp))
                            else onNoDisk()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("card_external_disk")
                    )
                }
            }
        }

        SectionHeader("LIBRARY & MEDIA", topPadding = 18.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CategoryTile(
                title = "Videos",
                sub = stats.videoSub,
                iconRes = R.drawable.ic_video_w,
                iconBg = c.red,
                onClick = { onOpenCategory(MediaCategory.VIDEO) },
                modifier = Modifier.weight(1f).testTag("tile_video")
            )
            CategoryTile(
                title = "Audio",
                sub = stats.audioSub,
                iconRes = R.drawable.ic_music_w,
                iconBg = c.orange,
                onClick = { onOpenCategory(MediaCategory.AUDIO) },
                modifier = Modifier.weight(1f).testTag("tile_audio")
            )
            CategoryTile(
                title = "Images",
                sub = stats.imageSub,
                iconRes = R.drawable.ic_image_w,
                iconBg = c.teal,
                onClick = { onOpenCategory(MediaCategory.IMAGE) },
                modifier = Modifier.weight(1f).testTag("tile_image")
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CategoryTile(
                title = "Docs",
                sub = stats.docSub,
                iconRes = R.drawable.ic_doc_w,
                iconBg = c.beige,
                onClick = { onOpenCategory(MediaCategory.DOC) },
                modifier = Modifier.weight(1f).testTag("tile_document")
            )
            CategoryTile(
                title = "Apps",
                sub = stats.appSub,
                iconRes = R.drawable.ic_apps_w,
                iconBg = c.blue,
                onClick = onOpenApps,
                modifier = Modifier.weight(1f).testTag("tile_app")
            )
            CategoryTile(
                title = "Recent",
                sub = stats.recentSub,
                iconRes = R.drawable.ic_clock_w,
                iconBg = c.green,
                onClick = { onOpenCategory(MediaCategory.RECENT) },
                modifier = Modifier.weight(1f).testTag("tile_recent")
            )
        }

        SectionHeader("SYSTEM & SHORTCUTS", topPadding = 18.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CompactShortcutCard(
                title = "Android/data",
                sub = when {
                    shizukuReady -> "Shizuku ready"
                    rootActive -> "Root access"
                    else -> "Shizuku / Root"
                },
                badgeColor = if (shizukuReady || rootActive) c.green else c.orange,
                iconRes = R.drawable.ic_android_w,
                iconBg = c.green,
                onClick = onOpenData,
                modifier = Modifier.weight(1f).testTag("card_data")
            )
            CompactShortcutCard(
                title = "Android/obb",
                sub = when {
                    shizukuReady -> "Shizuku ready"
                    rootActive -> "Root access"
                    else -> "Shizuku / Root"
                },
                badgeColor = if (shizukuReady || rootActive) c.green else c.orange,
                iconRes = R.drawable.ic_puzzle_w,
                iconBg = c.blue,
                onClick = onOpenObb,
                modifier = Modifier.weight(1f).testTag("card_obb")
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CompactShortcutCard(
                title = "Downloads",
                sub = stats.downloadSub,
                badgeColor = c.teal,
                iconRes = R.drawable.ic_download_w,
                iconBg = c.teal,
                onClick = { onOpenDir(FileUtils.publicDir(android.os.Environment.DIRECTORY_DOWNLOADS)) },
                modifier = Modifier.weight(1f).testTag("card_download")
            )
            CompactShortcutCard(
                title = "Root Manager",
                sub = if (rootActive) "Root / active" else "Browse Root (/)",
                badgeColor = if (rootActive) c.green else c.grayBlue,
                iconRes = R.drawable.ic_hash_w,
                iconBg = if (rootActive) c.red else c.grayBlue,
                onClick = onOpenRootDir,
                modifier = Modifier.weight(1f).testTag("card_root_manager")
            )
        }

        SectionHeader("TURBOSHARE • OFFLINE", topPadding = 18.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ShareCard(
                title = "Send",
                sub = "Wi-Fi Direct / QR / Web",
                iconRes = R.drawable.ic_upload_w,
                iconBg = c.teal,
                onClick = onOpenSend,
                modifier = Modifier.weight(1f).testTag("card_send")
            )
            ShareCard(
                title = "Receive",
                sub = "Instant QR pairing",
                iconRes = R.drawable.ic_download_w,
                iconBg = c.blue,
                onClick = onOpenReceive,
                modifier = Modifier.weight(1f).testTag("card_receive")
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SectionHeader(title: String, topPadding: Dp = 10.dp) {
    val c = LocalCryndalColors.current
    Text(
        text = title,
        fontFamily = SpaceGroteskFamily,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = c.sectionHeader,
        letterSpacing = 1.3.sp,
        modifier = Modifier.padding(top = topPadding, bottom = 9.dp, start = 4.dp)
    )
}

@Composable
private fun HeroStorageTile(
    title: String,
    sub: String,
    usedRatio: Float,
    @DrawableRes iconRes: Int,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.11f))
            .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(accent.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                fontFamily = SpaceGroteskFamily,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { usedRatio.coerceIn(0f, 1f) },
            color = accent,
            trackColor = Color.White.copy(alpha = 0.18f),
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = sub,
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.80f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CompactShortcutCard(
    title: String,
    sub: String,
    badgeColor: Color,
    @DrawableRes iconRes: Int,
    iconBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(c.card)
            .border(1.dp, c.cardBorder, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(
                    Brush.linearGradient(
                        listOf(iconBg, iconBg.copy(alpha = 0.78f))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = title,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(badgeColor)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = sub,
                    fontSize = 11.sp,
                    color = badgeColor,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
            .clip(RoundedCornerShape(20.dp))
            .background(c.card)
            .border(1.dp, c.cardBorder, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(
                    Brush.linearGradient(
                        listOf(iconBg, iconBg.copy(alpha = 0.76f))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = title,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = title,
            fontFamily = SpaceGroteskFamily,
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
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(
                    listOf(iconBg.copy(alpha = 0.16f), iconBg.copy(alpha = 0.06f))
                )
            )
            .border(1.dp, iconBg.copy(alpha = 0.34f), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(
                        listOf(iconBg, iconBg.copy(alpha = 0.80f))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = title,
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.size(21.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = SpaceGroteskFamily,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary,
                maxLines = 1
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
    onOpenData: () -> Unit,
    onOpenObb: () -> Unit,
    onOpenRootManager: () -> Unit,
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
            add(DrawerEntry(diskFile.name, diskPath, R.drawable.ic_sd_w, c.blue) { onOpenDir(diskFile) })
        }
        add(DrawerEntry("Android/data", "App private folders", R.drawable.ic_android_w, c.green) { onOpenData() })
        add(DrawerEntry("Android/obb", "Game OBB expansion files", R.drawable.ic_puzzle_w, c.blue) { onOpenObb() })
        if (!hideRoot) {
            add(DrawerEntry("Root ( / )", "System root explorer", R.drawable.ic_hash_w, c.red) { onOpenDir(File("/")) })
        }
        add(DrawerEntry("Root & Shizuku Manager", "R/O & R/W mount, permissions", R.drawable.ic_hash_w, c.orange) { onOpenRootManager() })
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
        add(DrawerEntry("Recent", "Last 7 days", R.drawable.ic_clock_w, c.green) { onOpenRecent() })
        add(DrawerEntry("Debug log", "Tap to view diagnostics", R.drawable.ic_doc_w, c.grayBlue) { onOpenDebugLog() })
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
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Locations & Bookmarks",
                fontFamily = SpaceGroteskFamily,
                fontSize = 17.sp,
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
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .combinedClickable(
                            onClick = {
                                onClose()
                                entry.onClick()
                            },
                            onLongClick = {
                                if (entry.isBookmark && entry.bookmarkPath != null) {
                                    onRemoveBookmark(entry.bookmarkPath)
                                } else if (entry.bookmarkPath == null && entry.title == "Recycle bin") {
                                    onToast("Empty")
                                }
                            }
                        )
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(entry.iconBg.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(entry.iconRes),
                            contentDescription = entry.title,
                            tint = entry.iconBg,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = entry.sub,
                            fontSize = 11.sp,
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
