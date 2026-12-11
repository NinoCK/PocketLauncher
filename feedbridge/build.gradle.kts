import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// PocketLauncher Feed: the bridge between a release PocketLauncher and Google's Discover overlay (L19,
// docs/contracts/feed-bridge.md). It is signed with PocketLauncher's own key, from the same keystore.properties.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "io.github.ninock.pocketlauncher.feed"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.ninock.pocketlauncher.feed"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        create("release") {
            if (keystoreProps.isNotEmpty()) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // The whole point: the Google app serves its overlay to debuggable apps. That is why the bridge can't be
            // on the Play Store, and why the launcher itself stays a normal release build.
            isDebuggable = true
            isMinifyEnabled = false
            if (keystoreProps.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
