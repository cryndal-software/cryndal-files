/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.ImageThumbnailCache
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.cryndal.files.ui.theme.SpaceGroteskFamily
import java.io.File
import kotlin.math.min

@Composable
fun CryndalTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    rightAction: (@Composable () -> Unit)? = null
) {
    val c = LocalCryndalColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(c.bg)
            .padding(start = 6.dp, top = 6.dp, end = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(48.dp)
                .testTag("top_back_button")
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(c.card)
                    .border(1.dp, c.cardBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_back),
                    contentDescription = "Back",
                    tint = c.iconDefault,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = title,
            fontFamily = SpaceGroteskFamily,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp)
        )
        if (rightAction != null) {
            Spacer(Modifier.width(8.dp))
            rightAction()
        }
    }
}

@Composable
fun PillButton(
    label: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(color, color.copy(alpha = 0.85f))
                )
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
fun GhostActionButton(
    label: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
fun PulseRadar(
    color: Color,
    iconRes: Int,
    size: Dp = 132.dp,
    iconSize: Dp = 46.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val maxR = min(cx, cy)
            if (maxR > 0f) {
                for (i in 0 until 3) {
                    val p = (phase + i / 3f) % 1f
                    val r = maxR * (0.30f + 0.70f * p)
                    val alpha = (1f - p) * 0.45f
                    drawCircle(
                        color = color.copy(alpha = alpha),
                        radius = r,
                        style = Stroke(width = maxOf(1f, maxR * 0.03f))
                    )
                }
                drawCircle(
                    color = color.copy(alpha = 0.14f),
                    radius = maxR * 0.30f
                )
            }
        }
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun FileThumbnail(
    file: File,
    size: Dp,
    reqPx: Int = 128,
    isDirectory: Boolean = false,
    modifier: Modifier = Modifier
) {
    val path = file.absolutePath
    val fileName = file.name
    val isImg = remember(path, isDirectory) { !isDirectory && FileUtils.isImageName(fileName) }
    var bitmap by remember(path) { mutableStateOf(if (isImg) ImageThumbnailCache.get(path) else null) }

    LaunchedEffect(path, isImg) {
        if (isImg && bitmap == null) {
            bitmap = ImageThumbnailCache.load(path, reqPx)
        }
    }

    val bmp: Bitmap? = bitmap
    if (isImg && bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = fileName,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
        )
    } else {
        val iconRes = remember(fileName, isDirectory) {
            if (isDirectory) R.drawable.ic_folder else FileUtils.iconForName(fileName)
        }
        Image(
            painter = painterResource(iconRes),
            contentDescription = fileName,
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size)
        )
    }
}

@Composable
fun TextPromptDialog(
    title: String,
    initialValue: String,
    confirmLabel: String = "OK",
    message: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        title = { Text(title, fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                if (message != null) {
                    Text(
                        text = message,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("prompt_text_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text.trim()) },
                modifier = Modifier.testTag("prompt_confirm_button")
            ) {
                Text(confirmLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
