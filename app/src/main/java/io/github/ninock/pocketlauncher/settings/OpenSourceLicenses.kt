package io.github.ninock.pocketlauncher.settings

import androidx.annotation.RawRes
import androidx.annotation.StringRes
import io.github.ninock.pocketlauncher.R

/** A license whose full text ships in the app (`res/raw`). Each has its own page, [pageId]. */
enum class License(@param:StringRes val title: Int, @param:RawRes val text: Int, val pageId: String) {
    MIT(R.string.license_mit, R.raw.license_mit, "license_mit"),
    APACHE_2_0(R.string.license_apache_2_0, R.raw.license_apache_2_0, "license_apache_2_0"),
}

/**
 * A library PocketLauncher ships, with the Maven [modules] it covers ("group:name", or "group:*" for every module of
 * a group pulled in by the others).
 */
class OpenSourceLibrary(val name: String, val modules: List<String>, val license: License)

/**
 * Every library in the release build, maintained by hand. `OpenSourceLicensesTest` checks that each library in the
 * version catalog that ships in the app is listed here; the transitive groups were taken from
 * `./gradlew :app:dependencies --configuration releaseRuntimeClasspath`. Add a line when adding a dependency.
 */
val OpenSourceLibraries: List<OpenSourceLibrary> = listOf(
    OpenSourceLibrary("Kotlin standard library", listOf("org.jetbrains.kotlin:kotlin-stdlib"), License.APACHE_2_0),
    OpenSourceLibrary(
        "Kotlin coroutines",
        listOf("org.jetbrains.kotlinx:kotlinx-coroutines-android", "org.jetbrains.kotlinx:kotlinx-coroutines-core"),
        License.APACHE_2_0,
    ),
    OpenSourceLibrary(
        "Kotlin serialization",
        listOf("org.jetbrains.kotlinx:kotlinx-serialization-json", "org.jetbrains.kotlinx:kotlinx-serialization-core"),
        License.APACHE_2_0,
    ),
    OpenSourceLibrary("Kotlin atomicfu", listOf("org.jetbrains.kotlinx:atomicfu"), License.APACHE_2_0),
    OpenSourceLibrary("JetBrains Java annotations", listOf("org.jetbrains:annotations"), License.APACHE_2_0),
    OpenSourceLibrary("AndroidX Core", listOf("androidx.core:core-ktx", "androidx.core:core"), License.APACHE_2_0),
    OpenSourceLibrary("AndroidX Core SplashScreen", listOf("androidx.core:core-splashscreen"), License.APACHE_2_0),
    OpenSourceLibrary("AndroidX Activity", listOf("androidx.activity:activity-compose", "androidx.activity:activity"), License.APACHE_2_0),
    OpenSourceLibrary(
        "AndroidX Lifecycle",
        listOf("androidx.lifecycle:lifecycle-runtime-compose", "androidx.lifecycle:lifecycle-viewmodel-compose", "androidx.lifecycle:*"),
        License.APACHE_2_0,
    ),
    OpenSourceLibrary("AndroidX DataStore", listOf("androidx.datastore:datastore-preferences", "androidx.datastore:*"), License.APACHE_2_0),
    OpenSourceLibrary(
        "AndroidX Room",
        listOf("androidx.room:room-runtime", "androidx.room:room-ktx", "androidx.room:*", "androidx.sqlite:*"),
        License.APACHE_2_0,
    ),
    OpenSourceLibrary(
        "AndroidX Navigation",
        listOf("androidx.navigation:navigation-compose", "androidx.navigation:*", "androidx.navigationevent:*"),
        License.APACHE_2_0,
    ),
    OpenSourceLibrary(
        "Jetpack Compose",
        listOf(
            "androidx.compose.ui:ui",
            "androidx.compose.ui:ui-graphics",
            "androidx.compose.ui:ui-tooling-preview",
            "androidx.compose.ui:*",
            "androidx.compose.runtime:*",
            "androidx.compose.foundation:*",
            "androidx.compose.animation:*",
        ),
        License.APACHE_2_0,
    ),
    OpenSourceLibrary("Compose Material 3", listOf("androidx.compose.material3:material3", "androidx.compose.material3:*"), License.APACHE_2_0),
    OpenSourceLibrary(
        "Compose Material Icons",
        listOf("androidx.compose.material:material-icons-core", "androidx.compose.material:*"),
        License.APACHE_2_0,
    ),
    // Not a library: icons the core set lacks, copied as vector drawables (res/drawable/ic_*.xml) from Google's
    // Material Icons, Round style, as bundled with Android Studio's Vector Asset tool.
    OpenSourceLibrary("Material Icons artwork", listOf("com.google.material-design-icons:material-icons"), License.APACHE_2_0),
    OpenSourceLibrary("AndroidX Graphics Shapes", listOf("androidx.graphics:*"), License.APACHE_2_0),
    OpenSourceLibrary(
        "Other AndroidX libraries",
        listOf(
            "androidx.annotation:*", "androidx.appcompat:*", "androidx.arch.core:*", "androidx.autofill:*",
            "androidx.collection:*", "androidx.concurrent:*", "androidx.customview:*", "androidx.emoji2:*",
            "androidx.interpolator:*", "androidx.profileinstaller:*", "androidx.savedstate:*", "androidx.startup:*",
            "androidx.tracing:*", "androidx.vectordrawable:*", "androidx.versionedparcelable:*", "androidx.window:*",
        ),
        License.APACHE_2_0,
    ),
    OpenSourceLibrary("Guava ListenableFuture", listOf("com.google.guava:listenablefuture"), License.APACHE_2_0),
    OpenSourceLibrary("Okio", listOf("com.squareup.okio:okio"), License.APACHE_2_0),
    OpenSourceLibrary("JSpecify", listOf("org.jspecify:jspecify"), License.APACHE_2_0),
)

/** True when [module] ("group:name") is covered by one of [OpenSourceLibraries]. */
fun isListedLibrary(module: String): Boolean {
    val group = module.substringBefore(':')
    return OpenSourceLibraries.any { library ->
        library.modules.any { it == module || (it.endsWith(":*") && it.substringBefore(':') == group) }
    }
}
