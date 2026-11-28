package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object LibraryRoute

@Serializable
data object QueueRoute

@Serializable
data object SettingsRoute

@Serializable
data class TrackEditorRoute(val songId: Long)
