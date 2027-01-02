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
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix as AndroidColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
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
    WARM(
        "Golden",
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
    BW(
        "Mono",
        floatArrayOf(
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    VINTAGE(
        "Film",
        floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    CONTRAST(
        "Punch",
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

object ImageGallerySession {
    @Volatile
    private var sessionPaths: List<String> = emptyList()

    fun setGallery(paths: List<String>) {
        sessionPaths = paths.distinct()
    }

    fun clear() {
        sessionPaths = emptyList()
    }

    fun resolveFor(path: String): List<String>? {
        val current = sessionPaths
        if (current.isEmpty()) return null
        return if (path in current) current else null
    }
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
        val list = mutableStateListOf<String>()
        val sessionList = ImageGallerySession.resolveFor(path)
        if (!sessionList.isNullOrEmpty()) {
            list.addAll(sessionList)
        } else if (path.startsWith("content://")) {
            list.add(path)
        } else {
            val target = File(path)
            val siblings = target.parentFile?.listFiles()
                ?.filter { it.isFile && FileUtils.isImage(it) }
                ?.sortedBy { it.name.lowercase(Locale.US) }
                ?.map { it.absolutePath }
                ?.distinct()
            if (!siblings.isNullOrEmpty()) {
                if (path !in siblings) list.add(path)
                list.addAll(siblings)
            } else {
                list.add(path)
            }
        }
        list
    }
    val initialPage = remember(path) {
        gallery.indexOf(path).coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { gallery.size.coerceAtLeast(1) })
    val filmstripState = rememberLazyListState()
    val currentPath = gallery.getOrNull(pagerState.currentPage) ?: path
    val currentFile = remember(currentPath) { File(currentPath) }
    val currentTitle = remember(currentPath, name) {
        if (currentPath.startsWith("content://")) name else currentFile.name.ifBlank { name }
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var editMode by remember { mutableStateOf(false) }
    var slideshowActive by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showExifSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var bgMode by remember { mutableStateOf(CanvasBgMode.BLACK) }

    var rotationDeg by remember(pagerState.currentPage) { mutableFloatStateOf(0f) }
    var flipH by remember(pagerState.currentPage) { mutableStateOf(false) }
    var flipV by remember(pagerState.currentPage) { mutableStateOf(false) }
    var activeFilter by remember(pagerState.currentPage) { mutableStateOf(ImageFilterPreset.ORIGINAL) }
    var isCurrentZoomed by remember(pagerState.currentPage) { mutableStateOf(false) }

    val hasEdits = rotationDeg != 0f || flipH || flipV || activeFilter != ImageFilterPreset.ORIGINAL

    // Keep filmstrip synced with active pager page
    LaunchedEffect(pagerState.currentPage, gallery.size) {
        if (gallery.size > 1 && pagerState.currentPage in gallery.indices) {
            filmstripState.animateScrollToItem(pagerState.currentPage)
        }
    }

    // Slideshow timer
    LaunchedEffect(slideshowActive, pagerState.currentPage, gallery.size) {
        if (slideshowActive && gallery.size > 1) {
            delay(3000L)
            val next = (pagerState.currentPage + 1) % gallery.size
            pagerState.animateScrollToPage(next)
        }
    }

    BackHandler(enabled = editMode) {
        editMode = false
    }

    fun decodeCurrentBitmap(maxPx: Int): Bitmap? {
        return if (currentPath.startsWith("content://")) {
            ctx.contentResolver.openInputStream(Uri.parse(currentPath))?.use { ins ->
                BitmapFactory.decodeStream(ins)
            }
        } else {
            val local = PrivilegedFs.materializeForRead(currentPath, ctx.cacheDir)
            FileUtils.decodeRotated(local.absolutePath, maxPx)
        }
    }

    fun shareCurrent() {
        scope.launch {
            if (currentPath.startsWith("content://")) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    putExtra(Intent.EXTRA_STREAM, Uri.parse(currentPath))
                    type = "image/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { ctx.startActivity(Intent.createChooser(send, "Share image")) }
                return@launch
            }
            val f = withContext(Dispatchers.IO) { PrivilegedFs.materializeForRead(currentPath, ctx.cacheDir) }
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
                    val base = decodeCurrentBitmap(3072) ?: return@withContext null
                    val edited = buildTransformedBitmap(base)
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "CryndalImage")
                    if (!dir.exists()) dir.mkdirs()
                    val baseName = currentFile.nameWithoutExtension.ifBlank { "photo" }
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
            if (saved != null) {
                Toast.makeText(ctx, "Saved to Pictures/CryndalImage/${saved.name}", Toast.LENGTH_SHORT).show()
                editMode = false
            } else {
                Toast.makeText(ctx, "Could not save edited image", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun setAsWallpaper() {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val bmp = decodeCurrentBitmap(2400) ?: return@withContext false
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
        // Dynamic canvas background
        when (bgMode) {
            CanvasBgMode.BLACK -> Box(Modifier.fillMaxSize().background(Color.Black))
            CanvasBgMode.SLATE -> Box(Modifier.fillMaxSize().background(Color(0xFF141B24)))
            CanvasBgMode.WHITE -> Box(Modifier.fillMaxSize().background(Color(0xFFF4F6F9)))
            CanvasBgMode.CHECKER -> Canvas(modifier = Modifier.fillMaxSize()) {
                val cell = 24.dp.toPx()
                val cols = (size.width / cell).toInt() + 1
                val rows = (size.height / cell).toInt() + 1
                for (r in 0 until rows) {
                    for (c in 0 until cols) {
                        val light = (r + c) % 2 == 0
                        drawRect(
                            color = if (light) Color(0xFF2B3440) else Color(0xFF1B222A),
                            topLeft = Offset(c * cell, r * cell),
                            size = Size(cell, cell)
                        )
                    }
                }
            }
        }

        // Swipeable Gallery Pager (beyondViewportPageCount preloads neighbors for instant Google Photos feel)
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = !isCurrentZoomed && !editMode,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val itemPath = gallery[page]
            val isActive = page == pagerState.currentPage
            ZoomableImagePage(
                pathOrUri = itemPath,
                rotationDeg = if (isActive) rotationDeg else 0f,
                flipH = if (isActive) flipH else false,
                flipV = if (isActive) flipV else false,
                colorFilter = if (isActive) colorFilter else null,
                onTap = { if (!editMode) controlsVisible = !controlsVisible },
                onZoomStateChanged = { if (isActive) isCurrentZoomed = it }
            )
        }

        // Google Photos Style Minimal Top Bar
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xD8000000), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { if (editMode) editMode = false else onBack() },
                    modifier = Modifier.size(48.dp).testTag("image_back_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(if (editMode) R.drawable.ic_close_w else R.drawable.ic_back),
                            contentDescription = if (editMode) "Exit edit" else "Back",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(
                        text = if (editMode) "Edit Photo" else currentTitle,
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val dateLine = remember(currentPath, gallery.size, pagerState.currentPage, slideshowActive) {
                        val pos = if (gallery.size > 1) "${pagerState.currentPage + 1} of ${gallery.size}" else ""
                        val modified = if (!currentPath.startsWith("content://") && currentFile.exists()) {
                            FileUtils.formatDate(currentFile.lastModified())
                        } else ""
                        buildList {
                            if (pos.isNotEmpty()) add(pos)
                            if (modified.isNotEmpty()) add(modified)
                            if (slideshowActive) add("Slideshow")
                        }.joinToString("  •  ")
                    }
                    if (dateLine.isNotEmpty()) {
                        Text(
                            text = dateLine,
                            fontSize = 11.sp,
                            color = if (slideshowActive) accent else Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (editMode) {
                    if (hasEdits) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(accent)
                                .clickable { saveEditedCopy() }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .testTag("image_save_copy")
                        ) {
                            Text("Save copy", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF041C1A))
                        }
                    }
                } else {
                    if (slideshowActive) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(accent.copy(alpha = 0.25f))
                                .clickable { slideshowActive = false }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("STOP", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = accent)
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_more),
                                contentDescription = "More options",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            if (gallery.size > 1) {
                                DropdownMenuItem(
                                    text = { Text(if (slideshowActive) "Stop slideshow" else "Play slideshow") },
                                    onClick = {
                                        showOverflowMenu = false
                                        slideshowActive = !slideshowActive
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Set as wallpaper") },
                                onClick = {
                                    showOverflowMenu = false
                                    setAsWallpaper()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Canvas background: ${bgMode.label}") },
                                onClick = {
                                    val all = CanvasBgMode.entries
                                    bgMode = all[(bgMode.ordinal + 1) % all.size]
                                }
                            )
                        }
                    }
                }
            }
        }

        // Google Photos Style Bottom Dock + Filmstrip / Studio Editor
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEC000000))))
                    .navigationBarsPadding()
                    .padding(top = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedContent(
                    targetState = editMode,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "photos_bottom_mode"
                ) { inEdit ->
                    if (inEdit) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            // Live Visual Filter Previews row
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(ImageFilterPreset.entries) { _, preset ->
                                    FilterPreviewCard(
                                        pathOrUri = currentPath,
                                        preset = preset,
                                        selected = activeFilter == preset,
                                        accent = accent,
                                        onClick = { activeFilter = preset }
                                    )
                                }
                            }
                            // Transform buttons row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                PhotosBottomAction(
                                    label = "Rotate 90°",
                                    onClick = { rotationDeg = (rotationDeg + 90f) % 360f },
                                    icon = { IconRotateArrow(tint = Color.White, size = 22.dp) }
                                )
                                PhotosBottomAction(
                                    label = if (flipH) "Unflip H" else "Flip H",
                                    active = flipH,
                                    accent = accent,
                                    onClick = { flipH = !flipH },
                                    icon = {
                                        Text(
                                            "⇄",
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (flipH) accent else Color.White
                                        )
                                    }
                                )
                                PhotosBottomAction(
                                    label = if (flipV) "Unflip V" else "Flip V",
                                    active = flipV,
                                    accent = accent,
                                    onClick = { flipV = !flipV },
                                    icon = {
                                        Text(
                                            "⇅",
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (flipV) accent else Color.White
                                        )
                                    }
                                )
                                PhotosBottomAction(
                                    label = "Reset",
                                    onClick = {
                                        rotationDeg = 0f
                                        flipH = false
                                        flipV = false
                                        activeFilter = ImageFilterPreset.ORIGINAL
                                    },
                                    icon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_refresh_w),
                                            contentDescription = "Reset edits",
                                            tint = if (hasEdits) Color(0xFFFFA53B) else Color.White.copy(alpha = 0.5f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                )
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Sleek Google Photos Filmstrip Scrubber
                            if (gallery.size > 1) {
                                LazyRow(
                                    state = filmstripState,
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    itemsIndexed(gallery, key = { _, p -> p }) { idx, itemPath ->
                                        FilmstripThumb(
                                            pathOrUri = itemPath,
                                            selected = idx == pagerState.currentPage,
                                            accent = accent,
                                            onClick = { scope.launch { pagerState.animateScrollToPage(idx) } }
                                        )
                                    }
                                }
                            }

                            // 4 Classic Google Photos Bottom Actions
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                PhotosBottomAction(
                                    label = "Share",
                                    onClick = { shareCurrent() },
                                    modifier = Modifier.testTag("image_share_button"),
                                    icon = { IconShareOutline(tint = Color.White, size = 22.dp) }
                                )
                                PhotosBottomAction(
                                    label = "Edit",
                                    active = hasEdits,
                                    accent = accent,
                                    onClick = { editMode = true },
                                    modifier = Modifier.testTag("image_edit_button"),
                                    icon = { IconEditTune(tint = if (hasEdits) accent else Color.White, size = 22.dp) }
                                )
                                PhotosBottomAction(
                                    label = "Details",
                                    onClick = { showExifSheet = true },
                                    modifier = Modifier.testTag("image_info_button"),
                                    icon = { IconInfoCircle(tint = Color.White, size = 22.dp) }
                                )
                                if (!currentPath.startsWith("content://")) {
                                    PhotosBottomAction(
                                        label = "Delete",
                                        onClick = { showDeleteConfirm = true },
                                        modifier = Modifier.testTag("image_delete_button"),
                                        icon = { IconTrashOutline(tint = Color(0xFFFF6B7D), size = 22.dp) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExifSheet) {
        ExifMetadataSheet(
            pathOrUri = currentPath,
            fileName = currentTitle,
            onSetWallpaper = { showExifSheet = false; setAsWallpaper() },
            onDismiss = { showExifSheet = false }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete photo?") },
            text = { Text("'$currentTitle' will be permanently deleted.") },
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
    pathOrUri: String,
    rotationDeg: Float,
    flipH: Boolean,
    flipV: Boolean,
    colorFilter: ColorFilter?,
    onTap: () -> Unit,
    onZoomStateChanged: (Boolean) -> Unit
) {
    val ctx = LocalContext.current
    var bitmap by remember(pathOrUri) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(pathOrUri) { mutableStateOf(true) }
    var scale by remember(pathOrUri) { mutableFloatStateOf(1f) }
    var offset by remember(pathOrUri) { mutableStateOf(Offset.Zero) }
    var pageSize by remember { mutableStateOf(IntSize.Zero) }

    val animRotation by animateFloatAsState(
        targetValue = rotationDeg,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "img_rotate"
    )

    LaunchedEffect(pathOrUri) {
        loading = true
        scale = 1f
        offset = Offset.Zero
        bitmap = withContext(Dispatchers.IO) {
            if (pathOrUri.startsWith("content://")) {
                runCatching {
                    ctx.contentResolver.openInputStream(Uri.parse(pathOrUri))?.use {
                        BitmapFactory.decodeStream(it)
                    }
                }.getOrNull()
            } else {
                val localFile = PrivilegedFs.materializeForRead(pathOrUri, ctx.cacheDir)
                FileUtils.decodeRotated(localFile.absolutePath, 2400)
            }
        }
        loading = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { pageSize = it }
    ) {
        val currentBmp = bitmap
        when {
            loading -> CircularProgressIndicator(color = Color(0xFF19D3BE), modifier = Modifier.align(Alignment.Center))
            currentBmp != null -> {
                Image(
                    bitmap = currentBmp.asImageBitmap(),
                    contentDescription = pathOrUri,
                    contentScale = ContentScale.Fit,
                    colorFilter = colorFilter,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pathOrUri) {
                            detectTapGestures(
                                onTap = { onTap() },
                                onDoubleTap = {
                                    if (scale > 1.2f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                        onZoomStateChanged(false)
                                    } else {
                                        scale = 2.6f
                                        onZoomStateChanged(true)
                                    }
                                }
                            )
                        }
                        // Non-blocking pinch/pan: NEVER consume 1-finger drag when at 1x scale so HorizontalPager swipes smoothly!
                        .pointerInput(pathOrUri) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val active = event.changes.filter { it.pressed }
                                    if (active.isEmpty()) break

                                    if (active.size >= 2) {
                                        val zoom = event.calculateZoom()
                                        val pan = event.calculatePan()
                                        val next = (scale * zoom).coerceIn(1f, 8f)
                                        scale = next
                                        if (next <= 1.03f) {
                                            offset = Offset.Zero
                                            onZoomStateChanged(false)
                                        } else {
                                            val maxX = (pageSize.width * (next - 1f)) / 2f
                                            val maxY = (pageSize.height * (next - 1f)) / 2f
                                            offset = Offset(
                                                (offset.x + pan.x).coerceIn(-maxX, maxX),
                                                (offset.y + pan.y).coerceIn(-maxY, maxY)
                                            )
                                            onZoomStateChanged(true)
                                        }
                                        event.changes.forEach { it.consume() }
                                    } else if (scale > 1.03f) {
                                        val ch = active[0]
                                        val pan = ch.position - ch.previousPosition
                                        val maxX = (pageSize.width * (scale - 1f)) / 2f
                                        val maxY = (pageSize.height * (scale - 1f)) / 2f
                                        val nextX = (offset.x + pan.x).coerceIn(-maxX, maxX)
                                        val nextY = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                        offset = Offset(nextX, nextY)
                                        ch.consume()
                                    }
                                }
                            }
                        }
                        .graphicsLayer {
                            scaleX = scale * if (flipH) -1f else 1f
                            scaleY = scale * if (flipV) -1f else 1f
                            rotationZ = animRotation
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
private fun FilterPreviewCard(
    pathOrUri: String,
    preset: ImageFilterPreset,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    var thumb by remember(pathOrUri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pathOrUri) {
        if (!pathOrUri.startsWith("content://")) {
            thumb = ImageThumbnailCache.load(pathOrUri, 120)
        }
    }
    val filter = preset.matrixValues?.let { ColorFilter.colorMatrix(ColorMatrix(it)) }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1A2530))
                .border(if (selected) 2.dp else 1.dp, if (selected) accent else Color.White.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
        ) {
            val b = thumb
            if (b != null) {
                Image(
                    bitmap = b.asImageBitmap(),
                    contentDescription = preset.label,
                    contentScale = ContentScale.Crop,
                    colorFilter = filter,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Text(
            text = preset.label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accent else Color.White.copy(alpha = 0.8f)
        )
    }
}

@Composable
private fun FilmstripThumb(
    pathOrUri: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    var bmp by remember(pathOrUri) {
        mutableStateOf(if (!pathOrUri.startsWith("content://")) ImageThumbnailCache.get(pathOrUri) else null)
    }
    LaunchedEffect(pathOrUri) {
        if (bmp == null && !pathOrUri.startsWith("content://")) {
            bmp = ImageThumbnailCache.load(pathOrUri, 100)
        }
    }
    val widthDp by animateDpAsState(targetValue = if (selected) 52.dp else 38.dp, label = "thumb_w")
    val heightDp by animateDpAsState(targetValue = if (selected) 52.dp else 44.dp, label = "thumb_h")
    Box(
        modifier = Modifier
            .width(widthDp)
            .height(heightDp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1B2632))
            .border(if (selected) 2.dp else 0.5.dp, if (selected) accent else Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = pathOrUri,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun PhotosBottomAction(
    label: String,
    active: Boolean = false,
    accent: Color = Color(0xFF19D3BE),
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        icon()
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) accent else Color.White.copy(alpha = 0.9f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExifMetadataSheet(
    pathOrUri: String,
    fileName: String,
    onSetWallpaper: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = Color(0xFF19D3BE)
    val cameraChips = remember(pathOrUri) {
        buildList {
            if (!pathOrUri.startsWith("content://")) {
                runCatching {
                    val ex = ExifInterface(pathOrUri)
                    ex.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { add("f/$it") }
                    ex.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.let { add("${it}s") }
                    ex.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { add("ISO $it") }
                    ex.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { add("${it}mm") }
                }
            }
        }
    }
    val rows = remember(pathOrUri, fileName) {
        val file = File(pathOrUri)
        buildList {
            add("Name" to fileName)
            if (!pathOrUri.startsWith("content://")) {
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
                    val latLon = ex.latLong
                    if (latLon != null) {
                        add("GPS" to String.format(Locale.US, "%.5f, %.5f", latLon[0], latLon[1]))
                    }
                }
                add("Path" to file.absolutePath)
            } else {
                add("Source" to "External Content URI")
            }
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Photo Details",
                    fontFamily = SpaceGroteskFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.2f))
                        .clickable(onClick = onSetWallpaper)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Set Wallpaper", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent)
                }
            }
            if (cameraChips.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    cameraChips.forEach { chip ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(chip, fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent)
                        }
                    }
                }
            }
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
