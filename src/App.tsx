import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Download, Mic, MicOff, Moon, Play, Send, Shield, Square, Sun } from 'lucide-react';
import { CanopyDrop } from './components/CanopyDrop';
import { OnboardingModal } from './components/OnboardingModal';
import { PhoneSandbox, type InkItem } from './components/PhoneSandbox';
import { AndroidProjectTab } from './components/AndroidProjectTab';
import { TasksClocksTab } from './components/TasksClocksTab';
import { SettingsTab } from './components/SettingsTab';
import { LineParser, parseCommandLine, type ParsedCommand } from './freefall/commands';
import { matchInstant } from './freefall/instant';
import {
  createInitialPhoneState,
  getAxElementsForPhone,
  MOCK_APPS,
  type MockAppId,
  type PhoneState,
} from './freefall/mockPhone';
import type {
  AppNoteEntry,
  BuddyState,
  ClockSample,
  FreefallMode,
  FreefallTask,
  MemoryFact,
  RoutineCandidate,
  SavedRoutine,
} from './freefall/protocol';
import { buildRoutineCandidate, matchRoutine } from './freefall/routines';
import { SafetyGate } from './freefall/safety';

type ActiveTab = 'simulator' | 'tasks' | 'android' | 'settings';

const QUICK_CHIPS = [
  'reply saying Running 10 minutes late',
  'pay 500 via UPI',
  'guide me where Send is',
  'scroll down',
  'open Wallet',
  'go back',
];

export default function App() {
  const [activeTab, setActiveTab] = useState<ActiveTab>('simulator');
  const [darkMode, setDarkMode] = useState<boolean>(() => {
    return localStorage.getItem('freefall_dark') !== 'false';
  });
  const [geminiConfigured, setGeminiConfigured] = useState(false);

  const [phone, setPhone] = useState<PhoneState>(createInitialPhoneState);
  const [mode, setMode] = useState<FreefallMode>('drive');
  const [provider, setProvider] = useState<'fake:demo' | 'gemini'>('fake:demo');
  const [privateMode, setPrivateMode] = useState(false);
  const [confirmBeforeCommit, setConfirmBeforeCommit] = useState(true);
  const [speakReplies, setSpeakReplies] = useState(true);
  const [speechRate, setSpeechRate] = useState(1.0);
  const [showAxOverlay, setShowAxOverlay] = useState(false);
  const [brainWsUrl, setBrainWsUrl] = useState('ws://127.0.0.1:8765/v1/session');
  const [deviceProfile, setDeviceProfile] = useState<'vivo' | 'pixel' | 'samsung' | 'xiaomi'>('vivo');
  const [setupOpen, setSetupOpen] = useState(false);

  const [buddyState, setBuddyState] = useState<BuddyState>('idle');
  const [dropPos, setDropPos] = useState<{ x: number; y: number }>({ x: 840, y: 780 });
  const [rippleAt, setRippleAt] = useState<{ x: number; y: number } | null>(null);
  const [inkItems, setInkItems] = useState<InkItem[]>([]);

  const [promptInput, setPromptInput] = useState('');
  const [listening, setListening] = useState(false);
  const [transcript, setTranscript] = useState<Array<{ id: string; role: 'user' | 'freefall' | 'safety'; text: string }>>([
    {
      id: 'welcome',
      role: 'freefall',
      text: 'Freefall for Android is ready. Try a command, inspect #N nodes, test Guide ink drawings, or download the native Kotlin project.',
    },
  ]);

  const [tasks, setTasks] = useState<FreefallTask[]>([]);
  const [clocks, setClocks] = useState<ClockSample[]>([]);
  const [routines, setRoutines] = useState<SavedRoutine[]>(() => {
    try {
      return JSON.parse(localStorage.getItem('freefall_routines') || '[]');
    } catch {
      return [];
    }
  });
  const [candidate, setCandidate] = useState<RoutineCandidate | null>(null);

  const [appNotes, setAppNotes] = useState<AppNoteEntry[]>(() => {
    try {
      return JSON.parse(localStorage.getItem('freefall_notes') || '[]');
    } catch {
      return [];
    }
  });
  const [memoryEnabled, setMemoryEnabled] = useState(true);
  const [memories, setMemories] = useState<MemoryFact[]>(() => {
    try {
      return JSON.parse(localStorage.getItem('freefall_memory') || '[]');
    } catch {
      return [];
    }
  });

  const [pendingConfirm, setPendingConfirm] = useState<{
    command: string;
    reason: string;
    secondsLeft: number;
  } | null>(null);

  const safetyRef = useRef(new SafetyGate(true));
  const confirmResolverRef = useRef<((allow: boolean) => void) | null>(null);
  const abortControllerRef = useRef<AbortController | null>(null);
  const lastScrollCmdRef = useRef<string | undefined>(undefined);
  const lastEscTimeRef = useRef<number>(0);
  const navHistoryRef = useRef<MockAppId[]>(['Directory']);

  const axNodes = useMemo(() => getAxElementsForPhone(phone), [phone]);
  const activeAppMeta = useMemo(
    () => MOCK_APPS.find((a) => a.id === phone.activeApp) ?? MOCK_APPS[0],
    [phone.activeApp]
  );

  // Sync Tailwind dark class on <html>
  useEffect(() => {
    document.documentElement.classList.toggle('dark', darkMode);
    localStorage.setItem('freefall_dark', String(darkMode));
  }, [darkMode]);

  useEffect(() => {
    localStorage.setItem('freefall_routines', JSON.stringify(routines));
  }, [routines]);

  useEffect(() => {
    localStorage.setItem('freefall_notes', JSON.stringify(appNotes));
  }, [appNotes]);

  useEffect(() => {
    localStorage.setItem('freefall_memory', JSON.stringify(memories));
  }, [memories]);

  useEffect(() => {
    safetyRef.current.confirmBeforeCommit = confirmBeforeCommit;
  }, [confirmBeforeCommit]);

  useEffect(() => {
    fetch('/api/health')
      .then((r) => r.json())
      .then((d) => setGeminiConfigured(Boolean(d?.geminiConfigured)))
      .catch(() => {});
  }, []);

  const appendLog = useCallback((role: 'user' | 'freefall' | 'safety', text: string) => {
    setTranscript((prev) => [{ id: `${Date.now()}_${Math.random()}`, role, text }, ...prev].slice(0, 40));
  }, []);

  const speakText = useCallback(
    (text: string) => {
      if (!speakReplies || !text.trim() || typeof window === 'undefined' || !('speechSynthesis' in window)) return;
      try {
        window.speechSynthesis.cancel();
        const utter = new SpeechSynthesisUtterance(text);
        utter.rate = speechRate;
        window.speechSynthesis.speak(utter);
      } catch {
        // Ignore TTS blocks in headless environments
      }
    },
    [speakReplies, speechRate]
  );

  const stopPanic = useCallback(() => {
    abortControllerRef.current?.abort();
    abortControllerRef.current = null;
    if (confirmResolverRef.current) {
      confirmResolverRef.current(false);
      confirmResolverRef.current = null;
    }
    setPendingConfirm(null);
    setInkItems([]);
    setRippleAt(null);
    setBuddyState('idle');
    if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
      window.speechSynthesis.cancel();
    }
    appendLog('safety', 'Kill Switch activated — halted execution and cleared all overlays.');
  }, [appendLog]);

  // Esc once clears Guide ink; Esc twice within 1s triggers Panic Kill Switch
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return;
      const now = Date.now();
      if (now - lastEscTimeRef.current <= 1000) {
        stopPanic();
      } else {
        setInkItems([]);
      }
      lastEscTimeRef.current = now;
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [stopPanic]);

  const awaitUserConfirmation = useCallback((command: string, reason: string): Promise<boolean> => {
    return new Promise((resolve) => {
      let finished = false;
      const finish = (allow: boolean) => {
        if (finished) return;
        finished = true;
        clearInterval(timer);
        confirmResolverRef.current = null;
        setPendingConfirm(null);
        resolve(allow);
      };
      confirmResolverRef.current = finish;

      let secondsLeft = 60;
      setPendingConfirm({ command, reason, secondsLeft });
      const timer = setInterval(() => {
        secondsLeft -= 1;
        if (secondsLeft <= 0) {
          finish(false);
        } else {
          setPendingConfirm({ command, reason, secondsLeft });
        }
      }, 1000);
    });
  }, []);

  const applyCommandToPhone = useCallback(
    async (parsed: ParsedCommand, currentPhone: PhoneState): Promise<PhoneState> => {
      const nodes = getAxElementsForPhone(currentPhone);
      const refNode = parsed.elementRef !== undefined ? nodes.find((n) => n.id === parsed.elementRef) : undefined;

      // Animate Canopy Drop unless in background mode
      if (mode !== 'background') {
        if (refNode) {
          const [x, y, w, h] = refNode.bounds;
          const cx = Math.round(x + w / 2);
          const cy = Math.round(y + h / 2);
          setDropPos({ x: cx, y: cy });
          if (parsed.category === 'action') {
            setRippleAt({ x: cx, y: cy });
            setTimeout(() => setRippleAt(null), 420);
          }
        } else if (parsed.points?.[0]) {
          const pt = parsed.points[0];
          setDropPos(pt);
          if (parsed.category === 'action') {
            setRippleAt(pt);
            setTimeout(() => setRippleAt(null), 420);
          }
        }
      }

      if (parsed.category === 'draw') {
        if (parsed.verb === 'clear') {
          setInkItems([]);
        } else if (parsed.verb === 'erase' && parsed.id) {
          setInkItems((prev) => prev.filter((item) => item.id !== parsed.id));
        } else {
          const itemId = parsed.id ?? `ink_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`;
          setInkItems((prev) => {
            const withoutSame = prev.filter((p) => p.id !== itemId);
            return [...withoutSame, { id: itemId, cmd: parsed }].slice(-24);
          });
        }
        return currentPhone;
      }

      if (parsed.verb === 'say' && parsed.text) {
        appendLog('freefall', parsed.text);
        speakText(parsed.text);
        return currentPhone;
      }

      if (mode === 'dry_run') {
        return currentPhone;
      }

      // Mutate phone state cleanly
      let next = { ...currentPhone };
      if (parsed.verb === 'open') {
        const name = (parsed.args[0] || '').toLowerCase();
        const found = MOCK_APPS.find((a) => a.name.toLowerCase() === name || a.id.toLowerCase() === name);
        if (found) {
          navHistoryRef.current.push(next.activeApp);
          next.activeApp = found.id;
        }
      } else if (parsed.verb === 'key') {
        const k = (parsed.args[0] || '').toLowerCase();
        if (k === 'android_back') {
          next.activeApp = navHistoryRef.current.pop() ?? 'Directory';
        } else if (k === 'android_home') {
          next.activeApp = 'Directory';
        }
      } else if (parsed.verb === 'scroll') {
        lastScrollCmdRef.current = parsed.raw;
        const dy = Number.parseInt(parsed.args[1] ?? '-420', 10) || -420;
        next.scrollOffset = Math.max(-400, Math.min(400, next.scrollOffset + (dy < 0 ? -180 : 180)));
      } else if (parsed.verb === 'type') {
        const text = parsed.text ?? '';
        if (next.activeApp === 'Messages') next.messageDraft = text;
        else if (next.activeApp === 'Directory') next.searchQuery = text;
        else if (next.activeApp === 'Notes') next.noteDraft = text;
        else if (next.activeApp === 'Browser') next.browserUrl = text;
        else if (next.activeApp === 'Wallet') next.upiPin = text;
      } else if (parsed.verb === 'press' || parsed.verb === 'click' || parsed.verb === 'double') {
        const label = (refNode?.label ?? '').toLowerCase();
        if (next.activeApp === 'Messages' && label.includes('send')) {
          if (next.messageDraft.trim()) {
            next.sentMessages = [
              ...next.sentMessages,
              { sender: 'You', text: next.messageDraft.trim(), time: '17:45' },
            ];
            next.messageDraft = '';
          }
        } else if (next.activeApp === 'Wallet' && label.includes('pay')) {
          next.lastPaymentStatus = 'Paid ₹500 to Studio Cafe · Ref #UPI9921';
        } else if (next.activeApp === 'Wallet' && label.includes('delete')) {
          next.lastPaymentStatus = 'Saved card removed.';
        } else if (next.activeApp === 'Notes' && label.includes('save')) {
          if (next.noteDraft.trim()) {
            next.notesList = [next.noteDraft.trim(), ...next.notesList];
            next.noteDraft = '';
          }
        } else if (next.activeApp === 'Notes' && label.includes('delete')) {
          next.notesList = next.notesList.slice(1);
        } else if (next.activeApp === 'Browser' && label.includes('close')) {
          next.browserUrl = 'about:blank';
        } else if (next.activeApp === 'Settings') {
          if (label.includes('wi-fi')) next.wifiEnabled = !next.wifiEnabled;
          if (label.includes('autostart')) next.autostartEnabled = !next.autostartEnabled;
          if (label.includes('restricted')) next.restrictedAllowed = !next.restrictedAllowed;
        }
      } else if (parsed.verb === 'hotkey') {
        const keys = parsed.args.join(' ').toLowerCase();
        if (keys.includes('equal')) next.browserZoom = Math.min(150, next.browserZoom + 15);
        if (keys.includes('minus')) next.browserZoom = Math.max(80, next.browserZoom - 15);
        if (keys.includes('ctrl w')) next.browserUrl = 'about:blank';
      } else if (parsed.verb === 'close' || parsed.verb === 'quit') {
        next.activeApp = 'Directory';
      }
      return next;
    },
    [appendLog, mode, speakText]
  );

  const runPrompt = useCallback(
    async (rawPrompt: string) => {
      const prompt = rawPrompt.trim();
      if (!prompt) return;

      const t0 = performance.now();
      appendLog('user', prompt);
      setPromptInput('');

      const taskId = `task_${Date.now()}`;
      const newTask: FreefallTask = {
        id: taskId,
        prompt,
        mode,
        appPackage: activeAppMeta.pkg,
        appName: activeAppMeta.name,
        status: 'active',
        commands: [],
        executed: [],
        sayText: '',
        createdAt: Date.now(),
      };
      setTasks((prev) => [newTask, ...prev].slice(0, 30));

      let workingPhone = phone;
      const executedCommands: string[] = [];
      let pathType: ClockSample['path'] = 'instant';
      let netMs = 0;
      let infMs = 0;

      const executeLines = async (lines: string[]) => {
        for (const rawLine of lines) {
          const parsed = parseCommandLine(rawLine);
          if (!parsed) continue;

          const currentNodes = getAxElementsForPhone(workingPhone);
          const focusedNode = currentNodes.find((n) => n.secure || n.role === 'input');
          const audit = safetyRef.current.inspect(rawLine, {
            mode,
            axNodes: currentNodes,
            focusedNode,
          });

          if (audit.level === 'deny') {
            appendLog('safety', audit.reason);
            continue;
          }

          if (audit.level === 'confirm') {
            setBuddyState('confirming');
            appendLog('safety', `Awaiting confirmation: ${audit.reason}`);
            const allowed = await awaitUserConfirmation(rawLine, audit.reason);
            if (!allowed) {
              appendLog('safety', `Cancelled "${rawLine}".`);
              setBuddyState('idle');
              setTasks((prev) => prev.map((t) => (t.id === taskId ? { ...t, status: 'stopped' } : t)));
              return false;
            }
          }

          setBuddyState('acting');
          workingPhone = await applyCommandToPhone(parsed, workingPhone);
          setPhone(workingPhone);
          if (parsed.verb !== 'done') {
            executedCommands.push(rawLine);
          }
          await new Promise((r) => setTimeout(r, mode === 'background' ? 40 : 180));
        }
        return true;
      };

      // 1. Instant local match (~1ms)
      const instant = mode !== 'guide' ? matchInstant(prompt, {
        lastScrollCmd: lastScrollCmdRef.current,
        cursorNorm: dropPos,
      }) : null;

      if (instant) {
        pathType = 'instant';
        if (instant.say) {
          appendLog('freefall', instant.say);
          speakText(instant.say);
        }
        await executeLines(instant.commands);
      } else {
        // 2. Saved Routine match
        const routineMatch = mode !== 'guide' ? matchRoutine(prompt, routines, activeAppMeta.pkg) : null;
        if (routineMatch) {
          pathType = 'routine';
          appendLog('freefall', `Running saved routine "${routineMatch.routine.name}"...`);
          setRoutines((prev) =>
            prev.map((r) =>
              r.id === routineMatch.routine.id ? { ...r, runCount: r.runCount + 1, lastRunAt: Date.now() } : r
            )
          );
          await executeLines([...routineMatch.resolvedSteps, 'done']);
        } else {
          // 3. Planner SSE (/api/plan with Gemini or Demo)
          pathType = provider === 'gemini' ? 'gemini' : 'demo';
          setBuddyState('thinking');
          const controller = new AbortController();
          abortControllerRef.current = controller;
          const netStart = performance.now();

          try {
            const notesForApp = appNotes.find((n) => n.appPackage === activeAppMeta.pkg)?.notes ?? [];
            const resp = await fetch('/api/plan', {
              method: 'POST',
              headers: { 'Content-Type': 'application/json' },
              signal: controller.signal,
              body: JSON.stringify({
                prompt,
                mode,
                provider,
                appPackage: activeAppMeta.pkg,
                appName: activeAppMeta.name,
                privateMode,
                screenSummary: `Active Android app ${activeAppMeta.name}; scroll=${workingPhone.scrollOffset}`,
                axElements: getAxElementsForPhone(workingPhone),
                notes: notesForApp,
                memory: memoryEnabled ? memories.map((m) => m.text) : [],
              }),
            });

            if (!resp.ok || !resp.body) {
              throw new Error(`Planner HTTP ${resp.status}`);
            }

            const reader = resp.body.getReader();
            const decoder = new TextDecoder();
            let sseBuf = '';
            const streamedLines: string[] = [];
            let firstLineTime: number | null = null;
            const parser = new LineParser();

            while (true) {
              const { value, done } = await reader.read();
              if (done) break;
              sseBuf += decoder.decode(value, { stream: true });
              const frames = sseBuf.split('\n\n');
              sseBuf = frames.pop() ?? '';

              for (const frame of frames) {
                const evMatch = /^event:\s*(.+)$/m.exec(frame);
                const dataMatch = /^data:\s*(.+)$/m.exec(frame);
                if (!dataMatch) continue;
                const eventName = evMatch?.[1]?.trim() || 'message';
                const payload = JSON.parse(dataMatch[1]);
                if (eventName === 'error') {
                  throw new Error(payload.error || 'Planner stream error');
                }
                if (eventName === 'line' && typeof payload.line === 'string') {
                  if (firstLineTime === null) {
                    firstLineTime = performance.now();
                    netMs = Math.round(firstLineTime - netStart);
                  }
                  parser.push(`${payload.line}\n`);
                  streamedLines.push(payload.line);
                }
              }
            }
            parser.flush();
            infMs = Math.round(performance.now() - netStart - netMs);
            await executeLines(streamedLines);
          } catch (err) {
            if ((err as Error).name !== 'AbortError') {
              const msg = err instanceof Error ? err.message : 'Request failed';
              appendLog('safety', msg);
              setBuddyState('error');
              setTasks((prev) => prev.map((t) => (t.id === taskId ? { ...t, status: 'error' } : t)));
              return;
            }
          }
        }
      }

      const totalMs = Math.max(2, Math.round(performance.now() - t0));
      setClocks((prev) =>
        [
          {
            id: `clk_${Date.now()}`,
            command: executedCommands[0] ?? prompt,
            obsMs: 4,
            netMs,
            infMs,
            lineMs: 1,
            dispMs: 3,
            appMs: Math.max(1, totalMs - netMs - infMs - 8),
            fbMs: 2,
            totalMs,
            path: pathType,
            timestamp: Date.now(),
          },
          ...prev,
        ].slice(0, 20)
      );

      setTasks((prev) =>
        prev.map((t) =>
          t.id === taskId ? { ...t, status: 'done', executed: executedCommands, finishedAt: Date.now() } : t
        )
      );

      // Learn Routine candidate ONLY inside Private Mode
      if (privateMode && executedCommands.length > 0 && pathType !== 'routine') {
        const cand = buildRoutineCandidate({
          prompt,
          appPackage: activeAppMeta.pkg,
          appName: activeAppMeta.name,
          executedSteps: executedCommands,
        });
        if (cand) setCandidate(cand);
      }

      setBuddyState('done');
      setTimeout(() => setBuddyState((s) => (s === 'done' ? 'idle' : s)), 1200);
    },
    [
      activeAppMeta,
      appNotes,
      appendLog,
      applyCommandToPhone,
      awaitUserConfirmation,
      dropPos,
      memories,
      memoryEnabled,
      mode,
      phone,
      privateMode,
      provider,
      routines,
      speakText,
    ]
  );

  const toggleVoiceMic = () => {
    if (listening) {
      setListening(false);
      setBuddyState('idle');
      return;
    }
    const SpeechRec =
      (window as unknown as { SpeechRecognition?: new () => unknown; webkitSpeechRecognition?: new () => unknown })
        .SpeechRecognition ||
      (window as unknown as { webkitSpeechRecognition?: new () => unknown }).webkitSpeechRecognition;

    if (!SpeechRec) {
      appendLog('safety', 'Browser SpeechRecognition unavailable here; type your command or use Quick Prompts below.');
      return;
    }

    try {
      const recognition = new SpeechRec() as {
        lang: string;
        interimResults: boolean;
        onresult: (e: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void;
        onerror: () => void;
        onend: () => void;
        start: () => void;
      };
      recognition.lang = 'en-US';
      recognition.interimResults = false;
      setListening(true);
      setBuddyState('listening');
      recognition.onresult = (event) => {
        const spoken = event.results[0]?.[0]?.transcript;
        if (spoken) runPrompt(spoken);
      };
      recognition.onerror = () => {
        setListening(false);
        setBuddyState('idle');
      };
      recognition.onend = () => {
        setListening(false);
        setBuddyState((b) => (b === 'listening' ? 'idle' : b));
      };
      recognition.start();
    } catch {
      setListening(false);
      setBuddyState('idle');
    }
  };

  const downloadAndroidZip = () => {
    window.location.href = '/api/android/download.zip';
  };

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900 dark:bg-[#0E1222] dark:text-slate-100">
      {/* Three-Zone Top Bar Contract */}
      <header className="sticky top-0 z-30 border-b border-slate-200 bg-white/90 backdrop-blur-md dark:border-slate-800 dark:bg-[#0E1222]/90">
        <div className="mx-auto flex max-w-7xl items-center justify-between gap-8 px-4 py-3.5 sm:px-6">
          {/* Zone 1: Single-line Brand Wordmark */}
          <a
            href="#top"
            onClick={(e) => {
              e.preventDefault();
              setActiveTab('simulator');
            }}
            className="text-lg font-bold tracking-tight text-slate-900 dark:text-white whitespace-nowrap shrink-0 font-display"
          >
            Freefall
          </a>

          {/* Zone 2: 4 single-line Navigation Tabs */}
          <nav className="flex items-center gap-5 overflow-x-auto text-sm font-medium">
            {(
              [
                ['simulator', 'Simulator'],
                ['tasks', 'Tasks & Clocks'],
                ['android', 'Android Project'],
                ['settings', 'Settings'],
              ] as const
            ).map(([tabId, label]) => (
              <button
                key={tabId}
                type="button"
                onClick={() => setActiveTab(tabId)}
                className={`min-h-[40px] border-b-2 px-1 transition-colors whitespace-nowrap shrink-0 ${
                  activeTab === tabId
                    ? 'border-[#FF6233] text-slate-900 dark:text-white'
                    : 'border-transparent text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100'
                }`}
              >
                {label}
              </button>
            ))}
          </nav>

          {/* Zone 3: Single Primary Action CTA */}
          <div className="shrink-0">
            <button
              type="button"
              onClick={downloadAndroidZip}
              className="inline-flex min-h-[40px] items-center gap-2 rounded-lg bg-[#FF6233] px-4 py-2 text-xs font-semibold text-white hover:bg-[#E34A1C] whitespace-nowrap shrink-0"
            >
              <Download className="h-3.5 w-3.5" />
              <span className="hidden sm:inline">Download Android ZIP</span>
              <span className="sm:hidden">Android ZIP</span>
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-7xl px-4 py-6 sm:px-6 sm:py-8">
        {/* Workspace Toolbar */}
        <div className="mb-6 flex flex-col gap-4 border-b border-slate-200 pb-5 dark:border-slate-800 lg:flex-row lg:items-center lg:justify-between">
          <div>
            <p className="text-xs font-medium text-slate-500 dark:text-slate-400">
              Android 8.0–15 · Vivo T4X / Funtouch OS 15 Profile · {provider === 'gemini' ? 'Gemini Streaming' : 'Offline Demo'}
            </p>
            <h1 className="mt-1 text-2xl font-bold tracking-tight text-slate-900 dark:text-white font-display">
              Freefall Companion for Android
            </h1>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {/* 4 Modes Segmented Bar */}
            <div className="flex items-center gap-1 rounded-lg bg-slate-200/70 p-1 dark:bg-slate-800/80">
              {(
                [
                  ['dry_run', 'Dry-run'],
                  ['background', 'Background'],
                  ['drive', 'Drive'],
                  ['guide', 'Guide'],
                ] as const
              ).map(([m, label]) => (
                <button
                  key={m}
                  type="button"
                  onClick={() => {
                    setMode(m);
                    if (m !== 'guide') setInkItems([]);
                  }}
                  className={`min-h-[36px] rounded-md px-3 py-1.5 text-xs font-medium whitespace-nowrap shrink-0 transition-colors ${
                    mode === m
                      ? 'bg-white text-slate-900 shadow-sm dark:bg-[#13182E] dark:text-white'
                      : 'text-slate-600 hover:text-slate-900 dark:text-slate-300 dark:hover:text-white'
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>

            <button
              type="button"
              onClick={() => setPrivateMode((p) => !p)}
              className={`min-h-[40px] rounded-lg border px-3 py-2 text-xs font-medium whitespace-nowrap shrink-0 transition-colors ${
                privateMode
                  ? 'border-[#1FA971] bg-[#1FA971]/15 text-[#1FA971]'
                  : 'border-slate-200 bg-white text-slate-700 hover:bg-slate-50 dark:border-slate-700 dark:bg-[#13182E] dark:text-slate-200'
              }`}
            >
              Private: {privateMode ? phone.privateApp : 'Off'}
            </button>

            <button
              type="button"
              onClick={() => setSetupOpen(true)}
              className="min-h-[40px] rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-700 hover:bg-slate-50 dark:border-slate-700 dark:bg-[#13182E] dark:text-slate-200 whitespace-nowrap shrink-0"
            >
              Setup Guide
            </button>

            <button
              type="button"
              onClick={() => setDarkMode((d) => !d)}
              className="flex min-h-[40px] min-w-[40px] items-center justify-center rounded-lg border border-slate-200 bg-white text-slate-700 hover:bg-slate-50 dark:border-slate-700 dark:bg-[#13182E] dark:text-slate-200"
              aria-label="Toggle dark mode"
            >
              {darkMode ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
            </button>
          </div>
        </div>

        {/* Route Tabs */}
        {activeTab === 'simulator' && (
          <div className="grid grid-cols-1 items-start gap-8 lg:grid-cols-12">
            {/* Left / Dominant Column: Live Interactive Android 15 Phone */}
            <div className="lg:col-span-5">
              <PhoneSandbox
                phone={phone}
                setPhone={setPhone}
                axNodes={axNodes}
                mode={mode}
                buddyState={buddyState}
                dropPos={dropPos}
                rippleAt={rippleAt}
                privateMode={privateMode}
                showAxOverlay={showAxOverlay}
                onToggleAxOverlay={() => setShowAxOverlay((v) => !v)}
                inkItems={inkItems}
                onClearInk={() => setInkItems([])}
                onDismissInk={(id) => setInkItems((prev) => prev.filter((item) => item.id !== id))}
                pendingConfirm={pendingConfirm}
                onResolveConfirm={(allow) => confirmResolverRef.current?.(allow)}
                onStopPanic={stopPanic}
                onDirectUiFeedback={(note) => appendLog('freefall', note)}
              />
            </div>

            {/* Right Column: Voice/Text Control Deck, Quick Prompts & Live Stream */}
            <div className="space-y-6 lg:col-span-7">
              <section className="rounded-xl border border-slate-200 bg-white p-6 dark:border-slate-800 dark:bg-[#13182E]">
                <div className="flex items-center justify-between gap-4 border-b border-slate-200 pb-4 dark:border-slate-800">
                  <div className="flex items-center gap-3">
                    <CanopyDrop state={buddyState} size={32} />
                    <div>
                      <h2 className="text-base font-semibold text-slate-900 dark:text-slate-100">
                        Voice & Command Composer
                      </h2>
                      <p className="text-xs text-slate-500 dark:text-slate-400">
                        Target: {activeAppMeta.name} · {axNodes.length} accessibility nodes · State: {buddyState}
                      </p>
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={stopPanic}
                    className="inline-flex min-h-[38px] items-center gap-1.5 rounded-lg border border-[#E3365A]/40 px-3 py-1.5 text-xs font-semibold text-[#E3365A] hover:bg-[#E3365A]/10 whitespace-nowrap shrink-0"
                  >
                    <Square className="h-3 w-3 fill-current" />
                    Stop (Esc ×2)
                  </button>
                </div>

                {/* Form input + Voice PTT */}
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    runPrompt(promptInput);
                  }}
                  className="mt-4 flex gap-2"
                >
                  <button
                    type="button"
                    onClick={toggleVoiceMic}
                    className={`flex min-h-[44px] min-w-[44px] items-center justify-center rounded-xl border transition-colors shrink-0 ${
                      listening
                        ? 'border-[#FF6233] bg-[#FF6233] text-white'
                        : 'border-slate-200 bg-slate-50 text-slate-700 hover:bg-slate-100 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200'
                    }`}
                    aria-label={listening ? 'Stop listening' : 'Speak command'}
                  >
                    {listening ? <MicOff className="h-4 w-4" /> : <Mic className="h-4 w-4" />}
                  </button>
                  <input
                    type="text"
                    value={promptInput}
                    onChange={(e) => setPromptInput(e.target.value)}
                    placeholder="Ask Freefall to navigate, tap #N, draft replies, pay UPI, or guide you..."
                    className="min-w-0 flex-1 rounded-xl border border-slate-200 bg-slate-50 px-4 py-2.5 text-sm text-slate-900 placeholder:text-slate-400 focus:border-[#FF6233] focus:outline-none dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100"
                  />
                  <button
                    type="submit"
                    className="inline-flex min-h-[44px] items-center gap-1.5 rounded-xl bg-[#FF6233] px-4 py-2.5 text-sm font-semibold text-white hover:bg-[#E34A1C] whitespace-nowrap shrink-0"
                  >
                    <Send className="h-4 w-4" />
                    Send
                  </button>
                </form>

                {/* Functional quick test prompts */}
                <div className="mt-4 flex flex-wrap gap-2">
                  {QUICK_CHIPS.map((q) => (
                    <button
                      key={q}
                      type="button"
                      onClick={() => runPrompt(q)}
                      className="inline-flex min-h-[34px] items-center gap-1.5 rounded-lg border border-slate-200 bg-slate-50 px-3 py-1.5 text-xs font-medium text-slate-700 hover:border-[#FF6233] hover:text-[#E34A1C] dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200 dark:hover:text-[#FF8F61] whitespace-nowrap"
                    >
                      <Play className="h-3 w-3 opacity-60" />
                      {q}
                    </button>
                  ))}
                </div>
              </section>

              {/* Transcript & Safety Log */}
              <section className="rounded-xl border border-slate-200 bg-white p-6 dark:border-slate-800 dark:bg-[#13182E]">
                <div className="flex items-center justify-between border-b border-slate-200 pb-3 dark:border-slate-800">
                  <h2 className="text-base font-semibold text-slate-900 dark:text-slate-100">
                    Execution & Safety Transcript
                  </h2>
                  <span className="inline-flex items-center gap-1.5 text-xs text-slate-500 dark:text-slate-400">
                    <Shield className="h-3.5 w-3.5 text-[#1FA971]" />
                    Safety Gate: {confirmBeforeCommit ? 'Active' : 'Minimal'}
                  </span>
                </div>
                <div className="mt-3 max-h-[310px] space-y-2.5 overflow-y-auto pr-1">
                  {transcript.map((item) => (
                    <div
                      key={item.id}
                      className="border-b border-slate-100 pb-2.5 last:border-b-0 dark:border-slate-800/70"
                    >
                      <span className="font-mono text-[11px] font-semibold uppercase text-slate-400">
                        {item.role}
                      </span>
                      <p
                        className={`mt-0.5 text-sm leading-relaxed ${
                          item.role === 'safety'
                            ? 'text-[#E34A1C] dark:text-[#F2A600]'
                            : item.role === 'user'
                              ? 'font-medium text-slate-900 dark:text-white'
                              : 'text-slate-600 dark:text-slate-300'
                        }`}
                      >
                        {item.text}
                      </p>
                    </div>
                  ))}
                </div>
              </section>
            </div>
          </div>
        )}

        {activeTab === 'tasks' && (
          <TasksClocksTab
            tasks={tasks}
            clocks={clocks}
            routines={routines}
            candidate={candidate}
            onSaveCandidate={(name) => {
              if (!candidate) return;
              const nextRoutine: SavedRoutine = {
                id: `rtn_${Date.now()}`,
                name,
                appPackage: candidate.appPackage,
                appName: candidate.appName,
                steps: candidate.steps,
                params: candidate.params,
                createdAt: Date.now(),
                runCount: 0,
              };
              setRoutines((prev) => [nextRoutine, ...prev]);
              setCandidate(null);
            }}
            onDismissCandidate={() => setCandidate(null)}
            onRunRoutine={(r) => {
              setActiveTab('simulator');
              runPrompt(`run ${r.name}`);
            }}
            onDeleteRoutine={(id) => setRoutines((prev) => prev.filter((r) => r.id !== id))}
          />
        )}

        {activeTab === 'android' && <AndroidProjectTab onDownloadZip={downloadAndroidZip} />}

        {activeTab === 'settings' && (
          <SettingsTab
            darkMode={darkMode}
            onToggleDarkMode={setDarkMode}
            provider={provider}
            onChangeProvider={setProvider}
            geminiConfigured={geminiConfigured}
            confirmBeforeCommit={confirmBeforeCommit}
            onChangeConfirmBeforeCommit={setConfirmBeforeCommit}
            speakReplies={speakReplies}
            onChangeSpeakReplies={setSpeakReplies}
            speechRate={speechRate}
            onChangeSpeechRate={setSpeechRate}
            privateMode={privateMode}
            onChangePrivateMode={setPrivateMode}
            privateApp={phone.privateApp}
            onChangePrivateApp={(app) => setPhone((p) => ({ ...p, privateApp: app }))}
            memoryEnabled={memoryEnabled}
            onChangeMemoryEnabled={setMemoryEnabled}
            memories={memories}
            onAddMemory={(text) =>
              setMemories((prev) => [{ id: `mem_${Date.now()}`, text, createdAt: Date.now() }, ...prev].slice(0, 25))
            }
            onClearMemory={() => setMemories([])}
            appNotes={appNotes}
            onAddAppNote={(appId, note) => {
              const meta = MOCK_APPS.find((a) => a.id === appId)!;
              setAppNotes((prev) => {
                const existing = prev.find((e) => e.appPackage === meta.pkg);
                if (existing) {
                  return prev.map((e) =>
                    e.appPackage === meta.pkg
                      ? { ...e, notes: [...e.notes, note].slice(-5), updatedAt: Date.now() }
                      : e
                  );
                }
                return [...prev, { appPackage: meta.pkg, appName: meta.name, notes: [note], updatedAt: Date.now() }].slice(
                  -10
                );
              });
            }}
            brainWsUrl={brainWsUrl}
            onChangeBrainWsUrl={setBrainWsUrl}
            onOpenSetup={() => setSetupOpen(true)}
          />
        )}
      </main>

      <OnboardingModal
        open={setupOpen}
        onClose={() => setSetupOpen(false)}
        deviceProfile={deviceProfile}
        onChangeDeviceProfile={setDeviceProfile}
        onTryQuickPrompt={(q) => {
          setActiveTab('simulator');
          runPrompt(q);
        }}
      />
    </div>
  );
}
