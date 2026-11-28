# PocketLauncher

PocketLauncher is a minimal, fast Android home-screen app (launcher) written in Kotlin with
Jetpack Compose and Material 3 Expressive. It declares no internet permission and keeps all data on the device.

It is part of the Pocket family of small, focused Android apps, alongside PocketNews.

## Build

Requires JDK 17 and the Android SDK (point `sdk.dir` at it in `local.properties`).

```bash
./gradlew :core:build :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## License

MIT. See [LICENSE](LICENSE).
