# Freefall Android — security and feature review

Review date: 18 December 2026  
Scope: native Android source under `android/app/src/main/`, its manifest, runtime networking/provider paths, persistence, service/permission configuration, Compose settings and tests. This is a manual static review, not a formal penetration test or a guarantee that no vulnerability exists.

## Result

No obvious malicious payload, hidden shell execution, dynamic code loading, analytics/advertising SDK, Firebase telemetry, or silent upload/receiver mechanism was found in the Android runtime code reviewed. Network traffic is associated with the selected provider or a user-entered Freefall Brain WebSocket endpoint. That traffic is expected for a screen-and-voice agent and is not the same as hidden telemetry.

The source is derived from the upstream MIT-licensed Freefall repository; the upstream copyright and license notice are retained in this repository's `LICENSE`.

## Data paths

- **Gemini:** when Gemini is selected and used, the prompt, planner context and optional screen image are sent to Google's Generative Language API over HTTPS. The API key is sent in the `x-goog-api-key` header, not in the URL.
- **Anthropic:** when Anthropic is selected and used, the prompt, planner context and optional screen image are sent to Anthropic's Messages API over HTTPS.
- **OpenAI-compatible:** when selected and used, the prompt, planner context and optional image go to the endpoint and model the user entered. This can be OpenAI, OpenRouter, Ollama, LM Studio, vLLM or another compatible server. Check the endpoint before saving a key.
- **Freefall Brain WebSocket:** when selected and connected, the configured server receives the user prompt and accessibility element descriptions; screen frames may also be sent when screen sharing is active and Private Mode is off.
- **Offline Rules:** uses on-device deterministic rules and the current accessibility tree. It is not a downloadable local LLM and does not call an AI provider.
- **Voice:** ordinary mode uses Android's speech-recognition service with an offline preference, but Android/device recognizer behavior can vary. Private Mode only starts the on-device recognizer on supported Android versions/devices; otherwise it asks the user to type. Text-to-speech uses Android's system TTS engine.

## Privileged Android capabilities

The app requests network access for user-selected providers; microphone access for voice; overlay access for the Canopy Drop companion; foreground-service permissions for user-started capture/overlay sessions; MediaProjection for screen capture after Android's consent dialog; notification permission for foreground-service notices; battery-optimization exemption for reliability guidance; and Accessibility access for screen inspection and user-authorized UI interaction. These are powerful permissions because Freefall is a computer-use agent. Do not enable Accessibility or screen capture unless you trust and intend to use the app.

The app does not request contacts, SMS, call logs, location, camera, or phone-state permissions in the reviewed manifest. Package visibility is limited to launcher activities rather than the broad `QUERY_ALL_PACKAGES` permission. Android backup is disabled.

## Hardening changes in this port

- Remote planners are disabled during Private Mode. Selecting Private Mode cancels active work, disconnects the Brain WebSocket and switches the planner to Offline Rules. Remote provider implementations also reject requests flagged as private.
- Private Mode speech requires Android's on-device recognizer. If unavailable, voice input is refused and typing remains available.
- Private Mode fails closed when no target app is bound. Accessibility node IDs are cleared outside the target app and revalidated against the current package before use.
- Private screen frames are checked against the selected app's window bounds; every pixel outside those bounds is then blacked out before the frame can be returned.
- Cleartext networking is disabled globally, with narrow loopback/emulator development exceptions. Use HTTPS/WSS for remote endpoints.
- The Gemini API key is sent in an HTTP header rather than a URL query parameter.
- Provider credentials are stored through AndroidX EncryptedSharedPreferences. User preferences, notes, routines and normal-mode history are kept locally in app-private SharedPreferences; Android backup is disabled.
- Normal-mode History is persisted locally. Private-session logs are not persisted and are cleared from the live history when Private Mode is entered or exited.

## Feature status

Implemented Android features include the native Freefall-style command deck, four execution modes, Accessibility-based screen inspection/actions, floating Canopy Drop and Guide ink, MediaProjection capture, safety gate and confirmations, emergency stop, instant commands, Gemini/Anthropic/OpenAI-compatible provider adapters, Freefall Brain WebSocket, offline rules, routines, app notes/memory, local history, speech input/output and device-specific setup guidance.

Not yet ported from desktop Freefall: Codex/ChatGPT-plan sign-in, the MCP server/tools, OpenAI Realtime and Gemini Live full-duplex mode, local Whisper STT, the full model catalogue/benchmark-based automatic model selection, and desktop CLI/menu-bar workflows. Offline Rules is not a local foundation model.

## Limits of this review

- CI passing unit tests and APK assembly does not prove every device/OEM behavior works. A real phone install and functional check is still required for overlay, Accessibility, MediaProjection, speech recognition, battery behavior and app-specific screen layouts.
- Android apps cannot inspect or interact with protected `FLAG_SECURE` content or the secure PIN/biometric keyguard.
- A user can configure a malicious or untrusted custom provider endpoint. Verify the URL and service operator before entering a key or using that endpoint.
- Android's normal speech-recognition service is outside this app's control; Private Mode is the stricter on-device-only path.
