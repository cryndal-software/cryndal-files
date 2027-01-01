/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.regex.Pattern

data class UpdateInfo(
    val version: String,
    val apkUrl: String?,
    val changelog: String? = null
)

/**
 * Looks at GitHub for a newer release of Cryndal Files using /releases/latest
 * redirect and /releases.atom feed (avoiding api.github.com rate limits).
 */
object UpdateChecker {

    const val REPO = "https://github.com/cryndal-software/cryndal-files"
    private const val ATOM = "$REPO/releases.atom"
    private const val UA = "Mozilla/5.0 (Linux; Android 13) CryndalFiles"

    private val TAG = Pattern.compile("releases/tag/([A-Za-z0-9._-]+)")
    private val APK_LINK = Pattern.compile("href=\"([^\"]+\\.apk)\"", Pattern.CASE_INSENSITIVE)
    private val ATOM_ENTRY = Pattern.compile("<entry\\b[^>]*>(.*?)</entry>", Pattern.DOTALL or Pattern.CASE_INSENSITIVE)
    private val ATOM_CONTENT = Pattern.compile("<content\\b[^>]*>(.*?)</content>", Pattern.DOTALL or Pattern.CASE_INSENSITIVE)
    private val MARKDOWN_BODY_OPEN = Pattern.compile("<div\\b[^>]*class=\"[^\"]*\\bmarkdown-body\\b[^\"]*\"[^>]*>", Pattern.CASE_INSENSITIVE)
    private val DIV_TOKEN = Pattern.compile("<(/?)div\\b[^>]*>", Pattern.CASE_INSENSITIVE)
    private val NUMERIC_ENTITY = Pattern.compile("&#(x?[0-9a-fA-F]+);")

    fun currentVersion(ctx: Context): String {
        return try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
        } catch (_: Exception) {
            "0"
        }
    }

    suspend fun check(ctx: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            var atomXml: String? = null
            var tag = tagFromRedirect()
            if (tag == null) {
                atomXml = get(ATOM)
                tag = atomXml?.let { firstTag(it) }
            }
            if (tag != null) {
                val clean = tag.replaceFirst(Regex("^[vV]"), "").trim()
                if (newer(clean, currentVersion(ctx))) {
                    val apkUrl = apkFor(tag)
                    val changelog = changelogFor(tag, atomXml)
                    return@withContext UpdateInfo(clean, apkUrl, changelog)
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun tagFromRedirect(): String? {
        var cn: HttpURLConnection? = null
        return try {
            var url = "$REPO/releases/latest"
            for (i in 0 until 6) {
                cn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 10000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", UA)
                }
                val code = cn.responseCode
                if (code in 300..399) {
                    val loc = cn.getHeaderField("Location")
                    cn.disconnect()
                    cn = null
                    if (loc == null) return null
                    url = URL(URL(url), loc).toString()
                    continue
                }
                return if (code == 200) firstTag(url) else null
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            cn?.disconnect()
        }
    }

    private fun firstTag(text: String): String? {
        val m = TAG.matcher(text)
        return if (m.find()) m.group(1) else null
    }

    private fun apkFor(tag: String): String? {
        val body = get("$REPO/releases/expanded_assets/$tag") ?: return null
        val m = APK_LINK.matcher(body)
        if (m.find()) {
            var href = m.group(1) ?: return null
            if (href.startsWith("/")) href = "https://github.com$href"
            return href
        }
        return null
    }

    private fun changelogFor(tag: String, cachedAtom: String?): String? {
        val atom = cachedAtom ?: get(ATOM)
        val fromAtom = atom?.let { parseAtomChangelog(it, tag) }
        if (!fromAtom.isNullOrBlank()) return fromAtom
        val page = get("$REPO/releases/tag/$tag") ?: return null
        return parseReleasePageChangelog(page)
    }

    internal fun parseAtomChangelog(xml: String, tag: String): String? {
        val tagPattern = Pattern.compile("releases/tag/" + Pattern.quote(tag) + "(?![A-Za-z0-9._-])")
        val entryMatcher = ATOM_ENTRY.matcher(xml)
        while (entryMatcher.find()) {
            val entry = entryMatcher.group(1) ?: continue
            if (!tagPattern.matcher(entry).find()) continue
            val contentMatcher = ATOM_CONTENT.matcher(entry)
            if (contentMatcher.find()) {
                val raw = contentMatcher.group(1) ?: continue
                val unescaped = decodeEntities(raw)
                val formatted = htmlToPlainText(unescaped)
                if (formatted.isNotBlank() && !formatted.equals("No content.", ignoreCase = true)) {
                    return formatted
                }
            }
        }
        return null
    }

    internal fun parseReleasePageChangelog(html: String): String? {
        val openMatcher = MARKDOWN_BODY_OPEN.matcher(html)
        if (!openMatcher.find()) return null
        val startIdx = openMatcher.end()
        val tokenMatcher = DIV_TOKEN.matcher(html)
        tokenMatcher.region(startIdx, html.length)
        var depth = 1
        var endIdx = -1
        while (tokenMatcher.find()) {
            val isClosing = tokenMatcher.group(1) == "/"
            depth += if (isClosing) -1 else 1
            if (depth == 0) {
                endIdx = tokenMatcher.start()
                break
            }
        }
        if (endIdx <= startIdx) return null
        val inner = html.substring(startIdx, endIdx)
        val formatted = htmlToPlainText(inner)
        return formatted.takeIf { it.isNotBlank() && !it.equals("No content.", ignoreCase = true) }
    }

    internal fun htmlToPlainText(html: String): String {
        var text = html
            .replace(Regex("(?is)<(script|style)\\b[^>]*>.*?</\\1>"), "")
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)<li\\b[^>]*>\\s*"), "\n• ")
            .replace(Regex("(?i)</li>"), "")
            .replace(Regex("(?i)<h[1-6]\\b[^>]*>"), "\n\n")
            .replace(Regex("(?i)</h[1-6]>"), "\n")
            .replace(Regex("(?i)</(p|div|ul|ol|pre|blockquote|tr)>"), "\n\n")
            .replace(Regex("(?s)<[^>]+>"), "")
        text = decodeEntities(text)
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        val cleanedLines = text.split('\n').map { line ->
            line.replace('\u00A0', ' ')
                .replace(Regex("[ \\t]+"), " ")
                .trim()
        }
        return cleanedLines.joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun decodeEntities(input: String): String {
        val m = NUMERIC_ENTITY.matcher(input)
        val sb = StringBuffer()
        while (m.find()) {
            val token = m.group(1) ?: continue
            val codePoint = try {
                if (token.startsWith("x", ignoreCase = true)) {
                    token.substring(1).toInt(16)
                } else {
                    token.toInt(10)
                }
            } catch (_: NumberFormatException) {
                -1
            }
            val replacement = if (codePoint in 1..Character.MAX_CODE_POINT) {
                String(Character.toChars(codePoint))
            } else {
                m.group(0) ?: ""
            }
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement))
        }
        m.appendTail(sb)
        return sb.toString()
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }

    private fun get(url: String): String? {
        var cn: HttpURLConnection? = null
        return try {
            var u = url
            for (i in 0 until 6) {
                cn = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 15000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", UA)
                }
                val code = cn.responseCode
                if (code in 300..399) {
                    val loc = cn.getHeaderField("Location")
                    cn.disconnect()
                    cn = null
                    if (loc == null) return null
                    u = URL(URL(u), loc).toString()
                    continue
                }
                if (code != 200) return null
                return cn.inputStream.use { input ->
                    val bos = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        bos.write(buf, 0, n)
                    }
                    bos.toString("UTF-8")
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            cn?.disconnect()
        }
    }

    fun newer(a: String?, b: String?): Boolean {
        val x = parts(a)
        val y = parts(b)
        val max = maxOf(x.size, y.size)
        for (i in 0 until max) {
            val p = if (i < x.size) x[i] else 0
            val q = if (i < y.size) y[i] else 0
            if (p != q) return p > q
        }
        return !prerelease(a) && prerelease(b)
    }

    private fun prerelease(v: String?): Boolean =
        v != null && v.trim().lowercase(Locale.US).contains("-")

    private fun parts(v: String?): IntArray {
        if (v == null) return IntArray(0)
        val clean = v.trim().lowercase(Locale.US).replace(Regex("[^0-9.]"), "")
        if (clean.isEmpty()) return IntArray(0)
        val bits = clean.split(".")
        return IntArray(bits.size) { i -> bits[i].toIntOrNull() ?: 0 }
    }
}
