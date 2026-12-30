/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.Rational
import android.util.TypedValue
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.cryndal.files.R
import com.cryndal.files.data.FileUtils
import com.cryndal.files.ui.theme.JetBrainsMonoFamily
import com.cryndal.files.ui.theme.SpaceGroteskFamily
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class AspectPreset(val label: String, val resizeMode: Int) {
    FIT("FIT", AspectRatioFrameLayout.RESIZE_MODE_FIT),
    FILL("FILL", AspectRatioFrameLayout.RESIZE_MODE_FILL),
    ZOOM("CROP", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
    RATIO_16_9("16:9", AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH),
    RATIO_4_3("4:3", AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT)
}

private data class PlaylistItem(val pathOrUri: String, val name: String)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    path: String,
    name: String,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val activity = remember(ctx) { ctx.findActivity() }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val audioManager = remember(ctx) { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val accent = Color(0xFF19D3BE)

    // Discover sibling videos for Next / Prev playlist
    val playlist = remember(path) {
        val f = if (!path.startsWith("content://")) File(path) else null
        val siblings = f?.parentFile?.listFiles()
            ?.filter { it.isFile && FileUtils.isVideo(it) }
            ?.sortedBy { it.name.lowercase(Locale.US) }
            ?.map { PlaylistItem(it.absolutePath, it.name) }
        if (!siblings.isNullOrEmpty()) siblings else listOf(PlaylistItem(path, name))
    }
    var currentIndex by remember(path) {
        mutableIntStateOf(playlist.indexOfFirst { it.pathOrUri == path }.coerceAtLeast(0))
    }
    val activeItem = playlist.getOrElse(currentIndex) { PlaylistItem(path, name) }

    var decoderMode by remember { mutableStateOf(DecoderMode.AUTO) }
    var aspectPreset by remember { mutableStateOf(AspectPreset.FIT) }
    var playbackSpeed by remember { mutableFloatStateOf(1f) }
    var repeatMode by remember { mutableIntStateOf(0) } // 0=Off, 1=One, 2=All
    var sleepTimerMinutes by remember { mutableIntStateOf(0) }
    var sleepRemainingSec by remember { mutableIntStateOf(0) }
    var bgAudioEnabled by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var orientationMode by remember { mutableIntStateOf(0) } // 0=Sensor, 1=Landscape, 2=Portrait

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekSliderMs by remember { mutableLongStateOf(0L) }

    var abStartMs by remember { mutableStateOf<Long?>(null) }
    var abEndMs by remember { mutableStateOf<Long?>(null) }
    var externalSubtitleUri by remember(currentIndex) { mutableStateOf<Uri?>(null) }
    var subtitleSizeSp by remember { mutableFloatStateOf(18f) }

    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var activeVideoFormat by remember { mutableStateOf<Format?>(null) }
    var activeAudioFormat by remember { mutableStateOf<Format?>(null) }
    var activeVideoDecoder by remember { mutableStateOf("Auto") }
    var activeAudioDecoder by remember { mutableStateOf("Auto") }
    var playerError by remember { mutableStateOf<String?>(null) }
    var decoderFallbackAttempted by remember(currentIndex, decoderMode) { mutableStateOf(false) }

    // Gesture HUD state
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var brightness by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it > 0f } ?: 0.55f
        )
    }
    val maxMusicVol = remember(audioManager) {
        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }
    var systemVolumePercent by remember {
        mutableIntStateOf(
            ((audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxMusicVol) * 100f)
                .roundToInt().coerceIn(0, 100)
        )
    }
    var audioBoostPercent by remember { mutableIntStateOf(100) }
    var showInlineVolumeBar by remember { mutableStateOf(false) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var gestureHudType by remember { mutableStateOf("") } // "bright", "vol", "seek"
    var gestureHudProgress by remember { mutableFloatStateOf(0f) }
    var gestureHudNonce by remember { mutableIntStateOf(0) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var zoomOffsetX by remember { mutableFloatStateOf(0f) }
    var zoomOffsetY by remember { mutableFloatStateOf(0f) }

    // Sheets
    var showAudioSheet by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showInfoSheet by remember { mutableStateOf(false) }

    // External subtitle picker
    val subtitlePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            externalSubtitleUri = uri
            Toast.makeText(ctx, "Subtitle attached", Toast.LENGTH_SHORT).show()
        }
    }

    // Build ExoPlayer with NextLib FFmpeg software decoding extension
    val exoPlayer = remember(decoderMode) {
        val extMode = when (decoderMode) {
            DecoderMode.AUTO -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            DecoderMode.HW -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
            DecoderMode.SW -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        }
        val renderersFactory = NextRenderersFactory(ctx)
            .setExtensionRendererMode(extMode)
            .setEnableDecoderFallback(true)

        ExoPlayer.Builder(ctx)
            .setRenderersFactory(renderersFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    // Software loudness enhancer (for 100% -> 200% boost!)
    val loudnessEnhancer = remember(exoPlayer) {
        runCatching {
            val sid = exoPlayer.audioSessionId
            if (sid != C.AUDIO_SESSION_ID_UNSET && sid != 0) {
                LoudnessEnhancer(sid).apply { enabled = false }
            } else null
        }.getOrNull()
    }

    fun applyBoost(percent: Int) {
        val clamped = percent.coerceIn(100, 200)
        audioBoostPercent = clamped
        runCatching {
            loudnessEnhancer?.let { le ->
                if (clamped <= 100) {
                    le.enabled = false
                } else {
                    val gainMb = ((clamped - 100) * 14) // up to +1400 mB (+14 dB)
                    le.setTargetGain(gainMb)
                    le.enabled = true
                }
            }
        }
    }

    fun applyTotalVolumePercent(totalPercent: Int) {
        val clamped = totalPercent.coerceIn(0, 200)
        if (clamped <= 100) {
            val step = ((clamped / 100f) * maxMusicVol).roundToInt().coerceIn(0, maxMusicVol)
            runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) }
            systemVolumePercent = clamped
            applyBoost(100)
        } else {
            runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxMusicVol, 0) }
            systemVolumePercent = 100
            applyBoost(clamped)
        }
    }

    // Keep screen on & hide system bars in immersive mode
    DisposableEffect(Unit) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
        insetsController?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController?.hide(WindowInsetsCompat.Type.systemBars())

        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.attributes = activity?.window?.attributes?.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }

    // Dispose player + save resume position
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    playerError = null
                } else if (state == Player.STATE_ENDED) {
                    if (repeatMode == 0 && currentIndex < playlist.lastIndex) {
                        currentIndex++
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!decoderFallbackAttempted && decoderMode != DecoderMode.SW) {
                    decoderFallbackAttempted = true
                    decoderMode = DecoderMode.SW
                    Toast.makeText(ctx, "HW unsupported — switched to FFmpeg SW decoder", Toast.LENGTH_SHORT).show()
                } else {
                    playerError = error.localizedMessage ?: "Playback failed"
                }
            }
        }
        val analytics = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                activeVideoDecoder = decoderName
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                activeAudioDecoder = decoderName
            }

            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?
            ) {
                activeVideoFormat = format
            }

            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?
            ) {
                activeAudioFormat = format
            }
        }
        exoPlayer.addListener(listener)
        exoPlayer.addAnalyticsListener(analytics)
        onDispose {
            MediaPrefs.savePosition(ctx, activeItem.pathOrUri, exoPlayer.currentPosition, exoPlayer.duration)
            runCatching { loudnessEnhancer?.release() }
            exoPlayer.removeListener(listener)
            exoPlayer.removeAnalyticsListener(analytics)
            exoPlayer.release()
        }
    }

    // Load media item when track, subtitle, or decoderMode changes
    LaunchedEffect(activeItem.pathOrUri, exoPlayer, externalSubtitleUri) {
        playerError = null
        val prevPos = if (positionMs > 0L && exoPlayer.currentMediaItem != null) {
            positionMs
        } else {
            MediaPrefs.getPosition(ctx, activeItem.pathOrUri)
        }
        val mediaUri = mediaUriFromPathOrUri(activeItem.pathOrUri)
        val itemBuilder = MediaItem.Builder().setUri(mediaUri).setMediaId(activeItem.pathOrUri)
        externalSubtitleUri?.let { subUri ->
            val subName = subUri.lastPathSegment?.lowercase(Locale.US).orEmpty()
            val subMime = when {
                subName.endsWith(".ass") || subName.endsWith(".ssa") -> MimeTypes.TEXT_SSA
                subName.endsWith(".vtt") -> MimeTypes.TEXT_VTT
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            val subConfig = MediaItem.SubtitleConfiguration.Builder(subUri)
                .setMimeType(subMime)
                .setLanguage("en")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            itemBuilder.setSubtitleConfigurations(listOf(subConfig))
        }
        exoPlayer.setMediaItem(itemBuilder.build())
        exoPlayer.repeatMode = when (repeatMode) {
            1 -> Player.REPEAT_MODE_ONE
            2 -> Player.REPEAT_MODE_ALL
            else -> Player.REPEAT_MODE_OFF
        }
        exoPlayer.setPlaybackSpeed(playbackSpeed)
        exoPlayer.prepare()
        if (prevPos > 5_000L) {
            exoPlayer.seekTo(prevPos)
        }
        exoPlayer.playWhenReady = true
    }

    // Lifecycle pause/resume respecting Background Audio mode
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, bgAudioEnabled, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !bgAudioEnabled) {
                MediaPrefs.savePosition(ctx, activeItem.pathOrUri, exoPlayer.currentPosition, exoPlayer.duration)
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Progress poller + A-B loop check
    LaunchedEffect(exoPlayer, abStartMs, abEndMs) {
        while (true) {
            if (!isSeeking) {
                val p = exoPlayer.currentPosition.coerceAtLeast(0L)
                positionMs = p
                durationMs = exoPlayer.duration.coerceAtLeast(0L)
                val a = abStartMs
                val b = abEndMs
                if (a != null && b != null && b > a && p >= b) {
                    exoPlayer.seekTo(a)
                }
            }
            delay(250L)
        }
    }

    // Sleep timer countdown
    LaunchedEffect(sleepTimerMinutes) {
        sleepRemainingSec = sleepTimerMinutes * 60
        while (sleepRemainingSec > 0) {
            delay(1000L)
            sleepRemainingSec--
            if (sleepRemainingSec == 0 && sleepTimerMinutes > 0) {
                exoPlayer.pause()
                sleepTimerMinutes = 0
                Toast.makeText(ctx, "Sleep timer finished", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Auto-hide controls after 4s
    LaunchedEffect(controlsVisible, lastInteraction, isPlaying, locked) {
        if (controlsVisible && isPlaying && !locked) {
            delay(4000L)
            if (System.currentTimeMillis() - lastInteraction >= 3800L) {
                controlsVisible = false
            }
        }
    }

    // Auto-hide gesture HUD cleanly even on continuous updates
    LaunchedEffect(gestureHudNonce) {
        if (gestureHudNonce > 0) {
            delay(1050L)
            gestureHudText = null
        }
    }

    fun captureScreenshot() {
        val targetPath = activeItem.pathOrUri
        val capturePos = exoPlayer.currentPosition
        scope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                try {
                    val mmr = MediaMetadataRetriever()
                    if (targetPath.startsWith("content://")) {
                        mmr.setDataSource(ctx, Uri.parse(targetPath))
                    } else {
                        mmr.setDataSource(targetPath)
                    }
                    val bmp = mmr.getFrameAtTime(capturePos * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                    mmr.release()
                    if (bmp == null) return@withContext null
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "CryndalPlayer"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    val out = File(dir, "Cryndal_${System.currentTimeMillis()}.png")
                    FileOutputStream(out).use { fos ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
                    }
                    bmp.recycle()
                    out.absolutePath
                } catch (_: Throwable) {
                    null
                }
            }
            if (savedPath != null) {
                Toast.makeText(ctx, "Frame saved to Pictures/CryndalPlayer", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(ctx, "Could not capture frame", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun enterPip() {
        if (Build.VERSION.SDK_INT >= 26 && activity != null) {
            runCatching {
                val w = activeVideoFormat?.width?.takeIf { it > 0 } ?: 16
                val h = activeVideoFormat?.height?.takeIf { it > 0 } ?: 9
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(w.coerceIn(1, 3200), h.coerceIn(1, 3200)))
                    .build()
                activity.enterPictureInPictureMode(params)
            }.onFailure {
                Toast.makeText(ctx, "PiP not supported on this device", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(ctx, "PiP requires Android 8.0+", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler {
        if (locked) {
            Toast.makeText(ctx, "Tap unlock icon first", Toast.LENGTH_SHORT).show()
        } else {
            onBack()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerSize = it }
    ) {
        // Video Surface
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    keepScreenOn = true
                }
            },
            update = { pv ->
                pv.player = exoPlayer
                pv.resizeMode = aspectPreset.resizeMode
                pv.subtitleView?.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleSizeSp)
                pv.subtitleView?.setStyle(
                    CaptionStyleCompat(
                        android.graphics.Color.WHITE,
                        android.graphics.Color.argb(120, 0, 0, 0),
                        android.graphics.Color.TRANSPARENT,
                        CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                        android.graphics.Color.BLACK,
                        null
                    )
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = zoomOffsetX
                    translationY = zoomOffsetY
                }
        )

        // Unified Gesture layer (Tap, Double-Tap Seek, Brightness/Volume Vertical Sliders, Horizontal Seek, Pinch Zoom)
        var lastTapTimeMs by remember { mutableLongStateOf(0L) }
        var lastTapPosX by remember { mutableFloatStateOf(0f) }
        var cumulativeSeekDir by remember { mutableIntStateOf(0) }
        var cumulativeSeekMs by remember { mutableLongStateOf(0L) }
        var pendingSingleTap by remember { mutableStateOf<Job?>(null) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(locked, durationMs, maxMusicVol) {
                    val touchSlop = viewConfiguration.touchSlop
                    val doubleTapWindow = viewConfiguration.doubleTapTimeoutMillis.coerceAtLeast(300L)

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startX = down.position.x
                        var maxPointers = 1
                        var dragMode = 0 // 0=none, 1=seek, 2=brightness, 3=volume, 4=pinch/pan
                        var totalDx = 0f
                        var totalDy = 0f
                        var seekStartMs = exoPlayer.currentPosition
                        var seekDeltaMs = 0L
                        var brightAcc = brightness
                        val curVolStep = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        var volAcc = if (audioBoostPercent > 100) {
                            1f + (audioBoostPercent - 100) / 100f
                        } else {
                            (curVolStep.toFloat() / maxMusicVol).coerceIn(0f, 1f)
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val active = event.changes.filter { it.pressed }
                            if (active.isEmpty()) break

                            if (active.size >= 2) {
                                maxPointers = maxOf(maxPointers, active.size)
                                dragMode = 4
                                if (!locked) {
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val next = (zoomScale * zoom).coerceIn(1f, 4f)
                                    zoomScale = next
                                    if (next <= 1.02f) {
                                        zoomOffsetX = 0f
                                        zoomOffsetY = 0f
                                    } else {
                                        zoomOffsetX += pan.x
                                        zoomOffsetY += pan.y
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                            } else if (maxPointers == 1) {
                                val ch = active[0]
                                val diff = ch.position - ch.previousPosition
                                totalDx += diff.x
                                totalDy += diff.y

                                if (!locked && dragMode == 0) {
                                    if (zoomScale > 1.05f && hypot(totalDx, totalDy) > touchSlop) {
                                        dragMode = 4
                                    } else if (abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 1.15f) {
                                        dragMode = 1
                                        seekStartMs = exoPlayer.currentPosition
                                        seekDeltaMs = 0L
                                    } else if (abs(totalDy) > touchSlop && abs(totalDy) >= abs(totalDx)) {
                                        val w = containerSize.width.coerceAtLeast(1).toFloat()
                                        dragMode = if (startX < w * 0.5f) 2 else 3
                                    }
                                }

                                when (dragMode) {
                                    1 -> if (durationMs > 0L) {
                                        ch.consume()
                                        val w = containerSize.width.coerceAtLeast(1).toFloat()
                                        seekDeltaMs += (diff.x / w * 90_000L).toLong()
                                        val preview = (seekStartMs + seekDeltaMs).coerceIn(0L, durationMs)
                                        val sign = if (seekDeltaMs >= 0) "+" else "-"
                                        gestureHudType = "seek"
                                        gestureHudProgress = preview.toFloat() / durationMs
                                        gestureHudText = "${formatTimeMs(preview)}  ($sign${formatTimeMs(abs(seekDeltaMs))})"
                                        gestureHudNonce++
                                    }
                                    2 -> {
                                        ch.consume()
                                        val h = containerSize.height.coerceAtLeast(1).toFloat()
                                        brightAcc = (brightAcc - diff.y / h * 1.4f).coerceIn(0.05f, 1f)
                                        brightness = brightAcc
                                        activity?.window?.attributes = activity?.window?.attributes?.apply {
                                            screenBrightness = brightAcc
                                        }
                                        gestureHudType = "bright"
                                        gestureHudProgress = brightAcc
                                        gestureHudText = "Brightness ${(brightAcc * 100).roundToInt()}%"
                                        gestureHudNonce++
                                    }
                                    3 -> {
                                        ch.consume()
                                        val h = containerSize.height.coerceAtLeast(1).toFloat()
                                        volAcc = (volAcc - diff.y / h * 1.5f).coerceIn(0f, 2f)
                                        val totalPct = (volAcc * 100f).roundToInt().coerceIn(0, 200)
                                        applyTotalVolumePercent(totalPct)
                                        gestureHudType = "vol"
                                        gestureHudProgress = (volAcc / 2f).coerceIn(0f, 1f)
                                        gestureHudText = if (totalPct > 100) "Boost $totalPct%" else "Volume $totalPct%"
                                        gestureHudNonce++
                                    }
                                    4 -> {
                                        ch.consume()
                                        zoomOffsetX += diff.x
                                        zoomOffsetY += diff.y
                                    }
                                }
                            }
                        }

                        // Gesture finished: commit seek or classify tap / double-tap
                        if (dragMode == 1 && abs(seekDeltaMs) > 350L && durationMs > 0L) {
                            exoPlayer.seekTo((seekStartMs + seekDeltaMs).coerceIn(0L, durationMs))
                        } else if (dragMode == 0 && maxPointers == 1 && hypot(totalDx, totalDy) <= touchSlop) {
                            val now = System.currentTimeMillis()
                            val w = containerSize.width.coerceAtLeast(1).toFloat()
                            val isSecondTap = (now - lastTapTimeMs) <= doubleTapWindow &&
                                abs(down.position.x - lastTapPosX) < w * 0.4f

                            if (isSecondTap && !locked) {
                                pendingSingleTap?.cancel()
                                lastTapTimeMs = now
                                lastTapPosX = down.position.x
                                when {
                                    down.position.x < w * 0.35f -> {
                                        cumulativeSeekMs = if (cumulativeSeekDir == -1) cumulativeSeekMs - 10_000L else -10_000L
                                        cumulativeSeekDir = -1
                                        val target = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                                        exoPlayer.seekTo(target)
                                        gestureHudType = "seek"
                                        gestureHudText = "↺ ${cumulativeSeekMs / 1000L}s"
                                        gestureHudProgress = target.toFloat() / durationMs.coerceAtLeast(1L)
                                        gestureHudNonce++
                                    }
                                    down.position.x > w * 0.65f -> {
                                        cumulativeSeekMs = if (cumulativeSeekDir == 1) cumulativeSeekMs + 10_000L else 10_000L
                                        cumulativeSeekDir = 1
                                        val cap = durationMs.coerceAtLeast(exoPlayer.currentPosition + 10_000L)
                                        val target = (exoPlayer.currentPosition + 10_000L).coerceAtMost(cap)
                                        exoPlayer.seekTo(target)
                                        gestureHudType = "seek"
                                        gestureHudText = "↻ +${cumulativeSeekMs / 1000L}s"
                                        gestureHudProgress = target.toFloat() / durationMs.coerceAtLeast(1L)
                                        gestureHudNonce++
                                    }
                                    else -> {
                                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                        controlsVisible = true
                                        lastInteraction = System.currentTimeMillis()
                                    }
                                }
                            } else {
                                lastTapTimeMs = now
                                lastTapPosX = down.position.x
                                cumulativeSeekDir = 0
                                cumulativeSeekMs = 0L
                                pendingSingleTap?.cancel()
                                pendingSingleTap = scope.launch {
                                    delay(if (locked) 40L else 240L)
                                    lastInteraction = System.currentTimeMillis()
                                    controlsVisible = !controlsVisible
                                }
                            }
                        }
                    }
                }
        )

        // Buffering Spinner
        if (isBuffering && playerError == null) {
            CircularProgressIndicator(
                color = accent,
                modifier = Modifier.align(Alignment.Center).size(46.dp)
            )
        }

        // Error card
        playerError?.let { msg ->
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xDD111A24))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Playback error", fontFamily = SpaceGroteskFamily, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(msg, fontSize = 12.sp, color = Color(0xFFB0C2D4))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent)
                        .clickable { decoderMode = DecoderMode.SW; playerError = null }
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                ) {
                    Text("Retry with FFmpeg SW", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF041C1A))
                }
            }
        }

        // Gesture HUD Pill with live bar indicator
        AnimatedVisibility(
            visible = gestureHudText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xD80A1118))
                    .border(1.dp, accent.copy(alpha = 0.48f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (gestureHudType) {
                        "bright" -> IconBrightness(tint = Color(0xFFFFD166), size = 22.dp)
                        "vol" -> IconVolume(level = gestureHudProgress * 2f, tint = accent, size = 22.dp)
                    }
                    Text(
                        text = gestureHudText.orEmpty(),
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                if (gestureHudType == "vol" || gestureHudType == "bright") {
                    Box(
                        modifier = Modifier
                            .width(150.dp)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.2f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(gestureHudProgress.coerceIn(0f, 1f))
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (gestureHudType == "bright") Color(0xFFFFD166)
                                    else if (gestureHudProgress > 0.5f) Color(0xFFFFA53B)
                                    else accent
                                )
                        )
                    }
                }
            }
        }

        // Lock-only floating unlock button
        if (locked) {
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 18.dp)
            ) {
                IconButton(
                    onClick = { locked = false; controlsVisible = true },
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color(0xAA0A1118))
                        .border(1.dp, accent, CircleShape)
                ) {
                    IconLock(locked = true, tint = accent, size = 24.dp)
                }
            }
        }

        // Top & Bottom Controls
        AnimatedVisibility(
            visible = controlsVisible && !locked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(listOf(Color(0xD8050A0F), Color.Transparent))
                        )
                        .statusBarsPadding()
                        .padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp).testTag("video_back_button")
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_back),
                            contentDescription = "Back",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            text = activeItem.name,
                            fontFamily = SpaceGroteskFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val metaLine = buildList {
                            add(if (isSoftwareDecoderName(activeVideoDecoder)) "SW" else "HW")
                            val bitHint = formatBitDepthHint(activeVideoFormat)
                            if (bitHint.isNotBlank()) add(bitHint)
                            val ch = friendlyAudioChannelLabel(activeAudioFormat?.channelCount ?: 0)
                            if (ch.isNotBlank()) add(ch)
                            val ac = friendlyMimeShort(activeAudioFormat?.sampleMimeType)
                            if (ac != "Unknown") add(ac)
                        }.joinToString(" • ")
                        Text(metaLine, fontSize = 11.sp, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // Decoder quick toggle chip
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                            .clickable {
                                lastInteraction = System.currentTimeMillis()
                                val next = when (decoderMode) {
                                    DecoderMode.AUTO -> DecoderMode.SW
                                    DecoderMode.SW -> DecoderMode.HW
                                    DecoderMode.HW -> DecoderMode.AUTO
                                }
                                decoderMode = next
                                Toast.makeText(ctx, "Decoder: ${next.label}", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("video_decoder_chip")
                    ) {
                        Text(decoderMode.badge, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { showSettingsSheet = true }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            painter = painterResource(R.drawable.ic_more),
                            contentDescription = "Player settings",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Bottom Controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xE8050A0F)))
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Quick Volume Slider Row (expanded on VOL tap)
                    val combinedVolPercent = if (audioBoostPercent > 100) audioBoostPercent else systemVolumePercent
                    AnimatedVisibility(visible = showInlineVolumeBar) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xAA0C1520))
                                .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconVolume(level = combinedVolPercent / 100f, tint = accent, size = 20.dp)
                            Slider(
                                value = combinedVolPercent.toFloat(),
                                onValueChange = {
                                    lastInteraction = System.currentTimeMillis()
                                    applyTotalVolumePercent(it.roundToInt())
                                },
                                valueRange = 0f..200f,
                                colors = SliderDefaults.colors(
                                    thumbColor = if (combinedVolPercent > 100) Color(0xFFFFA53B) else accent,
                                    activeTrackColor = if (combinedVolPercent > 100) Color(0xFFFFA53B) else accent,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "$combinedVolPercent%",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (combinedVolPercent > 100) Color(0xFFFFA53B) else Color.White
                            )
                        }
                    }

                    // Quick feature chip strip
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PlayerPillChip("VOL $combinedVolPercent%", accent, showInlineVolumeBar) {
                            lastInteraction = System.currentTimeMillis()
                            showInlineVolumeBar = !showInlineVolumeBar
                        }
                        PlayerPillChip("AUDIO", accent, false) { showAudioSheet = true }
                        PlayerPillChip("SUB", accent, externalSubtitleUri != null) { showSubtitleSheet = true }
                        PlayerPillChip("${if (playbackSpeed % 1f == 0f) playbackSpeed.toInt() else playbackSpeed}x", accent, playbackSpeed != 1f) { showSettingsSheet = true }
                        PlayerPillChip(aspectPreset.label, accent, aspectPreset != AspectPreset.FIT) {
                            val list = AspectPreset.entries
                            aspectPreset = list[(aspectPreset.ordinal + 1) % list.size]
                            Toast.makeText(ctx, "Aspect: ${aspectPreset.label}", Toast.LENGTH_SHORT).show()
                        }
                        if (sleepRemainingSec > 0) {
                            PlayerPillChip("${sleepRemainingSec / 60}m", Color(0xFFFFA53B), true) { showSettingsSheet = true }
                        }
                        if (abStartMs != null) {
                            PlayerPillChip("A-B", Color(0xFF5B8CFF), true) { showSettingsSheet = true }
                        }
                        PlayerPillChip("INFO", Color.White, false) { showInfoSheet = true }
                    }

                    // Seek Slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatTimeMs(if (isSeeking) seekSliderMs else positionMs),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = Color.White
                        )
                        Slider(
                            value = (if (isSeeking) seekSliderMs else positionMs).toFloat(),
                            onValueChange = {
                                isSeeking = true
                                seekSliderMs = it.toLong()
                                lastInteraction = System.currentTimeMillis()
                            },
                            onValueChangeFinished = {
                                exoPlayer.seekTo(seekSliderMs)
                                positionMs = seekSliderMs
                                isSeeking = false
                            },
                            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = accent,
                                activeTrackColor = accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                        )
                        Text(
                            text = formatTimeMs(durationMs),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = Color(0xFFB0C2D4)
                        )
                    }

                    // Transport Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { locked = true; controlsVisible = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            IconLock(locked = false, tint = Color.White, size = 22.dp)
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    lastInteraction = System.currentTimeMillis()
                                    if (currentIndex > 0) currentIndex-- else exoPlayer.seekTo(0L)
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                IconSkipPrev(tint = Color.White, size = 26.dp)
                            }

                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                                    .clickable {
                                        lastInteraction = System.currentTimeMillis()
                                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    }
                                    .testTag("video_play_pause"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isPlaying) IconPause(tint = Color(0xFF041C1A), size = 26.dp)
                                else IconPlay(tint = Color(0xFF041C1A), size = 28.dp)
                            }

                            IconButton(
                                onClick = {
                                    lastInteraction = System.currentTimeMillis()
                                    if (currentIndex < playlist.lastIndex) currentIndex++
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                IconSkipNext(
                                    tint = if (currentIndex < playlist.lastIndex) Color.White else Color.White.copy(alpha = 0.35f),
                                    size = 26.dp
                                )
                            }
                        }

                        Row {
                            IconButton(onClick = { enterPip() }, modifier = Modifier.size(48.dp)) {
                                IconPip(tint = Color.White, size = 21.dp)
                            }
                            IconButton(
                                onClick = {
                                    orientationMode = (orientationMode + 1) % 3
                                    activity?.requestedOrientation = when (orientationMode) {
                                        1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        2 -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                        else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                    }
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                IconRotateScreen(tint = Color.White, size = 21.dp)
                            }
                        }
                    }
                }
            }
        }
    }

    // Bottom sheets
    if (showAudioSheet) {
        VideoAudioSubtitleSheet(
            tracks = tracks,
            trackType = C.TRACK_TYPE_AUDIO,
            volumePercent = systemVolumePercent,
            audioBoostPercent = audioBoostPercent,
            subtitleSizeSp = subtitleSizeSp,
            onSelectTrack = { group, idx ->
                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                    .buildUpon()
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, idx))
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                    .build()
            },
            onDisableTrack = {
                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .build()
            },
            onVolumeChange = { pct ->
                applyTotalVolumePercent(pct.coerceIn(0, 100))
            },
            onAudioBoostChange = { applyBoost(it) },
            onSubtitleSizeChange = { subtitleSizeSp = it },
            onPickExternalSubtitle = { subtitlePicker.launch(arrayOf("*/*")) },
            onDismiss = { showAudioSheet = false }
        )
    }

    if (showSubtitleSheet) {
        VideoAudioSubtitleSheet(
            tracks = tracks,
            trackType = C.TRACK_TYPE_TEXT,
            volumePercent = systemVolumePercent,
            audioBoostPercent = audioBoostPercent,
            subtitleSizeSp = subtitleSizeSp,
            onSelectTrack = { group, idx ->
                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                    .buildUpon()
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, idx))
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .build()
            },
            onDisableTrack = {
                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            },
            onVolumeChange = { pct -> applyTotalVolumePercent(pct.coerceIn(0, 100)) },
            onAudioBoostChange = { applyBoost(it) },
            onSubtitleSizeChange = { subtitleSizeSp = it },
            onPickExternalSubtitle = { subtitlePicker.launch(arrayOf("*/*")) },
            onDismiss = { showSubtitleSheet = false }
        )
    }

    if (showSettingsSheet) {
        VideoSettingsSheet(
            decoderMode = decoderMode,
            playbackSpeed = playbackSpeed,
            repeatMode = repeatMode,
            sleepTimerMinutes = sleepTimerMinutes,
            abStartMs = abStartMs,
            abEndMs = abEndMs,
            currentPositionMs = positionMs,
            bgAudioEnabled = bgAudioEnabled,
            onSelectDecoder = { decoderMode = it },
            onSelectSpeed = { spd ->
                playbackSpeed = spd
                exoPlayer.setPlaybackSpeed(spd)
            },
            onSelectRepeat = { r ->
                repeatMode = r
                exoPlayer.repeatMode = when (r) {
                    1 -> Player.REPEAT_MODE_ONE
                    2 -> Player.REPEAT_MODE_ALL
                    else -> Player.REPEAT_MODE_OFF
                }
            },
            onSelectSleepTimer = { sleepTimerMinutes = it },
            onSetAbPoint = {
                when {
                    abStartMs == null -> abStartMs = positionMs
                    abEndMs == null && positionMs > abStartMs!! -> abEndMs = positionMs
                    else -> {
                        abStartMs = positionMs
                        abEndMs = null
                    }
                }
            },
            onClearAbLoop = { abStartMs = null; abEndMs = null },
            onToggleBgAudio = { bgAudioEnabled = it },
            onCaptureScreenshot = { captureScreenshot() },
            onShowMediaInfo = { showInfoSheet = true },
            onDismiss = { showSettingsSheet = false }
        )
    }

    if (showInfoSheet) {
        val fileObj = if (!activeItem.pathOrUri.startsWith("content://")) File(activeItem.pathOrUri) else null
        val sizeStr = if (fileObj != null && fileObj.exists()) FileUtils.formatSize(fileObj.length()) else "Stream"
        val vf = activeVideoFormat
        val af = activeAudioFormat
        VideoMediaInfoSheet(
            info = MediaInfoSummary(
                title = activeItem.name,
                container = FileUtils.ext(activeItem.name).uppercase(Locale.US).ifBlank { "MEDIA" },
                fileSize = sizeStr,
                videoCodec = friendlyMimeShort(vf?.sampleMimeType),
                resolution = if (vf != null && vf.width > 0) "${vf.width} × ${vf.height}" else "—",
                bitDepthHint = formatBitDepthHint(vf),
                frameRate = if (vf != null && vf.frameRate > 0f) String.format(Locale.US, "%.2f fps", vf.frameRate) else "—",
                videoBitrate = if (vf != null && vf.bitrate > 0) "${vf.bitrate / 1000} kbps" else "—",
                videoDecoder = activeVideoDecoder,
                videoIsSw = isSoftwareDecoderName(activeVideoDecoder),
                audioCodec = friendlyMimeShort(af?.sampleMimeType),
                audioChannels = friendlyAudioChannelLabel(af?.channelCount ?: 0).ifBlank { "—" },
                sampleRate = if (af != null && af.sampleRate > 0) "${af.sampleRate / 1000} kHz" else "—",
                audioBitrate = if (af != null && af.bitrate > 0) "${af.bitrate / 1000} kbps" else "—",
                audioDecoder = activeAudioDecoder,
                audioIsSw = isSoftwareDecoderName(activeAudioDecoder)
            ),
            onDismiss = { showInfoSheet = false }
        )
    }
}

@Composable
private fun PlayerPillChip(
    label: String,
    accent: Color,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.12f))
            .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (active) accent else Color.White
        )
    }
}
