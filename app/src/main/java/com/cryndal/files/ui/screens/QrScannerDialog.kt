/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max

/**
 * Zero-CameraX, zero-Play-Services offline QR code scanner powered by OS Camera2 + ZXing core.
 */
@Composable
fun QrScannerDialog(
    onDismiss: () -> Unit,
    onScanned: (String) -> Unit
) {
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    var torchOn by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val controller = remember {
        Camera2QrController(
            context = ctx.applicationContext,
            onFlashSupport = { supported -> hasFlash = supported },
            onError = { err -> cameraError = err },
            onDecoded = onScanned
        )
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    val infinite = rememberInfiniteTransition(label = "qr_laser")
    val laserY by infinite.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laser_y"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { viewCtx ->
                    TextureView(viewCtx).also { tv ->
                        controller.attachTextureView(tv)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Scrim with cutout viewfinder & laser
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            ) {
                drawRect(Color.Black.copy(alpha = 0.56f))
                val boxSize = (size.minDimension * 0.68f).coerceAtMost(320.dp.toPx())
                val left = (size.width - boxSize) / 2f
                val top = (size.height - boxSize) / 2f - 20.dp.toPx()
                val corner = 20.dp.toPx()

                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(left, top),
                    size = androidx.compose.ui.geometry.Size(boxSize, boxSize),
                    cornerRadius = CornerRadius(corner, corner),
                    blendMode = BlendMode.Clear
                )

                val stroke = 4.dp.toPx()
                val arm = 30.dp.toPx()
                val accent = c.teal

                // 4 corner brackets
                drawLine(accent, Offset(left, top + arm), Offset(left, top + 4f), stroke, StrokeCap.Round)
                drawLine(accent, Offset(left + 4f, top), Offset(left + arm, top), stroke, StrokeCap.Round)

                val right = left + boxSize
                val bottom = top + boxSize
                drawLine(accent, Offset(right - arm, top), Offset(right - 4f, top), stroke, StrokeCap.Round)
                drawLine(accent, Offset(right, top + 4f), Offset(right, top + arm), stroke, StrokeCap.Round)

                drawLine(accent, Offset(left, bottom - arm), Offset(left, bottom - 4f), stroke, StrokeCap.Round)
                drawLine(accent, Offset(left + 4f, bottom), Offset(left + arm, bottom), stroke, StrokeCap.Round)

                drawLine(accent, Offset(right - arm, bottom), Offset(right - 4f, bottom), stroke, StrokeCap.Round)
                drawLine(accent, Offset(right, bottom - 4f), Offset(right, bottom - arm), stroke, StrokeCap.Round)

                // Animated scan laser
                val ly = top + boxSize * laserY
                drawLine(
                    color = accent.copy(alpha = 0.85f),
                    start = Offset(left + 16.dp.toPx(), ly),
                    end = Offset(right - 16.dp.toPx(), ly),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Top bar controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                        .clickable { onDismiss() }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("btn_close_qr_scanner")
                ) {
                    Text(
                        text = "Close",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (hasFlash) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (torchOn) c.teal else Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                            .clickable {
                                val next = !torchOn
                                torchOn = next
                                controller.setTorch(next)
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("btn_toggle_qr_torch")
                    ) {
                        Text(
                            text = if (torchOn) "Flash ON" else "Flash",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Bottom instructions / error
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (cameraError != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.red.copy(alpha = 0.85f))
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = cameraError!!,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Scan Cryndal Receive QR",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "Point camera at the QR code on the receiving phone for instant Hotspot connect.",
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

private class Camera2QrController(
    private val context: Context,
    private val onFlashSupport: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
    private val onDecoded: (String) -> Unit
) {
    private val mainHandler = Handler(context.mainLooper)
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var textureView: TextureView? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSize: Size = Size(1280, 720)
    private var sensorOrientation: Int = 90
    private var torchEnabled: Boolean = false
    private val delivered = AtomicBoolean(false)
    private val decoding = AtomicBoolean(false)
    private var lastDecodeMs = 0L

    private val qrReader = QRCodeReader()
    private val decodeHints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
        put(DecodeHintType.POSSIBLE_FORMATS, listOf(BarcodeFormat.QR_CODE))
        put(DecodeHintType.TRY_HARDER, java.lang.Boolean.TRUE)
        put(DecodeHintType.CHARACTER_SET, "UTF-8")
    }

    fun attachTextureView(tv: TextureView) {
        textureView = tv
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                openCamera(width, height)
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                configureTransform(width, height)
            }

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                release()
                return true
            }

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }
        if (tv.isAvailable) {
            openCamera(tv.width, tv.height)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(viewWidth: Int, viewHeight: Int) {
        if (bgThread == null) {
            val thread = HandlerThread("Cryndal-QR-Cam").apply { start() }
            bgThread = thread
            bgHandler = Handler(thread.looper)
        }
        val camMgr = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        if (camMgr == null) {
            postError("Camera unavailable on this device")
            return
        }
        try {
            var chosenId: String? = null
            var chosenChars: CameraCharacteristics? = null
            for (id in camMgr.cameraIdList) {
                val chars = camMgr.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    chosenId = id
                    chosenChars = chars
                    break
                }
                if (chosenId == null) {
                    chosenId = id
                    chosenChars = chars
                }
            }
            if (chosenId == null || chosenChars == null) {
                postError("No camera found")
                return
            }

            val flashAvail = chosenChars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            mainHandler.post { onFlashSupport(flashAvail) }
            sensorOrientation = chosenChars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

            val map = chosenChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val previewChoices = map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
            val yuvChoices = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()

            previewSize = pickBestPreviewSize(previewChoices, viewWidth, viewHeight)
            val analysisSize = pickBestAnalysisSize(yuvChoices)

            configureTransform(viewWidth, viewHeight)

            imageReader?.close()
            imageReader = ImageReader.newInstance(analysisSize.width, analysisSize.height, ImageFormat.YUV_420_888, 2).apply {
                setOnImageAvailableListener({ reader ->
                    val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    try {
                        if (delivered.get()) return@setOnImageAvailableListener
                        val now = System.currentTimeMillis()
                        if (now - lastDecodeMs < 85L || !decoding.compareAndSet(false, true)) {
                            return@setOnImageAvailableListener
                        }
                        lastDecodeMs = now
                        try {
                            val plane = img.planes[0]
                            val w = img.width
                            val h = img.height
                            val rowStride = plane.rowStride
                            val buf = plane.buffer
                            val yBytes = ByteArray(w * h)
                            if (rowStride == w) {
                                buf.get(yBytes, 0, minOf(yBytes.size, buf.remaining()))
                            } else {
                                val rowBuf = ByteArray(rowStride)
                                for (row in 0 until h) {
                                    val take = minOf(rowStride, buf.remaining())
                                    if (take <= 0) break
                                    buf.get(rowBuf, 0, take)
                                    System.arraycopy(rowBuf, 0, yBytes, row * w, minOf(w, take))
                                }
                            }
                            val text = tryDecodeY(yBytes, w, h)
                            if (!text.isNullOrBlank() && delivered.compareAndSet(false, true)) {
                                mainHandler.post { onDecoded(text) }
                            }
                        } finally {
                            decoding.set(false)
                        }
                    } catch (_: Throwable) {
                    } finally {
                        try { img.close() } catch (_: Throwable) {}
                    }
                }, bgHandler)
            }

            camMgr.openCamera(chosenId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    startPreviewSession(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    try { camera.close() } catch (_: Throwable) {}
                    cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    try { camera.close() } catch (_: Throwable) {}
                    cameraDevice = null
                    postError("Camera error ($error)")
                }
            }, bgHandler)
        } catch (t: Throwable) {
            postError("Unable to open camera: ${t.message ?: "error"}")
        }
    }

    private fun tryDecodeY(y: ByteArray, w: Int, h: Int): String? {
        return try {
            val source = PlanarYUVLuminanceSource(y, w, h, 0, 0, w, h, false)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            qrReader.decode(bitmap, decodeHints).text
        } catch (_: Throwable) {
            null
        } finally {
            qrReader.reset()
        }
    }

    private fun startPreviewSession(camera: CameraDevice) {
        val tv = textureView ?: return
        val st = tv.surfaceTexture ?: return
        val reader = imageReader ?: return
        try {
            st.setDefaultBufferSize(previewSize.width, previewSize.height)
            val previewSurface = Surface(st)
            val targets = listOf(previewSurface, reader.surface)

            @Suppress("DEPRECATION")
            camera.createCaptureSession(targets, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (cameraDevice == null) return
                    captureSession = session
                    applyRepeatingRequest(camera, session, previewSurface, reader.surface)
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    postError("Failed to start camera preview")
                }
            }, bgHandler)
        } catch (t: Throwable) {
            postError("Preview error: ${t.message ?: "error"}")
        }
    }

    private fun applyRepeatingRequest(
        camera: CameraDevice,
        session: CameraCaptureSession,
        previewSurface: Surface,
        readerSurface: Surface
    ) {
        try {
            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                addTarget(readerSurface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(
                    CaptureRequest.FLASH_MODE,
                    if (torchEnabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                )
            }
            session.setRepeatingRequest(req.build(), null, bgHandler)
        } catch (_: Throwable) {}
    }

    fun setTorch(on: Boolean) {
        torchEnabled = on
        val cam = cameraDevice ?: return
        val sess = captureSession ?: return
        val tv = textureView ?: return
        val st = tv.surfaceTexture ?: return
        val reader = imageReader ?: return
        applyRepeatingRequest(cam, sess, Surface(st), reader.surface)
    }

    private fun configureTransform(viewWidth: Int, viewHeight: Int) {
        val tv = textureView ?: return
        if (viewWidth <= 0 || viewHeight <= 0) return
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        val rotation = wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0

        val matrix = Matrix()
        val viewRect = RectF(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
        val centerX = viewRect.centerX()
        val centerY = viewRect.centerY()

        val swapped = (sensorOrientation == 90 || sensorOrientation == 270)
        val bufW = if (swapped) previewSize.height.toFloat() else previewSize.width.toFloat()
        val bufH = if (swapped) previewSize.width.toFloat() else previewSize.height.toFloat()

        val scale = max(viewWidth / bufW, viewHeight / bufH)
        matrix.setScale((bufW * scale) / viewWidth, (bufH * scale) / viewHeight, centerX, centerY)

        if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
            val rotDeg = if (rotation == Surface.ROTATION_90) -90f else 90f
            matrix.postRotate(rotDeg, centerX, centerY)
        }
        mainHandler.post { tv.setTransform(matrix) }
    }

    private fun pickBestPreviewSize(choices: List<Size>, viewW: Int, viewH: Int): Size {
        if (choices.isEmpty()) return Size(1280, 720)
        val targetRatio = if (viewH > 0 && viewW > 0) max(viewW, viewH).toFloat() / minOf(viewW, viewH).toFloat() else 16f / 9f
        return choices
            .filter { it.width in 640..1920 && it.height in 480..1440 }
            .minByOrNull { sz ->
                val r = sz.width.toFloat() / sz.height.toFloat()
                abs(r - targetRatio) + abs(sz.width - 1280) / 4000f
            } ?: choices.first()
    }

    private fun pickBestAnalysisSize(choices: List<Size>): Size {
        if (choices.isEmpty()) return Size(640, 480)
        return choices
            .filter { it.width in 480..960 && it.height in 360..720 }
            .minByOrNull { abs(it.width - 720) }
            ?: choices.minByOrNull { abs(it.width - 640) }
            ?: Size(640, 480)
    }

    private fun postError(msg: String) {
        mainHandler.post { onError(msg) }
    }

    fun release() {
        try { captureSession?.close() } catch (_: Throwable) {}
        captureSession = null
        try { cameraDevice?.close() } catch (_: Throwable) {}
        cameraDevice = null
        try { imageReader?.close() } catch (_: Throwable) {}
        imageReader = null
        try { bgThread?.quitSafely() } catch (_: Throwable) {}
        bgThread = null
        bgHandler = null
    }
}
