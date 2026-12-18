import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import { LineParser, norm1000ToPx, parseCommandLine } from '../src/freefall/commands';
import { matchInstant } from '../src/freefall/instant';
import { decodeBinaryHeader, encodeBinaryHeader } from '../src/freefall/protocol';
import { buildRoutineCandidate, matchRoutine } from '../src/freefall/routines';
import { SafetyGate } from '../src/freefall/safety';

test('binary header round-trips 13-byte big-endian layout (>BdI)', () => {
  const bytes = encodeBinaryHeader(0x01, 1734500.25, 42);
  assert.equal(bytes.byteLength, 13);
  assert.equal(bytes[9], 0);
  assert.equal(bytes[12], 42);
  const decoded = decodeBinaryHeader(bytes);
  assert.equal(decoded.kind, 0x01);
  assert.ok(Math.abs(decoded.ts - 1734500.25) < 1e-6);
  assert.equal(decoded.seq, 42);
});

test('LineParser streams incremental chunks and parses #N + Guide ink', () => {
  const parser = new LineParser();
  assert.equal(parser.push('circle #3 ').length, 0);
  const first = parser.push('color=orange keep\nstep 1 #3 "Tap Send"\n');
  assert.equal(first.length, 2);
  assert.equal(first[0].verb, 'circle');
  assert.equal(first[0].category, 'draw');
  assert.equal(first[0].elementRef, 3);
  assert.equal(first[0].color, 'orange');
  assert.equal(first[0].keep, true);
  assert.equal(first[1].verb, 'step');
  assert.equal(first[1].stepNum, 1);
  assert.equal(first[1].label, 'Tap Send');
  assert.equal(norm1000ToPx(500, 1080), 540);
});

test('matchInstant handles Android system nav and repeated scrolling', () => {
  const back = matchInstant('go back');
  assert.ok(back);
  assert.equal(back.commands[0], 'key android_back');

  const scroll = matchInstant('scroll down');
  assert.ok(scroll);
  assert.equal(scroll.commands[0], 'scroll 0 -420');

  const again = matchInstant('again', { lastScrollCmd: scroll.commands[0] });
  assert.ok(again);
  assert.equal(again.commands[0], 'scroll 0 -420');

  const openWallet = matchInstant('open Wallet');
  assert.ok(openWallet);
  assert.equal(openWallet.commands[0], 'open "Wallet"');
});

test('SafetyGate blocks destructive shell, isolates Guide mode, and enforces confirmation floors', () => {
  const gate = new SafetyGate(true);
  const nodes = [
    { id: 1, role: 'password' as const, label: 'Enter 4-digit UPI PIN', bounds: [70, 380, 860, 100] as [number, number, number, number], secure: true },
    { id: 2, role: 'button' as const, label: 'Pay ₹500 via UPI', bounds: [70, 530, 860, 105] as [number, number, number, number] },
    { id: 3, role: 'button' as const, label: 'Send', bounds: [735, 760, 200, 95] as [number, number, number, number] },
  ];

  // Hard shell blocks
  assert.equal(gate.inspect('shell "rm -rf /"', { mode: 'drive', axNodes: nodes }).level, 'deny');
  assert.equal(gate.inspect('bash "echo cm0gLXJmIC8= | base64 -d"', { mode: 'drive', axNodes: nodes }).level, 'deny');

  // Guide mode read-only guarantee
  assert.equal(gate.inspect('press #2', { mode: 'guide', axNodes: nodes }).level, 'deny');
  assert.equal(gate.inspect('circle #2 color=orange keep', { mode: 'guide', axNodes: nodes }).level, 'allow');

  // Confirmation floors
  const payAudit = gate.inspect('press #2', { mode: 'drive', axNodes: nodes });
  assert.equal(payAudit.level, 'confirm');
  assert.equal(payAudit.confirmKind, 'pay');

  const sendAudit = gate.inspect('press #3', { mode: 'drive', axNodes: nodes });
  assert.equal(sendAudit.level, 'confirm');
  assert.equal(sendAudit.confirmKind, 'send');

  // Quit/close confirm even when confirmBeforeCommit is false
  gate.confirmBeforeCommit = false;
  assert.equal(gate.inspect('quit', { mode: 'drive', axNodes: nodes }).level, 'confirm');
  assert.equal(gate.inspect('close', { mode: 'drive', axNodes: nodes }).level, 'confirm');
});

test('Routines build parameterized steps and match by run <name>', () => {
  const cand = buildRoutineCandidate({
    prompt: 'search contacts Aarav',
    appPackage: 'com.vivo.contacts',
    appName: 'Directory',
    executedSteps: ['focus #1', 'type #1 "Aarav"'],
  });
  assert.ok(cand);
  assert.deepEqual(cand.params, ['query']);
  assert.equal(cand.steps[1], 'type #1 "<query>"');

  const matched = matchRoutine('run search contacts Priya', [
    {
      id: 'r1',
      name: 'search contacts',
      appPackage: 'com.vivo.contacts',
      appName: 'Directory',
      steps: cand.steps,
      params: cand.params,
      createdAt: Date.now(),
      runCount: 0,
    },
  ], 'com.vivo.contacts');
  assert.ok(matched);
  assert.equal(matched.resolvedSteps[1], 'type #1 "priya"');
});

test('Native Android Kotlin & Gradle project structure is complete', () => {
  const required = [
    'android/README.md',
    'android/settings.gradle.kts',
    'android/build.gradle.kts',
    'android/gradle/libs.versions.toml',
    'android/app/build.gradle.kts',
    'android/app/src/main/AndroidManifest.xml',
    'android/app/src/main/java/ai/freefall/android/MainActivity.kt',
    'android/app/src/main/java/ai/freefall/android/accessibility/FreefallAccessibilityService.kt',
    'android/app/src/main/java/ai/freefall/android/audio/VoiceEngine.kt',
    'android/app/src/main/java/ai/freefall/android/brain/BrainLoop.kt',
    'android/app/src/main/java/ai/freefall/android/brain/PromptBuilder.kt',
    'android/app/src/main/java/ai/freefall/android/brain/StreamGuard.kt',
    'android/app/src/main/java/ai/freefall/android/capture/ScreenCaptureService.kt',
    'android/app/src/main/java/ai/freefall/android/core/CommandParser.kt',
    'android/app/src/main/java/ai/freefall/android/core/Decider.kt',
    'android/app/src/main/java/ai/freefall/android/core/OpenLinks.kt',
    'android/app/src/main/java/ai/freefall/android/core/PrivacyGuard.kt',
    'android/app/src/main/java/ai/freefall/android/core/Protocol.kt',
    'android/app/src/main/java/ai/freefall/android/core/Redact.kt',
    'android/app/src/main/java/ai/freefall/android/core/RoutinesStore.kt',
    'android/app/src/main/java/ai/freefall/android/core/SafetyGate.kt',
    'android/app/src/main/java/ai/freefall/android/execution/CommandExecutor.kt',
    'android/app/src/main/java/ai/freefall/android/net/BrainClient.kt',
    'android/app/src/main/java/ai/freefall/android/net/PlannerProviders.kt',
    'android/app/src/main/java/ai/freefall/android/overlay/FloatingCompanionService.kt',
    'android/app/src/main/java/ai/freefall/android/ui/ControlDeckScreen.kt',
    'android/app/src/main/java/ai/freefall/android/ui/FreefallViewModel.kt',
    'android/app/src/main/java/ai/freefall/android/ui/OnboardingScreen.kt',
    'android/app/src/test/java/ai/freefall/android/FreefallCoreTests.kt',
    'android/app/src/test/java/ai/freefall/android/FreefallIntegrationTests.kt',
  ];
  for (const rel of required) {
    assert.ok(fs.existsSync(path.resolve(process.cwd(), rel)), `Missing ${rel}`);
  }
  assert.ok(!fs.existsSync(path.resolve(process.cwd(), 'android/app/src/main/java/ai/freefall/android/net/DirectProviders.kt')));
  const cmdCheck = parseCommandLine('type #2 "hello world"');
  assert.equal(cmdCheck?.elementRef, 2);
  assert.equal(cmdCheck?.text, 'hello world');
});
