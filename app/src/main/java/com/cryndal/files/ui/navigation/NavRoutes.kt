package com.cryndal.files.ui.navigation

import kotlinx.serialization.Serializable

sealed interface AppRoute {
    @Serializable
    data object HomeBrowser : AppRoute

    @Serializable
    data class Send(val initialPaths: List<String> = emptyList()) : AppRoute

    @Serializable
    data object Receive : AppRoute

    @Serializable
    data class PickFiles(val preselectedPaths: List<String> = emptyList()) : AppRoute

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
    data class ZipViewer(
        val path: String,
        val name: String
    ) : AppRoute
}
