/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.cryndal.files.data.FileUtils
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class AudioTrackItem(
    val pathOrUri: String,
    val name: String,
    val title: String = name.substringBeforeLast('.'),
    val artist: String = "Unknown artist",
    val album: String = ""
)

data class EqBandUi(
    val index: Short,
    val centerFreqHz: Int,
    val levelMb: Short
)

data class AudioPlayerState(
    val hasTrack: Boolean = false,
    val queue: List<AudioTrackItem> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val playbackSpeed: Float = 1f,
    val sleepMinutes: Int = 0,
    val sleepRemainingSec: Int = 0,
    val albumArt: Bitmap? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val codec: String = "",
    val channels: String = "",
    val sampleRate: String = "",
    val bitrate: String = "",
    val decoderName: String = "Auto",
    val decoderIsSw: Boolean = false,
    val eqSupported: Boolean = false,
    val eqEnabled: Boolean = false,
    val eqMinMb: Short = -1500,
    val eqMaxMb: Short = 1500,
    val eqBands: List<EqBandUi> = emptyList(),
    val eqPresets: List<String> = emptyList(),
    val selectedPreset: Int = -1,
    val bassStrength: Int = 0,
    val virtualizerStrength: Int = 0
) {
    val currentTrack: AudioTrackItem? get() = queue.getOrNull(currentIndex)
}

/**
 * Process-wide Media3 + NextLib FFmpeg audio playback manager powering both
 * the full AudioPlayerScreen and the persistent Mini Audio Player bar.
 */
@OptIn(UnstableApi::class)
object AudioPlaybackManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(AudioPlayerState())
    val state: StateFlow<AudioPlayerState> = _state.asStateFlow()

    private var player: ExoPlayer? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var pollJob: Job? = null
    private var sleepJob: Job? = null
    private var appContext: Context? = null

    private fun ensurePlayer(ctx: Context): ExoPlayer {
        val existing = player
        if (existing != null) return existing
        val app = ctx.applicationContext
        appContext = app
        val renderersFactory = NextRenderersFactory(app)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        val exo = ExoPlayer.Builder(app)
            .setRenderersFactory(renderersFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.value = _state.value.copy(isPlaying = isPlaying)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    _state.value = _state.value.copy(durationMs = exo.duration.coerceAtLeast(0L))
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val idx = exo.currentMediaItemIndex.coerceAtLeast(0)
                val cur = _state.value.queue.getOrNull(idx)
                if (cur != null) {
                    _state.value = _state.value.copy(
                        currentIndex = idx,
                        title = cur.title,
                        artist = cur.artist,
                        album = cur.album,
                        positionMs = 0L,
                        durationMs = exo.duration.coerceAtLeast(0L)
                    )
                    loadMetadata(app, cur)
                }
            }
        })

        exo.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                _state.value = _state.value.copy(
                    decoderName = decoderName,
                    decoderIsSw = isSoftwareDecoderName(decoderName)
                )
            }

            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?
            ) {
                _state.value = _state.value.copy(
                    codec = friendlyMimeShort(format.sampleMimeType),
                    channels = friendlyAudioChannelLabel(format.channelCount),
                    sampleRate = if (format.sampleRate > 0) "${format.sampleRate / 1000} kHz" else "",
                    bitrate = if (format.bitrate > 0) "${format.bitrate / 1000} kbps" else ""
                )
            }
        })

        attachAudioEffects(exo.audioSessionId)
        startPolling(exo)
        player = exo
        return exo
    }

    private fun attachAudioEffects(sessionId: Int) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
        runCatching {
            val eq = Equalizer(0, sessionId)
            val range = eq.bandLevelRange
            val bands = (0 until eq.numberOfBands).map { i ->
                val s = i.toShort()
                EqBandUi(s, eq.getCenterFreq(s) / 1000, eq.getBandLevel(s))
            }
            val presets = (0 until eq.numberOfPresets).map { eq.getPresetName(it.toShort()) }
            equalizer = eq
            bassBoost = runCatching { BassBoost(0, sessionId) }.getOrNull()
            virtualizer = runCatching { Virtualizer(0, sessionId) }.getOrNull()
            _state.value = _state.value.copy(
                eqSupported = true,
                eqMinMb = range[0],
                eqMaxMb = range[1],
                eqBands = bands,
                eqPresets = presets
            )
        }
    }

    private fun startPolling(exo: ExoPlayer) {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (true) {
                if (_state.value.hasTrack) {
                    _state.value = _state.value.copy(
                        positionMs = exo.currentPosition.coerceAtLeast(0L),
                        durationMs = exo.duration.coerceAtLeast(_state.value.durationMs),
                        isPlaying = exo.isPlaying
                    )
                }
                delay(350L)
            }
        }
    }

    fun playFile(ctx: Context, pathOrUri: String, displayName: String) {
        val exo = ensurePlayer(ctx)
        // If already playing this exact item, just keep playing cleanly
        if (_state.value.currentTrack?.pathOrUri == pathOrUri && _state.value.hasTrack) {
            if (!exo.isPlaying) exo.play()
            return
        }

        val queue = buildSiblingQueue(pathOrUri, displayName)
        val startIndex = queue.indexOfFirst { it.pathOrUri == pathOrUri }.coerceAtLeast(0)
        val items = queue.map { MediaItem.Builder().setUri(mediaUriFromPathOrUri(it.pathOrUri)).setMediaId(it.pathOrUri).build() }

        exo.setMediaItems(items, startIndex, 0L)
        exo.prepare()
        exo.playWhenReady = true

        val cur = queue[startIndex]
        _state.value = _state.value.copy(
            hasTrack = true,
            queue = queue,
            currentIndex = startIndex,
            title = cur.title,
            artist = cur.artist,
            album = cur.album,
            albumArt = null,
            positionMs = 0L,
            isPlaying = true
        )
        loadMetadata(ctx.applicationContext, cur)
    }

    private fun buildSiblingQueue(pathOrUri: String, name: String): List<AudioTrackItem> {
        if (!pathOrUri.startsWith("content://")) {
            val f = File(pathOrUri)
            val siblings = f.parentFile?.listFiles()
                ?.filter { it.isFile && FileUtils.isAudio(it) }
                ?.sortedBy { it.name.lowercase(Locale.US) }
                ?.map { AudioTrackItem(it.absolutePath, it.name) }
            if (!siblings.isNullOrEmpty()) return siblings
        }
        return listOf(AudioTrackItem(pathOrUri, name))
    }

    private fun loadMetadata(ctx: Context, track: AudioTrackItem) {
        scope.launch {
            val meta = withContext(Dispatchers.IO) {
                try {
                    val mmr = MediaMetadataRetriever()
                    if (track.pathOrUri.startsWith("content://")) {
                        mmr.setDataSource(ctx, Uri.parse(track.pathOrUri))
                    } else {
                        mmr.setDataSource(track.pathOrUri)
                    }
                    val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                        ?.takeIf { it.isNotBlank() } ?: track.title
                    val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.takeIf { it.isNotBlank() } ?: "Unknown artist"
                    val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                        ?.takeIf { it.isNotBlank() }.orEmpty()
                    val artBytes = mmr.embeddedPicture
                    val art = artBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    mmr.release()
                    Triple(Triple(title, artist, album), art, Unit)
                } catch (_: Throwable) {
                    null
                }
            }
            if (meta != null && _state.value.currentTrack?.pathOrUri == track.pathOrUri) {
                val (info, art, _) = meta
                _state.value = _state.value.copy(
                    title = info.first,
                    artist = info.second,
                    album = info.third,
                    albumArt = art
                )
            }
        }
    }

    fun togglePlayPause() {
        val exo = player ?: return
        if (exo.isPlaying) exo.pause() else exo.play()
    }

    fun seekTo(ms: Long) {
        val exo = player ?: return
        val clamped = ms.coerceIn(0L, exo.duration.coerceAtLeast(0L))
        exo.seekTo(clamped)
        _state.value = _state.value.copy(positionMs = clamped)
    }

    fun seekBy(deltaMs: Long) {
        val exo = player ?: return
        seekTo(exo.currentPosition + deltaMs)
    }

    fun next() {
        val exo = player ?: return
        if (exo.hasNextMediaItem()) exo.seekToNextMediaItem()
    }

    fun previous() {
        val exo = player ?: return
        if (exo.currentPosition > 3_000L) {
            exo.seekTo(0L)
        } else if (exo.hasPreviousMediaItem()) {
            exo.seekToPreviousMediaItem()
        }
    }

    fun selectQueueIndex(index: Int) {
        val exo = player ?: return
        if (index in _state.value.queue.indices) {
            exo.seekTo(index, 0L)
            exo.play()
        }
    }

    fun toggleShuffle() {
        val exo = player ?: return
        val next = !exo.shuffleModeEnabled
        exo.shuffleModeEnabled = next
        _state.value = _state.value.copy(shuffleEnabled = next)
    }

    fun cycleRepeatMode() {
        val exo = player ?: return
        val next = when (exo.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        exo.repeatMode = next
        _state.value = _state.value.copy(repeatMode = next)
    }

    fun setSpeed(speed: Float) {
        val exo = player ?: return
        exo.setPlaybackSpeed(speed)
        _state.value = _state.value.copy(playbackSpeed = speed)
    }

    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _state.value = _state.value.copy(sleepMinutes = 0, sleepRemainingSec = 0)
            return
        }
        _state.value = _state.value.copy(sleepMinutes = minutes, sleepRemainingSec = minutes * 60)
        sleepJob = scope.launch {
            var left = minutes * 60
            while (left > 0) {
                delay(1000L)
                left--
                _state.value = _state.value.copy(sleepRemainingSec = left)
            }
            player?.pause()
            _state.value = _state.value.copy(sleepMinutes = 0, sleepRemainingSec = 0)
        }
    }

    fun setEqEnabled(enabled: Boolean) {
        runCatching {
            equalizer?.enabled = enabled
            bassBoost?.enabled = enabled && _state.value.bassStrength > 0
            virtualizer?.enabled = enabled && _state.value.virtualizerStrength > 0
            _state.value = _state.value.copy(eqEnabled = enabled)
        }
    }

    fun setEqBand(bandIndex: Short, levelMb: Short) {
        runCatching {
            val eq = equalizer ?: return
            eq.setBandLevel(bandIndex, levelMb)
            if (!eq.enabled) eq.enabled = true
            val updated = _state.value.eqBands.map {
                if (it.index == bandIndex) it.copy(levelMb = levelMb) else it
            }
            _state.value = _state.value.copy(eqBands = updated, eqEnabled = true, selectedPreset = -1)
        }
    }

    fun applyEqPreset(presetIndex: Int) {
        runCatching {
            val eq = equalizer ?: return
            eq.usePreset(presetIndex.toShort())
            eq.enabled = true
            val bands = _state.value.eqBands.map {
                it.copy(levelMb = eq.getBandLevel(it.index))
            }
            _state.value = _state.value.copy(eqBands = bands, eqEnabled = true, selectedPreset = presetIndex)
        }
    }

    fun setBassBoost(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        runCatching {
            bassBoost?.setStrength(clamped.toShort())
            bassBoost?.enabled = clamped > 0
            _state.value = _state.value.copy(bassStrength = clamped, eqEnabled = _state.value.eqEnabled || clamped > 0)
        }
    }

    fun setVirtualizer(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        runCatching {
            virtualizer?.setStrength(clamped.toShort())
            virtualizer?.enabled = clamped > 0
            _state.value = _state.value.copy(virtualizerStrength = clamped)
        }
    }

    fun stopAndDismiss() {
        sleepJob?.cancel()
        player?.stop()
        player?.clearMediaItems()
        _state.value = _state.value.copy(
            hasTrack = false,
            isPlaying = false,
            positionMs = 0L,
            durationMs = 0L,
            albumArt = null
        )
    }
}
