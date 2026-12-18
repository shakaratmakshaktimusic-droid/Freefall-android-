# Freefall for Android

A native Android port of [Freefall](https://github.com/walidboulanouar/freefall).

**The installable app lives in `android/`.** It is Kotlin + Jetpack Compose and is built by the GitHub Actions workflow. The exported `src/` React/Vite app is the Google AI Studio browser preview and phone simulator; it is a separate developer surface, not the Android app's runtime UI.

The Android interface is designed to preserve the macOS Freefall experience—command box, Canopy Drop companion, mode picker, task activity, History and Settings—while using Android's own Accessibility, screen-capture, microphone and overlay APIs.

See [Android setup, platform notes and build instructions](android/README.md).