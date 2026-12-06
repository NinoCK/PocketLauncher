package io.github.ninock.pocketlauncher.core.drawer

/**
 * What the drawer's top row of apps shows (Settings › Drawer › Top row): the apps used most recently, the apps
 * predicted for this time of day on the phone ([io.github.ninock.pocketlauncher.core.usage.suggestedApps]), or
 * nothing.
 */
enum class TopRowMode { RECENT, SUGGESTED, OFF }
