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
    val apkUrl: String?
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

    fun currentVersion(ctx: Context): String {
        return try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
        } catch (_: Exception) {
            "0"
        }
    }

    suspend fun check(ctx: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val tag = tagFromRedirect() ?: tagFromAtom()
            if (tag != null) {
                val clean = tag.replaceFirst(Regex("^[vV]"), "").trim()
                if (newer(clean, currentVersion(ctx))) {
                    return@withContext UpdateInfo(clean, apkFor(tag))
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

    private fun tagFromAtom(): String? = get(ATOM)?.let { firstTag(it) }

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
