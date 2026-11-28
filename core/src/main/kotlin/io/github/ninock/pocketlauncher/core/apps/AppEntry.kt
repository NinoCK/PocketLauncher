package io.github.ninock.pocketlauncher.core.apps

enum class ProfileKind { PERSONAL, WORK }

data class AppEntry(val key: AppKey, val label: String, val profile: ProfileKind, val suspended: Boolean)
