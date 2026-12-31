/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryndal.files.data.FileUtils
import com.cryndal.files.ui.theme.LocalCryndalColors
import java.util.Locale

internal enum class CodeLang(val label: String) {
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
    HEX("Hex"),
    PLAIN("Text")
}

internal fun detectLanguage(fileName: String): CodeLang {
    val ext = FileUtils.ext(fileName)
    val lower = fileName.lowercase(Locale.US)
    return when (ext) {
        "kt", "kts" -> CodeLang.KOTLIN
        "java", "groovy", "gradle", "scala", "smali", "aidl" -> CodeLang.JAVA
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
        "yml", "yaml", "toml", "ini", "conf", "cfg", "properties", "env",
        "sf", "mf", "textproto", "prototxt", "pbtxt", "proto", "pro", "proguard" -> CodeLang.YAML
        "md", "markdown" -> CodeLang.MARKDOWN
        else -> when {
            lower == "dockerfile" || lower == "makefile" || lower == "gradlew" -> CodeLang.SHELL
            lower == "manifest.mf" || lower == "cert.sf" -> CodeLang.YAML
            lower.endsWith("gradle") -> CodeLang.JAVA
            else -> CodeLang.PLAIN
        }
    }
}

internal data class SyntaxPalette(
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

internal fun highlightCode(
    text: String,
    lang: CodeLang,
    palette: SyntaxPalette,
    findQuery: String,
    activeMatchCharOffset: Int = -1
): AnnotatedString {
    if (text.isEmpty()) return AnnotatedString("")
    if (text.length > 48_000) {
        // Safety cap: keep giant chunks zero-lag; still highlight active find matches
        if (findQuery.isEmpty()) return AnnotatedString(text)
        val b = AnnotatedString.Builder(text)
        applyFindHighlights(b, text, findQuery, palette, activeMatchCharOffset)
        return b.toAnnotatedString()
    }
    val builder = AnnotatedString.Builder(text)
    val len = text.length

    if (lang == CodeLang.HEX) {
        var lineStart = 0
        while (lineStart < len) {
            val nl = text.indexOf('\n', lineStart)
            val lineEnd = if (nl < 0) len else nl
            val colon = text.indexOf(':', lineStart)
            if (colon in (lineStart + 1) until lineEnd) {
                builder.addStyle(SpanStyle(color = palette.tagOrKey, fontWeight = FontWeight.SemiBold), lineStart, colon + 1)
                val pipe = text.indexOf('|', colon + 1)
                if (pipe in (colon + 1) until lineEnd) {
                    builder.addStyle(SpanStyle(color = palette.number), colon + 1, pipe)
                    builder.addStyle(SpanStyle(color = palette.string), pipe, lineEnd)
                }
            }
            lineStart = lineEnd + 1
        }
        applyFindHighlights(builder, text, findQuery, palette, activeMatchCharOffset)
        return builder.toAnnotatedString()
    }

    val hashCommentLang = lang == CodeLang.PYTHON || lang == CodeLang.SHELL || lang == CodeLang.YAML
    val slashCommentLang = lang != CodeLang.MARKDOWN && lang != CodeLang.PLAIN

    var i = 0
    while (i < len) {
        val ch = text[i]

        if (lang == CodeLang.XML_HTML && ch == '<' && i + 3 < len && text.startsWith("<!--", i)) {
            val end = text.indexOf("-->", i + 4).let { if (it < 0) len else it + 3 }
            builder.addStyle(SpanStyle(color = palette.comment), i, end)
            i = end
            continue
        }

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

        if (slashCommentLang && ch == '/' && i + 1 < len && text[i + 1] == '*') {
            val end = text.indexOf("*/", i + 2).let { if (it < 0) len else it + 2 }
            builder.addStyle(SpanStyle(color = palette.comment), i, end)
            i = end
            continue
        }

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

        if (ch == '@' && i + 1 < len && (text[i + 1].isLetter() || text[i + 1] == '_')) {
            var j = i + 1
            while (j < len && (text[j].isLetterOrDigit() || text[j] == '_')) j++
            builder.addStyle(SpanStyle(color = palette.annotation), i, j)
            i = j
            continue
        }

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

        if (ch.isDigit() && (i == 0 || (!text[i - 1].isLetterOrDigit() && text[i - 1] != '_'))) {
            var j = i + 1
            while (j < len && (text[j].isLetterOrDigit() || text[j] == '.' || text[j] == '_')) j++
            builder.addStyle(SpanStyle(color = palette.number), i, j)
            i = j
            continue
        }

        if (ch.isLetter() || ch == '_') {
            var j = i + 1
            while (j < len && (text[j].isLetterOrDigit() || text[j] == '_')) j++
            val word = text.substring(i, j)
            if (word in cKeywords && lang != CodeLang.PLAIN && lang != CodeLang.MARKDOWN) {
                builder.addStyle(SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold), i, j)
            } else if (lang == CodeLang.YAML && j < len && text[j] == ':') {
                builder.addStyle(SpanStyle(color = palette.tagOrKey, fontWeight = FontWeight.SemiBold), i, j)
            }
            i = j
            continue
        }

        i++
    }

    applyFindHighlights(builder, text, findQuery, palette, activeMatchCharOffset)
    return builder.toAnnotatedString()
}

private fun applyFindHighlights(
    builder: AnnotatedString.Builder,
    text: String,
    findQuery: String,
    palette: SyntaxPalette,
    activeMatchCharOffset: Int
) {
    if (findQuery.isEmpty()) return
    var idx = 0
    val len = text.length
    var count = 0
    while (idx < len && count < 400) {
        val found = text.indexOf(findQuery, idx, ignoreCase = true)
        if (found < 0) break
        val end = found + findQuery.length
        val bg = if (found == activeMatchCharOffset) palette.activeMatchBg else palette.matchBg
        builder.addStyle(SpanStyle(background = bg, color = Color.Black), found, end)
        count++
        idx = found + findQuery.length.coerceAtLeast(1)
    }
}

@Composable
internal fun CodeEditorLoadingSkeleton(
    fileName: String,
    statusLabel: String
) {
    val c = LocalCryndalColors.current
    val transition = rememberInfiniteTransition(label = "editor_shimmer")
    val shift by transition.animateFloat(
        initialValue = -300f,
        targetValue = 1100f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_x"
    )
    val shimmerBrush = Brush.linearGradient(
        colors = listOf(
            c.divider.copy(alpha = 0.28f),
            c.teal.copy(alpha = 0.24f),
            c.blue.copy(alpha = 0.20f),
            c.divider.copy(alpha = 0.28f)
        ),
        start = Offset(shift - 220f, 0f),
        end = Offset(shift + 220f, 140f)
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                color = c.teal,
                strokeWidth = 2.8.dp,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = statusLabel,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textPrimary
                )
                Text(
                    text = fileName,
                    fontSize = 11.sp,
                    color = c.textSecondary,
                    maxLines = 1
                )
            }
        }

        LinearProgressIndicator(
            color = c.teal,
            trackColor = c.divider.copy(alpha = 0.45f),
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
        )

        Spacer(Modifier.height(4.dp))

        val widths = listOf(0.55f, 0.88f, 0.72f, 0.94f, 0.42f, 0.81f, 0.67f, 0.90f, 0.48f, 0.76f, 0.62f, 0.84f)
        widths.forEach { w ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .width(24.dp)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(shimmerBrush)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(w)
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(shimmerBrush)
                )
            }
        }
    }
}

@Composable
internal fun EditorChip(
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
