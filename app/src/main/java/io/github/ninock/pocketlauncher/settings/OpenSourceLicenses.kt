package io.github.ninock.pocketlauncher.settings

import androidx.annotation.RawRes
import androidx.annotation.StringRes
import io.github.ninock.pocketlauncher.R

/** A license whose full text ships in the app (`res/raw`). Each has its own page, [pageId]. */
enum class License(@param:StringRes val title: Int, @param:RawRes val text: Int, val pageId: String) {
    MIT(R.string.license_mit, R.raw.license_mit, "license_mit"),
    APACHE_2_0(R.string.license_apache_2_0, R.raw.license_apache_2_0, "license_apache_2_0"),

    /** Protocol Buffers' BSD license, with its copyright notice, as its binary form must carry it. */
    BSD_3_CLAUSE(R.string.license_bsd_3_clause, R.raw.license_bsd_3_clause, "license_bsd_3_clause"),
}

/**
 * A library PocketLauncher ships, named by the string resource [name] (product names aren't translated), with the
 * Maven [modules] it covers ("group:name", or "group:*" for every module of the group).
 */
class OpenSourceLibrary(@param:StringRes val name: Int, val modules: List<String>, val license: License)

/**
 * Every library in the release build, maintained by hand. `OpenSourceLicensesTest` checks that each library in the
 * version catalog that ships in the app, and each module of the committed release dependency list
 * (`app/src/test/resources/release-runtime-modules.txt`, from
 * `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`), is listed here. Whole groups are matched with
 * "group:*", so a new module of a listed group is covered. Add a line when adding a dependency from a new group.
 */
val OpenSourceLibraries: List<OpenSourceLibrary> = listOf(
    OpenSourceLibrary(R.string.oss_kotlin, listOf("org.jetbrains.kotlin:*"), License.APACHE_2_0),
    OpenSourceLibrary(R.string.oss_kotlinx, listOf("org.jetbrains.kotlinx:*"), License.APACHE_2_0),
    OpenSourceLibrary(R.string.oss_jetbrains_annotations, listOf("org.jetbrains:annotations"), License.APACHE_2_0),
    OpenSourceLibrary(R.string.oss_androidx_core, listOf("androidx.core:*"), License.APACHE_2_0),
    OpenSourceLibrary(R.string.oss_androidx_activity, listOf("androidx.activity:*"), License.APACHE_2_0),
    OpenSourceLibrary(R.string.oss_androidx_lifecycle, listOf("androidx.lifecycle:*"), License.APACHE_2_0),
    OpenSourceLibrary(R.string.oss_androidx_datastore, listOf("androidx.datastore:*"), License.APACHE_2_0),
    // Inside DataStore: Google's Protocol Buffers runtime, under its own BSD license.
    OpenSourceLibrary(R.string.oss_protobuf, listOf("androidx.datastore:datastore-preferences-external-protobuf"), License.BSD_3_CLAUSE),
    OpenSourceLibrary(R.string.oss_androidx_room, listOf("androidx.room:*", "androidx.sqlite:*"), License.APACHE_2_0),
    OpenSourceLibrary(R.string.oss_androidx_navigation, listOf("androidx.navigation:*", "androidx.navigationevent:*"), License.APACHE_2_0),
    OpenSourceLibrary(
        R.string.oss_compose,
        listOf("androidx.compose.ui:*", "androidx.compose.runtime:*", "androidx.compose.foundation:*", "androidx.compose.animation:*"),
        License.APACHE_2_0,
    ),
    OpenSourceLibrary(R.string.oss_compose_material3, listOf("androidx.compose.material3:*"), License.APACHE_2_0),
    OpenSourceLibrary(R.string.oss_compose_material_icons, listOf("androidx.compose.material:*"), License.APACHE_2_0),
    // Not a library: icons the core set lacks, copied as vector drawables (res/drawable/ic_*.xml) from Google's
    // Material Icons, Round style, as bundled with Android Studio's Vector Asset tool.
    OpenSourceLibrary(R.string.oss_material_icons_artwork, listOf("com.google.material-design-icons:material-icons"), License.APACHE_2_0),
    // I1: the weather's icons (res/drawable/ic_weather_*.xml), copied as vector drawables from Google's Material
    // Symbols, Rounded style, filled.
    OpenSourceLibrary(R.string.oss_material_symbols_artwork, listOf("com.google.material-design-icons:material-symbols"), License.APACHE_2_0),
    OpenSourceLibrary(R.string.oss_androidx_graphics_shapes, listOf("androidx.graphics:*"), License.APACHE_2_0),
    // L17: Google's Material Color Utilities (Apache-2.0) in MaterialKolor's Kotlin port, which also puts its own
    // additions under MIT; its annotations come with it. Tonal palettes for the colours chosen from a seed.
    OpenSourceLibrary(R.string.oss_material_color_utilities, listOf("com.materialkolor:*", "dev.drewhamilton.poko:*"), License.APACHE_2_0),
    OpenSourceLibrary(
        R.string.oss_androidx_other,
        listOf(
            "androidx.annotation:*", "androidx.appcompat:*", "androidx.arch.core:*", "androidx.autofill:*",
            "androidx.collection:*", "androidx.concurrent:*", "androidx.customview:*", "androidx.emoji2:*",
            "androidx.interpolator:*", "androidx.profileinstaller:*", "androidx.savedstate:*", "androidx.startup:*",
            "androidx.tracing:*", "androidx.vectordrawable:*", "androidx.versionedparcelable:*", "androidx.window:*",
        ),
        License.APACHE_2_0,
    ),
    OpenSourceLibrary(R.string.oss_guava_listenablefuture, listOf("com.google.guava:listenablefuture"), License.APACHE_2_0),
    OpenSourceLibrary(R.string.oss_okio, listOf("com.squareup.okio:*"), License.APACHE_2_0),
    OpenSourceLibrary(R.string.oss_jspecify, listOf("org.jspecify:jspecify"), License.APACHE_2_0),
)

/** The library [module] ("group:name") ships under: the most specific listing (its own module before its group's). */
fun libraryOf(module: String): OpenSourceLibrary? {
    val group = module.substringBefore(':')
    return OpenSourceLibraries.firstOrNull { library -> module in library.modules }
        ?: OpenSourceLibraries.firstOrNull { library -> library.modules.any { it.endsWith(":*") && it.substringBefore(':') == group } }
}

/** True when [module] ("group:name") is covered by one of [OpenSourceLibraries]. */
fun isListedLibrary(module: String): Boolean = libraryOf(module) != null
