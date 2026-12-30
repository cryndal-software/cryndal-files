/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

enum class ExternalOpenKind { VIDEO, AUDIO, IMAGE, ARCHIVE }

data class ExternalOpenRequest(
    val kind: ExternalOpenKind,
    val pathOrUri: String,
    val displayName: String,
    val nonce: Long
)

/**
 * Classifies and resolves external ACTION_VIEW intents routed through
 * Cryndal Player, Cryndal Image, and Cryndal Archive activity aliases.
 */
object ExternalIntentRouter {

    private val _pending = MutableStateFlow<ExternalOpenRequest?>(null)
    val pending: StateFlow<ExternalOpenRequest?> = _pending.asStateFlow()

    fun isViewIntent(intent: Intent?): Boolean {
        return intent?.action == Intent.ACTION_VIEW && intent.data != null
    }

    fun consumePending() {
        _pending.value = null
    }

    suspend fun ingest(context: Context, intent: Intent) {
        val uri = intent.data ?: return
        val alias = intent.component?.className.orEmpty()
        val rawMime = (intent.type ?: runCatching { context.contentResolver.getType(uri) }.getOrNull())
            ?.lowercase(Locale.US)
            .orEmpty()

        val displayName = withContext(Dispatchers.IO) { resolveDisplayName(context, uri) }
        val kind = classifyKind(alias, rawMime, displayName) ?: return

        val resolvedTarget = withContext(Dispatchers.IO) {
            when (kind) {
                ExternalOpenKind.VIDEO, ExternalOpenKind.AUDIO -> {
                    if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                        uri.path!!
                    } else {
                        uri.toString()
                    }
                }
                ExternalOpenKind.IMAGE, ExternalOpenKind.ARCHIVE -> {
                    if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                        uri.path!!
                    } else {
                        copyUriToCache(context, uri, displayName, kind)
                    }
                }
            }
        } ?: return

        _pending.value = ExternalOpenRequest(
            kind = kind,
            pathOrUri = resolvedTarget,
            displayName = displayName,
            nonce = System.nanoTime()
        )
    }

    private fun classifyKind(alias: String, mime: String, name: String): ExternalOpenKind? {
        return when {
            alias.endsWith("CryndalImageAlias") || mime.startsWith("image/") || FileUtils.isImageName(name) ->
                ExternalOpenKind.IMAGE
            alias.endsWith("CryndalArchiveAlias") || isArchiveMime(mime) || FileUtils.isSupportedArchiveName(name) ->
                ExternalOpenKind.ARCHIVE
            mime.startsWith("audio/") || mime == "application/ogg" || mime == "application/x-flac" || FileUtils.isAudioName(name) ->
                ExternalOpenKind.AUDIO
            mime.startsWith("video/") || mime == "application/x-matroska" || mime.contains("realmedia") || FileUtils.isVideoName(name) ->
                ExternalOpenKind.VIDEO
            alias.endsWith("CryndalPlayerAlias") ->
                if (FileUtils.isAudioName(name)) ExternalOpenKind.AUDIO else ExternalOpenKind.VIDEO
            else -> null
        }
    }

    private fun isArchiveMime(mime: String): Boolean {
        return mime == "application/zip" ||
            mime == "application/x-zip" ||
            mime == "application/x-zip-compressed" ||
            mime == "application/x-7z-compressed" ||
            mime == "application/vnd.rar" ||
            mime == "application/x-rar-compressed" ||
            mime == "application/x-tar" ||
            mime == "application/gzip" ||
            mime == "application/x-gzip" ||
            mime == "application/x-bzip2" ||
            mime == "application/x-xz" ||
            mime == "application/x-compressed"
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = c.getString(idx)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "media_file"
    }

    private fun copyUriToCache(context: Context, uri: Uri, displayName: String, kind: ExternalOpenKind): String? {
        return try {
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val folder = File(context.cacheDir, if (kind == ExternalOpenKind.IMAGE) "ext_images" else "ext_archives")
            if (!folder.exists()) folder.mkdirs()
            val out = File(folder, "${System.currentTimeMillis()}_$safeName")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(out).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                    }
                }
            } ?: return null
            out.absolutePath
        } catch (_: Throwable) {
            null
        }
    }
}
