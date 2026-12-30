/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix as AndroidColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.exifinterface.media.ExifInterface
import com.cryndal.files.R
import com.cryndal.files.data.FileProviderLite
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.ImageThumbnailCache
import com.cryndal.files.data.PrivilegedFs
import com.cryndal.files.ui.theme.JetBrainsMonoFamily
import com.cryndal.files.ui.theme.SpaceGroteskFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

private enum class ImageFilterPreset(val label: String, val matrixValues: FloatArray?) {
    ORIGINAL("Original", null),
    VIVID(
        "Vivid",
        floatArrayOf(
            1.18f, 0f, 0f, 0f, 8f,
            0f, 1.18f, 0f, 0f, 8f,
            0f, 0f, 1.20f, 0f, 8f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    BW(
        "B&W",
        floatArrayOf(
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    WARM(
        "Warm",
        floatArrayOf(
            1.12f, 0f, 0f, 0f, 14f,
            0f, 1.03f, 0f, 0f, 4f,
            0f, 0f, 0.88f, 0f, -8f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    COOL(
        "Cool",
        floatArrayOf(
            0.90f, 0f, 0f, 0f, -6f,
            0f, 1.02f, 0f, 0f, 4f,
            0f, 0f, 1.16f, 0f, 14f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    VINTAGE(
        "Vintage",
        floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    CONTRAST(
        "Contrast",
        floatArrayOf(
            1.30f, 0f, 0f, 0f, -35f,
            0f, 1.30f, 0f, 0f, -35f,
            0f, 0f, 1.30f, 0f, -35f,
            0f, 0f, 0f, 1f, 0f
        )
    )
}

private enum class CanvasBgMode(val label: String) {
    BLACK("Dark"), SLATE("Slate"), WHITE("Light"), CHECKER("Grid")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RichImageViewerScreen(
    path: String,
    name: String,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accent = Color(0xFF19D3BE)

    val gallery = remember(path) {
        val list = mutableStateListOf<File>()
        val target = File(path)
        val siblings = target.parentFile?.listFiles()
            ?.filter { it.isFile && FileUtils.isImage(it) }
            ?.sortedBy { it.name.lowercase(Locale.US) }
        if (!siblings.isNullOrEmpty()) list.addAll(siblings) else list.add(target)
        list
    }
    val initialPage = remember(path) {
        gallery.indexOfFirst { it.absolutePath == path }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { gallery.size.coerceAtLeast(1) })
    val currentFile = gallery.getOrNull(pagerState.currentPage) ?: File(path)

    var controlsVisible by remember { mutableStateOf(true) }
    var slideshowActive by remember { mutableStateOf(false) }
    var showFilterStrip by remember { mutableStateOf(false) }
    var showExifSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var bgMode by remember { mutableStateOf(CanvasBgMode.BLACK) }

    var rotationDeg by remember(pagerState.currentPage) { mutableFloatStateOf(0f) }
    var flipH by remember(pagerState.currentPage) { mutableStateOf(false) }
    var flipV by remember(pagerState.currentPage) { mutableStateOf(false) }
    var activeFilter by remember(pagerState.currentPage) { mutableStateOf(ImageFilterPreset.ORIGINAL) }
    var isCurrentZoomed by remember(pagerState.currentPage) { mutableStateOf(false) }

    // Slideshow timer
    LaunchedEffect(slideshowActive, pagerState.currentPage, gallery.size) {
        if (slideshowActive && gallery.size > 1) {
            delay(3000L)
            val next = (pagerState.currentPage + 1) % gallery.size
            pagerState.animateScrollToPage(next)
        }
    }

    fun shareCurrent() {
        scope.launch {
            val f = withContext(Dispatchers.IO) { PrivilegedFs.materializeForRead(currentFile.absolutePath, ctx.cacheDir) }
            if (!f.exists()) return@launch
            val send = Intent(Intent.ACTION_SEND).apply {
                putExtra(Intent.EXTRA_STREAM, FileProviderLite.uriFor(ctx, f))
                type = FileUtils.mime(f)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { ctx.startActivity(Intent.createChooser(send, "Share image")) }
        }
    }

    fun buildTransformedBitmap(src: Bitmap): Bitmap {
        val matrix = Matrix().apply {
            postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
            postRotate(rotationDeg)
        }
        val transformed = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        val vals = activeFilter.matrixValues ?: return transformed
        val out = Bitmap.createBitmap(transformed.width, transformed.height, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(AndroidColorMatrix(vals))
        }
        canvas.drawBitmap(transformed, 0f, 0f, paint)
        if (transformed !== src) transformed.recycle()
        return out
    }

    fun saveEditedCopy() {
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    val local = PrivilegedFs.materializeForRead(currentFile.absolutePath, ctx.cacheDir)
                    val base = FileUtils.decodeRotated(local.absolutePath, 3072) ?: return@withContext null
                    val edited = buildTransformedBitmap(base)
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "CryndalImage")
                    if (!dir.exists()) dir.mkdirs()
                    val baseName = currentFile.nameWithoutExtension
                    val out = FileUtils.uniqueFile(File(dir, "${baseName}_edited.jpg"))
                    FileOutputStream(out).use { fos ->
                        edited.compress(Bitmap.CompressFormat.JPEG, 94, fos)
                    }
                    if (edited !== base) edited.recycle()
                    base.recycle()
                    out
                } catch (_: Throwable) {
                    null
                }
            }
            if (saved != null) Toast.makeText(ctx, "Saved to Pictures/CryndalImage/${saved.name}", Toast.LENGTH_SHORT).show()
            else Toast.makeText(ctx, "Could not save edited image", Toast.LENGTH_SHORT).show()
        }
    }

    fun setAsWallpaper() {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val local = PrivilegedFs.materializeForRead(currentFile.absolutePath, ctx.cacheDir)
                    val bmp = FileUtils.decodeRotated(local.absolutePath, 2400) ?: return@withContext false
                    val edited = buildTransformedBitmap(bmp)
                    WallpaperManager.getInstance(ctx).setBitmap(edited)
                    if (edited !== bmp) edited.recycle()
                    bmp.recycle()
                    true
                } catch (_: Throwable) {
                    false
                }
            }
            Toast.makeText(ctx, if (ok) "Wallpaper updated" else "Could not set wallpaper", Toast.LENGTH_SHORT).show()
        }
    }

    val colorFilter = activeFilter.matrixValues?.let { ColorFilter.colorMatrix(ColorMatrix(it)) }

    Box(modifier = Modifier.fillMaxSize()) {
        // Dynamic background (supports Checkerboard for transparent PNGs!)
        when (bgMode) {
            CanvasBgMode.BLACK -> Box(Modifier.fillMaxSize().background(Color.Black))
            CanvasBgMode.SLATE -> Box(Modifier.fillMaxSize().background(Color(0xFF1A2430)))
            CanvasBgMode.WHITE -> Box(Modifier.fillMaxSize().background(Color(0xFFF5F7FA)))
            CanvasBgMode.CHECKER -> Canvas(modifier = Modifier.fillMaxSize()) {
                val cell = 24.dp.toPx()
                val cols = (size.width / cell).toInt() + 1
                val rows = (size.height / cell).toInt() + 1
                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        val light = (r + c) % 2 == 0
                        drawRect(
                            color = if (light) Color(0xFF2E3742) else Color(0xFF1E252D),
                            topLeft = Offset(c * cell, r * cell),
                            size = Size(cell, cell)
                        )
                    }
                }
            }
        }

        // Swipeable Gallery Pager
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !isCurrentZoomed,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val file = gallery[page]
            ZoomableImagePage(
                file = file,
                rotationDeg = if (page == pagerState.currentPage) rotationDeg else 0f,
                flipH = if (page == pagerState.currentPage) flipH else false,
                flipV = if (page == pagerState.currentPage) flipV else false,
                colorFilter = if (page == pagerState.currentPage) colorFilter else null,
                onTap = { controlsVisible = !controlsVisible },
                onZoomStateChanged = { if (page == pagerState.currentPage) isCurrentZoomed = it }
            )
        }

        // Top Bar Overlay
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xD8050A0F), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp).testTag("image_back_button")
                ) {
                    Icon(painter = painterResource(R.drawable.ic_back), contentDescription = "Back", tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(
                        text = currentFile.name.ifBlank { name },
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${pagerState.currentPage + 1} / ${gallery.size}" +
                            if (slideshowActive) "  •  Slideshow" else "",
                        fontSize = 11.sp,
                        color = if (slideshowActive) accent else Color(0xFFB0C2D4)
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (slideshowActive) accent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.14f))
                        .clickable { slideshowActive = !slideshowActive }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(if (slideshowActive) "STOP" else "PLAY", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (slideshowActive) accent else Color.White)
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.22f))
                        .clickable { shareCurrent() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("image_share_button")
                ) {
                    Text("SHARE", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
                }
            }
        }

        // Bottom Controls + Filter Strip + Thumbnail Filmstrip
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEB050A0F))))
                    .navigationBarsPadding()
                    .padding(top = 12.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showFilterStrip) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ImageFilterPreset.entries.forEach { preset ->
                            val sel = activeFilter == preset
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (sel) accent.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.12f))
                                    .border(1.dp, if (sel) accent else Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
                                    .clickable { activeFilter = preset }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(preset.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) accent else Color.White)
                            }
                        }
                    }
                }

                // Filmstrip thumbnails when multiple images exist
                if (gallery.size > 1) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(gallery, key = { _, f -> f.absolutePath }) { idx, f ->
                            FilmstripThumb(
                                file = f,
                                selected = idx == pagerState.currentPage,
                                accent = accent,
                                onClick = { scope.launch { pagerState.animateScrollToPage(idx) } }
                            )
                        }
                    }
                }

                // Action toolbar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ViewerChip("Rotate L") { rotationDeg = (rotationDeg - 90f) % 360f }
                    ViewerChip("Rotate R") { rotationDeg = (rotationDeg + 90f) % 360f }
                    ViewerChip("Flip H", flipH, accent) { flipH = !flipH }
                    ViewerChip("Flip V", flipV, accent) { flipV = !flipV }
                    ViewerChip("Filters", showFilterStrip || activeFilter != ImageFilterPreset.ORIGINAL, accent) {
                        showFilterStrip = !showFilterStrip
                    }
                    if (rotationDeg != 0f || flipH || flipV || activeFilter != ImageFilterPreset.ORIGINAL) {
                        ViewerChip("Save Copy", true, accent) { saveEditedCopy() }
                    }
                    ViewerChip("BG: ${bgMode.label}") {
                        val all = CanvasBgMode.entries
                        bgMode = all[(bgMode.ordinal + 1) % all.size]
                    }
                    ViewerChip("Wallpaper") { setAsWallpaper() }
                    ViewerChip("EXIF") { showExifSheet = true }
                    ViewerChip("Delete", false, Color(0xFFFF5C72)) { showDeleteConfirm = true }
                }
            }
        }
    }

    if (showExifSheet) {
        ExifMetadataSheet(file = currentFile, onDismiss = { showExifSheet = false })
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete image?") },
            text = { Text("'${currentFile.name}' will be permanently deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    val idx = pagerState.currentPage
                    val deleted = currentFile.delete()
                    if (deleted) {
                        gallery.removeAt(idx)
                        Toast.makeText(ctx, "Deleted", Toast.LENGTH_SHORT).show()
                        if (gallery.isEmpty()) onBack()
                    } else {
                        Toast.makeText(ctx, "Could not delete file", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Delete", color = Color(0xFFFF5C72)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ZoomableImagePage(
    file: File,
    rotationDeg: Float,
    flipH: Boolean,
    flipV: Boolean,
    colorFilter: ColorFilter?,
    onTap: () -> Unit,
    onZoomStateChanged: (Boolean) -> Unit
) {
    val ctx = LocalContext.current
    var bitmap by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(file.absolutePath) { mutableStateOf(true) }
    var scale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(file.absolutePath) {
        loading = true
        bitmap = withContext(Dispatchers.IO) {
            val localFile = PrivilegedFs.materializeForRead(file.absolutePath, ctx.cacheDir)
            FileUtils.decodeRotated(localFile.absolutePath, 2400)
        }
        loading = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            loading -> CircularProgressIndicator(color = Color(0xFF19D3BE), modifier = Modifier.align(Alignment.Center))
            bitmap != null -> {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = file.name,
                    contentScale = ContentScale.Fit,
                    colorFilter = colorFilter,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(file.absolutePath) {
                            detectTapGestures(
                                onTap = { onTap() },
                                onDoubleTap = {
                                    if (scale > 1.2f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                        onZoomStateChanged(false)
                                    } else {
                                        scale = 2.8f
                                        onZoomStateChanged(true)
                                    }
                                }
                            )
                        }
                        .pointerInput(file.absolutePath) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                if (zoom != 1f || scale > 1.02f) {
                                    val next = (scale * zoom).coerceIn(1f, 8f)
                                    scale = next
                                    offset = if (next <= 1.02f) Offset.Zero else offset + pan
                                    onZoomStateChanged(next > 1.05f)
                                }
                            }
                        }
                        .graphicsLayer {
                            scaleX = scale * if (flipH) -1f else 1f
                            scaleY = scale * if (flipV) -1f else 1f
                            rotationZ = rotationDeg
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }
            else -> Text("Could not open image", color = Color.White, fontSize = 15.sp, modifier = Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun FilmstripThumb(file: File, selected: Boolean, accent: Color, onClick: () -> Unit) {
    var bmp by remember(file.absolutePath) { mutableStateOf(ImageThumbnailCache.get(file.absolutePath)) }
    LaunchedEffect(file.absolutePath) {
        if (bmp == null) bmp = ImageThumbnailCache.load(file.absolutePath, 100)
    }
    Box(
        modifier = Modifier
            .size(if (selected) 52.dp else 44.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xFF1B2632))
            .border(if (selected) 2.dp else 1.dp, if (selected) accent else Color.White.copy(alpha = 0.2f), RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
    ) {
        val b = bmp
        if (b != null) {
            Image(bitmap = b.asImageBitmap(), contentDescription = file.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun ViewerChip(label: String, active: Boolean = false, accent: Color = Color(0xFF19D3BE), onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.12f))
            .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (active) accent else Color.White)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExifMetadataSheet(file: File, onDismiss: () -> Unit) {
    val rows = remember(file.absolutePath) {
        buildList {
            add("Name" to file.name)
            add("Size" to FileUtils.formatSize(file.length()))
            add("Modified" to FileUtils.formatDate(file.lastModified()))
            add("Type" to FileUtils.mime(file))
            runCatching {
                val ex = ExifInterface(file.absolutePath)
                val w = ex.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
                val h = ex.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
                if (w > 0 && h > 0) {
                    val mp = String.format(Locale.US, "%.1f MP", (w.toLong() * h) / 1_000_000.0)
                    add("Resolution" to "$w × $h ($mp)")
                }
                ex.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { add("Date Taken" to it) }
                val make = ex.getAttribute(ExifInterface.TAG_MAKE).orEmpty()
                val model = ex.getAttribute(ExifInterface.TAG_MODEL).orEmpty()
                if (make.isNotBlank() || model.isNotBlank()) add("Camera" to "$make $model".trim())
                ex.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { add("Aperture" to "f/$it") }
                ex.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { add("ISO" to it) }
                ex.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.let { add("Shutter" to "${it}s") }
                ex.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { add("Focal Length" to "${it}mm") }
                val latLon = ex.latLong
                if (latLon != null) {
                    add("GPS" to String.format(Locale.US, "%.5f, %.5f", latLon[0], latLon[1]))
                }
            }
            add("Path" to file.absolutePath)
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Image Details & EXIF", fontFamily = SpaceGroteskFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
            rows.forEach { (k, v) ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(k, fontSize = 12.sp, color = Color(0xFF8FA3B8))
                    Spacer(Modifier.width(12.dp))
                    Text(v, fontSize = 12.sp, fontFamily = JetBrainsMonoFamily, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
