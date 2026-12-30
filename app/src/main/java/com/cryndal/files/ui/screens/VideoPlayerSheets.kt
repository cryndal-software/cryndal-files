/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Tracks
import com.cryndal.files.ui.theme.JetBrainsMonoFamily
import com.cryndal.files.ui.theme.SpaceGroteskFamily

enum class DecoderMode(val label: String, val badge: String, val desc: String) {
    AUTO("Auto (HW → SW)", "AUTO", "Hardware first with automatic FFmpeg software fallback"),
    HW("Hardware (HW)", "HW", "Device MediaCodec hardware acceleration only"),
    SW("Software (FFmpeg)", "SW", "FFmpeg software decoder for 10-bit video & all audio")
}

data class MediaInfoSummary(
    val title: String,
    val container: String,
    val fileSize: String,
    val videoCodec: String,
    val resolution: String,
    val bitDepthHint: String,
    val frameRate: String,
    val videoBitrate: String,
    val videoDecoder: String,
    val videoIsSw: Boolean,
    val audioCodec: String,
    val audioChannels: String,
    val sampleRate: String,
    val audioBitrate: String,
    val audioDecoder: String,
    val audioIsSw: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoAudioSubtitleSheet(
    tracks: Tracks,
    trackType: Int,
    volumePercent: Int,
    audioBoostPercent: Int,
    subtitleSizeSp: Float,
    onSelectTrack: (Tracks.Group, Int) -> Unit,
    onDisableTrack: () -> Unit,
    onVolumeChange: (Int) -> Unit,
    onAudioBoostChange: (Int) -> Unit,
    onSubtitleSizeChange: (Float) -> Unit,
    onPickExternalSubtitle: () -> Unit,
    onDismiss: () -> Unit
) {
    val isAudio = trackType == C.TRACK_TYPE_AUDIO
    val accent = Color(0xFF19D3BE)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF111A24),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (isAudio) "Audio Tracks & Volume" else "Subtitles",
                fontFamily = SpaceGroteskFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            val matchingGroups = tracks.groups.filter { it.type == trackType }
            val anySelected = matchingGroups.any { g -> (0 until g.length).any { g.isTrackSelected(it) } }

            TrackOptionRow(
                title = "Off / Disable",
                subtitle = if (isAudio) "Mute audio track" else "Hide subtitles",
                selected = !anySelected,
                accent = accent,
                onClick = { onDisableTrack(); onDismiss() }
            )

            if (matchingGroups.isEmpty()) {
                Text(
                    text = if (isAudio) "No alternate audio tracks found." else "No embedded subtitles found.",
                    fontSize = 13.sp,
                    color = Color(0xFF8FA3B8),
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else {
                matchingGroups.forEach { group ->
                    for (i in 0 until group.length) {
                        val fmt = group.getTrackFormat(i)
                        val lang = fmt.language?.uppercase()?.takeIf { it != "UND" } ?: "Track ${i + 1}"
                        val label = fmt.label?.takeIf { it.isNotBlank() } ?: lang
                        val sub = if (isAudio) {
                            buildList {
                                add(friendlyMimeShort(fmt.sampleMimeType))
                                val ch = friendlyAudioChannelLabel(fmt.channelCount)
                                if (ch.isNotEmpty()) add(ch)
                                if (fmt.sampleRate > 0) add("${fmt.sampleRate / 1000} kHz")
                                if (fmt.bitrate > 0) add("${fmt.bitrate / 1000} kbps")
                            }.joinToString(" • ")
                        } else {
                            buildList {
                                add(friendlyMimeShort(fmt.sampleMimeType))
                                if (!fmt.language.isNullOrBlank()) add(fmt.language!!.uppercase())
                            }.joinToString(" • ")
                        }
                        TrackOptionRow(
                            title = label,
                            subtitle = sub,
                            selected = group.isTrackSelected(i),
                            accent = accent,
                            onClick = { onSelectTrack(group, i); onDismiss() }
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            if (isAudio) {
                Text(
                    text = "Media Volume: $volumePercent%",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Slider(
                    value = volumePercent.toFloat(),
                    onValueChange = { onVolumeChange(it.toInt()) },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                    )
                )
                Text(
                    text = "Software Audio Boost: $audioBoostPercent%",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Slider(
                    value = audioBoostPercent.toFloat(),
                    onValueChange = { onAudioBoostChange(it.toInt()) },
                    valueRange = 100f..200f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color(0xFFFFA53B),
                        activeTrackColor = Color(0xFFFFA53B),
                        inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                    )
                )
                Text(
                    text = "Boost quiet 5.1 / AC3 / DTS dialogue up to 200% using LoudnessEnhancer.",
                    fontSize = 11.sp,
                    color = Color(0xFF8FA3B8)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.18f))
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .clickable { onDismiss(); onPickExternalSubtitle() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Load External Subtitle (.srt / .ass / .ssa / .vtt)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Subtitle Text Size: ${subtitleSizeSp.toInt()}sp",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Slider(
                    value = subtitleSizeSp,
                    onValueChange = onSubtitleSizeChange,
                    valueRange = 12f..32f,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                    )
                )
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoSettingsSheet(
    decoderMode: DecoderMode,
    playbackSpeed: Float,
    repeatMode: Int,
    sleepTimerMinutes: Int,
    abStartMs: Long?,
    abEndMs: Long?,
    currentPositionMs: Long,
    bgAudioEnabled: Boolean,
    onSelectDecoder: (DecoderMode) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectRepeat: (Int) -> Unit,
    onSelectSleepTimer: (Int) -> Unit,
    onSetAbPoint: () -> Unit,
    onClearAbLoop: () -> Unit,
    onToggleBgAudio: (Boolean) -> Unit,
    onCaptureScreenshot: () -> Unit,
    onShowMediaInfo: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = Color(0xFF19D3BE)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF111A24),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Cryndal Player Controls",
                fontFamily = SpaceGroteskFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            // Decoder mode (HW / Auto HW->SW / SW FFmpeg)
            Text("DECODER (10-BIT & 5.1 AUDIO)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8FA3B8), letterSpacing = 1.sp)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DecoderMode.entries.forEach { mode ->
                    DarkChip(
                        label = mode.badge,
                        selected = decoderMode == mode,
                        accent = accent,
                        onClick = { onSelectDecoder(mode) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Text(decoderMode.desc, fontSize = 11.sp, color = Color(0xFF8FA3B8))

            // Speed
            Text("PLAYBACK SPEED", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8FA3B8), letterSpacing = 1.sp)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f).forEach { spd ->
                    DarkChip(
                        label = "${if (spd % 1f == 0f) spd.toInt().toString() else spd}x",
                        selected = kotlin.math.abs(playbackSpeed - spd) < 0.01f,
                        accent = accent,
                        onClick = { onSelectSpeed(spd) }
                    )
                }
            }

            // Repeat & A-B Loop
            Text("REPEAT & A-B LOOP", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8FA3B8), letterSpacing = 1.sp)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DarkChip("Off", repeatMode == 0, accent, { onSelectRepeat(0) }, Modifier.weight(1f))
                DarkChip("One", repeatMode == 1, accent, { onSelectRepeat(1) }, Modifier.weight(1f))
                DarkChip("All", repeatMode == 2, accent, { onSelectRepeat(2) }, Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val abLabel = when {
                    abStartMs == null -> "Set Point A (${formatTimeMs(currentPositionMs)})"
                    abEndMs == null -> "A: ${formatTimeMs(abStartMs)} → Set B"
                    else -> "Loop: ${formatTimeMs(abStartMs)} – ${formatTimeMs(abEndMs)}"
                }
                DarkChip(abLabel, abStartMs != null, accent, onSetAbPoint, Modifier.weight(1f))
                if (abStartMs != null) {
                    DarkChip("Clear", false, Color(0xFFFF5C72), onClearAbLoop)
                }
            }

            // Sleep timer
            Text("SLEEP TIMER", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8FA3B8), letterSpacing = 1.sp)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0 to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m", 90 to "90m").forEach { (mins, lbl) ->
                    DarkChip(lbl, sleepTimerMinutes == mins, accent, { onSelectSleepTimer(mins) })
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Background Audio Play", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Text("Keep playing sound when switching apps", fontSize = 11.sp, color = Color(0xFF8FA3B8))
                }
                Switch(
                    checked = bgAudioEnabled,
                    onCheckedChange = onToggleBgAudio,
                    colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF041C1A), checkedTrackColor = accent)
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                        .clickable { onDismiss(); onCaptureScreenshot() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Save Frame", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.18f))
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .clickable { onDismiss(); onShowMediaInfo() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Media Info", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = accent)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoMediaInfoSheet(info: MediaInfoSummary, onDismiss: () -> Unit) {
    val accent = Color(0xFF19D3BE)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF111A24),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Media & Decoder Info",
                fontFamily = SpaceGroteskFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            InfoKV("File", info.title)
            InfoKV("Container / Size", "${info.container}  •  ${info.fileSize}")
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
            InfoKV("Video Codec", listOf(info.videoCodec, info.bitDepthHint).filter { it.isNotBlank() }.joinToString(" • "))
            InfoKV("Resolution / FPS", "${info.resolution}  •  ${info.frameRate}")
            InfoKV("Video Bitrate", info.videoBitrate)
            InfoKV("Video Decoder", "${info.videoDecoder} (${if (info.videoIsSw) "SW" else "HW"})", if (info.videoIsSw) Color(0xFFFFA53B) else accent)
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
            InfoKV("Audio Codec", "${info.audioCodec}  •  ${info.audioChannels}")
            InfoKV("Sample / Bitrate", "${info.sampleRate}  •  ${info.audioBitrate}")
            InfoKV("Audio Decoder", "${info.audioDecoder} (${if (info.audioIsSw) "SW" else "HW"})", if (info.audioIsSw) Color(0xFFFFA53B) else accent)
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun InfoKV(label: String, value: String, valueColor: Color = Color.White) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.sp, color = Color(0xFF8FA3B8))
        Spacer(Modifier.width(12.dp))
        Text(
            value.ifBlank { "—" },
            fontSize = 12.sp,
            fontFamily = JetBrainsMonoFamily,
            color = valueColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TrackOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (selected) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(subtitle, fontSize = 11.sp, color = Color(0xFF9EB2C6), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (selected) {
            Text("ACTIVE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}

@Composable
private fun DarkChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
            .border(1.dp, if (selected) accent else Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) accent else Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
