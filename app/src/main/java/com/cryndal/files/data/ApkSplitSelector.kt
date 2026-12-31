/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.data

import java.util.Locale

data class SplitApkCandidate(
    val entryName: String,
    val sizeBytes: Long = 0L
)

/**
 * Pure-Kotlin helper to select the proper subset of APKs from a split bundle
 * (.apks, .xapk, .apkm) matching the device's ABI and screen density while preserving
 * base and feature splits.
 */
object ApkSplitSelector {

    private val abiMap = linkedMapOf(
        "arm64_v8a" to "arm64-v8a",
        "arm64-v8a" to "arm64-v8a",
        "armeabi_v7a" to "armeabi-v7a",
        "armeabi-v7a" to "armeabi-v7a",
        "armeabi" to "armeabi",
        "x86_64" to "x86_64",
        "x86" to "x86"
    )

    private val dpiMap = mapOf(
        "ldpi" to 120,
        "mdpi" to 160,
        "tvdpi" to 213,
        "hdpi" to 240,
        "xhdpi" to 320,
        "xxhdpi" to 480,
        "xxxhdpi" to 640
    )

    fun extractBaseName(entryName: String): String {
        return entryName.substringAfterLast('/').substringAfterLast('\\')
    }

    fun isBaseApkEntry(entryName: String): Boolean {
        val base = extractBaseName(entryName).lowercase(Locale.US)
        return base == "base.apk" || base == "base-master.apk"
    }

    fun detectAbiToken(entryName: String): String? {
        val lower = extractBaseName(entryName).lowercase(Locale.US)
        if (!lower.endsWith(".apk")) return null
        val stem = lower.removeSuffix(".apk")
        for ((token, canonical) in abiMap) {
            if (stem.endsWith(".$token") ||
                stem.endsWith("_$token") ||
                stem.endsWith("-$token") ||
                stem == token
            ) {
                return canonical
            }
        }
        return null
    }

    fun detectDpiValue(entryName: String): Int? {
        val lower = extractBaseName(entryName).lowercase(Locale.US)
        if (!lower.endsWith(".apk")) return null
        val stem = lower.removeSuffix(".apk")
        for ((token, dpi) in dpiMap) {
            if (stem.endsWith(".$token") ||
                stem.endsWith("_$token") ||
                stem.endsWith("-$token") ||
                stem == token
            ) {
                return dpi
            }
        }
        return null
    }

    fun isSplitFileName(name: String): Boolean {
        val lower = extractBaseName(name).lowercase(Locale.US)
        return lower.startsWith("split_") ||
            lower.startsWith("config.") ||
            detectAbiToken(lower) != null ||
            detectDpiValue(lower) != null
    }

    fun selectSplitsForDevice(
        candidates: List<SplitApkCandidate>,
        supportedAbis: List<String>,
        densityDpi: Int
    ): List<SplitApkCandidate> {
        val apks = candidates.filter { extractBaseName(it.entryName).lowercase(Locale.US).endsWith(".apk") }
        if (apks.size <= 1) return apks

        val baseEntries = ArrayList<SplitApkCandidate>()
        val abiGroups = LinkedHashMap<String, MutableList<SplitApkCandidate>>()
        val dpiGroups = LinkedHashMap<Int, MutableList<SplitApkCandidate>>()
        val otherEntries = ArrayList<SplitApkCandidate>()

        for (c in apks) {
            when {
                isBaseApkEntry(c.entryName) -> baseEntries.add(c)
                detectAbiToken(c.entryName) != null -> {
                    val abi = detectAbiToken(c.entryName)!!
                    abiGroups.getOrPut(abi) { ArrayList() }.add(c)
                }
                detectDpiValue(c.entryName) != null -> {
                    val dpi = detectDpiValue(c.entryName)!!
                    dpiGroups.getOrPut(dpi) { ArrayList() }.add(c)
                }
                else -> otherEntries.add(c)
            }
        }

        val selected = LinkedHashSet<SplitApkCandidate>()
        selected.addAll(baseEntries)
        selected.addAll(otherEntries)

        // Pick single best matching ABI if ABI splits exist
        if (abiGroups.isNotEmpty()) {
            var chosenAbi: String? = null
            for (abi in supportedAbis) {
                val norm = abi.lowercase(Locale.US)
                if (abiGroups.containsKey(norm)) {
                    chosenAbi = norm
                    break
                }
            }
            if (chosenAbi == null) {
                chosenAbi = abiGroups.keys.firstOrNull()
            }
            if (chosenAbi != null) {
                abiGroups[chosenAbi]?.let { selected.addAll(it) }
            }
        }

        // Pick single best matching DPI if multiple DPI splits exist
        if (dpiGroups.isNotEmpty()) {
            val sortedDpis = dpiGroups.keys.sorted()
            val chosenDpi = sortedDpis.firstOrNull { it >= densityDpi } ?: sortedDpis.last()
            dpiGroups[chosenDpi]?.let { selected.addAll(it) }
        }

        // Guarantee deterministic ordering with base APKs first
        return selected.sortedWith(
            compareBy<SplitApkCandidate>(
                { !isBaseApkEntry(it.entryName) },
                { extractBaseName(it.entryName).lowercase(Locale.US) }
            )
        )
    }

    fun sanitizeSplitName(rawName: String, index: Int): String {
        val base = extractBaseName(rawName)
        val clean = base.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val ensured = if (clean.lowercase(Locale.US).endsWith(".apk")) clean else "$clean.apk"
        return ensured.ifBlank { "split_$index.apk" }
    }
}
