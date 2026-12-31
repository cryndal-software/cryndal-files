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

enum class ExternalOpenKind {
    VIDEO,
    AUDIO,
    IMAGE,
    ARCHIVE,
    APK,
    APK_INSTALLER,
    CODE_EDITOR,
    TEXT_EDITOR
}

data class ExternalOpenRequest(
    val kind: ExternalOpenKind,
    val pathOrUri: String,
    val displayName: String,
    val nonce: Long
)

/**
 * Classifies and resolves external ACTION_VIEW / ACTION_EDIT intents routed through
 * Cryndal Player, Cryndal Image, Cryndal Archive, Cryndal Code Editor,
 * Cryndal Text Editor, Cryndal Installer, and Cryndal APK Inspector activity aliases.
 */
object ExternalIntentRouter {

    private val _pending = MutableStateFlow<ExternalOpenRequest?>(null)
    val pending: StateFlow<ExternalOpenRequest?> = _pending.asStateFlow()

    fun isViewIntent(intent: Intent?): Boolean {
        val action = intent?.action
        return (action == Intent.ACTION_VIEW || action == Intent.ACTION_EDIT) && intent.data != null
    }

    fun consumePending() {
        _pending.value = null
    }

    suspend fun ingest(context: Context, intent: Intent) {
        val uri = intent.data ?: return
        val alias = intent.component?.className.orEmpty()
        val action = intent.action
        val rawMime = (intent.type ?: runCatching { context.contentResolver.getType(uri) }.getOrNull())
            ?.lowercase(Locale.US)
            .orEmpty()

        val displayName = withContext(Dispatchers.IO) { resolveDisplayName(context, uri) }
        val kind = classifyKind(alias, action, rawMime, displayName) ?: return

        val resolvedTarget = withContext(Dispatchers.IO) {
            when (kind) {
                ExternalOpenKind.VIDEO, ExternalOpenKind.AUDIO -> {
                    if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                        uri.path!!
                    } else {
                        uri.toString()
                    }
                }
                ExternalOpenKind.IMAGE, ExternalOpenKind.ARCHIVE, ExternalOpenKind.APK -> {
                    if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                        uri.path!!
                    } else {
                        copyUriToCache(context, uri, displayName, kind, rawMime)
                    }
                }
                ExternalOpenKind.APK_INSTALLER -> {
                    if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                        uri.path!!
                    } else {
                        copyUriToCache(context, uri, displayName, kind, rawMime)
                    }
                }
                ExternalOpenKind.CODE_EDITOR, ExternalOpenKind.TEXT_EDITOR -> {
                    val directPath = if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                        uri.path!!
                    } else {
                        copyUriToCache(context, uri, displayName, kind, rawMime)
                    }
                    if (!directPath.isNullOrBlank()) {
                        CodeEditorTargetSession.put(
                            directPath,
                            CodeEditorTargetInfo(
                                sourceUri = if (uri.scheme == "content") uri else null,
                                forceTextModeLabel = if (kind == ExternalOpenKind.TEXT_EDITOR) "Text Editor" else null
                            )
                        )
                    }
                    directPath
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

    private fun classifyKind(alias: String, action: String?, mime: String, name: String): ExternalOpenKind? {
        return when {
            alias.endsWith("CryndalInstallerAlias") ->
                ExternalOpenKind.APK_INSTALLER

            alias.endsWith("CryndalApkInspectorAlias") ||
                mime == "application/vnd.android.package-archive" ||
                mime == "application/apks" ||
                mime == "application/xapk" ||
                mime == "application/apkm" ||
                mime == "application/vnd.android.apkm" ||
                FileUtils.isApkName(name) ||
                FileUtils.ext(name) in setOf("apks", "xapk", "apkm", "aab") ->
                ExternalOpenKind.APK

            alias.endsWith("CryndalTextEditorAlias") ->
                ExternalOpenKind.TEXT_EDITOR

            alias.endsWith("CryndalCodeEditorAlias") ->
                ExternalOpenKind.CODE_EDITOR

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

            FileUtils.isCodeExt(FileUtils.ext(name)) || isCodeMime(mime) ->
                ExternalOpenKind.CODE_EDITOR

            mime == "text/plain" || mime == "text/csv" || mime == "text/rtf" || FileUtils.isTextExt(FileUtils.ext(name)) ->
                ExternalOpenKind.TEXT_EDITOR

            action == Intent.ACTION_EDIT ->
                ExternalOpenKind.CODE_EDITOR

            else -> null
        }
    }

    private fun isCodeMime(mime: String): Boolean {
        return mime == "text/xml" ||
            mime == "application/xml" ||
            mime == "application/xhtml+xml" ||
            mime == "application/json" ||
            mime == "text/html" ||
            mime == "text/css" ||
            mime == "text/javascript" ||
            mime == "application/javascript" ||
            mime == "application/x-javascript" ||
            mime == "application/x-sh" ||
            mime == "text/markdown" ||
            mime == "text/x-markdown" ||
            mime == "application/yaml" ||
            mime == "text/yaml" ||
            mime == "application/toml" ||
            mime == "application/sql" ||
            mime.startsWith("text/x-")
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
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "file"
    }

    private fun copyUriToCache(
        context: Context,
        uri: Uri,
        displayName: String,
        kind: ExternalOpenKind,
        rawMime: String
    ): String? {
        return try {
            var safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            if (kind == ExternalOpenKind.APK_INSTALLER || kind == ExternalOpenKind.APK) {
                val ext = FileUtils.ext(safeName)
                if (ext !in setOf("apk", "apks", "xapk", "apkm", "aab")) {
                    val inferred = when {
                        rawMime.contains("xapk") -> "xapk"
                        rawMime.contains("apkm") -> "apkm"
                        rawMime.contains("apks") -> "apks"
                        else -> "apk"
                    }
                    safeName = "$safeName.$inferred"
                }
            }
            val sub = when (kind) {
                ExternalOpenKind.IMAGE -> "ext_images"
                ExternalOpenKind.ARCHIVE, ExternalOpenKind.APK -> "ext_archives"
                ExternalOpenKind.APK_INSTALLER -> "ext_installs"
                else -> "ext_texts"
            }
            val folder = File(context.cacheDir, sub)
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

            // If installer file had an unknown extension that was defaulted to .apk, check if it actually contains nested .apk splits
            if (kind == ExternalOpenKind.APK_INSTALLER && FileUtils.ext(out.name) == "apk") {
                val isSplitZip = runCatching {
                    java.util.zip.ZipFile(out).use { zf ->
                        var hasManifest = false
                        var hasApkInside = false
                        val en = zf.entries()
                        while (en.hasMoreElements()) {
                            val e = en.nextElement()
                            if (e.name == "AndroidManifest.xml") hasManifest = true
                            if (!e.isDirectory && e.name.lowercase(Locale.US).endsWith(".apk")) hasApkInside = true
                            if (hasManifest) break
                        }
                        !hasManifest && hasApkInside
                    }
                }.getOrDefault(false)
                if (isSplitZip) {
                    val renamed = File(folder, "${out.nameWithoutExtension}.apks")
                    if (out.renameTo(renamed)) {
                        return renamed.absolutePath
                    }
                }
            }

            out.absolutePath
        } catch (_: Throwable) {
            null
        }
    }
}
