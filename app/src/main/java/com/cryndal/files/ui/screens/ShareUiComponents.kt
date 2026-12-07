/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.FileUtils
import com.cryndal.files.share.HotspotCredentials
import com.cryndal.files.share.InstalledAppsHelper
import com.cryndal.files.share.ShareItemKind
import com.cryndal.files.share.ShareQueuedItem
import com.cryndal.files.share.TransferProgress
import com.cryndal.files.ui.components.FileThumbnail
import com.cryndal.files.ui.components.GhostActionButton
import com.cryndal.files.ui.theme.LocalCryndalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

/**
 * Animated radar hero with sweeping beam + concentric pulses inspired by SHAREit & Quick Share.
 */
@Composable
fun TurboRadarHero(
    title: String,
    subtitle: String,
    badge: String,
    iconRes: Int,
    active: Boolean = true,
    badgeColor: Color? = null,
    modifier: Modifier = Modifier,
    bottomContent: (@Composable () -> Unit)? = null
) {
    val c = LocalCryndalColors.current
    val accent = badgeColor ?: c.teal
    val infinite = rememberInfiniteTransition(label = "turbo_radar")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse"
    )
    val sweep by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = if (c.isDark) 0.16f else 0.09f),
                        c.card
                    )
                )
            )
            .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(accent.copy(alpha = 0.16f))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            Text(
                text = badge.uppercase(),
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp,
                color = accent
            )
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier.size(124.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val rMax = min(size.width, size.height) / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                if (active) {
                    for (i in 0 until 3) {
                        val p = (pulse + i / 3f) % 1f
                        val r = rMax * (0.34f + 0.66f * p)
                        drawCircle(
                            color = accent.copy(alpha = (1f - p) * 0.42f),
                            radius = r,
                            center = center,
                            style = Stroke(width = 2.5f)
                        )
                    }
                    rotate(sweep, pivot = center) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                0.0f to Color.Transparent,
                                0.22f to accent.copy(alpha = 0.28f),
                                0.28f to Color.Transparent,
                                center = center
                            ),
                            startAngle = 0f,
                            sweepAngle = 95f,
                            useCenter = true
                        )
                    }
                } else {
                    drawCircle(
                        color = accent.copy(alpha = 0.18f),
                        radius = rMax * 0.72f,
                        center = center,
                        style = Stroke(width = 2f)
                    )
                }
                drawCircle(
                    color = accent.copy(alpha = 0.18f),
                    radius = rMax * 0.34f,
                    center = center
                )
            }
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary,
            textAlign = TextAlign.Center
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = c.textSecondary,
                textAlign = TextAlign.Center
            )
        }
        if (bottomContent != null) {
            Spacer(Modifier.height(10.dp))
            bottomContent()
        }
    }
}

@Composable
fun TurboTransferProgressCard(
    title: String,
    subtitle: String,
    progress: TransferProgress?,
    indeterminate: Boolean,
    onCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    val targetFraction = (progress?.percent ?: 0) / 100f
    val animProgress by animateFloatAsState(
        targetValue = targetFraction.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = 300f),
        label = "xfer_progress"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(c.teal.copy(alpha = 0.18f), c.blue.copy(alpha = 0.12f))
                )
            )
            .border(1.dp, c.teal.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = c.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (onCancel != null) {
                GhostActionButton(
                    label = "Cancel",
                    color = c.red,
                    onClick = onCancel,
                    modifier = Modifier.testTag("btn_cancel_transfer")
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        if (progress != null) {
            LinearProgressIndicator(
                progress = { animProgress },
                color = c.teal,
                trackColor = c.progressTrack,
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val speedTxt = if (progress.speedBytesPerSec > 0L) {
                    "${FileUtils.formatSize(progress.speedBytesPerSec)}/s"
                } else {
                    "Starting…"
                }
                val sizeTxt = if (progress.overallBytesTotal > 0L) {
                    "${FileUtils.formatSize(progress.overallBytesDone)} / ${FileUtils.formatSize(progress.overallBytesTotal)}"
                } else {
                    FileUtils.formatSize(progress.bytesDone)
                }
                Text(
                    text = "$speedTxt • $sizeTxt",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.teal
                )
                val rightTxt = buildString {
                    append("${progress.percent}%")
                    if (progress.etaSeconds in 1..3600) append(" • ${progress.etaSeconds}s")
                }
                Text(
                    text = rightTxt,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary
                )
            }
        } else if (indeterminate) {
            LinearProgressIndicator(
                color = c.teal,
                trackColor = c.progressTrack,
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
        }
    }
}

@Composable
fun TurboPeerCard(
    name: String,
    subtitle: String,
    badge: String,
    accent: Color,
    actionLabel: String = "SEND",
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "D"
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(c.card)
            .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initial,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = accent
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(accent)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Text(
                text = actionLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
    }
}

@Composable
fun HotspotQrJoinCard(
    title: String,
    subtitle: String,
    creds: HotspotCredentials,
    qrBitmap: Bitmap?,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val c = LocalCryndalColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(c.card)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = subtitle,
            fontSize = 12.sp,
            color = c.textSecondary,
            textAlign = TextAlign.Center
        )
        if (qrBitmap != null) {
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White)
                    .padding(10.dp)
            ) {
                Image(
                    bitmap = qrBitmap.asImageBitmap(),
                    contentDescription = "Wi-Fi hotspot QR for ${creds.ssid}",
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.size(164.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.bg)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            CredentialRow("Wi-Fi Name", creds.ssid, c.textPrimary)
            if (creds.passphrase.isNotEmpty()) {
                CredentialRow("Password", creds.passphrase, c.teal)
            }
            CredentialRow("Direct IP", "${creds.ip}:${creds.port}", c.blue)
        }
    }
}

@Composable
private fun CredentialRow(label: String, value: String, valueColor: Color) {
    val c = LocalCryndalColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 11.sp, color = c.textSecondary)
        Text(
            text = value,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun QueuedShareItemRow(item: ShareQueuedItem, onRemove: () -> Unit) {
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
            .clip(RoundedCornerShape(14.dp))
            .background(c.card)
            .border(1.dp, c.divider.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(start = 12.dp, top = 10.dp, end = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            item.kind == ShareItemKind.APP && appIcon != null -> {
                Image(
                    bitmap = appIcon!!.asImageBitmap(),
                    contentDescription = item.displayName,
                    modifier = Modifier.size(38.dp).clip(RoundedCornerShape(9.dp))
                )
            }
            item.kind == ShareItemKind.APP -> {
                Icon(
                    painter = painterResource(R.drawable.ic_apk),
                    contentDescription = item.displayName,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(38.dp)
                )
            }
            else -> {
                FileThumbnail(file = File(item.path), size = 38.dp)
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
                    ShareItemKind.APP -> if (item.isSplitApp) "APKS" else "APK"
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
                text = if (item.kind == ShareItemKind.FOLDER) "Folder (auto-zipped)"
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
