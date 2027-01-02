/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.R
import com.cryndal.files.data.ArchiveHelper
import com.cryndal.files.data.AxmlDecoder
import com.cryndal.files.data.BinaryHexCodec
import com.cryndal.files.data.CodeEditorTargetSession
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.PrivilegedFs
import com.cryndal.files.data.RootHelper
import com.cryndal.files.ui.components.PillButton
import com.cryndal.files.ui.theme.LocalCryndalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.Locale

private const val EDIT_CHUNK_LINES = 200
private const val DIRECT_EDIT_MAX_LINES = 260
private const val DIRECT_EDIT_MAX_CHARS = 20_000
private const val HEX_PAGE_BYTES = 4096

private data class GlobalFindHit(
    val lineIndex: Int,
    val startOffsetInDoc: Int
)

private data class EditorLoadOutcome(
    val error: String? = null,
    val docLines: List<String> = emptyList(),
    val fullText: String = "",
    val fileSize: Long = 0L,
    val isAxmlDecoded: Boolean = false,
    val isHexMode: Boolean = false,
    val hexPageText: String = "",
    val hexRawSliceLen: Int = 0,
    val resolvedLocalPath: String = ""
)

@Composable
fun CodeEditorScreen(
    path: String,
    name: String,
    initialEdit: Boolean,
    onBack: () -> Unit
) {
    val c = LocalCryndalColors.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val targetInfo = remember(path) { CodeEditorTargetSession.get(path) }

    val syntaxPalette = remember(c.isDark) {
        if (c.isDark) {
            SyntaxPalette(
                keyword = Color(0xFF82AAFF),
                string = Color(0xFFC3E88D),
                comment = Color(0xFF7A8699),
                number = Color(0xFFF78C6C),
                tagOrKey = Color(0xFF4DD0E1),
                annotation = Color(0xFFFFCB6B),
                matchBg = Color(0x99FFD54F),
                activeMatchBg = Color(0xFFFF9800)
            )
        } else {
            SyntaxPalette(
                keyword = Color(0xFF1565C0),
                string = Color(0xFF2E7D32),
                comment = Color(0xFF78909C),
                number = Color(0xFFD84315),
                tagOrKey = Color(0xFF00796B),
                annotation = Color(0xFF8E24AA),
                matchBg = Color(0x99FFF176),
                activeMatchBg = Color(0xFFFFB300)
            )
        }
    }

    val detectedLang = remember(name) { detectLanguage(name) }

    var loaded by remember { mutableStateOf(false) }
    var loadStatus by remember { mutableStateOf("Reading file...") }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    var resolvedLocalPath by remember { mutableStateOf(path) }
    var fileSizeBytes by remember { mutableLongStateOf(0L) }
    var isAxmlDecoded by remember { mutableStateOf(false) }
    var hexMode by remember { mutableStateOf(false) }
    var hexPageIndex by remember { mutableIntStateOf(0) }
    var hexOriginalSliceLen by remember { mutableIntStateOf(0) }

    var editMode by remember { mutableStateOf(initialEdit) }
    var wordWrap by remember { mutableStateOf(false) }
    var fontSizeSp by remember { mutableIntStateOf(14) }

    // Full document representation (lines for fast LazyColumn view + chunked editing)
    var docLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var savedFullText by remember { mutableStateOf("") }
    var docLinesModified by remember { mutableStateOf(false) }

    // Chunked edit window state
    var chunkStartLine by remember { mutableIntStateOf(0) }
    var chunkEndLineExclusive by remember { mutableIntStateOf(0) }
    var savedChunkText by remember { mutableStateOf("") }
    var fieldValue by remember { mutableStateOf(TextFieldValue("")) }

    val undoStack = remember { mutableStateListOf<String>() }
    val redoStack = remember { mutableStateListOf<String>() }

    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var activeMatchIndex by remember { mutableIntStateOf(0) }
    var showUnsavedDialog by remember { mutableStateOf(false) }

    val totalLines = docLines.size.coerceAtLeast(1)
    val isChunkedTextMode = !hexMode && (docLines.size > DIRECT_EDIT_MAX_LINES || savedFullText.length > DIRECT_EDIT_MAX_CHARS)
    val totalChunks = remember(docLines.size, isChunkedTextMode) {
        if (!isChunkedTextMode) 1 else ((docLines.size + EDIT_CHUNK_LINES - 1) / EDIT_CHUNK_LINES).coerceAtLeast(1)
    }
    val currentChunkIndex = remember(chunkStartLine, isChunkedTextMode) {
        if (!isChunkedTextMode) 0 else (chunkStartLine / EDIT_CHUNK_LINES).coerceAtLeast(0)
    }
    val hexTotalPages = remember(fileSizeBytes) {
        ((fileSizeBytes + HEX_PAGE_BYTES - 1) / HEX_PAGE_BYTES).toInt().coerceAtLeast(1)
    }

    val isDirty by remember {
        derivedStateOf {
            loaded && loadError == null && (
                fieldValue.text != savedChunkText ||
                    (!hexMode && docLinesModified)
                )
        }
    }

    val viewListState = rememberLazyListState()

    fun loadChunkWindow(lines: List<String>, startLineIdx: Int) {
        val safeStart = startLineIdx.coerceIn(0, (lines.size - 1).coerceAtLeast(0))
        val useWhole = lines.size <= DIRECT_EDIT_MAX_LINES &&
            lines.sumOf { it.length + 1 } <= DIRECT_EDIT_MAX_CHARS
        val s = if (useWhole) 0 else (safeStart / EDIT_CHUNK_LINES) * EDIT_CHUNK_LINES
        val e = if (useWhole) lines.size else (s + EDIT_CHUNK_LINES).coerceAtMost(lines.size)
        val txt = if (s < e) lines.subList(s, e).joinToString("\n") else ""
        chunkStartLine = s
        chunkEndLineExclusive = e
        savedChunkText = txt
        fieldValue = TextFieldValue(txt)
        undoStack.clear()
        redoStack.clear()
    }

    fun commitActiveChunkIntoDoc(): List<String> {
        if (hexMode) return docLines
        val dirtyChunk = fieldValue.text != savedChunkText
        val editedLines = fieldValue.text.split('\n')
        val updated = ArrayList<String>(docLines.size - (chunkEndLineExclusive - chunkStartLine) + editedLines.size)
        if (chunkStartLine > 0) updated.addAll(docLines.subList(0, chunkStartLine))
        updated.addAll(editedLines)
        if (chunkEndLineExclusive < docLines.size) updated.addAll(docLines.subList(chunkEndLineExclusive, docLines.size))
        docLines = updated
        chunkEndLineExclusive = chunkStartLine + editedLines.size
        savedChunkText = fieldValue.text
        if (dirtyChunk) docLinesModified = true
        return updated
    }

    fun switchToTextChunk(targetChunkIdx: Int) {
        val merged = commitActiveChunkIntoDoc()
        val safeChunk = targetChunkIdx.coerceIn(0, ((merged.size + EDIT_CHUNK_LINES - 1) / EDIT_CHUNK_LINES - 1).coerceAtLeast(0))
        loadChunkWindow(merged, safeChunk * EDIT_CHUNK_LINES)
    }

    fun loadHexPage(targetPage: Int, forceTextAsHex: Boolean = true) {
        val safePage = targetPage.coerceIn(0, hexTotalPages - 1)
        scope.launch {
            loaded = false
            loadStatus = "Loading Hex page ${safePage + 1}..."
            val outcome = withContext(Dispatchers.IO) {
                val f = File(resolvedLocalPath)
                if (!f.exists()) return@withContext null
                val offset = safePage.toLong() * HEX_PAGE_BYTES
                val slice = BinaryHexCodec.readFileSlice(f, offset, HEX_PAGE_BYTES)
                val formatted = BinaryHexCodec.formatPage(slice, offset)
                Triple(formatted, slice.size, formatted.split('\n'))
            }
            if (outcome != null) {
                val (formatted, sliceLen, lines) = outcome
                hexMode = forceTextAsHex
                hexPageIndex = safePage
                hexOriginalSliceLen = sliceLen
                docLines = lines
                savedFullText = formatted
                savedChunkText = formatted
                docLinesModified = false
                chunkStartLine = 0
                chunkEndLineExclusive = lines.size
                fieldValue = TextFieldValue(formatted)
                undoStack.clear()
                redoStack.clear()
            }
            loaded = true
        }
    }

    fun initialLoad(forceRawHex: Boolean? = null) {
        scope.launch {
            loaded = false
            loadError = null
            loadStatus = "Reading file..."

            val outcome = withContext(Dispatchers.IO) {
                val actual = if (path.startsWith("content://")) {
                    // External content:// URIs are copied cleanly by ExternalIntentRouter or resolved below
                    val tmpExt = File(ctx.cacheDir, "ext_open_${System.nanoTime()}_${name.replace('/', '_')}")
                    try {
                        ctx.contentResolver.openInputStream(android.net.Uri.parse(path))?.use { ins ->
                            FileOutputStream(tmpExt).use { out -> ins.copyTo(out) }
                        }
                    } catch (_: Throwable) {
                    }
                    tmpExt
                } else {
                    PrivilegedFs.materializeForRead(path, ctx.cacheDir)
                }

                if (!actual.exists() || actual.isDirectory) {
                    return@withContext EditorLoadOutcome(error = "Could not read file")
                }

                val size = actual.length()
                val sample = ByteArray(4096)
                val readSample = BufferedInputStream(FileInputStream(actual)).use { it.read(sample).coerceAtLeast(0) }

                // 1) Check Android Binary XML (AXML) inside APK / AndroidManifest / res XML
                val isAxml = forceRawHex != true && size <= 4L * 1024 * 1024 && AxmlDecoder.isBinaryXml(sample.copyOf(readSample))
                if (isAxml) {
                    withContext(Dispatchers.Main) { loadStatus = "Decoding Android Binary XML..." }
                    val rawBytes = actual.readBytes()
                    val decodedXml = withContext(Dispatchers.Default) { AxmlDecoder.decode(rawBytes) }
                    if (decodedXml != null) {
                        val lines = withContext(Dispatchers.Default) { decodedXml.split('\n') }
                        return@withContext EditorLoadOutcome(
                            docLines = lines,
                            fullText = decodedXml,
                            fileSize = size,
                            isAxmlDecoded = true,
                            isHexMode = false,
                            resolvedLocalPath = actual.absolutePath
                        )
                    }
                }

                // 2) Binary / Hex detection
                val shouldHex = forceRawHex ?: BinaryHexCodec.looksBinary(sample, readSample)
                if (shouldHex) {
                    withContext(Dispatchers.Main) { loadStatus = "Preparing Hex view..." }
                    val slice = BinaryHexCodec.readFileSlice(actual, 0L, HEX_PAGE_BYTES)
                    val formatted = withContext(Dispatchers.Default) { BinaryHexCodec.formatPage(slice, 0L) }
                    val lines = withContext(Dispatchers.Default) { formatted.split('\n') }
                    return@withContext EditorLoadOutcome(
                        docLines = lines,
                        fullText = formatted,
                        fileSize = size,
                        isHexMode = true,
                        hexPageText = formatted,
                        hexRawSliceLen = slice.size,
                        resolvedLocalPath = actual.absolutePath
                    )
                }

                // 3) Standard UTF-8 Text / Code (up to 25 MB, instant virtualized view + smooth chunks)
                if (size > 25L * 1024 * 1024) {
                    // Automatically view huge text files in safe paged Hex/Slice mode
                    val slice = BinaryHexCodec.readFileSlice(actual, 0L, HEX_PAGE_BYTES)
                    val formatted = withContext(Dispatchers.Default) { BinaryHexCodec.formatPage(slice, 0L) }
                    return@withContext EditorLoadOutcome(
                        docLines = formatted.split('\n'),
                        fullText = formatted,
                        fileSize = size,
                        isHexMode = true,
                        hexPageText = formatted,
                        hexRawSliceLen = slice.size,
                        resolvedLocalPath = actual.absolutePath
                    )
                }

                withContext(Dispatchers.Main) { loadStatus = "Indexing lines..." }
                val text = actual.readText(Charsets.UTF_8)
                val lines = withContext(Dispatchers.Default) { text.split('\n') }
                EditorLoadOutcome(
                    docLines = lines,
                    fullText = text,
                    fileSize = size,
                    isHexMode = false,
                    resolvedLocalPath = actual.absolutePath
                )
            }

            loadError = outcome.error
            resolvedLocalPath = outcome.resolvedLocalPath.ifEmpty { path }
            fileSizeBytes = outcome.fileSize
            isAxmlDecoded = outcome.isAxmlDecoded
            hexMode = outcome.isHexMode
            hexPageIndex = 0
            hexOriginalSliceLen = outcome.hexRawSliceLen
            docLines = outcome.docLines
            savedFullText = outcome.fullText
            docLinesModified = false
            if (outcome.isHexMode) {
                chunkStartLine = 0
                chunkEndLineExclusive = outcome.docLines.size
                savedChunkText = outcome.hexPageText
                fieldValue = TextFieldValue(outcome.hexPageText)
                undoStack.clear()
                redoStack.clear()
            } else {
                loadChunkWindow(outcome.docLines, 0)
            }
            loaded = true
        }
    }

    LaunchedEffect(path) {
        initialLoad(forceRawHex = null)
    }

    val findMatchLines by remember(docLines, findQuery) {
        derivedStateOf {
            if (findQuery.isEmpty()) emptyList()
            else buildList {
                for (i in docLines.indices) {
                    if (docLines[i].contains(findQuery, ignoreCase = true)) add(i)
                }
            }
        }
    }

    fun jumpToFindHit(hitOrdinal: Int) {
        if (findMatchLines.isEmpty()) return
        val safeOrd = ((hitOrdinal % findMatchLines.size) + findMatchLines.size) % findMatchLines.size
        activeMatchIndex = safeOrd
        val targetLine = findMatchLines[safeOrd]
        if (editMode) {
            if (!hexMode && (targetLine < chunkStartLine || targetLine >= chunkEndLineExclusive)) {
                val targetChunk = targetLine / EDIT_CHUNK_LINES
                switchToTextChunk(targetChunk)
            }
        } else {
            scope.launch {
                viewListState.animateScrollToItem(targetLine.coerceAtLeast(0))
            }
        }
    }

    fun requestExit() {
        if (isDirty) {
            showUnsavedDialog = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = true) {
        requestExit()
    }

    var lastHistoryTime by remember { mutableLongStateOf(0L) }
    fun updateTextWithHistory(nextValue: TextFieldValue) {
        if (nextValue.text != fieldValue.text) {
            val now = System.currentTimeMillis()
            val lenDiff = kotlin.math.abs(nextValue.text.length - fieldValue.text.length)
            if (undoStack.isEmpty() || now - lastHistoryTime > 450L || lenDiff > 6) {
                if (undoStack.lastOrNull() != fieldValue.text) {
                    undoStack.add(fieldValue.text)
                    if (undoStack.size > 40) undoStack.removeAt(0)
                }
                lastHistoryTime = now
            }
            redoStack.clear()
        }
        fieldValue = nextValue
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.removeAt(undoStack.lastIndex)
        redoStack.add(fieldValue.text)
        fieldValue = TextFieldValue(prev, TextRange(prev.length))
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val next = redoStack.removeAt(redoStack.lastIndex)
        undoStack.add(fieldValue.text)
        fieldValue = TextFieldValue(next, TextRange(next.length))
    }

    fun saveFile(exitAfter: Boolean = false) {
        if (isSaving) return
        isSaving = true
        val currentHex = hexMode
        val editedChunk = fieldValue.text
        val curHexPage = hexPageIndex
        val curSliceLen = hexOriginalSliceLen

        scope.launch {
            val saveMsgResult = withContext(Dispatchers.IO) {
                val tmpOut = File(ctx.cacheDir, "save_tmp_${System.nanoTime()}")
                try {
                    if (currentHex) {
                        val patchedBytes = try {
                            BinaryHexCodec.parseHexText(editedChunk)
                        } catch (e: IllegalArgumentException) {
                            return@withContext Result.failure<String>(e)
                        }
                        val srcFile = File(resolvedLocalPath)
                        if (!srcFile.exists()) {
                            return@withContext Result.failure<String>(IllegalStateException("Source file missing"))
                        }
                        val offset = curHexPage.toLong() * HEX_PAGE_BYTES
                        BinaryHexCodec.patchByteSliceToFile(srcFile, tmpOut, offset, curSliceLen, patchedBytes)
                    } else {
                        val merged = withContext(Dispatchers.Main) { commitActiveChunkIntoDoc() }
                        val joined = merged.joinToString("\n")
                        BufferedWriter(OutputStreamWriter(FileOutputStream(tmpOut), Charsets.UTF_8)).use { w ->
                            w.write(joined)
                        }
                    }

                    // 1) Inside ZIP / JAR / APK container -> repack directly into the archive!
                    val arcPath = targetInfo?.archivePath
                    val arcEntry = targetInfo?.archiveEntryPath
                    if (!arcPath.isNullOrBlank() && !arcEntry.isNullOrBlank()) {
                        ArchiveHelper.replaceEntryInZip(arcPath, arcEntry, tmpOut, ctx.cacheDir)
                        // Also refresh materialized local copy
                        val localF = File(resolvedLocalPath)
                        if (localF.parentFile?.exists() == true) {
                            FileInputStream(tmpOut).use { ins ->
                                FileOutputStream(localF).use { out -> ins.copyTo(out) }
                            }
                        }
                        val isApkArchive = FileUtils.ext(arcPath) in setOf("apk", "apks", "xapk", "apkm", "aab")
                        val msg = if (isApkArchive) {
                            "Saved inside ${File(arcPath).name} (re-sign APK before installing)"
                        } else {
                            "Saved inside ${File(arcPath).name}"
                        }
                        return@withContext Result.success(msg)
                    }

                    // 2) External File Manager URI write-back
                    val extUri = targetInfo?.sourceUri
                    val localTarget = File(path)
                    if (extUri != null && (path.startsWith("content://") || path.startsWith(ctx.cacheDir.absolutePath))) {
                        val wroteUri = try {
                            val os = ctx.contentResolver.openOutputStream(extUri, "wt")
                                ?: ctx.contentResolver.openOutputStream(extUri, "w")
                            if (os != null) {
                                os.use { out ->
                                    FileInputStream(tmpOut).use { ins -> ins.copyTo(out) }
                                    out.flush()
                                }
                                // Keep local cache copy synced
                                val cacheCopy = File(resolvedLocalPath)
                                if (cacheCopy.exists()) {
                                    FileInputStream(tmpOut).use { ins -> FileOutputStream(cacheCopy).use { out -> ins.copyTo(out) } }
                                }
                                true
                            } else {
                                false
                            }
                        } catch (_: Throwable) {
                            false
                        }
                        if (wroteUri) {
                            return@withContext Result.success("Saved: $name")
                        }
                        // Fallback if external provider gave read-only URI: save copy in Download/Cryndal_Edited
                        val fallbackDir = File(FileUtils.publicDir(Environment.DIRECTORY_DOWNLOADS), "Cryndal_Edited")
                        fallbackDir.mkdirs()
                        val copyOut = FileUtils.uniqueFile(File(fallbackDir, name))
                        FileInputStream(tmpOut).use { ins -> FileOutputStream(copyOut).use { out -> ins.copyTo(out) } }
                        return@withContext Result.success("Source URI read-only — saved copy to Download/Cryndal_Edited/${copyOut.name}")
                    }

                    // 3) Direct / Root / Shizuku file on storage
                    val needsPriv = PrivilegedFs.isAndroidDataOrObb(path) ||
                        RootHelper.isSystemPath(path) ||
                        !localTarget.canWrite()
                    if (needsPriv) {
                        val ok = PrivilegedFs.writeBackFromFile(tmpOut, path)
                        if (!ok) {
                            return@withContext Result.failure<String>(IllegalStateException("Permission denied (check Root/Shizuku)"))
                        }
                    } else {
                        FileInputStream(tmpOut).use { ins ->
                            FileOutputStream(localTarget).use { out -> ins.copyTo(out) }
                        }
                    }
                    // Also update resolvedLocalPath if different
                    if (resolvedLocalPath != localTarget.absolutePath) {
                        val rf = File(resolvedLocalPath)
                        if (rf.exists()) {
                            FileInputStream(tmpOut).use { ins -> FileOutputStream(rf).use { out -> ins.copyTo(out) } }
                        }
                    }
                    Result.success("Saved: $name")
                } catch (e: Throwable) {
                    Result.failure<String>(e)
                } finally {
                    tmpOut.delete()
                }
            }

            isSaving = false
            saveMsgResult.onSuccess { msg ->
                savedChunkText = fieldValue.text
                docLinesModified = false
                if (currentHex) {
                    fileSizeBytes = File(resolvedLocalPath).let { if (it.exists()) it.length() else fileSizeBytes }
                } else {
                    savedFullText = docLines.joinToString("\n")
                }
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                if (exitAfter) onBack()
            }.onFailure { err ->
                Toast.makeText(ctx, "Save failed: ${err.message ?: "Write error"}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun insertSnippet(snippet: String) {
        val sel = fieldValue.selection
        val start = minOf(sel.start, sel.end).coerceIn(0, fieldValue.text.length)
        val end = maxOf(sel.start, sel.end).coerceIn(0, fieldValue.text.length)
        val updated = fieldValue.text.replaceRange(start, end, snippet)
        val cursorOffset = if (snippet == "{}" || snippet == "()" || snippet == "[]" || snippet == "\"\"" || snippet == "<>") {
            start + 1
        } else {
            start + snippet.length
        }
        updateTextWithHistory(TextFieldValue(updated, TextRange(cursorOffset)))
    }

    val activeLang = if (hexMode) CodeLang.HEX else detectedLang

    // Debounced off-main-thread syntax highlighting for Edit Mode so typing NEVER drops a frame!
    var highlightedChunk by remember { mutableStateOf(AnnotatedString("")) }
    LaunchedEffect(fieldValue.text, activeLang, syntaxPalette, findQuery, editMode) {
        if (!editMode) return@LaunchedEffect
        val textSnapshot = fieldValue.text
        if (textSnapshot.length > 48_000) {
            highlightedChunk = AnnotatedString(textSnapshot)
            return@LaunchedEffect
        }
        delay(85L)
        val styled = withContext(Dispatchers.Default) {
            highlightCode(
                text = textSnapshot,
                lang = activeLang,
                palette = syntaxPalette,
                findQuery = findQuery
            )
        }
        highlightedChunk = styled
    }

    val visualTransformation = remember(highlightedChunk, fieldValue.text) {
        VisualTransformation { input ->
            val annotated = if (highlightedChunk.text == input.text) {
                highlightedChunk
            } else {
                AnnotatedString(input.text)
            }
            TransformedText(annotated, OffsetMapping.Identity)
        }
    }

    val gutterNumbers by remember(fieldValue.text, chunkStartLine) {
        derivedStateOf {
            val count = if (fieldValue.text.isEmpty()) 1 else fieldValue.text.count { it == '\n' } + 1
            buildString(count * 5) {
                for (i in 0 until count) {
                    append(chunkStartLine + i + 1)
                    if (i < count - 1) append('\n')
                }
            }
        }
    }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.bg)
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, top = 6.dp, end = 10.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { requestExit() },
                        modifier = Modifier.size(48.dp).testTag("editor_back_button")
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_back),
                            contentDescription = "Back",
                            tint = c.iconDefault,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                        Text(
                            text = if (isDirty) "* $name" else name,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val modePrefix = when {
                            hexMode -> "Hex Editor"
                            isAxmlDecoded -> "Decoded AXML"
                            targetInfo?.forceTextModeLabel != null -> targetInfo.forceTextModeLabel
                            else -> activeLang.label
                        }
                        val subInfo = buildString {
                            append(modePrefix)
                            append(" • ")
                            append(if (hexMode) "Page ${hexPageIndex + 1}/$hexTotalPages" else "$totalLines lines")
                            if (fileSizeBytes > 0L) append(" • ${FileUtils.formatSize(fileSizeBytes)}")
                            targetInfo?.archivePath?.let { append(" • In ${File(it).name}") }
                            if (isDirty) append(" • Unsaved")
                        }
                        Text(
                            text = subInfo,
                            fontSize = 11.sp,
                            color = if (isDirty) c.orange else c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Toggle Edit / Read
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (editMode) c.blue.copy(alpha = 0.16f) else c.card)
                            .border(1.dp, if (editMode) c.blue else c.divider, RoundedCornerShape(16.dp))
                            .clickable(enabled = loaded && loadError == null) {
                                if (editMode) {
                                    commitActiveChunkIntoDoc()
                                } else {
                                    highlightedChunk = AnnotatedString(fieldValue.text)
                                }
                                editMode = !editMode
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("editor_mode_toggle")
                    ) {
                        Text(
                            text = if (editMode) "Editing" else "Edit",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (editMode) c.blue else c.textPrimary
                        )
                    }

                    Spacer(Modifier.width(6.dp))

                    if (editMode) {
                        PillButton(
                            label = if (isSaving) "Saving..." else "Save",
                            color = if (isDirty && !isSaving) c.teal else c.grayBlue,
                            onClick = { saveFile(exitAfter = false) },
                            modifier = Modifier.testTag("text_save_button")
                        )
                    } else {
                        PillButton(
                            label = "Copy",
                            color = c.teal,
                            onClick = {
                                val textToCopy = if (hexMode) fieldValue.text else docLines.take(5000).joinToString("\n")
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText(name, textToCopy))
                                Toast.makeText(ctx, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("text_copy_button")
                        )
                    }
                }

                // Compact action toolbar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EditorChip(
                        label = if (showFindBar) "Find ▲" else "Find / Replace",
                        active = showFindBar,
                        onClick = { showFindBar = !showFindBar },
                        testTag = "editor_find_toggle"
                    )
                    EditorChip(
                        label = if (hexMode) "Switch: Text" else "Switch: Hex",
                        active = hexMode,
                        enabled = loaded && !isDirty,
                        onClick = { initialLoad(forceRawHex = !hexMode) },
                        testTag = "editor_hex_toggle"
                    )
                    if (editMode) {
                        EditorChip(
                            label = "Undo (${undoStack.size})",
                            enabled = undoStack.isNotEmpty(),
                            onClick = { undo() },
                            testTag = "editor_undo"
                        )
                        EditorChip(
                            label = "Redo (${redoStack.size})",
                            enabled = redoStack.isNotEmpty(),
                            onClick = { redo() },
                            testTag = "editor_redo"
                        )
                    }
                    EditorChip(
                        label = if (wordWrap) "Wrap: ON" else "Wrap: OFF",
                        active = wordWrap,
                        onClick = { wordWrap = !wordWrap },
                        testTag = "editor_wrap_toggle"
                    )
                    EditorChip(
                        label = "A-",
                        enabled = fontSizeSp > 11,
                        onClick = { fontSizeSp = (fontSizeSp - 1).coerceAtLeast(11) },
                        testTag = "editor_font_minus"
                    )
                    EditorChip(
                        label = "${fontSizeSp}sp",
                        onClick = { fontSizeSp = 14 },
                        testTag = "editor_font_reset"
                    )
                    EditorChip(
                        label = "A+",
                        enabled = fontSizeSp < 22,
                        onClick = { fontSizeSp = (fontSizeSp + 1).coerceAtMost(22) },
                        testTag = "editor_font_plus"
                    )
                }

                // Paging bar for Huge Text Chunks or Binary Hex Pages
                if (loaded && loadError == null && (hexMode && hexTotalPages > 1 || editMode && isChunkedTextMode)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.card)
                            .border(1.dp, c.divider, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        if (hexMode) {
                            val startOff = hexPageIndex.toLong() * HEX_PAGE_BYTES
                            val endOff = (startOff + hexOriginalSliceLen - 1).coerceAtLeast(startOff)
                            EditorChip(
                                label = "◀ Prev",
                                enabled = hexPageIndex > 0 && !isDirty,
                                onClick = { loadHexPage(hexPageIndex - 1) }
                            )
                            Text(
                                text = String.format(Locale.US, "Page %d/%d  (0x%X–0x%X)", hexPageIndex + 1, hexTotalPages, startOff, endOff),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = c.textSecondary
                            )
                            EditorChip(
                                label = "Next ▶",
                                enabled = hexPageIndex < hexTotalPages - 1 && !isDirty,
                                onClick = { loadHexPage(hexPageIndex + 1) }
                            )
                        } else {
                            EditorChip(
                                label = "◀ Prev $EDIT_CHUNK_LINES",
                                enabled = currentChunkIndex > 0,
                                onClick = { switchToTextChunk(currentChunkIndex - 1) }
                            )
                            Text(
                                text = "Lines ${chunkStartLine + 1}–$chunkEndLineExclusive of $totalLines",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.teal
                            )
                            EditorChip(
                                label = "Next $EDIT_CHUNK_LINES ▶",
                                enabled = currentChunkIndex < totalChunks - 1,
                                onClick = { switchToTextChunk(currentChunkIndex + 1) }
                            )
                        }
                    }
                }

                // Collapsible Find & Replace bar
                AnimatedVisibility(visible = showFindBar) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.card)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = findQuery,
                                onValueChange = {
                                    findQuery = it
                                    activeMatchIndex = 0
                                },
                                placeholder = { Text("Find...", fontSize = 12.sp) },
                                singleLine = true,
                                textStyle = TextStyle(fontSize = 13.sp, color = c.textPrimary),
                                modifier = Modifier.weight(1f).testTag("editor_find_input")
                            )
                            Text(
                                text = if (findMatchLines.isEmpty()) "0/0" else "${(activeMatchIndex % findMatchLines.size) + 1}/${findMatchLines.size}",
                                fontSize = 12.sp,
                                color = c.textSecondary,
                                modifier = Modifier.widthIn(min = 38.dp),
                                textAlign = TextAlign.Center
                            )
                            EditorChip(
                                label = "▲",
                                enabled = findMatchLines.isNotEmpty(),
                                onClick = { jumpToFindHit(activeMatchIndex - 1) }
                            )
                            EditorChip(
                                label = "▼",
                                enabled = findMatchLines.isNotEmpty(),
                                onClick = { jumpToFindHit(activeMatchIndex + 1) }
                            )
                        }
                        if (editMode) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = replaceQuery,
                                    onValueChange = { replaceQuery = it },
                                    placeholder = { Text("Replace in section...", fontSize = 12.sp) },
                                    singleLine = true,
                                    textStyle = TextStyle(fontSize = 13.sp, color = c.textPrimary),
                                    modifier = Modifier.weight(1f).testTag("editor_replace_input")
                                )
                                EditorChip(
                                    label = "Replace",
                                    enabled = findQuery.isNotEmpty() && fieldValue.text.contains(findQuery, ignoreCase = true),
                                    onClick = {
                                        val idx = fieldValue.text.indexOf(findQuery, ignoreCase = true)
                                        if (idx >= 0) {
                                            val updated = fieldValue.text.replaceRange(idx, idx + findQuery.length, replaceQuery)
                                            updateTextWithHistory(TextFieldValue(updated, TextRange(idx + replaceQuery.length)))
                                        }
                                    }
                                )
                                EditorChip(
                                    label = "All",
                                    enabled = findQuery.isNotEmpty() && fieldValue.text.contains(findQuery, ignoreCase = true),
                                    onClick = {
                                        val updated = fieldValue.text.replace(findQuery, replaceQuery, ignoreCase = true)
                                        updateTextWithHistory(TextFieldValue(updated))
                                        Toast.makeText(ctx, "Replaced matches in current section", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (editMode && loaded && loadError == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.card)
                        .navigationBarsPadding()
                        .imePadding()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val snippets = if (hexMode) {
                        listOf("00 " to "00 ", "FF " to "FF ", "90 " to "90 ", "7F " to "7F ", "0A " to "0A ")
                    } else {
                        listOf(
                            "Tab" to "    ",
                            "{ }" to "{}",
                            "( )" to "()",
                            "[ ]" to "[]",
                            "< >" to "<>",
                            "\" \"" to "\"\"",
                            ";" to ";",
                            "=" to " = ",
                            ":" to ": ",
                            "//" to "// ",
                            "#" to "# "
                        )
                    }
                    for ((label, value) in snippets) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.bg)
                                .border(1.dp, c.divider, RoundedCornerShape(8.dp))
                                .clickable { insertSnippet(value) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary
                            )
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .then(if (editMode) Modifier else Modifier.navigationBarsPadding())
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            if (loaded && loadError == null && (isAxmlDecoded || hexMode || targetInfo?.archivePath != null)) {
                val bannerText = when {
                    isAxmlDecoded -> "Decoded Android Binary XML (AXML) — clean XML preview & edit"
                    hexMode && targetInfo?.archivePath != null -> "Hex Byte Editor (inside ${File(targetInfo.archivePath).name}) — tap Edit to patch bytes & Save"
                    hexMode -> "Paged Hex & ASCII Editor — zero-lag byte editing for binaries"
                    targetInfo?.archivePath != null -> "Editing inside archive (${File(targetInfo.archivePath).name}) — Save updates archive directly"
                    else -> ""
                }
                if (bannerText.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.teal.copy(alpha = 0.13f))
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = bannerText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.teal,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.card)
                    .border(1.dp, c.divider, RoundedCornerShape(14.dp))
            ) {
                when {
                    !loaded -> {
                        CodeEditorLoadingSkeleton(
                            fileName = name,
                            statusLabel = loadStatus
                        )
                    }
                    loadError != null -> {
                        Text(
                            text = loadError ?: "Error",
                            color = c.red,
                            fontSize = 14.sp,
                            modifier = Modifier.align(Alignment.Center).padding(20.dp)
                        )
                    }
                    else -> {
                        val lineHeightSp = (fontSizeSp + 6).sp
                        val codeStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = fontSizeSp.sp,
                            lineHeight = lineHeightSp,
                            color = c.textPrimary
                        )
                        val gutterDigits = totalLines.toString().length.coerceAtLeast(3)
                        val gutterWidth = (gutterDigits * 9 + 16).dp

                        if (editMode) {
                            // Zero-lag Edit Surface (no IntrinsicSize.Min!)
                            val vScroll = rememberScrollState()
                            val hScroll = rememberScrollState()
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(vScroll)
                            ) {
                                Text(
                                    text = gutterNumbers,
                                    style = TextStyle(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = fontSizeSp.sp,
                                        lineHeight = lineHeightSp,
                                        color = c.sectionHeader,
                                        textAlign = TextAlign.End
                                    ),
                                    modifier = Modifier
                                        .width(gutterWidth)
                                        .background(c.bg.copy(alpha = 0.55f))
                                        .padding(horizontal = 6.dp, vertical = 12.dp)
                                )
                                val editorModifier = Modifier
                                    .weight(1f)
                                    .then(if (wordWrap) Modifier else Modifier.horizontalScroll(hScroll))
                                    .padding(12.dp)
                                BasicTextField(
                                    value = fieldValue,
                                    onValueChange = { updateTextWithHistory(it) },
                                    textStyle = codeStyle,
                                    cursorBrush = SolidColor(c.teal),
                                    visualTransformation = visualTransformation,
                                    modifier = editorModifier
                                        .widthIn(min = 320.dp)
                                        .testTag("text_editor_field")
                                )
                            }
                        } else {
                            // Virtualized 120fps LazyColumn Read/Browse Mode (tap any line to jump into Edit!)
                            val hScroll = rememberScrollState()
                            SelectionContainer(modifier = Modifier.fillMaxSize()) {
                                LazyColumn(
                                    state = viewListState,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsIndexed(
                                        items = docLines,
                                        key = { index, _ -> index }
                                    ) { idx, lineText ->
                                        val isActiveFind = findMatchLines.getOrNull(activeMatchIndex) == idx
                                        val styledLine = remember(lineText, activeLang, syntaxPalette, findQuery, isActiveFind) {
                                            highlightCode(
                                                text = lineText,
                                                lang = activeLang,
                                                palette = syntaxPalette,
                                                findQuery = findQuery,
                                                activeMatchCharOffset = if (isActiveFind) 0 else -1
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(if (isActiveFind) syntaxPalette.matchBg.copy(alpha = 0.22f) else Color.Transparent)
                                                .clickable {
                                                    if (!hexMode) {
                                                        loadChunkWindow(docLines, idx)
                                                    } else {
                                                        highlightedChunk = AnnotatedString(fieldValue.text)
                                                    }
                                                    editMode = true
                                                }
                                        ) {
                                            Text(
                                                text = if (hexMode) String.format(Locale.US, "%d", idx + 1) else "${idx + 1}",
                                                style = TextStyle(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = fontSizeSp.sp,
                                                    lineHeight = lineHeightSp,
                                                    color = c.sectionHeader,
                                                    textAlign = TextAlign.End
                                                ),
                                                modifier = Modifier
                                                    .width(gutterWidth)
                                                    .background(c.bg.copy(alpha = 0.55f))
                                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .then(if (wordWrap) Modifier.weight(1f) else Modifier.weight(1f).horizontalScroll(hScroll))
                                                    .padding(horizontal = 10.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = styledLine,
                                                    style = codeStyle,
                                                    softWrap = wordWrap,
                                                    maxLines = if (wordWrap) Int.MAX_VALUE else 1
                                                )
                                            }
                                        }
                                    }
                                    item { Spacer(Modifier.height(24.dp)) }
                                }
                            }
                        }

                        if (isSaving) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(c.bg.copy(alpha = 0.94f))
                                    .border(1.dp, c.teal, RoundedCornerShape(16.dp))
                                    .padding(horizontal = 22.dp, vertical = 14.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    CircularProgressIndicator(color = c.teal, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                                    Text("Saving changes...", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            title = { Text("Unsaved changes") },
            text = { Text("Save changes to '$name' before closing?") },
            confirmButton = {
                TextButton(onClick = {
                    showUnsavedDialog = false
                    saveFile(exitAfter = true)
                }) {
                    Text("Save", color = c.teal, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showUnsavedDialog = false
                        onBack()
                    }) {
                        Text("Discard", color = c.red)
                    }
                    TextButton(onClick = { showUnsavedDialog = false }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}
