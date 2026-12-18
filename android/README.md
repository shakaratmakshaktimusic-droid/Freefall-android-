# Freefall for Android (Kotlin + Jetpack Compose)

Native Android implementation of **Freefall** (`walidboulanouar/freefall` v0.3.0) engineered for **Android 8.0–15 (API 26–35)** with device-specific compatibility profiles for **Vivo T4X (Funtouch OS 15 / Android 15)**, Samsung One UI, Xiaomi HyperOS, OnePlus OxygenOS, and Pixel.

## Architecture & Component Mapping

| Upstream Freefall (`src/freefall/`) | Android Implementation (`ai.freefall.android`) |
| --- | --- |
| `commands.py`, `draw.py`, `open_links.py` | `core/CommandParser.kt`, `core/OpenLinks.kt` (allowlist grammar, smart quotes, secret refusal overlay sanitizer, URL/mailto validator) |
| `instant.py`, `clock.py`, `types.py` | `core/InstantCommands.kt`, `core/Protocol.kt` (Big-Endian 13-byte `>BdI` codec, Six-Clocks telemetry, `AxElement`) |
| `safety/gate.py`, `safety/acting.py`, `safety/killswitch.py` | `core/SafetyGate.kt`, `core/Decider.kt`, `core/KillSwitch.kt` (`DRY_RUN`/`GUIDE` barriers, `TypedLine`, Cyrillic/Greek homoglyph & zero-width normalization, fail-closed `Decider`) |
| `privacy.py`, `redact.py`, `capture/gate.py` | `core/PrivacyGuard.kt`, `core/Redact.kt`, `capture/ScreenCaptureService.kt` (`MediaProjection` + `ChangeGate`, password rect blackout, Private Mode app lock & cloud screenshot block) |
| `brain/prompt.py`, `brain/stream_guard.py`, `brain/loop.py` | `brain/PromptBuilder.kt`, `brain/StreamGuard.kt`, `brain/BrainLoop.kt` |
| `tasks/routines.py`, `app_notes.py` | `core/RoutinesStore.kt`, `core/AppNotesAndMemory.kt` (structured `(role, label, wordIndex)` replay + secret exclusion) |
| `server/session.py`, `providers/` | `net/BrainClient.kt`, `net/PlannerProviders.kt` (Protocol v1 WebSocket + Gemini SSE + OpenAI-Compatible SSE + Offline AX rules + `CredentialVault`) |
| `audio/` | `audio/VoiceEngine.kt` (`SpeechRecognizer` partial/final + `"stop"` cancel, 24kHz PCM16 `AudioRecord` RMS VAD, `TextToSpeech` barge-in) |
| Desktop AX + Input drivers | `accessibility/FreefallAccessibilityService.kt`, `execution/CommandExecutor.kt` (leak-free hierarchy walk, `stale_target` check, gestures, `ExecutionVerifier`) |
| Companion Overlay + Control Deck | `overlay/FloatingCompanionService.kt`, `ui/OnboardingScreen.kt`, `ui/ControlDeckScreen.kt`, `ui/FreefallViewModel.kt` |

## Building & Testing in Android Studio

> **Note**: This workspace web container does not ship JDK, Gradle, or the Android SDK, so the `.apk` must be compiled locally or in CI with JDK 17 + Android SDK 35. If `gradle/wrapper/gradle-wrapper.jar` is not present locally, run `gradle wrapper` once or open `android/` directly in **Android Studio Ladybug / Meerkat** (which auto-configures the wrapper).

```bash
cd android
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Debug APK output path: `app/build/outputs/apk/debug/app-debug.apk`.

## Vivo T4X (Funtouch OS 15 / Android 15) Setup Checklist

1. **Restricted Settings**: On sideloaded APKs (Android 13–15), open **Settings -> Apps -> See all apps -> Freefall -> ⋮ (top-right) -> Allow restricted settings** and authenticate before enabling Accessibility.
2. **Enable Accessibility**: Open **Settings -> Shortcuts & accessibility -> Accessibility -> Freefall -> On**.
3. **Display Over Other Apps**: Enable overlay permission for Canopy Drop & Guide ink canvas.
4. **Battery & Autostart**:
   - **Settings -> Battery -> Background power consumption management -> Freefall -> High background power usage**.
   - **iManager -> App manager -> Autostart -> Freefall -> On**.

## Legitimate Android Platform & Security Boundaries

1. **`FLAG_SECURE` Protected Windows**: Banking apps, DRM video players, and incognito tabs set `WindowManager.LayoutParams.FLAG_SECURE`. Android OS blanks those pixels in `MediaProjection` by design; Freefall respects `FLAG_SECURE` and does not bypass OS window flags.
2. **Per-Session `MediaProjection` Consent**: Android 14/15 requires the system *"Start recording or casting?"* dialog per capture session and shows a persistent status bar icon while active.
3. **No Arbitrary Shell (`shell` / `bash`)**: Non-rooted Android apps cannot spawn interactive system shells against other apps; shell verbs are strictly refused by `SafetyGate`, replaced by legitimate `AccessibilityService` gestures, `PackageManager` launches, and `ACTION_VIEW` intents.
4. **System Lockscreen / Keyguard**: Android blocks third-party Accessibility injection over the secure lockscreen PIN/biometric UI.
