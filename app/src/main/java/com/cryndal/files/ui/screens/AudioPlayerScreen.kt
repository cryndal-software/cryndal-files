/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.cryndal.files.R
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.ui.theme.JetBrainsMonoFamily
import com.cryndal.files.ui.theme.SpaceGroteskFamily
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPlayerScreen(
    path: String,
    name: String,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val st by AudioPlaybackManager.state.collectAsStateWithLifecycle()
    val accent = Color(0xFF19D3BE)
    val warmAccent = Color(0xFFFFA53B)

    var isSeeking by remember { mutableStateOf(false) }
    var seekPos by remember { mutableFloatStateOf(0f) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showEqSheet by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }

    LaunchedEffect(path) {
        if (path.isNotBlank()) {
            AudioPlaybackManager.playFile(ctx, path, name)
        }
    }

    val spin = rememberInfiniteTransition(label = "vinyl")
    val angle by spin.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Restart),
        label = "angle"
    )
    val wavePhase by spin.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse),
        label = "wave"
    )

    fun shareCurrent() {
        val cur = st.currentTrack ?: return
        if (cur.pathOrUri.startsWith("content://")) {
            Toast.makeText(ctx, "External stream cannot be shared", Toast.LENGTH_SHORT).show()
            return
        }
        val f = File(cur.pathOrUri)
        if (!f.exists()) return
        val i = Intent(Intent.ACTION_SEND).apply {
            type = FileUtils.mime(f)
            putExtra(Intent.EXTRA_STREAM, FileProviderLite.uriFor(ctx, f))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { ctx.startActivity(Intent.createChooser(i, "Share audio")) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0B2235),
                        Color(0xFF0A141F),
                        Color(0xFF060B11)
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp).testTag("audio_back_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_back),
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "CRYNDAL PLAYER",
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        letterSpacing = 1.6.sp
                    )
                    Text(
                        text = if (st.queue.size > 1) "${st.currentIndex + 1} of ${st.queue.size} tracks" else "Now Playing",
                        fontSize = 11.sp,
                        color = Color(0xFF8FA3B8)
                    )
                }
                IconButton(onClick = { showMoreSheet = true }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more),
                        contentDescription = "Options",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(Modifier.weight(0.5f))

            // Album Art / Vinyl Disc
            Box(
                modifier = Modifier
                    .size(248.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(accent.copy(alpha = 0.25f), Color(0xFF0E1B28), Color(0xFF060C14))
                        )
                    )
                    .border(2.dp, accent.copy(alpha = 0.35f), CircleShape)
                    .padding(14.dp),
                contentAlignment = Alignment.Center
            ) {
                val art = st.albumArt
                if (art != null) {
                    Image(
                        bitmap = art.asImageBitmap(),
                        contentDescription = st.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .graphicsLayer { rotationZ = if (st.isPlaying) angle else 0f }
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF103747), Color(0xFF0B253A), Color(0xFF0E3E3B))
                                )
                            )
                            .graphicsLayer { rotationZ = if (st.isPlaying) angle else 0f },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_music_w),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(86.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0A141F))
                        .border(2.dp, accent.copy(alpha = 0.6f), CircleShape)
                )
            }

            Spacer(Modifier.height(18.dp))

            // Subtle animated waveform bars
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(22.dp)
            ) {
                val multipliers = listOf(0.4f, 0.9f, 0.6f, 1.0f, 0.5f, 0.85f, 0.45f, 0.95f, 0.55f)
                multipliers.forEachIndexed { idx, m ->
                    val animated = if (st.isPlaying) {
                        val shift = ((wavePhase + idx * 0.14f) % 1f)
                        (0.25f + 0.75f * kotlin.math.abs(shift * 2f - 1f) * m)
                    } else 0.22f
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height((20f * animated).dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (st.isPlaying) accent else accent.copy(alpha = 0.35f))
                    )
                }
            }

            Spacer(Modifier.weight(0.4f))

            // Title & artist + format chips
            Text(
                text = st.title.ifBlank { name },
                fontFamily = SpaceGroteskFamily,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = listOf(st.artist, st.album).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "Cryndal Audio" },
                fontSize = 13.sp,
                color = Color(0xFF9EB2C6),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val badges = buildList {
                    if (st.codec.isNotBlank() && st.codec != "Unknown") add(st.codec)
                    if (st.channels.isNotBlank()) add(st.channels)
                    if (st.sampleRate.isNotBlank()) add(st.sampleRate)
                    if (st.bitrate.isNotBlank()) add(st.bitrate)
                    add(if (st.decoderIsSw) "SW" else "HW")
                }
                badges.take(4).forEach { b ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (b == "SW") warmAccent.copy(alpha = 0.16f) else accent.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = b,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (b == "SW") warmAccent else accent
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // Scrubber
            Slider(
                value = if (isSeeking) seekPos else st.positionMs.toFloat(),
                onValueChange = {
                    isSeeking = true
                    seekPos = it
                },
                onValueChangeFinished = {
                    AudioPlaybackManager.seekTo(seekPos.toLong())
                    isSeeking = false
                },
                valueRange = 0f..st.durationMs.coerceAtLeast(1L).toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTimeMs(if (isSeeking) seekPos.toLong() else st.positionMs), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = Color(0xFFB0C2D4))
                Text(formatTimeMs(st.durationMs), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = Color(0xFFB0C2D4))
            }

            Spacer(Modifier.height(10.dp))

            // Main Transport Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { AudioPlaybackManager.toggleShuffle() }, modifier = Modifier.size(48.dp)) {
                    IconShuffle(tint = if (st.shuffleEnabled) accent else Color(0xFF8FA3B8), size = 22.dp)
                }
                IconButton(onClick = { AudioPlaybackManager.previous() }, modifier = Modifier.size(48.dp)) {
                    IconSkipPrev(tint = Color.White, size = 28.dp)
                }
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(accent, Color(0xFF009B8A))))
                        .clickable { AudioPlaybackManager.togglePlayPause() }
                        .testTag("audio_play_pause"),
                    contentAlignment = Alignment.Center
                ) {
                    if (st.isPlaying) IconPause(tint = Color(0xFF041C1A), size = 30.dp)
                    else IconPlay(tint = Color(0xFF041C1A), size = 32.dp)
                }
                IconButton(onClick = { AudioPlaybackManager.next() }, modifier = Modifier.size(48.dp)) {
                    IconSkipNext(tint = Color.White, size = 28.dp)
                }
                IconButton(onClick = { AudioPlaybackManager.cycleRepeatMode() }, modifier = Modifier.size(48.dp)) {
                    val active = st.repeatMode != Player.REPEAT_MODE_OFF
                    IconRepeat(
                        repeatOne = st.repeatMode == Player.REPEAT_MODE_ONE,
                        tint = if (active) accent else Color(0xFF8FA3B8),
                        size = 22.dp
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Bottom quick toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                AudioToolAction("EQ", st.eqEnabled, accent) { showEqSheet = true }
                AudioToolAction("${if (st.playbackSpeed % 1f == 0f) st.playbackSpeed.toInt() else st.playbackSpeed}x", st.playbackSpeed != 1f, accent) { showMoreSheet = true }
                AudioToolAction(if (st.sleepRemainingSec > 0) "${st.sleepRemainingSec / 60}m" else "Sleep", st.sleepRemainingSec > 0, warmAccent) { showMoreSheet = true }
                AudioToolAction("Queue", false, accent) { showQueueSheet = true }
                AudioToolAction("Share", false, accent) { shareCurrent() }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    // Queue Sheet
    if (showQueueSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF101923),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(
                    "Up Next (${st.queue.size})",
                    fontFamily = SpaceGroteskFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                LazyColumn(modifier = Modifier.height(360.dp)) {
                    itemsIndexed(st.queue) { idx, item ->
                        val active = idx == st.currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                                .clickable {
                                    AudioPlaybackManager.selectQueueIndex(idx)
                                    showQueueSheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${idx + 1}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                color = if (active) accent else Color(0xFF8FA3B8),
                                modifier = Modifier.width(26.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, fontSize = 14.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = if (active) accent else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.name, fontSize = 11.sp, color = Color(0xFF8FA3B8), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (active) Text("PLAYING", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    // Equalizer & Bass Boost Sheet
    if (showEqSheet) {
        ModalBottomSheet(
            onDismissRequest = { showEqSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF101923),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Equalizer & Bass Boost",
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = st.eqEnabled,
                        onCheckedChange = { AudioPlaybackManager.setEqEnabled(it) },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF041C1A), checkedTrackColor = accent)
                    )
                }

                if (!st.eqSupported) {
                    Text("Hardware Equalizer is unavailable on this audio output.", fontSize = 13.sp, color = Color(0xFF8FA3B8))
                } else {
                    if (st.eqPresets.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            st.eqPresets.forEachIndexed { idx, presetName ->
                                val sel = st.selectedPreset == idx
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (sel) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                                        .border(1.dp, if (sel) accent else Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                        .clickable { AudioPlaybackManager.applyEqPreset(idx) }
                                        .padding(horizontal = 12.dp, vertical = 7.dp)
                                ) {
                                    Text(presetName, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) accent else Color.White)
                                }
                            }
                        }
                    }

                    st.eqBands.forEach { band ->
                        val freqLabel = if (band.centerFreqHz >= 1000) "${band.centerFreqHz / 1000} kHz" else "${band.centerFreqHz} Hz"
                        val dbLabel = String.format(Locale.US, "%+.1f dB", band.levelMb / 100f)
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(freqLabel, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = Color(0xFF9EB2C6), modifier = Modifier.width(56.dp))
                            Slider(
                                value = band.levelMb.toFloat(),
                                onValueChange = { AudioPlaybackManager.setEqBand(band.index, it.toInt().toShort()) },
                                valueRange = st.eqMinMb.toFloat()..st.eqMaxMb.toFloat(),
                                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Color.White.copy(alpha = 0.2f)),
                                modifier = Modifier.weight(1f)
                            )
                            Text(dbLabel, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = Color.White, modifier = Modifier.width(56.dp), textAlign = TextAlign.End)
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                    Text("Bass Boost: ${st.bassStrength / 10}%", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Slider(
                        value = st.bassStrength.toFloat(),
                        onValueChange = { AudioPlaybackManager.setBassBoost(it.toInt()) },
                        valueRange = 0f..1000f,
                        colors = SliderDefaults.colors(thumbColor = warmAccent, activeTrackColor = warmAccent, inactiveTrackColor = Color.White.copy(alpha = 0.2f))
                    )
                    Text("Surround Virtualizer: ${st.virtualizerStrength / 10}%", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Slider(
                        value = st.virtualizerStrength.toFloat(),
                        onValueChange = { AudioPlaybackManager.setVirtualizer(it.toInt()) },
                        valueRange = 0f..1000f,
                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Color.White.copy(alpha = 0.2f))
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    // Speed & Sleep Sheet
    if (showMoreSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoreSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF101923),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Playback Options", fontFamily = SpaceGroteskFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("PLAYBACK SPEED", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8FA3B8), letterSpacing = 1.sp)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { spd ->
                        val sel = kotlin.math.abs(st.playbackSpeed - spd) < 0.01f
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                                .border(1.dp, if (sel) accent else Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                .clickable { AudioPlaybackManager.setSpeed(spd) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text("${if (spd % 1f == 0f) spd.toInt() else spd}x", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) accent else Color.White)
                        }
                    }
                }
                Text("SLEEP TIMER", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8FA3B8), letterSpacing = 1.sp)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Off", 10 to "10m", 20 to "20m", 30 to "30m", 45 to "45m", 60 to "60m").forEach { (m, lbl) ->
                        val sel = st.sleepMinutes == m
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) warmAccent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                                .border(1.dp, if (sel) warmAccent else Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                .clickable { AudioPlaybackManager.setSleepTimer(m) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) warmAccent else Color.White)
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                Text("Decoder: ${st.decoderName} (${if (st.decoderIsSw) "SW FFmpeg" else "HW"})", fontSize = 12.sp, fontFamily = JetBrainsMonoFamily, color = Color(0xFF9EB2C6))
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun AudioToolAction(label: String, active: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) accent.copy(alpha = 0.2f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (active) accent else Color(0xFFDCE7F2))
    }
}

/** Persistent compact Mini Audio Player bar docked above the bottom nav bar. */
@Composable
fun MiniAudioPlayerBar(
    onOpenFullPlayer: (path: String, name: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val st by AudioPlaybackManager.state.collectAsStateWithLifecycle()
    val track = st.currentTrack ?: return
    if (!st.hasTrack) return
    val accent = Color(0xFF19D3BE)
    val progress = if (st.durationMs > 0L) (st.positionMs.toFloat() / st.durationMs).coerceIn(0f, 1f) else 0f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF122233))
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .clickable { onOpenFullPlayer(track.pathOrUri, track.name) }
            .testTag("mini_audio_player")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                val art = st.albumArt
                if (art != null) {
                    Image(bitmap = art.asImageBitmap(), contentDescription = st.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(painter = painterResource(R.drawable.ic_music_w), contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(st.title.ifBlank { track.name }, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(st.artist.ifBlank { "Cryndal Player" }, fontSize = 11.sp, color = Color(0xFF9EB2C6), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { AudioPlaybackManager.togglePlayPause() }, modifier = Modifier.size(44.dp)) {
                if (st.isPlaying) IconPause(tint = accent, size = 20.dp)
                else IconPlay(tint = accent, size = 22.dp)
            }
            IconButton(onClick = { AudioPlaybackManager.stopAndDismiss() }, modifier = Modifier.size(40.dp)) {
                Icon(painter = painterResource(R.drawable.ic_close_w), contentDescription = "Close player", tint = Color(0xFF9EB2C6), modifier = Modifier.size(16.dp))
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(2.5.dp).background(Color.White.copy(alpha = 0.12f))) {
            Box(modifier = Modifier.fillMaxWidth(progress).height(2.5.dp).background(accent))
        }
    }
}
