/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Format
import java.io.File
import java.util.Locale

object MediaPrefs {
    private const val PREF_NAME = "cryndal_media_prefs"
    private const val KEY_POS_PREFIX = "pos_"

    fun savePosition(ctx: Context, key: String, posMs: Long, durationMs: Long) {
        if (key.isBlank() || durationMs <= 10_000L) return
        val prefs = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (posMs > 5_000L && posMs < durationMs - 5_000L) {
            prefs.edit().putLong(KEY_POS_PREFIX + key.hashCode(), posMs).apply()
        } else if (posMs >= durationMs - 5_000L) {
            prefs.edit().remove(KEY_POS_PREFIX + key.hashCode()).apply()
        }
    }

    fun getPosition(ctx: Context, key: String): Long {
        if (key.isBlank()) return 0L
        return ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_POS_PREFIX + key.hashCode(), 0L)
    }
}

fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

fun mediaUriFromPathOrUri(pathOrUri: String): Uri {
    return if (pathOrUri.startsWith("content://") ||
        pathOrUri.startsWith("http://") ||
        pathOrUri.startsWith("https://") ||
        pathOrUri.startsWith("file://")
    ) {
        Uri.parse(pathOrUri)
    } else {
        Uri.fromFile(File(pathOrUri))
    }
}

fun friendlyAudioChannelLabel(channelCount: Int): String = when (channelCount) {
    1 -> "Mono"
    2 -> "Stereo"
    3 -> "2.1"
    6 -> "5.1"
    8 -> "7.1"
    in 4..5 -> "${channelCount}ch"
    else -> if (channelCount > 0) "${channelCount}ch" else ""
}

fun friendlyMimeShort(mime: String?): String {
    if (mime.isNullOrBlank()) return "Unknown"
    return when (mime.lowercase(Locale.US)) {
        "video/hevc" -> "HEVC (H.265)"
        "video/avc" -> "H.264"
        "video/av01" -> "AV1"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/x-vnd.on2.vp8" -> "VP8"
        "video/mp4v-es" -> "MPEG-4"
        "video/mpeg2" -> "MPEG-2"
        "audio/ac3" -> "AC3"
        "audio/eac3" -> "E-AC3"
        "audio/eac3-joc" -> "E-AC3 Atmos"
        "audio/vnd.dts" -> "DTS"
        "audio/vnd.dts.hd" -> "DTS-HD"
        "audio/true-hd" -> "TrueHD"
        "audio/flac" -> "FLAC"
        "audio/alac" -> "ALAC"
        "audio/opus" -> "Opus"
        "audio/vorbis" -> "Vorbis"
        "audio/mp4a-latm" -> "AAC"
        "audio/mpeg" -> "MP3"
        "audio/raw" -> "PCM"
        else -> mime.substringAfter('/').uppercase(Locale.US)
    }
}

fun isSoftwareDecoderName(name: String?): Boolean {
    if (name.isNullOrBlank()) return false
    val n = name.lowercase(Locale.US)
    return n.contains("ffmpeg") || n.contains("sw") || n.contains("google.") ||
        n.contains("c2.android.") || n.contains("omx.google.") || n.contains("dav1d")
}

fun formatBitDepthHint(format: Format?): String {
    if (format == null) return ""
    val codecs = format.codecs.orEmpty().lowercase(Locale.US)
    val is10 = codecs.contains("hev1.2") || codecs.contains("hvc1.2") ||
        codecs.contains("av01.0.0") && codecs.contains(".10") ||
        codecs.contains("vp09.02") || codecs.contains("main10")
    val color = format.colorInfo
    val hdr = color != null && (color.colorTransfer == 6 || color.colorTransfer == 7)
    return buildString {
        if (is10 || hdr) append("10-bit")
        if (hdr) append(" HDR")
    }.trim()
}

// --- Lightweight razor-sharp Canvas player icons (zero icon-pack APK bloat) ---

@Composable
fun IconPlay(tint: Color = Color.White, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.28f, h * 0.16f)
            lineTo(w * 0.84f, h * 0.50f)
            lineTo(w * 0.28f, h * 0.84f)
            close()
        }
        drawPath(path, tint)
    }
}

@Composable
fun IconPause(tint: Color = Color.White, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val bw = w * 0.22f
        val cr = CornerRadius(w * 0.06f, w * 0.06f)
        drawRoundRect(tint, Offset(w * 0.22f, h * 0.18f), Size(bw, h * 0.64f), cr)
        drawRoundRect(tint, Offset(w * 0.56f, h * 0.18f), Size(bw, h * 0.64f), cr)
    }
}

@Composable
fun IconSkipNext(tint: Color = Color.White, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.20f, h * 0.22f)
            lineTo(w * 0.64f, h * 0.50f)
            lineTo(w * 0.20f, h * 0.78f)
            close()
        }
        drawPath(path, tint)
        drawRoundRect(
            tint,
            Offset(w * 0.68f, h * 0.22f),
            Size(w * 0.12f, h * 0.56f),
            CornerRadius(w * 0.04f, w * 0.04f)
        )
    }
}

@Composable
fun IconSkipPrev(tint: Color = Color.White, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.80f, h * 0.22f)
            lineTo(w * 0.36f, h * 0.50f)
            lineTo(w * 0.80f, h * 0.78f)
            close()
        }
        drawPath(path, tint)
        drawRoundRect(
            tint,
            Offset(w * 0.20f, h * 0.22f),
            Size(w * 0.12f, h * 0.56f),
            CornerRadius(w * 0.04f, w * 0.04f)
        )
    }
}

@Composable
fun IconLock(locked: Boolean, tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.20f, h * 0.45f),
            size = Size(w * 0.60f, h * 0.42f),
            cornerRadius = CornerRadius(w * 0.09f, w * 0.09f),
            style = stroke
        )
        val arch = Path().apply {
            moveTo(w * 0.32f, h * 0.45f)
            lineTo(w * 0.32f, h * if (locked) 0.30f else 0.26f)
            cubicTo(
                w * 0.32f, h * 0.10f,
                w * 0.68f, h * 0.10f,
                w * 0.68f, h * if (locked) 0.30f else 0.28f
            )
            if (locked) lineTo(w * 0.68f, h * 0.45f)
        }
        drawPath(arch, tint, style = stroke)
        drawCircle(tint, radius = w * 0.06f, center = Offset(w * 0.5f, h * 0.66f))
    }
}

@Composable
fun IconRotateScreen(tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.26f, h * 0.22f),
            size = Size(w * 0.48f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
            style = stroke
        )
        drawArc(
            color = tint,
            startAngle = -35f,
            sweepAngle = 70f,
            useCenter = false,
            topLeft = Offset(w * 0.08f, h * 0.08f),
            size = Size(w * 0.84f, h * 0.84f),
            style = stroke
        )
    }
}

@Composable
fun IconAspectRatio(tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.12f, h * 0.22f),
            size = Size(w * 0.76f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
            style = stroke
        )
        val c1 = Path().apply {
            moveTo(w * 0.24f, h * 0.44f); lineTo(w * 0.24f, h * 0.34f); lineTo(w * 0.36f, h * 0.34f)
        }
        val c2 = Path().apply {
            moveTo(w * 0.76f, h * 0.56f); lineTo(w * 0.76f, h * 0.66f); lineTo(w * 0.64f, h * 0.66f)
        }
        drawPath(c1, tint, style = stroke)
        drawPath(c2, tint, style = stroke)
    }
}

@Composable
fun IconPip(tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            tint, Offset(w * 0.10f, h * 0.20f), Size(w * 0.80f, h * 0.60f),
            CornerRadius(w * 0.08f, w * 0.08f), style = stroke
        )
        drawRoundRect(
            tint, Offset(w * 0.46f, h * 0.46f), Size(w * 0.36f, h * 0.26f),
            CornerRadius(w * 0.05f, w * 0.05f)
        )
    }
}

@Composable
fun IconVolume(level: Float, tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val spk = Path().apply {
            moveTo(w * 0.14f, h * 0.38f)
            lineTo(w * 0.32f, h * 0.38f)
            lineTo(w * 0.52f, h * 0.20f)
            lineTo(w * 0.52f, h * 0.80f)
            lineTo(w * 0.32f, h * 0.62f)
            lineTo(w * 0.14f, h * 0.62f)
            close()
        }
        drawPath(spk, tint)
        val stroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
        if (level <= 0.01f) {
            drawLine(tint, Offset(w * 0.64f, h * 0.38f), Offset(w * 0.86f, h * 0.62f), w * 0.08f, StrokeCap.Round)
            drawLine(tint, Offset(w * 0.86f, h * 0.38f), Offset(w * 0.64f, h * 0.62f), w * 0.08f, StrokeCap.Round)
        } else {
            drawArc(tint, -45f, 90f, false, Offset(w * 0.48f, h * 0.30f), Size(w * 0.24f, h * 0.40f), style = stroke)
            if (level > 0.5f) {
                drawArc(tint, -50f, 100f, false, Offset(w * 0.48f, h * 0.16f), Size(w * 0.40f, h * 0.68f), style = stroke)
            }
        }
    }
}

@Composable
fun IconBrightness(tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        drawCircle(tint, radius = w * 0.20f, center = Offset(cx, cy))
        for (i in 0 until 8) {
            val angle = Math.toRadians(i * 45.0)
            val cos = kotlin.math.cos(angle).toFloat()
            val sin = kotlin.math.sin(angle).toFloat()
            drawLine(
                tint,
                Offset(cx + cos * w * 0.30f, cy + sin * h * 0.30f),
                Offset(cx + cos * w * 0.42f, cy + sin * h * 0.42f),
                strokeWidth = w * 0.08f,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun IconShuffle(tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val p1 = Path().apply {
            moveTo(w * 0.14f, h * 0.30f)
            lineTo(w * 0.34f, h * 0.30f)
            lineTo(w * 0.66f, h * 0.70f)
            lineTo(w * 0.86f, h * 0.70f)
        }
        val p2 = Path().apply {
            moveTo(w * 0.14f, h * 0.70f)
            lineTo(w * 0.34f, h * 0.70f)
            lineTo(w * 0.66f, h * 0.30f)
            lineTo(w * 0.86f, h * 0.30f)
        }
        drawPath(p1, tint, style = stroke)
        drawPath(p2, tint, style = stroke)
    }
}

@Composable
fun IconRepeat(repeatOne: Boolean = false, tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            tint, Offset(w * 0.14f, h * 0.28f), Size(w * 0.72f, h * 0.44f),
            CornerRadius(w * 0.16f, w * 0.16f), style = stroke
        )
        if (repeatOne) {
            drawCircle(tint, radius = w * 0.10f, center = Offset(w * 0.5f, h * 0.5f))
        }
    }
}

@Composable
fun IconShareOutline(tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(tint, Offset(w * 0.30f, h * 0.48f), Offset(w * 0.68f, h * 0.25f), strokeWidth = w * 0.08f)
        drawLine(tint, Offset(w * 0.30f, h * 0.52f), Offset(w * 0.68f, h * 0.75f), strokeWidth = w * 0.08f)
        drawCircle(tint, radius = w * 0.12f, center = Offset(w * 0.24f, h * 0.50f), style = stroke)
        drawCircle(tint, radius = w * 0.12f, center = Offset(w * 0.74f, h * 0.22f), style = stroke)
        drawCircle(tint, radius = w * 0.12f, center = Offset(w * 0.74f, h * 0.78f), style = stroke)
    }
}

@Composable
fun IconEditTune(tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.08f
        drawLine(tint, Offset(w * 0.14f, h * 0.28f), Offset(w * 0.86f, h * 0.28f), sw, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.14f, h * 0.50f), Offset(w * 0.86f, h * 0.50f), sw, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.14f, h * 0.72f), Offset(w * 0.86f, h * 0.72f), sw, StrokeCap.Round)
        drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.34f, h * 0.28f))
        drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.68f, h * 0.50f))
        drawCircle(tint, radius = w * 0.11f, center = Offset(w * 0.42f, h * 0.72f))
    }
}

@Composable
fun IconInfoCircle(tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round)
        drawCircle(tint, radius = w * 0.38f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
        drawCircle(tint, radius = w * 0.055f, center = Offset(w * 0.5f, h * 0.33f))
        drawLine(tint, Offset(w * 0.5f, h * 0.46f), Offset(w * 0.5f, h * 0.70f), w * 0.09f, StrokeCap.Round)
    }
}

@Composable
fun IconTrashOutline(tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(tint, Offset(w * 0.18f, h * 0.26f), Offset(w * 0.82f, h * 0.26f), w * 0.085f, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.38f, h * 0.16f), Offset(w * 0.62f, h * 0.16f), w * 0.085f, StrokeCap.Round)
        drawRoundRect(
            tint, Offset(w * 0.26f, h * 0.26f), Size(w * 0.48f, h * 0.58f),
            CornerRadius(w * 0.08f, w * 0.08f), style = stroke
        )
        drawLine(tint, Offset(w * 0.42f, h * 0.42f), Offset(w * 0.42f, h * 0.70f), w * 0.075f, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.58f, h * 0.42f), Offset(w * 0.58f, h * 0.70f), w * 0.075f, StrokeCap.Round)
    }
}

@Composable
fun IconRotateArrow(tint: Color = Color.White, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            tint, startAngle = -45f, sweepAngle = 280f, useCenter = false,
            topLeft = Offset(w * 0.18f, h * 0.18f), size = Size(w * 0.64f, h * 0.64f),
            style = stroke
        )
        val arrow = Path().apply {
            moveTo(w * 0.84f, h * 0.16f)
            lineTo(w * 0.84f, h * 0.38f)
            lineTo(w * 0.62f, h * 0.38f)
        }
        drawPath(arrow, tint, style = stroke)
    }
}

