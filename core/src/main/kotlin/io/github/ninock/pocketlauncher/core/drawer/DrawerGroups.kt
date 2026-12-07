package io.github.ninock.pocketlauncher.core.drawer

import io.github.ninock.pocketlauncher.core.apps.AppKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * The drawer's own groups (L11): tabs of the user's own beside All (and Work), and folders in the All grid. Both are
 * stored together in one setting as JSON ([DrawerGroups.encode]), each app by its AppKey. What the drawer shows of them
 * is worked out against the apps that are installed and not hidden now ([drawerPages]), so an app that went, or was
 * hidden, is simply not there; an uninstalled app is also taken out of the stored groups ([DrawerGroups.withoutPackage]).
 */

/** The most characters (code points) a tab's or a drawer folder's name keeps. */
const val MAX_GROUP_NAME = 40

/** A tab of the user's own: its [name], and the apps chosen for it, personal and work alike. [id] never changes. */
data class CustomTab(val id: String, val name: String, val apps: List<AppKey>)

/**
 * A folder in the drawer's All grid: its [name] (blank shows as "Folder") and its apps, which are personal ones, each in
 * one folder at most. It never stays empty: taking its last app out removes it. [id] never changes.
 */
data class DrawerFolder(val id: String, val name: String, val apps: List<AppKey>)

/**
 * The custom tabs, in the order they show after All (and Work), and the drawer folders. Every change returns new
 * groups; [decode] reads any stored string and [encode] writes it back.
 */
data class DrawerGroups(val tabs: List<CustomTab> = emptyList(), val folders: List<DrawerFolder> = emptyList()) {
    fun tab(id: String): CustomTab? = tabs.firstOrNull { it.id == id }

    fun folder(id: String): DrawerFolder? = folders.firstOrNull { it.id == id }

    /** The folder [key]'s app is in, if any. */
    fun folderOf(key: AppKey): DrawerFolder? = folders.firstOrNull { key in it.apps }

    /** [tab] saved: in place of the tab with its id, or added at the end. Its name is cleaned, its apps listed once each. */
    fun withTab(tab: CustomTab): DrawerGroups {
        val clean = tab.copy(name = cleanName(tab.name), apps = tab.apps.distinct())
        return if (tabs.any { it.id == tab.id }) copy(tabs = tabs.map { if (it.id == tab.id) clean else it }) else copy(tabs = tabs + clean)
    }

    fun withoutTab(id: String): DrawerGroups = copy(tabs = tabs.filterNot { it.id == id })

    /** Tab [id] moved [by] places (negative: towards All), stopping at either end. */
    fun movedTab(id: String, by: Int): DrawerGroups {
        val from = tabs.indexOfFirst { it.id == id }
        if (from < 0) return this
        val to = (from + by).coerceIn(0, tabs.lastIndex)
        if (from == to) return this
        val list = tabs.toMutableList()
        list.add(to, list.removeAt(from))
        return copy(tabs = list)
    }

    /** [key] added at the end of folder [folderId], and out of any other folder; unchanged without such a folder. */
    fun addedToFolder(key: AppKey, folderId: String): DrawerGroups {
        val target = folder(folderId) ?: return this
        if (key in target.apps) return this
        return copy(
            folders = folders.mapNotNull { folder ->
                if (folder.id == folderId) folder.copy(apps = folder.apps + key) else folder.without(key)
            },
        )
    }

    /** A new folder [id] named [name] with [key] in it, added at the end; [key] leaves the folder it was in. */
    fun withNewFolder(id: String, name: String, key: AppKey): DrawerGroups {
        if (folder(id) != null) return addedToFolder(key, id)
        val rest = removedFromFolder(key)
        return rest.copy(folders = rest.folders + DrawerFolder(id, cleanName(name), listOf(key)))
    }

    /** [key] out of its folder; a folder left empty goes too. */
    fun removedFromFolder(key: AppKey): DrawerGroups = copy(folders = folders.mapNotNull { it.without(key) })

    fun renamedFolder(id: String, name: String): DrawerGroups =
        copy(folders = folders.map { if (it.id == id) it.copy(name = cleanName(name)) else it })

    /** Folder [id] gone; its apps are back among the others. */
    fun withoutFolder(id: String): DrawerGroups = copy(folders = folders.filterNot { it.id == id })

    /**
     * [folder] back at index [at] (the Undo of [withoutFolder]), without the apps that have gone into another folder
     * since; nothing changes when it already exists or none of its apps is left for it.
     */
    fun restoredFolder(folder: DrawerFolder, at: Int): DrawerGroups {
        if (folder(folder.id) != null) return this
        val grouped = folders.flatMapTo(HashSet()) { it.apps }
        val apps = folder.apps.filterNot { it in grouped }
        if (apps.isEmpty()) return this
        val list = folders.toMutableList()
        list.add(at.coerceIn(0, list.size), folder.copy(apps = apps))
        return copy(folders = list)
    }

    /**
     * Every app of [packageName] in the profile [userSerial] out of the tabs and folders, as it was uninstalled. A
     * folder left empty goes; a tab stays, even empty, until the user deletes it.
     */
    fun withoutPackage(packageName: String, userSerial: Long): DrawerGroups {
        val gone: (AppKey) -> Boolean = { it.packageName == packageName && it.userSerial == userSerial }
        if (tabs.none { it.apps.any(gone) } && folders.none { it.apps.any(gone) }) return this
        return DrawerGroups(
            tabs = tabs.map { tab -> if (tab.apps.any(gone)) tab.copy(apps = tab.apps.filterNot(gone)) else tab },
            folders = folders.mapNotNull { folder -> folder.apps.filterNot(gone).takeIf { it.isNotEmpty() }?.let { folder.copy(apps = it) } },
        )
    }

    /** These groups as stored in the settings: JSON with the apps as flattened keys. */
    fun encode(): String = storage.encodeToString(
        StoredGroups.serializer(),
        StoredGroups(
            tabs = tabs.map { StoredGroup(it.id, it.name, it.apps.map(AppKey::flatten)) },
            folders = folders.map { StoredGroup(it.id, it.name, it.apps.map(AppKey::flatten)) },
        ),
    )

    companion object {
        val EMPTY = DrawerGroups()

        /**
         * The groups [encode] stored; [EMPTY] for nothing stored, or for a value that can't be read. Whatever was
         * stored, what comes back keeps the rules: a tab or a folder without an id, or with an id seen before, is
         * dropped, as are keys that can't be read and repeated apps; an app in several folders stays in the first; a
         * folder with no app left is dropped; names are cleaned as when they were typed.
         */
        fun decode(stored: String?): DrawerGroups {
            if (stored.isNullOrBlank()) return EMPTY
            val raw = try {
                storage.decodeFromString(StoredGroups.serializer(), stored)
            } catch (_: IllegalArgumentException) {
                return EMPTY
            }
            val tabIds = HashSet<String>()
            val tabs = raw.tabs.mapNotNull { group ->
                if (group.id.isBlank() || !tabIds.add(group.id)) null else CustomTab(group.id, cleanName(group.name), keys(group.apps))
            }
            val folderIds = HashSet<String>()
            val grouped = HashSet<AppKey>()
            val folders = raw.folders.mapNotNull { group ->
                if (group.id.isBlank() || !folderIds.add(group.id)) return@mapNotNull null
                val apps = keys(group.apps).filter { grouped.add(it) }
                if (apps.isEmpty()) null else DrawerFolder(group.id, cleanName(group.name), apps)
            }
            return DrawerGroups(tabs, folders)
        }

        private fun keys(flat: List<String>): List<AppKey> = flat.mapNotNull { AppKey.parse(it) }.distinct()
    }
}

/**
 * [name] as a tab or a folder keeps it: on one line (control characters, a pasted line break say, become spaces),
 * trimmed, and at most [MAX_GROUP_NAME] characters.
 */
fun cleanName(name: String): String {
    val oneLine = buildString(name.length) { name.forEach { append(if (it.isISOControl()) ' ' else it) } }.trim()
    val points = oneLine.codePoints().toArray()
    return if (points.size <= MAX_GROUP_NAME) oneLine else String(points, 0, MAX_GROUP_NAME).trimEnd()
}

private fun DrawerFolder.without(key: AppKey): DrawerFolder? =
    if (key !in apps) this else (apps - key).takeIf { it.isNotEmpty() }?.let { copy(apps = it) }

private val storage = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

@Serializable
private class StoredGroups(val tabs: List<StoredGroup> = emptyList(), val folders: List<StoredGroup> = emptyList())

@Serializable
private class StoredGroup(val id: String = "", val name: String = "", val apps: List<String> = emptyList())
