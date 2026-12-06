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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.text.SpanStyle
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
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.PrivilegedFs
import com.cryndal.files.data.RootHelper
import com.cryndal.files.ui.components.PillButton
import com.cryndal.files.ui.theme.LocalCryndalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.Locale

private enum class CodeLang(val label: String) {
    KOTLIN("Kotlin"),
    JAVA("Java"),
    PYTHON("Python"),
    JS_TS("JS / TS"),
    C_CPP("C / C++"),
    RUST("Rust"),
    GO("Go"),
    DART("Dart"),
    XML_HTML("XML / HTML"),
    JSON("JSON"),
    CSS("CSS"),
    SQL("SQL"),
    SHELL("Shell"),
    YAML("YAML / TOML"),
    MARKDOWN("Markdown"),
    PLAIN("Text")
}

private fun detectLanguage(fileName: String): CodeLang {
    val ext = FileUtils.ext(fileName)
    val lower = fileName.lowercase(Locale.US)
    return when (ext) {
        "kt", "kts" -> CodeLang.KOTLIN
        "java", "groovy", "gradle", "scala" -> CodeLang.JAVA
        "py", "pyw" -> CodeLang.PYTHON
        "js", "mjs", "cjs", "jsx", "ts", "tsx", "vue", "svelte" -> CodeLang.JS_TS
        "c", "cpp", "cc", "cxx", "h", "hpp", "hh", "cs" -> CodeLang.C_CPP
        "rs" -> CodeLang.RUST
        "go" -> CodeLang.GO
        "dart" -> CodeLang.DART
        "xml", "xsl", "xsd", "svg", "html", "htm", "xhtml" -> CodeLang.XML_HTML
        "json", "jsonc", "json5" -> CodeLang.JSON
        "css", "scss", "sass", "less" -> CodeLang.CSS
        "sql" -> CodeLang.SQL
        "sh", "bash", "zsh", "fish", "bat", "cmd", "ps1" -> CodeLang.SHELL
        "yml", "yaml", "toml", "ini", "conf", "cfg", "properties", "env" -> CodeLang.YAML
        "md", "markdown" -> CodeLang.MARKDOWN
        else -> when {
            lower == "dockerfile" || lower == "makefile" || lower == "gradlew" -> CodeLang.SHELL
            lower.endsWith("gradle") -> CodeLang.JAVA
            else -> CodeLang.PLAIN
        }
    }
}

private data class SyntaxPalette(
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val tagOrKey: Color,
    val annotation: Color,
    val matchBg: Color,
    val activeMatchBg: Color
)

private val cKeywords = setOf(
    "fun", "val", "var", "class", "interface", "object", "enum", "sealed", "data", "open",
    "abstract", "override", "private", "public", "protected", "internal", "companion",
    "package", "import", "return", "if", "else", "when", "for", "while", "do", "try", "catch",
    "finally", "throw", "throws", "void", "int", "long", "double", "float", "boolean", "bool",
    "char", "byte", "short", "const", "final", "static", "struct", "typedef", "switch", "case",
    "default", "break", "continue", "new", "this", "super", "null", "true", "false", "nil",
    "suspend", "inline", "lateinit", "by", "in", "is", "as", "out", "reified", "typealias",
    "function", "let", "async", "await", "export", "from", "extends", "implements", "fn", "pub",
    "mut", "use", "mod", "impl", "match", "def", "elif", "except", "pass", "lambda", "with",
    "yield", "self", "None", "True", "False", "SELECT", "FROM", "WHERE", "INSERT", "INTO",
    "VALUES", "UPDATE", "SET", "DELETE", "CREATE", "TABLE", "DROP", "ALTER", "JOIN", "ON",
    "GROUP", "ORDER", "BY", "LIMIT", "AS", "AND", "OR", "NOT", "NULL", "select", "from",
    "where", "insert", "into", "values", "update", "set", "delete", "create", "table", "drop"
)

private fun highlightCode(
    text: String,
    lang: CodeLang,
    palette: SyntaxPalette,
    findQuery: String,
    activeMatchIndex: Int
): AnnotatedString {
    if (text.length > 220_000) {
        return AnnotatedString(text)
    }
    val builder = AnnotatedString.Builder(text)
    val len = text.length
    val hashCommentLang = lang == CodeLang.PYTHON || lang == CodeLang.SHELL || lang == CodeLang.YAML
    val slashCommentLang = lang != CodeLang.MARKDOWN && lang != CodeLang.PLAIN

    var i = 0
    while (i < len) {
        val ch = text[i]

        // XML / HTML comments <!-- ... -->
        if (lang == CodeLang.XML_HTML && ch == '<' && i + 3 < len && text.startsWith("<!--", i)) {
            val end = text.indexOf("-->", i + 4).let { if (it < 0) len else it + 3 }
            builder.addStyle(SpanStyle(color = palette.comment), i, end)
            i = end
            continue
        }

        // Line comments // or # or --
        if ((slashCommentLang && ch == '/' && i + 1 < len && text[i + 1] == '/') ||
            (hashCommentLang && ch == '#') ||
            (lang == CodeLang.SQL && ch == '-' && i + 1 < len && text[i + 1] == '-')
        ) {
            val nl = text.indexOf('\n', i)
            val end = if (nl < 0) len else nl
            builder.addStyle(SpanStyle(color = palette.comment), i, end)
            i = end
            continue
        }

        // Block comments /* ... */
        if (slashCommentLang && ch == '/' && i + 1 < len && text[i + 1] == '*') {
            val end = text.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
            builder.addStyle(SpanStyle(color = palette.comment), i, end)
            i = end
            continue
        }

        // Strings "..." or '...' or `...`
        if (ch == '"' || ch == '\'' || ch == '`') {
            val quote = ch
            var j = i + 1
            while (j < len) {
                val c2 = text[j]
                if (c2 == '\\') {
                    j += 2
                    continue
                }
                if (c2 == quote) {
                    j++
                    break
                }
                if (c2 == '\n' && quote != '`') break
                j++
            }
            val styleColor = if (lang == CodeLang.JSON && j < len) {
                var k = j
                while (k < len && (text[k] == ' ' || text[k] == '\t')) k++
                if (k < len && text[k] == ':') palette.tagOrKey else palette.string
            } else {
                palette.string
            }
            builder.addStyle(SpanStyle(color = styleColor), i, j.coerceAtMost(len))
            i = j
            continue
        }

        // Annotations @Something
        if (ch == '@' && i + 1 < len && (text[i + 1].isLetter() || text[i + 1] == '_')) {
            var j = i + 1
            while (j < len && (text[j].isLetterOrDigit() || text[j] == '_')) j++
            builder.addStyle(SpanStyle(color = palette.annotation), i, j)
            i = j
            continue
        }

        // XML / HTML tag name <tag or </tag
        if (lang == CodeLang.XML_HTML && ch == '<') {
            var j = i + 1
            if (j < len && text[j] == '/') j++
            val startTag = j
            while (j < len && (text[j].isLetterOrDigit() || text[j] == ':' || text[j] == '-' || text[j] == '_')) j++
            if (j > startTag) {
                builder.addStyle(SpanStyle(color = palette.tagOrKey, fontWeight = FontWeight.SemiBold), startTag, j)
            }
            i = j
            continue
        }

        // Numbers
        if (ch.isDigit() && (i == 0 || (!text[i - 1].isLetterOrDigit() && text[i - 1] != '_'))) {
            var j = i + 1
            while (j < len && (text[j].isLetterOrDigit() || text[j] == '.' || text[j] == '_')) j++
            builder.addStyle(SpanStyle(color = palette.number), i, j)
            i = j
            continue
        }

        // Identifiers / Keywords
        if (ch.isLetter() || ch == '_') {
            var j = i + 1
            while (j < len && (text[j].isLetterOrDigit() || text[j] == '_')) j++
            val word = text.substring(i, j)
            if (word in cKeywords && lang != CodeLang.PLAIN && lang != CodeLang.MARKDOWN) {
                builder.addStyle(
                    SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold),
                    i,
                    j
                )
            }
            i = j
            continue
        }

        i++
    }

    // Highlight search matches
    if (findQuery.isNotEmpty()) {
        var idx = 0
        var matchOrdinal = 0
        while (idx < len) {
            val found = text.indexOf(findQuery, idx, ignoreCase = true)
            if (found < 0) break
            val end = found + findQuery.length
            val bg = if (matchOrdinal == activeMatchIndex) palette.activeMatchBg else palette.matchBg
            builder.addStyle(SpanStyle(background = bg, color = Color.Black), found, end)
            matchOrdinal++
            idx = found + findQuery.length.coerceAtLeast(1)
        }
    }

    return builder.toAnnotatedString()
}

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

    val lang = remember(name) { detectLanguage(name) }

    var loaded by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isBinaryWarning by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(initialEdit) }
    var wordWrap by remember { mutableStateOf(false) }
    var fontSizeSp by remember { mutableIntStateOf(14) }
    var savedContent by remember { mutableStateOf("") }
    var fieldValue by remember { mutableStateOf(TextFieldValue("")) }

    val undoStack = remember { mutableStateListOf<String>() }
    val redoStack = remember { mutableStateListOf<String>() }

    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var activeMatchIndex by remember { mutableIntStateOf(0) }
    var showUnsavedDialog by remember { mutableStateOf(false) }

    val isDirty by remember {
        derivedStateOf { loaded && loadError == null && fieldValue.text != savedContent }
    }

    val matchOffsets by remember(fieldValue.text, findQuery) {
        derivedStateOf {
            if (findQuery.isEmpty()) emptyList()
            else buildList {
                var idx = 0
                val src = fieldValue.text
                while (idx < src.length) {
                    val found = src.indexOf(findQuery, idx, ignoreCase = true)
                    if (found < 0) break
                    add(found)
                    idx = found + findQuery.length.coerceAtLeast(1)
                }
            }
        }
    }

    val lineCount by remember(fieldValue.text) {
        derivedStateOf {
            if (fieldValue.text.isEmpty()) 1 else fieldValue.text.count { it == '\n' } + 1
        }
    }

    LaunchedEffect(path) {
        loaded = false
        loadError = null
        isBinaryWarning = false
        val result = withContext(Dispatchers.IO) {
            val f = File(path)
            val actual = PrivilegedFs.materializeForRead(path, ctx.cacheDir)
            if (!actual.exists() || actual.isDirectory) {
                Triple<String?, String?, Boolean>(null, "Could not read file", false)
            } else if (actual.length() > 5L * 1024 * 1024) {
                Triple<String?, String?, Boolean>(
                    null,
                    "File too large for editor (${FileUtils.formatSize(actual.length())}). Max 5 MB.",
                    false
                )
            } else {
                try {
                    val sample = ByteArray(4096)
                    val readSample = BufferedInputStream(FileInputStream(actual)).use { it.read(sample) }
                    var hasNul = false
                    for (k in 0 until readSample) {
                        if (sample[k] == 0.toByte()) {
                            hasNul = true
                            break
                        }
                    }
                    val text = actual.readText(Charsets.UTF_8)
                    Triple<String?, String?, Boolean>(text, null, hasNul)
                } catch (e: Exception) {
                    Triple<String?, String?, Boolean>(null, "Error reading file: ${e.message ?: f.name}", false)
                }
            }
        }
        val (text, err, bin) = result
        loadError = err
        isBinaryWarning = bin
        val safeText = text ?: ""
        savedContent = safeText
        fieldValue = TextFieldValue(safeText)
        undoStack.clear()
        redoStack.clear()
        loaded = true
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

    fun updateTextWithHistory(nextValue: TextFieldValue) {
        if (nextValue.text != fieldValue.text) {
            if (undoStack.lastOrNull() != fieldValue.text) {
                undoStack.add(fieldValue.text)
                if (undoStack.size > 60) undoStack.removeAt(0)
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
        val toWrite = fieldValue.text
        scope.launch(Dispatchers.IO) {
            val err = try {
                val target = File(path)
                val needsPriv = PrivilegedFs.isAndroidDataOrObb(path) ||
                    RootHelper.isSystemPath(path) ||
                    !target.canWrite()
                if (needsPriv) {
                    val tmp = File(ctx.cacheDir, "edit_tmp_${System.nanoTime()}")
                    BufferedWriter(
                        OutputStreamWriter(FileOutputStream(tmp), Charsets.UTF_8)
                    ).use { w -> w.write(toWrite) }
                    val ok = PrivilegedFs.writeBackFromFile(tmp, path)
                    tmp.delete()
                    if (!ok) "Permission denied (check R/W mount or Root/Shizuku)" else null
                } else {
                    BufferedWriter(
                        OutputStreamWriter(FileOutputStream(target), Charsets.UTF_8)
                    ).use { w -> w.write(toWrite) }
                    null
                }
            } catch (e: Exception) {
                e.message ?: "Write error"
            }
            withContext(Dispatchers.Main) {
                if (err == null) {
                    savedContent = toWrite
                    Toast.makeText(ctx, "Saved: $name", Toast.LENGTH_SHORT).show()
                    if (exitAfter) onBack()
                } else {
                    Toast.makeText(ctx, "Save failed: $err", Toast.LENGTH_SHORT).show()
                }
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

    val highlightedText = remember(fieldValue.text, lang, syntaxPalette, findQuery, activeMatchIndex) {
        highlightCode(
            text = fieldValue.text,
            lang = lang,
            palette = syntaxPalette,
            findQuery = findQuery,
            activeMatchIndex = activeMatchIndex
        )
    }

    val visualTransformation = remember(highlightedText) {
        VisualTransformation {
            TransformedText(highlightedText, OffsetMapping.Identity)
        }
    }

    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()

    val lineNumbersText by remember(lineCount) {
        derivedStateOf {
            buildString {
                for (n in 1..lineCount) {
                    append(n)
                    if (n < lineCount) append('\n')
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
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val fileSz = remember(path, savedContent) {
                            val f = File(path)
                            if (f.exists()) FileUtils.formatSize(f.length()) else "?"
                        }
                        Text(
                            text = "${lang.label}  •  $lineCount lines  •  $fileSz" + if (isDirty) "  •  Unsaved" else "",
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
                            .clickable { editMode = !editMode }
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
                            label = "Save",
                            color = if (isDirty) c.teal else c.grayBlue,
                            onClick = { saveFile(exitAfter = false) },
                            modifier = Modifier.testTag("text_save_button")
                        )
                    } else {
                        PillButton(
                            label = "Copy",
                            color = c.teal,
                            onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText(name, fieldValue.text))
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
                                text = if (matchOffsets.isEmpty()) "0/0" else "${(activeMatchIndex % matchOffsets.size) + 1}/${matchOffsets.size}",
                                fontSize = 12.sp,
                                color = c.textSecondary,
                                modifier = Modifier.widthIn(min = 38.dp),
                                textAlign = TextAlign.Center
                            )
                            EditorChip(
                                label = "▲",
                                enabled = matchOffsets.isNotEmpty(),
                                onClick = {
                                    if (matchOffsets.isNotEmpty()) {
                                        activeMatchIndex = (activeMatchIndex - 1 + matchOffsets.size) % matchOffsets.size
                                    }
                                }
                            )
                            EditorChip(
                                label = "▼",
                                enabled = matchOffsets.isNotEmpty(),
                                onClick = {
                                    if (matchOffsets.isNotEmpty()) {
                                        activeMatchIndex = (activeMatchIndex + 1) % matchOffsets.size
                                    }
                                }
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
                                    placeholder = { Text("Replace with...", fontSize = 12.sp) },
                                    singleLine = true,
                                    textStyle = TextStyle(fontSize = 13.sp, color = c.textPrimary),
                                    modifier = Modifier.weight(1f).testTag("editor_replace_input")
                                )
                                EditorChip(
                                    label = "Replace",
                                    enabled = matchOffsets.isNotEmpty() && findQuery.isNotEmpty(),
                                    onClick = {
                                        if (matchOffsets.isNotEmpty()) {
                                            val idx = matchOffsets[activeMatchIndex.coerceIn(0, matchOffsets.lastIndex)]
                                            val updated = fieldValue.text.replaceRange(
                                                idx,
                                                idx + findQuery.length,
                                                replaceQuery
                                            )
                                            updateTextWithHistory(TextFieldValue(updated, TextRange(idx + replaceQuery.length)))
                                        }
                                    }
                                )
                                EditorChip(
                                    label = "All",
                                    enabled = matchOffsets.isNotEmpty() && findQuery.isNotEmpty(),
                                    onClick = {
                                        val updated = fieldValue.text.replace(findQuery, replaceQuery, ignoreCase = true)
                                        updateTextWithHistory(TextFieldValue(updated))
                                        Toast.makeText(ctx, "Replaced ${matchOffsets.size} matches", Toast.LENGTH_SHORT).show()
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
                    val snippets = listOf(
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
            if (isBinaryWarning && loaded && loadError == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.orange.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "This file looks binary — editing and saving may corrupt it.",
                        fontSize = 12.sp,
                        color = c.orange,
                        modifier = Modifier.weight(1f)
                    )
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
                        CircularProgressIndicator(
                            color = c.teal,
                            modifier = Modifier.align(Alignment.Center)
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
                        val gutterDigits = lineCount.toString().length.coerceAtLeast(2)
                        val gutterWidth = (gutterDigits * 9 + 18).dp

                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(vScroll)
                                .height(IntrinsicSize.Min)
                        ) {
                            // Line numbers gutter
                            Text(
                                text = lineNumbersText,
                                style = TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = fontSizeSp.sp,
                                    lineHeight = lineHeightSp,
                                    color = c.sectionHeader,
                                    textAlign = TextAlign.End
                                ),
                                modifier = Modifier
                                    .width(gutterWidth)
                                    .background(c.bg.copy(alpha = 0.65f))
                                    .padding(horizontal = 6.dp, vertical = 12.dp)
                            )

                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(c.divider)
                            )

                            val codeContainerModifier = Modifier
                                .weight(1f)
                                .then(if (wordWrap) Modifier else Modifier.horizontalScroll(hScroll))
                                .padding(12.dp)

                            if (editMode) {
                                BasicTextField(
                                    value = fieldValue,
                                    onValueChange = { updateTextWithHistory(it) },
                                    textStyle = codeStyle,
                                    cursorBrush = SolidColor(c.teal),
                                    visualTransformation = visualTransformation,
                                    modifier = codeContainerModifier
                                        .widthIn(min = 320.dp)
                                        .testTag("text_editor_field")
                                )
                            } else {
                                SelectionContainer(modifier = codeContainerModifier) {
                                    Text(
                                        text = highlightedText,
                                        style = codeStyle
                                    )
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

@Composable
private fun EditorChip(
    label: String,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    testTag: String? = null
) {
    val c = LocalCryndalColors.current
    val bg = when {
        !enabled -> c.card.copy(alpha = 0.5f)
        active -> c.teal.copy(alpha = 0.16f)
        else -> c.card
    }
    val border = if (active && enabled) c.teal else c.divider
    val fg = when {
        !enabled -> c.textSecondary.copy(alpha = 0.45f)
        active -> c.teal
        else -> c.textPrimary
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = fg,
            maxLines = 1
        )
    }
}
