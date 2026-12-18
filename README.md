# Freefall for Android

A native Android port of [Freefall](https://github.com/walidboulanouar/freefall).

**The installable app lives in `android/`.** It is Kotlin + Jetpack Compose and is built by the GitHub Actions workflow. The exported `src/` React/Vite app is the Google AI Studio browser preview and phone simulator; it is a separate developer surface, not the Android app's runtime UI.

The Android interface follows the macOS Freefall experience—command box, Canopy Drop companion, mode picker, task activity, History and Settings—using Android's own Accessibility, screen-capture, microphone and overlay APIs.

The Android port currently includes Gemini, Anthropic, OpenAI-compatible endpoints, Freefall Brain WebSocket, and an Offline Rules planner. The Offline Rules planner is deterministic local logic, not a local LLM. See [Android setup, supported features and platform gaps](android/README.md), and the [security review](SECURITY_REVIEW.md).

This project includes upstream Freefall code under the MIT License; see [LICENSE](LICENSE).
