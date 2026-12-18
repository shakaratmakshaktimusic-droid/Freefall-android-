# Freefall for Android

Native Android port of [Freefall](https://github.com/walidboulanouar/freefall), built with Kotlin and Jetpack Compose for Android 8.0+ (API 26+).

The target is the same Freefall product on Android, not a generic assistant dashboard: the command box, Canopy Drop, modes, task activity, onboarding, History and Settings follow the macOS app's visual language. Android-specific system permission pages, AccessibilityService, MediaProjection and overlay restrictions use Android-native flows.

## Project surfaces

- `android/` is the native Android application and is the source used to build the APK.
- `src/`, `server.ts` and the AI Studio assets are the browser-based project preview/simulator. They are not embedded into the native APK and do not control its Compose screens.

## Freefall interface port

The Android command box follows the macOS layout: Drop mark and connection state, prompt/microphone field, instant-command hint, four execution modes, current activity/answer, recent activity, and separate History and Settings destinations. The theme carries the shared canopy orange, sky blue, hold amber, cutaway red, landed green, compact type scale, neutral surfaces and rounded card/field radii.

Android replaces macOS-only controls with platform equivalents. For example, Android requires Accessibility approval for app interaction, explicit MediaProjection approval for every capture session, microphone runtime permission and the system overlay permission. Protected `FLAG_SECURE` windows are not captured.


## Provider and feature coverage

The native Models tab currently supports:

- **Gemini Direct SSE:** configurable API key and model ID.
- **Anthropic Direct SSE:** configurable API key and model ID.
- **OpenAI-compatible SSE:** configurable endpoint, model ID and optional API key. Compatible endpoints include OpenAI, OpenRouter, Ollama, LM Studio and vLLM.
- **Freefall Brain WebSocket:** configurable protocol endpoint and optional owner token.
- **Offline Rules:** deterministic local actions based on instant commands and accessibility labels. This is not a local LLM.

Use **Test selected provider** to send one short connectivity prompt. Cloud providers may bill the test request. The app stores provider credentials using AndroidX EncryptedSharedPreferences.

The native port does not yet include desktop Freefall's Codex/ChatGPT-plan sign-in, MCP server/tools, OpenAI Realtime or Gemini Live full-duplex voice, local Whisper STT, full model catalogue or benchmark-based automatic model selection. These are identified as porting gaps rather than shown as working controls.

Settings for mode, provider, Private Mode, target package, confirmations, spoken replies, speech rate, memory and onboarding persist across restarts. Normal-mode activity History is stored locally; Private Mode session content is not persisted.


## Build and test

A GitHub Actions workflow builds and tests the native application on every push to `main` and can also be started manually from the Actions tab. It uploads an installable debug-signed APK as an Actions artifact and refreshes the `android-latest` prerelease asset.

The CI build uses JDK 17, Gradle 8.10.2, Android SDK 35, and the Gradle project under this directory. The debug keystore is cached between CI runs so consecutive debug APKs keep the same signing identity and can update an earlier CI-installed build.

For a local Android Studio build, open this `android/` directory as the project and run:

```bash
gradle testDebugUnitTest
gradle assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Architecture & component mapping

| Freefall subsystem | Android implementation |
| --- | --- |
| Command parsing and instant actions | `core/CommandParser.kt`, `core/InstantCommands.kt` |
| Safety gate and kill switch | `core/SafetyGate.kt`, `core/Decider.kt`, `core/KillSwitch.kt` |
| Privacy and redaction | `core/PrivacyGuard.kt`, `core/Redact.kt`, `capture/ScreenCaptureService.kt` |
| Planner orchestration | `brain/PromptBuilder.kt`, `brain/StreamGuard.kt`, `brain/BrainLoop.kt` |
| Providers and protocol | `net/BrainClient.kt`, `net/PlannerProviders.kt` |
| Voice | `audio/VoiceEngine.kt` |
| Accessibility and execution | `accessibility/FreefallAccessibilityService.kt`, `execution/CommandExecutor.kt` |
| Canopy Drop and Guide ink | `overlay/FloatingCompanionService.kt` |
| Command box, History, Settings and onboarding | `ui/ControlDeckScreen.kt`, `ui/OnboardingScreen.kt`, `ui/Theme.kt` |

## Android platform boundaries

1. **Protected windows:** apps using `FLAG_SECURE` (including some banking, DRM and private-browser screens) are blanked by Android. Freefall does not bypass this.
2. **Screen capture:** Android 14+ requires user consent for each MediaProjection session and shows the platform's recording indicator.
3. **Secure lock screen:** Android does not permit third-party accessibility input over the PIN/biometric keyguard.
4. **Device variation:** Vivo, Samsung, Xiaomi, OnePlus and Pixel each expose different battery/autostart controls. Setup shows device-specific guidance; manufacturer settings may still differ by OS update.

## Vivo T4X setup notes

On some Vivo/Funtouch OS builds, sideloaded apps need **Settings → Apps → Freefall → ⋮ → Allow restricted settings** before Accessibility can be enabled. Then enable Freefall under Accessibility, grant Display over other apps, and allow background use in the device's battery/autostart controls.
