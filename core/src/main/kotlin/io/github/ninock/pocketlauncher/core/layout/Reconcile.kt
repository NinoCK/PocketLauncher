package io.github.ninock.pocketlauncher.core.layout

/** A package in one profile, identified by user serial number. */
data class PackageUser(val packageName: String, val userSerial: Long)

/**
 * The packages (with their profile) of the placed apps, shortcuts and widgets that [listed] doesn't contain, in
 * profiles [checkable] accepts: the candidates a startup check must confirm uninstalled before anything is removed.
 * Missing from a scan alone never removes an item (spec §6.4); folders have no package.
 */
fun unlistedPackages(layout: Layout, listed: Set<PackageUser>, checkable: (Long) -> Boolean = { true }): Set<PackageUser> =
    layout.items.mapNotNullTo(LinkedHashSet()) { item ->
        if (item.kind == ItemKind.FOLDER) return@mapNotNullTo null
        val packageName = item.target.ownerPackage ?: return@mapNotNullTo null
        val serial = item.target.userSerial ?: return@mapNotNullTo null
        PackageUser(packageName, serial).takeIf { it !in listed && checkable(serial) }
    }
