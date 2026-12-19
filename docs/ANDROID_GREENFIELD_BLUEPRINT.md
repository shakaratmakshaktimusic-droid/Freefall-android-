# Android Greenfield Rebuild — Product and Engineering Blueprint

Status: design baseline; implementation must be new code under `android-v2/`.
Base reviewed: `bf040a76412a631362a3cf6743effc9d855832f0`.
Rule: do not port or copy the legacy Android UI, ViewModel, services, agent engine, or execution code. The old tree is reference material only. Re-derive behavior from Skydive and Freefall, then implement Android-native equivalents.

## 1. Product definition

Build a system-level, session-based voice-and-screen agent for Android. It must be usable while another app is foregrounded. The launcher activity is a compact control centre, not the entire product. During an explicitly started session, a small movable Drop companion and contextual controls make the agent available over supported apps.

The product loop is: listen and observe concurrently -> interpret the user's evolving intent -> plan a small next action -> safety-check it -> execute only against a freshly observed foreground UI -> verify the visible result -> keep listening for corrections. User touch, typing, Stop, or a new instruction takes priority immediately.

Skydive's defining behaviors to reproduce conceptually:
- Live, time-aware screen understanding rather than isolated stale screenshots.
- Voice and text collaboration in one session; user can redirect while work is in progress.
- Visible execution and lightweight annotations over the current app.
- Fast safety checks, user takeover, and confirmation before consequential actions.
- Do not retain raw screen/audio by default.

Freefall behaviors to preserve conceptually:
- Four distinct modes: Dry-run, Background, Drive, Guide.
- Planner/provider choice, fast decision layer, instant commands, explicit safety gate.
- Step-by-step activity log, Stop, replayable local task summaries, per-app notes/integrations where justified.
- Clear privacy and local-model options; never label deterministic rules as a local LLM.

## 2. Android translation — hard platform boundaries

- Android does not provide macOS-style arbitrary hidden-window automation to ordinary apps. Background mode means controlling the currently visible target app without injecting visible pointer movement; it does not mean controlling an app hidden behind another app.
- Use AccessibilityService for semantic UI tree access and user-authorized actions. Re-resolve target nodes before every action; never trust old node IDs after navigation.
- Use MediaProjection only after the user explicitly starts a capture session and accepts Android's system consent dialog. Stop immediately when the user ends the session or Android revokes projection.
- A session-scoped overlay requires the special draw-over permission. Explain why, request it only when the user enables the companion, keep it movable and dismissible, and never cover system bars, secure fields, permission dialogs, or protected content.
- Protected FLAG_SECURE windows, secure keyguard, some banking/DRM screens, and app-specific restrictions remain inaccessible. Never attempt to bypass them.
- Android does not offer a universal third-party global hotkey equivalent to macOS Control-Space. Entry points: movable Drop, notification actions while a session is active, optional Quick Settings tile, and launcher shortcut.
- Use a foreground service only for a user-started ongoing screen/voice session, with a clear notification and Stop action. No always-on microphone, hidden capture, or boot-start surveillance.
- Accessibility service is a powerful capability. Explain data access and controls plainly; do not hide its purpose.
- Shizuku/root is not a baseline requirement. Evaluate it as an optional, separate adapter only if a concrete feature cannot be achieved safely with standard Android APIs.

## 3. Greenfield architecture

Create a separate Gradle project/module under `android-v2/` with a new application ID namespace (e.g. `com.freefall.agent`) and no source dependencies on legacy `com.freefall.mobile` classes.

Layers:
1. **Presentation** — Jetpack Compose screens, overlay surfaces, accessibility semantics, responsive layouts, state-driven motion.
2. **Session coordinator** — single source of truth for lifecycle, cancellation, user takeover, session state and foreground-app identity.
3. **Observation** — Accessibility snapshot provider plus MediaProjection frame sampler. Timestamp, normalize, redact and bound every observation. Adaptive frame cadence and change gating; no unbounded frame queue.
4. **Voice** — streaming audio capture with explicit mic permission, partial transcription or Live audio transport, barge-in and cancellation. Text and voice share one session input stream.
5. **Decision layer** — cheap local intent/risk/interrupt checks and instant commands. It must not pretend to understand arbitrary complex tasks.
6. **Planner adapters** — typed provider-neutral event/action contract; providers are replaceable. Stream partial output. No provider-specific logic in UI.
7. **Safety gate** — validate action schema, mode, foreground package, current observation, sensitive target and consequence. Confirmation tokens expire and bind to the exact action.
8. **Action executor** — one serialized action at a time, fresh node resolution, bounded gesture execution, result status = accepted/rejected/verified. No arbitrary code execution.
9. **Guide renderer** — separate read-only overlay renderer. It can draw labels, points, circles, boxes and arrows; it has no executor reference and cannot click/type.
10. **Local store** — encrypted provider secrets, preferences, task summaries and optional app notes. Raw audio/video/screen frames are ephemeral and not persisted by default.
11. **Diagnostics** — local timing metrics, bounded logs, crash-safe session recovery, no analytics/telemetry by default.

Core event contract:
- `SessionStarted`, `PartialTranscript`, `UserInstruction`, `ObservationUpdated`, `PlanDelta`, `ActionProposed`, `ApprovalRequested`, `ActionDispatched`, `ActionVerified`, `UserTakeover`, `StopRequested`, `SessionEnded`.
- Every action carries session ID, target package, observation generation, expiry, mode, and safety classification.
- A new observation, app switch, user touch, new instruction, or Stop invalidates stale queued actions.
- A successful accessibility dispatch is not proof of task completion. Completion requires a fresh observation and evidence matching the requested outcome.

## 4. UI surfaces — design each as a separate Android page

### A. Quick Control / Home
Purpose: launch and steer, not a dense dashboard.
- Top: small Freefall identity, connection/session state, settings entry.
- Centre: Drop with calm idle motion; concise status text.
- Main control: large, thumb-reachable Talk button; adjacent keyboard entry affordance. While listening, show live partial transcript in-place.
- Four-mode selector with short labels and a one-line explanation; selected mode is visually obvious.
- Active task strip appears only during a session, with current action and Stop always reachable.
- Recent sessions compactly below; no giant dashboard cards.
- Motion: idle Drop breath 2–3% over 2–3 s; press feedback 100–140 ms; mode switch 160–200 ms; composer expands smoothly but never pushes Stop off-screen.

### B. Live Session Workspace
Purpose: real-time collaboration while the user stays in the target app.
- Compact top bar: target app name/icon, capture and microphone indicators, mode, elapsed session time, collapse and Stop.
- Screen preview is optional and privacy-aware; the live app remains visible behind the workspace/overlay where possible.
- Transcript panel shows partial user speech, committed utterances, assistant replies, and user corrections distinctly.
- Action timeline streams one action at a time with states: proposed, checking, waiting for approval, acting, verifying, done, blocked.
- Steering composer remains available during execution; new instruction cancels stale plan before replanning.
- Approval sheet names the exact target and consequence; buttons: Cancel and Allow once. For consequential actions, optional short countdown with Cancel/Do now.
- Motion: waveform only while mic active; subtle thinking shimmer; action progress is determinate when possible; verification pulse; approval amber hold; errors settle, do not flash.

### C. Drop Companion + Guide Overlay
Purpose: system-wide presence over supported foreground apps.
- Small movable Drop; tap opens a compact radial/vertical action surface: Talk, Type, Guide, Pause/Resume, Stop.
- Drag moves the companion; snap to screen edge; remember last position per orientation; respect cutouts and system bars.
- Guide draws annotations in a transparent overlay: pointer, circle, rectangle, arrow, highlight, short label. It must be read-only.
- Annotation anchors are tied to screen coordinates plus observation generation; discard/re-ground after rotation, scroll, layout change or app switch.
- Touch-through behavior must be carefully scoped: annotations should not steal touches except the companion controls. Never create invisible full-screen touch interception.
- Motion: idle floating 2–3%; listening rings; thinking shimmer; working travels briefly toward the target then settles; approval amber freeze; error one small shake; done check then idle. Respect animator duration scale and reduced-motion settings.

### D. History + Replay
Purpose: transparent evidence, not just a chat transcript.
- Session cards show task title, date, mode, provider, outcome and duration.
- Detail shows ordered actions, approvals, blocked steps, verification evidence and timings.
- Replay is a textual/action timeline by default. Do not store screen recordings by default.
- Rerun starts in Dry-run unless the user explicitly chooses another mode.
- Motion: timeline expands/collapses; no autoplaying screen replay.

### E. Onboarding + Settings
Purpose: progressive setup and explicit trust.
- Demo works without permissions or keys.
- Separate opt-in cards for Accessibility, screen capture, microphone, overlay. Request each at the moment it is needed, with a plain-language explanation.
- Provider setup states exactly what text/audio/images leave the device and to which endpoint.
- Private/local mode must fail closed if the chosen provider or speech recognizer is not local.
- Settings grouped: Models & data destinations; Voice; Control & permissions; Safety; Privacy; App notes/integrations; Appearance.
- Motion: permission readiness checklist updates gently; no fake success state before Android confirms permission.

## 5. Four modes — behavioral contract

- **Dry-run:** observe and plan against the real foreground app; show proposed targets and actions; no click, type, swipe, open, or mutation.
- **Background:** semantic Accessibility actions in the currently visible target app without visible pointer/cursor animation. Never promise hidden-window control.
- **Drive:** visible-app control with clear action feedback. Any manual touch/typing cancels the active gesture and yields control immediately.
- **Guide:** annotations only. The Guide subsystem must be structurally unable to invoke action execution.

## 6. Quality and performance gates

Target low/mid Android devices, including 4 GB RAM:
- No permanent high-rate screen capture. Adaptive sampling only during explicit active sessions; pause sampling when screen is unchanged or app is not relevant.
- One latest-frame slot plus bounded transport queue; drop stale frames instead of building latency.
- Downscale before encoding; avoid retaining multiple full-resolution bitmaps.
- Reuse Compose nodes and avoid continuous animation when idle; honor system animation scale.
- Stop capture/audio/network immediately on Stop, permission revocation, service destruction, or session end.
- Test screen rotation, split-screen, fold/unfold, app switch, secure windows, keyboard open, permission revocation, low memory, process death, OEM battery restrictions, and Talk/Stop races.
- Unit tests for parser/schema, stale action invalidation, mode isolation, confirmation binding/expiry, protected fields, queue bounds, and state machine.
- Instrumented tests for overlay movement/touch-through, accessibility re-grounding, MediaProjection lifecycle, and takeover.
- Benchmark CPU, memory, battery, capture cadence, action latency and frame-drop rate on a real low-end device before calling it lightweight.

## 7. Delivery sequence

1. Freeze requirements and feature matrix from Skydive, Freefall, Android official APIs, and real workflow demonstrations.
2. Design and review all five UI surfaces and state/motion rules before coding them.
3. Create isolated `android-v2/` project from an empty package; keep legacy app untouched.
4. Implement session state machine, safety contract, event schema and deterministic Demo.
5. Implement foreground observation, live overlay and Guide renderer.
6. Implement streaming voice + planner adapter + interruption/barge-in.
7. Implement safe execution modes and verified task loop.
8. Add local history, privacy controls, provider settings and integrations.
9. Run unit/instrumentation/emulator tests, then real-device tests on multiple Android versions/OEMs.
10. Publish a test APK only after build, tests, and install/launch checks pass; do not describe an emulator infrastructure failure as an app pass.

## 8. Reference material reviewed

- OpenAI Skydive announcement and product walkthrough: https://openai.com/index/meet-skydive/
- Official Skydive video: https://www.youtube.com/watch?v=suIHOhNhgao
- Freefall upstream project and README: https://github.com/walidboulanouar/freefall
- Freefall feature walkthrough / UI and Drop states: https://freefall.sh/
- Secondary Freefall video: https://www.youtube.com/watch?v=oMKiau-iB_E
- Independent Android Freefall implementation used only as a platform feasibility reference (not as source code to copy): https://colonelpanic8.github.io/freefall/
- Android implementation must be checked against current Android developer documentation for AccessibilityService, MediaProjection, foreground services, and special app access before implementation.
