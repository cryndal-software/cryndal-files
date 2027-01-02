/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** Small content provider to share files with other apps. */
class FileProviderLite : ContentProvider() {

    companion object {
        fun uriFor(context: Context, file: File): Uri {
            val encoded = Uri.encode(file.absolutePath, "/")
            return Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.files")
                .encodedPath(encoded)
                .build()
        }

        private fun fileFor(uri: Uri): File {
            var p = uri.path ?: return File("/")
            while (p.startsWith("//")) p = p.substring(1)
            return File(p)
        }
    }

    private fun isAllowedFile(file: File): Boolean {
        val ctx = context ?: return false
        val canon = try { file.canonicalPath } catch (_: Exception) { return false }
        val dataDir = runCatching { File(ctx.applicationInfo.dataDir).canonicalPath }.getOrNull()
        val cacheDir = runCatching { ctx.cacheDir.canonicalPath }.getOrNull()
        if (dataDir != null) {
            val dataPrefix = if (dataDir.endsWith(File.separator)) dataDir else "$dataDir${File.separator}"
            val inData = canon == dataDir || canon.startsWith(dataPrefix)
            if (inData) {
                val cachePrefix = cacheDir?.let { if (it.endsWith(File.separator)) it else "$it${File.separator}" }
                val inCache = cachePrefix != null && canon.startsWith(cachePrefix)
                if (!inCache) return false
            }
        }
        return true
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val f = fileFor(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(cols, 1)
        if (!isAllowedFile(f)) return cursor
        val row = Array<Any?>(cols.size) { i ->
            when (cols[i]) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    @Throws(FileNotFoundException::class)
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = fileFor(uri)
        if (!isAllowedFile(f) || !f.exists() || f.isDirectory) {
            throw FileNotFoundException("Access denied or file not found: ${f.name}")
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = FileUtils.mime(fileFor(uri))

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
