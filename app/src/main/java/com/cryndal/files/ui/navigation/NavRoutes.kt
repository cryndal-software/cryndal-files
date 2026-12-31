/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.navigation

import kotlinx.serialization.Serializable

sealed interface AppRoute {
    @Serializable
    data object HomeBrowser : AppRoute

    @Serializable
    data class Send(
        val initialPaths: List<String> = emptyList(),
        val intakeNonce: Long = 0L
    ) : AppRoute

    @Serializable
    data object Receive : AppRoute

    @Serializable
    data object Apps : AppRoute

    @Serializable
    data class PickFiles(val preselectedJson: String = "[]") : AppRoute

    @Serializable
    data class TextViewer(
        val path: String,
        val name: String,
        val edit: Boolean
    ) : AppRoute

    @Serializable
    data class ImageViewer(
        val path: String,
        val name: String
    ) : AppRoute

    @Serializable
    data class VideoPlayer(
        val path: String,
        val name: String
    ) : AppRoute

    @Serializable
    data class AudioPlayer(
        val path: String,
        val name: String
    ) : AppRoute

    @Serializable
    data class ZipViewer(
        val path: String,
        val name: String
    ) : AppRoute

    @Serializable
    data class ApkViewer(
        val path: String,
        val name: String
    ) : AppRoute
}
