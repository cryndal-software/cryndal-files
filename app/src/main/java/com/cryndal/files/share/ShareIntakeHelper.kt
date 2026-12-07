/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Resolves incoming ACTION_SEND and ACTION_SEND_MULTIPLE intents from any external Android app
 * into ready-to-transfer ShareQueuedItems.
 */
object ShareIntakeHelper {

    val pendingExternalItems = MutableStateFlow<List<ShareQueuedItem>>(emptyList())
    val pendingExternalNonce = MutableStateFlow(0L)

    fun isShareIntent(intent: Intent?): Boolean {
        val action = intent?.action ?: return false
        return action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE
    }

    suspend fun ingestIntent(context: Context, intent: Intent?): List<ShareQueuedItem> = withContext(Dispatchers.IO) {
        if (!isShareIntent(intent) || intent == null) return@withContext emptyList()
        val uris = LinkedHashSet<Uri>()

        if (intent.action == Intent.ACTION_SEND) {
            extractSingleUri(intent)?.let { uris.add(it) }
        } else if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            extractMultipleUris(intent).forEach { uris.add(it) }
        }

        intent.clipData?.let { cd ->
            for (i in 0 until cd.itemCount) {
                cd.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }

        val intakeDir = File(context.cacheDir, "shared_intake").apply { mkdirs() }
        // Clean intake files older than 12 hours
        val cutoff = System.currentTimeMillis() - 12L * 3600L * 1000L
        intakeDir.listFiles()?.forEach { old ->
            if (old.lastModified() < cutoff) old.delete()
        }

        val items = ArrayList<ShareQueuedItem>()
        for (uri in uris) {
            resolveUriToItem(context, uri, intakeDir)?.let { items.add(it) }
        }

        if (items.isEmpty()) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
            if (!sharedText.isNullOrBlank()) {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val name = "Shared_$stamp.txt"
                val txtFile = File(intakeDir, name)
                txtFile.writeText(sharedText, Charsets.UTF_8)
                items.add(
                    ShareQueuedItem(
                        id = "ext:${txtFile.absolutePath}",
                        displayName = name,
                        sendFileName = name,
                        path = txtFile.absolutePath,
                        sizeBytes = txtFile.length(),
                        kind = ShareItemKind.EXTERNAL
                    )
                )
            }
        }

        if (items.isNotEmpty()) {
            pendingExternalItems.value = items
            pendingExternalNonce.value = System.currentTimeMillis()
        }
        items
    }

    fun consumePendingExternalItems(): List<ShareQueuedItem> {
        val current = pendingExternalItems.value
        if (current.isNotEmpty()) {
            pendingExternalItems.value = emptyList()
        }
        return current
    }

    @Suppress("DEPRECATION")
    private fun extractSingleUri(intent: Intent): Uri? {
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractMultipleUris(intent: Intent): List<Uri> {
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
        } else {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM) ?: emptyList()
        }
    }

    private fun resolveUriToItem(context: Context, uri: Uri, intakeDir: File): ShareQueuedItem? {
        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            val f = File(path)
            if (f.exists() && f.canRead()) {
                return ShareQueuedItem(
                    id = "file:${f.absolutePath}",
                    displayName = f.name,
                    sendFileName = f.name,
                    path = f.absolutePath,
                    sizeBytes = f.length(),
                    kind = ShareItemKind.FILE
                )
            }
        }

        val resolver = context.contentResolver
        var displayName: String? = null
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) displayName = c.getString(idx)
                }
            }
        } catch (_: Throwable) {}

        val fallbackExt = resolver.getType(uri)?.substringAfter('/')?.substringBefore(';')?.takeIf {
            it.isNotBlank() && it != "*" && it != "octet-stream"
        }
        val cleanName = (displayName ?: uri.lastPathSegment ?: "shared_${System.currentTimeMillis()}")
            .replace('/', '_')
            .replace('\\', '_')
            .trim()
            .let { base ->
                if (base.contains('.') || fallbackExt == null) base else "$base.$fallbackExt"
            }

        val dest = uniqueFile(intakeDir, cleanName)
        return try {
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out, 64 * 1024)
                }
            } ?: return null
            ShareQueuedItem(
                id = "ext:${dest.absolutePath}",
                displayName = cleanName,
                sendFileName = cleanName,
                path = dest.absolutePath,
                sizeBytes = dest.length(),
                kind = ShareItemKind.EXTERNAL
            )
        } catch (_: Throwable) {
            dest.delete()
            null
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        val first = File(dir, name)
        if (!first.exists()) return first
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        for (i in 1..999) {
            val f = File(dir, "$base ($i)$ext")
            if (!f.exists()) return f
        }
        return File(dir, "${System.currentTimeMillis()}_$name")
    }
}
