import { useState } from 'react';
import { Copy, Check, Plus, Trash2 } from 'lucide-react';
import { MOCK_APPS, type MockAppId } from '../freefall/mockPhone';
import type { AppNoteEntry, MemoryFact } from '../freefall/protocol';

interface SettingsTabProps {
  darkMode: boolean;
  onToggleDarkMode: (v: boolean) => void;
  provider: 'fake:demo' | 'gemini';
  onChangeProvider: (p: 'fake:demo' | 'gemini') => void;
  geminiConfigured: boolean;
  confirmBeforeCommit: boolean;
  onChangeConfirmBeforeCommit: (v: boolean) => void;
  speakReplies: boolean;
  onChangeSpeakReplies: (v: boolean) => void;
  speechRate: number;
  onChangeSpeechRate: (r: number) => void;
  privateMode: boolean;
  onChangePrivateMode: (v: boolean) => void;
  privateApp: MockAppId;
  onChangePrivateApp: (app: MockAppId) => void;
  memoryEnabled: boolean;
  onChangeMemoryEnabled: (v: boolean) => void;
  memories: MemoryFact[];
  onAddMemory: (text: string) => void;
  onClearMemory: () => void;
  appNotes: AppNoteEntry[];
  onAddAppNote: (appId: MockAppId, note: string) => void;
  brainWsUrl: string;
  onChangeBrainWsUrl: (url: string) => void;
  onOpenSetup: () => void;
}

export function SettingsTab(props: SettingsTabProps) {
  const [noteApp, setNoteApp] = useState<MockAppId>('Messages');
  const [noteInput, setNoteInput] = useState('');
  const [memInput, setMemInput] = useState('');
  const [copiedDiag, setCopiedDiag] = useState(false);

  const copyDiagnosticReport = async () => {
    const report = {
      app: 'Freefall for Android',
      version: '0.3.0-android',
      provider: props.provider,
      geminiConfiguredOnServer: props.geminiConfigured,
      confirmBeforeCommit: props.confirmBeforeCommit,
      privateMode: props.privateMode,
      privateApp: props.privateApp,
      brainWsUrl: props.brainWsUrl,
      notesAppsCount: props.appNotes.length,
      memoryCount: props.memories.length,
    };
    await navigator.clipboard.writeText(JSON.stringify(report, null, 2));
    setCopiedDiag(true);
    setTimeout(() => setCopiedDiag(false), 1800);
  };

  return (
    <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
      {/* Brain, Safety & Voice */}
      <section className="space-y-5 rounded-xl border border-slate-200 bg-white p-6 dark:border-slate-800 dark:bg-[#13182E]">
        <div className="flex items-center justify-between border-b border-slate-200 pb-3 dark:border-slate-800">
          <h2 className="text-base font-semibold text-slate-900 dark:text-slate-100">
            Planner, Safety & Voice
          </h2>
          <button
            type="button"
            onClick={props.onOpenSetup}
            className="text-xs font-medium text-[#E34A1C] hover:underline dark:text-[#FF8F61] whitespace-nowrap"
          >
            Run Setup Guide
          </button>
        </div>

        <div className="space-y-2">
          <label className="block text-xs font-medium text-slate-600 dark:text-slate-300">
            Active AI Planner
          </label>
          <div className="grid grid-cols-2 gap-2">
            <button
              type="button"
              onClick={() => props.onChangeProvider('fake:demo')}
              className={`min-h-[42px] rounded-lg px-3 py-2 text-xs font-medium transition-colors ${
                props.provider === 'fake:demo'
                  ? 'bg-[#FF6233] text-white'
                  : 'border border-slate-200 bg-slate-50 text-slate-700 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200'
              }`}
            >
              Demo (offline)
            </button>
            <button
              type="button"
              onClick={() => props.onChangeProvider('gemini')}
              className={`min-h-[42px] rounded-lg px-3 py-2 text-xs font-medium transition-colors ${
                props.provider === 'gemini'
                  ? 'bg-[#FF6233] text-white'
                  : 'border border-slate-200 bg-slate-50 text-slate-700 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200'
              }`}
            >
              Gemini (gemini-4-hydrogen)
            </button>
          </div>
          <p className="text-xs text-slate-500 dark:text-slate-400">
            Server status: {props.geminiConfigured ? 'GEMINI_API_KEY configured on backend' : 'Server key not set (Demo mode works offline)'}.
          </p>
        </div>

        <div className="space-y-3 border-t border-slate-200 pt-4 dark:border-slate-800">
          <label className="flex cursor-pointer items-center justify-between gap-4">
            <div>
              <p className="text-sm font-medium text-slate-900 dark:text-slate-100">Confirm before Send / Pay / Credentials</p>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Shows 60s countdown prompt. Quit and Close always ask regardless of toggle.
              </p>
            </div>
            <input
              type="checkbox"
              checked={props.confirmBeforeCommit}
              onChange={(e) => props.onChangeConfirmBeforeCommit(e.target.checked)}
              className="h-4 w-4 accent-[#FF6233]"
            />
          </label>

          <label className="flex cursor-pointer items-center justify-between gap-4">
            <div>
              <p className="text-sm font-medium text-slate-900 dark:text-slate-100">Speak replies aloud (TTS)</p>
              <p className="text-xs text-slate-500 dark:text-slate-400">Uses browser SpeechSynthesis and Android TextToSpeech.</p>
            </div>
            <input
              type="checkbox"
              checked={props.speakReplies}
              onChange={(e) => props.onChangeSpeakReplies(e.target.checked)}
              className="h-4 w-4 accent-[#FF6233]"
            />
          </label>

          <div className="flex items-center justify-between gap-4">
            <span className="text-sm font-medium text-slate-900 dark:text-slate-100">
              Speech rate ({props.speechRate.toFixed(1)}x)
            </span>
            <input
              type="range"
              min="0.8"
              max="1.5"
              step="0.1"
              value={props.speechRate}
              onChange={(e) => props.onChangeSpeechRate(Number.parseFloat(e.target.value))}
              className="w-36 accent-[#FF6233]"
            />
          </div>

          <label className="flex cursor-pointer items-center justify-between gap-4">
            <div>
              <p className="text-sm font-medium text-slate-900 dark:text-slate-100">Dark Studio Canvas</p>
              <p className="text-xs text-slate-500 dark:text-slate-400">Switch between Stratos night and clean daylight surfaces.</p>
            </div>
            <input
              type="checkbox"
              checked={props.darkMode}
              onChange={(e) => props.onToggleDarkMode(e.target.checked)}
              className="h-4 w-4 accent-[#FF6233]"
            />
          </label>
        </div>

        <div className="space-y-2 border-t border-slate-200 pt-4 dark:border-slate-800">
          <label className="block text-xs font-medium text-slate-600 dark:text-slate-300">
            Desktop / Self-Hosted Brain WebSocket URL
          </label>
          <input
            type="text"
            value={props.brainWsUrl}
            onChange={(e) => props.onChangeBrainWsUrl(e.target.value)}
            className="w-full rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 font-mono text-xs text-slate-900 focus:border-[#FF6233] focus:outline-none dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100"
          />
          <button
            type="button"
            onClick={copyDiagnosticReport}
            className="inline-flex min-h-[36px] items-center gap-1.5 rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50 dark:border-slate-700 dark:text-slate-200 dark:hover:bg-slate-800"
          >
            {copiedDiag ? <Check className="h-3.5 w-3.5 text-[#1FA971]" /> : <Copy className="h-3.5 w-3.5" />}
            {copiedDiag ? 'Diagnostic JSON copied' : 'Copy diagnostic report'}
          </button>
        </div>
      </section>

      {/* Private Mode, App Notes (10x5), & Memory */}
      <section className="space-y-5 rounded-xl border border-slate-200 bg-white p-6 dark:border-slate-800 dark:bg-[#13182E]">
        <h2 className="border-b border-slate-200 pb-3 text-base font-semibold text-slate-900 dark:border-slate-800 dark:text-slate-100">
          Privacy, App Notes & Memory
        </h2>

        <div className="space-y-3">
          <label className="flex cursor-pointer items-center justify-between gap-4">
            <div>
              <p className="text-sm font-medium text-slate-900 dark:text-slate-100">Private Mode (Single-App Lock)</p>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Shares only the selected app, blacks out passwords, and enables Routine learning.
              </p>
            </div>
            <input
              type="checkbox"
              checked={props.privateMode}
              onChange={(e) => props.onChangePrivateMode(e.target.checked)}
              className="h-4 w-4 accent-[#FF6233]"
            />
          </label>
          <div className="flex items-center gap-3">
            <span className="text-xs font-medium text-slate-500 dark:text-slate-400">Allowed app:</span>
            <select
              value={props.privateApp}
              onChange={(e) => props.onChangePrivateApp(e.target.value as MockAppId)}
              className="rounded-lg border border-slate-200 bg-slate-50 px-3 py-1.5 text-xs font-medium text-slate-900 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100"
            >
              {MOCK_APPS.map((a) => (
                <option key={a.id} value={a.id}>
                  {a.name} ({a.pkg})
                </option>
              ))}
            </select>
          </div>
        </div>

        {/* App Notes (max 10 apps x 5 notes) */}
        <div className="space-y-2.5 border-t border-slate-200 pt-4 dark:border-slate-800">
          <div className="flex items-baseline justify-between">
            <p className="text-sm font-medium text-slate-900 dark:text-slate-100">Per-App Notes</p>
            <span className="font-mono text-xs text-slate-500">{props.appNotes.length}/10 apps · max 5/app</span>
          </div>
          <div className="flex gap-2">
            <select
              value={noteApp}
              onChange={(e) => setNoteApp(e.target.value as MockAppId)}
              className="rounded-lg border border-slate-200 bg-slate-50 px-2.5 py-2 text-xs dark:border-slate-700 dark:bg-slate-900"
            >
              {MOCK_APPS.map((a) => (
                <option key={a.id} value={a.id}>
                  {a.name}
                </option>
              ))}
            </select>
            <input
              type="text"
              value={noteInput}
              onChange={(e) => setNoteInput(e.target.value)}
              placeholder="e.g. Confirm recipient before tapping Pay..."
              className="flex-1 rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-xs dark:border-slate-700 dark:bg-slate-900"
            />
            <button
              type="button"
              onClick={() => {
                if (noteInput.trim()) {
                  props.onAddAppNote(noteApp, noteInput.trim());
                  setNoteInput('');
                }
              }}
              className="inline-flex min-h-[36px] items-center gap-1 rounded-lg bg-slate-900 px-3 py-2 text-xs font-medium text-white dark:bg-[#FF6233]"
            >
              <Plus className="h-3.5 w-3.5" />
              Add
            </button>
          </div>
          {props.appNotes.length > 0 && (
            <div className="max-h-32 space-y-1 overflow-y-auto text-xs text-slate-600 dark:text-slate-300">
              {props.appNotes.map((entry) => (
                <p key={entry.appPackage}>
                  <strong>{entry.appName}:</strong> {entry.notes.join(' · ')}
                </p>
              ))}
            </div>
          )}
        </div>

        {/* Memory */}
        <div className="space-y-2.5 border-t border-slate-200 pt-4 dark:border-slate-800">
          <div className="flex items-center justify-between">
            <label className="flex items-center gap-2 text-sm font-medium text-slate-900 dark:text-slate-100">
              <input
                type="checkbox"
                checked={props.memoryEnabled}
                onChange={(e) => props.onChangeMemoryEnabled(e.target.checked)}
                className="h-4 w-4 accent-[#FF6233]"
              />
              Remember user preferences
            </label>
            <button
              type="button"
              onClick={props.onClearMemory}
              className="inline-flex items-center gap-1 text-xs font-medium text-[#E3365A] hover:underline"
            >
              <Trash2 className="h-3.5 w-3.5" />
              Clear memory
            </button>
          </div>
          <div className="flex gap-2">
            <input
              type="text"
              value={memInput}
              onChange={(e) => setMemInput(e.target.value)}
              placeholder="e.g. Sign off messages cleanly without emojis..."
              className="flex-1 rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-xs dark:border-slate-700 dark:bg-slate-900"
            />
            <button
              type="button"
              onClick={() => {
                if (memInput.trim()) {
                  props.onAddMemory(memInput.trim());
                  setMemInput('');
                }
              }}
              className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-slate-200 px-3 py-2 text-xs font-medium dark:border-slate-700"
            >
              Save
            </button>
          </div>
          {props.memories.length > 0 && (
            <ul className="space-y-1 text-xs text-slate-600 dark:text-slate-300">
              {props.memories.map((m) => (
                <li key={m.id}>• {m.text}</li>
              ))}
            </ul>
          )}
        </div>
      </section>
    </div>
  );
}
