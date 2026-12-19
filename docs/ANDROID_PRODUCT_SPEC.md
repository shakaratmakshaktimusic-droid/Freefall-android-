# Freefall Android — Product and Interaction Specification

Status: foundation specification for the clean Android implementation.
Reference implementations: OpenAI Skydive (desktop) and Freefall v0.3.0.
Android app identity: `com.freefall.mobile`.

## Product promise

Freefall is a real-time screen-and-voice agent, not a chatbot with a command box. The user can speak or type naturally, see the agent's understanding of the current screen, watch actions as they happen, redirect it mid-task, and take control immediately.

Freefall retains its distinctive additions: broad planner-provider choice, local/self-hosted models, a fast decision layer, instant commands that avoid a model call, four operating modes, Guide annotations, MCP/external-agent access, app-specific notes, local history/replay, and six timing clocks.

## The interaction loop

1. **Observe continuously when a session is active.** MediaProjection delivers timestamped frames. Use adaptive sampling: higher cadence during speech/interaction, lower cadence while idle, and change-gating to avoid encoding/sending identical frames. The first frame is never captured or transmitted before explicit user consent.
2. **Listen incrementally.** Push-to-talk and optional full-duplex Live voice use 16 kHz PCM. Partial transcripts are visible. A complete request is not required before the fast decision layer can identify an obvious intent or prepare an initial task.
3. **Decide quickly.** A typed decision interface handles bounded questions: addressed-to-agent, task-complete, risky action, target disambiguation, stale plan, and whether the user has taken over. Local rules provide a safety floor when no decision model is connected.
4. **Plan.** A planner emits structured tool calls or a strict one-command-per-line stream. Never treat arbitrary prose as an action. Keep a typed plan state and clear progress.
5. **Gate and dispatch each action.** Every action is validated against the current screen, mode, user intent and Safety Gate. Commands are serialized; stale queued commands are cancelled after screen transitions, a new instruction, or manual takeover.
6. **Verify and adapt.** Observe the resulting UI and use the fast decision layer plus planner to determine whether to continue, recover, ask a question or finish. Do not claim completion from action dispatch alone.
7. **Yield to the user.** Stop cancels the provider stream, pending queue and gesture immediately and releases held input. Manual touch/typing takes priority; never fight the user for control.

## Four Freefall modes

| Mode | Android behaviour | Explicit boundary |
|---|---|---|
| Dry-run | Observe/plan and preview target/actions. No taps, typing or gestures are dispatched. | A useful permission-free first experience. |
| Background | Use Accessibility actions against the currently visible target app without moving a pointer or displaying a cursor. | Android does not provide general control of arbitrary hidden app windows. Never imply that it does. |
| Drive | Use Accessibility gestures and visible controls on the current screen. Show action feedback and an always-available Stop/takeover control. | Manual user input cancels agent control immediately. Protected/system surfaces may reject automation. |
| Guide | Explain, point, circle, highlight and draw on top of the current screen. | Read-only: the executor rejects every action that taps, types, scrolls or opens an app. |

## Android permission design

- **Microphone:** request only after the user taps Talk/Live voice. Text input remains available if declined.
- **Screen sharing:** start the Android MediaProjection consent flow only after the user selects Start screen session or enables screen sharing. Resume the exact pending action on ActivityResult; do not route the user to Home or require a relaunch. Explain that Android may ask again for a new projection session.
- **Accessibility:** explain why it is needed (read visible controls, tap/type/scroll) and deep-link to Accessibility settings only after the user chooses Enable app control. App startup, onboarding preview and text-only chat do not depend on it.
- **Overlay:** use an Accessibility overlay for Guide annotations only when the Accessibility service is enabled. Do not request the generic draw-over-other-apps permission just to show the normal Drop. No overlay may cover the status bar, navigation controls, password fields or sensitive system dialogs.
- **Notifications:** only for an active, user-started background session / Stop action where Android requires a foreground-service notification. Never start an always-on microphone or capture service at boot.

## Screens and page behaviour

### 1. Onboarding
A short, skippable sequence: welcome and permission-free Demo; choose provider or continue with Demo; explain data destinations; optional permissions with separate Enable buttons; finish on Home. A readiness checklist reports exact missing capability without blocking the rest of the app. Never bundle microphone and screen-capture permission prompts into one launch step.

### 2. Home
Top: Freefall identity and a small provider/session status indicator, inside system safe insets.
Centre: the animated Drop and one sentence describing its state.
Composer: text field, Talk button, send button and optional live-session entry. The composer stays usable while a session is active for typed steering.
Modes: compact four-way selector with short, accurate descriptions.
Recent: the latest task and a link to History. Avoid a dense settings dashboard on Home.

### 3. Live session
A dedicated, dismissible session workspace: live screen preview (only after consent), capture/microphone indicators, live transcript, audio waveform, current agent state, concise action timeline, text steering field, Talk/voice toggle, pause/stop controls, and speed control. New text or speech supersedes stale queued work. If a stream/provider fails, show a useful status with Retry/Switch provider; do not leave an indefinite spinner.

### 4. Action / Guide overlay
A small, safe-area-aware companion layer for the visible target app. Guide annotations are anchored to current screen coordinates and expire or re-ground after layout changes. Show one clear label or step at a time; do not cover the target or system controls. Drive overlay exposes Stop/takeover. The overlay may be repositioned by the user but never appears over the status bar.

### 5. History and Replay
List sessions by date and result, filter by completed/stopped/failed, open a detail view with ordered actions, verification results, provider, mode, and the six clocks. Replay reconstructs the text/action timeline by default; screen images are not retained unless the user explicitly turns on a local-only capture option. Rerun asks before taking action and starts in Dry-run unless the user chooses otherwise.

### 6. Settings
Separate groups:
- Models: planner, fast decision model, Live model, provider model IDs, local/self-hosted endpoints, key test/connection status.
- Voice: push-to-talk, language, local STT model/download, spoken replies, Live full duplex.
- Control: four mode defaults, action speed, takeover sensitivity, Stop shortcut/quick control.
- Permissions: Accessibility, screen sharing (session-only), microphone, notification status with exact Android settings deep links.
- Privacy: whole-screen/private-app scope, what is transmitted, what is stored, delete history, local-only options.
- Safety: confirm sends/deletes/payments/credentials, confirmation timeout, app/window closing confirmation, never disable critical safeguards without explicit acknowledgement.
- Integrations: MCP/local bridge and supported tool providers, with connection test and local-only default.
- Appearance: theme, motion intensity, Drop size and overlay position.

## Motion language

Use Compose-native animation and a vector/canvas Drop; do not ship a heavy video or 3D engine.
- Idle: subtle 2–3% float/breath, 2.2–2.8 s loop.
- Listening: two low-opacity radial ripples and a waveform reacting to input level; avoid rapid flashing.
- Thinking: slow orbit/shimmer; progress copy remains readable.
- Working: Drop follows a short eased path toward the selected target with a restrained trail; action highlight appears only after fresh grounding.
- Waiting approval: amber hold state, stable pulse and visible countdown with Cancel/Approve.
- Paused/takeover: freeze movement immediately; show a small amber pause mark.
- Error: one short horizontal shake and a persistent plain-language error card; no repeated alarm animation.
- Done: settle into place, one soft confirmation ring, then return to idle.
- Respect Android animator duration scale and reduced-motion preference. Keep steady-state Home animations inexpensive on 4 GB RAM devices.

## Technical architecture

- Compose UI and ViewModel state are separate from agent/runtime services.
- `ScreenStream`: MediaProjection + ImageReader, adaptive frame cadence, JPEG downscale, timestamps, bounded frame buffer, explicit stop callback.
- `VoiceStream`: AudioRecord 16 kHz PCM, partial transcription / Live audio, clear mic-state flow and cancel semantics.
- `LiveTransport`: bidirectional websocket adapter (Gemini Live / OpenAI Realtime); handles setup, content, audio output, tool calls, tool responses, interruption and reconnect.
- `PlannerProvider`: streaming providers (OpenAI, Anthropic, Gemini, OpenRouter, DeepSeek, OpenAI-compatible/local) with a consistent typed result contract.
- `DecisionProvider`: short bounded decision requests, local typed rules as fallback, independent from planner model.
- `CommandRouter`: instant commands first; line/tool-call streaming; strict parsing; serial dispatch; immediate cancellation on new user instruction.
- `AndroidActionExecutor`: Accessibility actions by freshly resolved node, dispatchGesture for Drive, launcher intents, text insertion only into non-secure nodes. Return explicit accepted/failed/verified status.
- `SafetyMonitor`: inspect action and target before dispatch, user confirmation for irreversible/high-risk actions, input takeover, protected-app/password checks.
- `GuideOverlay`: Accessibility overlay window and annotation canvas, isolated from the action executor.
- `LocalStore`: encrypted provider secrets, settings, task summaries, app notes and action metadata; no raw screen/audio persistence by default.
- `McpBridge`: local-only, authenticated, opt-in interface reusing the same router and safety gate.
- `Telemetry/Replay`: local six-clock timing records and replayable event timeline, no hidden cloud telemetry.

## Acceptance gates

1. App opens without permission prompts; Demo, typed requests and settings work.
2. Mic permission is requested only from Talk; denying it leaves text usable.
3. Screen share permission is requested only when starting a screen session; accepting returns to the active Freefall session, denying leaves the app usable.
4. Accessibility setup returns to the app and accurately reflects enabled state.
5. First complete planner command begins execution before the provider finishes generating later lines.
6. A new user instruction cancels stale queued actions; Stop cancels immediately and releases gestures.
7. Drive actions are grounded against current elements; no reused node IDs after screen changes.
8. Guide never dispatches an action and annotations disappear on Exit/Stop.
9. A screen change requires fresh observation before the next plan; unsupported commands and provider errors never produce false Done.
10. Risky actions pause for a clear, cancellable confirmation; decline/timeout means no action.
11. Tests cover parser, instant commands, decisions, Safety Gate, provider errors, stream cancellation, tool calls, permission flows, capture lifecycle, overlay bounds, activity navigation, and real Accessibility interaction in an emulator.
12. Measure memory, CPU, battery and frame rate on low/mid Android hardware before release.

## Reference sources

- Skydive product: https://openai.com/index/meet-skydive/
- Skydive help: https://learn.chatgpt.com/docs/features/skydive
- Skydive deployment safety appendix: https://deploymentsafety.openai.com/gpt-6-1-terra/skydive
- Freefall source and versioned features: https://github.com/walidboulanouar/freefall
- Freefall architecture / commands / safety / Live mode: `README.md`, `src/freefall/brain/loop.py`, `src/freefall/commands.py`, `src/freefall/safety/gate.py`, `src/freefall/live/`
