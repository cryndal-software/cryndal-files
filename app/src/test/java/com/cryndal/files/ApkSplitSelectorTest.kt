/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files

import com.cryndal.files.data.ApkSplitSelector
import com.cryndal.files.data.FileUtils
import com.cryndal.files.data.SplitApkCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkSplitSelectorTest {

    @Test
    fun selectsBestAbiAndDpiAndKeepsBaseFirst() {
        val candidates = listOf(
            SplitApkCandidate("config.armeabi_v7a.apk", 1_000),
            SplitApkCandidate("config.arm64_v8a.apk", 1_200),
            SplitApkCandidate("config.x86_64.apk", 1_300),
            SplitApkCandidate("config.hdpi.apk", 400),
            SplitApkCandidate("config.xxhdpi.apk", 600),
            SplitApkCandidate("config.xxxhdpi.apk", 800),
            SplitApkCandidate("config.en.apk", 120),
            SplitApkCandidate("base.apk", 5_000)
        )

        val selected = ApkSplitSelector.selectSplitsForDevice(
            candidates = candidates,
            supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            densityDpi = 440
        )

        val names = selected.map { it.entryName }
        assertEquals("base.apk", names.first())
        assertTrue("config.arm64_v8a.apk" in names)
        assertFalse("config.armeabi_v7a.apk" in names)
        assertFalse("config.x86_64.apk" in names)
        assertTrue("config.xxhdpi.apk" in names)
        assertFalse("config.hdpi.apk" in names)
        assertFalse("config.xxxhdpi.apk" in names)
        assertTrue("config.en.apk" in names)
    }

    @Test
    fun preservesSingleApkAndNestedPathsSanitized() {
        val candidates = listOf(
            SplitApkCandidate("apks/base.apk", 2_000),
            SplitApkCandidate("apks/split_config.arm64_v8a.apk", 800)
        )
        val selected = ApkSplitSelector.selectSplitsForDevice(
            candidates = candidates,
            supportedAbis = listOf("arm64-v8a"),
            densityDpi = 320
        )
        assertEquals(2, selected.size)
        assertEquals("base.apk", ApkSplitSelector.sanitizeSplitName(selected[0].entryName, 0))
        assertEquals("split_config.arm64_v8a.apk", ApkSplitSelector.sanitizeSplitName(selected[1].entryName, 1))
    }

    @Test
    fun fileUtilsDetectsAllInstallableAndInspectableBundles() {
        assertTrue(FileUtils.isApkName("app.apk"))
        assertTrue(FileUtils.isApkName("bundle.apks"))
        assertTrue(FileUtils.isApkName("game.xapk"))
        assertTrue(FileUtils.isApkName("package.apkm"))
        assertFalse(FileUtils.isApkName("app.aab"))
        assertTrue(FileUtils.isInspectablePackageName("app.aab"))
        assertTrue(FileUtils.isSplitBundleName("game.XAPK"))
        assertTrue(FileUtils.isZipContainerName("package.apkm"))
    }
}
