import { ArrowLeft, Eye, EyeOff, Lock, RefreshCw, ShieldAlert, Square } from 'lucide-react';
import { CanopyDrop } from './CanopyDrop';
import {
  MOCK_APPS,
  type MockAppId,
  type PhoneState,
} from '../freefall/mockPhone';
import type { AxElement, BuddyState, FreefallMode } from '../freefall/protocol';
import type { ParsedCommand } from '../freefall/commands';

export interface InkItem {
  id: string;
  cmd: ParsedCommand;
}

interface PhoneSandboxProps {
  phone: PhoneState;
  setPhone: React.Dispatch<React.SetStateAction<PhoneState>>;
  axNodes: AxElement[];
  mode: FreefallMode;
  buddyState: BuddyState;
  dropPos: { x: number; y: number };
  rippleAt: { x: number; y: number } | null;
  privateMode: boolean;
  showAxOverlay: boolean;
  onToggleAxOverlay: () => void;
  inkItems: InkItem[];
  onClearInk: () => void;
  onDismissInk: (id: string) => void;
  pendingConfirm: {
    command: string;
    reason: string;
    secondsLeft: number;
  } | null;
  onResolveConfirm: (allow: boolean) => void;
  onStopPanic: () => void;
  onDirectUiFeedback: (note: string) => void;
}

function getInkStrokeColor(name?: string): string {
  switch ((name || 'orange').toLowerCase()) {
    case 'blue':
    case 'sky':
      return '#5E9BFF';
    case 'green':
    case 'mint':
      return '#1FA971';
    case 'red':
      return '#E3365A';
    case 'yellow':
    case 'amber':
      return '#F2A600';
    default:
      return '#FF6233';
  }
}

export function PhoneSandbox({
  phone,
  setPhone,
  axNodes,
  mode,
  buddyState,
  dropPos,
  rippleAt,
  privateMode,
  showAxOverlay,
  onToggleAxOverlay,
  inkItems,
  onClearInk,
  onDismissInk,
  pendingConfirm,
  onResolveConfirm,
  onStopPanic,
  onDirectUiFeedback,
}: PhoneSandboxProps) {
  const isBlockedByPrivateMode = privateMode && phone.activeApp !== phone.privateApp;

  const resolveInkCoords = (cmd: ParsedCommand): { x: number; y: number; w: number; h: number } | null => {
    if (cmd.elementRef !== undefined) {
      const node = axNodes.find((n) => n.id === cmd.elementRef);
      if (node) {
        const [x, y, w, h] = node.bounds;
        return { x, y, w, h };
      }
    }
    const p = cmd.points?.[0];
    if (!p) return null;
    return { x: p.x - 90, y: p.y - 45, w: 180, h: 90 };
  };

  return (
    <div className="mx-auto w-full max-w-[390px]">
      {/* App switcher & Accessibility overlay controls */}
      <div className="mb-3 flex items-center justify-between gap-2">
        <div className="flex items-center gap-1.5 overflow-x-auto pb-1">
          {MOCK_APPS.map((app) => {
            const active = phone.activeApp === app.id;
            return (
              <button
                key={app.id}
                type="button"
                onClick={() => setPhone((prev) => ({ ...prev, activeApp: app.id }))}
                className={`min-h-[34px] rounded-lg px-2.5 py-1 text-xs font-medium whitespace-nowrap shrink-0 transition-colors ${
                  active
                    ? 'bg-slate-900 text-white dark:bg-[#FF6233]'
                    : 'bg-slate-200/70 text-slate-700 hover:bg-slate-200 dark:bg-slate-800 dark:text-slate-300 dark:hover:bg-slate-700'
                }`}
              >
                {app.name}
              </button>
            );
          })}
        </div>
        <button
          type="button"
          onClick={onToggleAxOverlay}
          title="Toggle Accessibility #N Tree"
          className={`flex min-h-[34px] items-center gap-1 rounded-lg border px-2.5 py-1 text-xs font-medium whitespace-nowrap shrink-0 ${
            showAxOverlay
              ? 'border-[#5E9BFF] bg-[#5E9BFF]/15 text-[#2563EB] dark:text-[#5E9BFF]'
              : 'border-slate-200 bg-white text-slate-600 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-300'
          }`}
        >
          {showAxOverlay ? <Eye className="h-3.5 w-3.5" /> : <EyeOff className="h-3.5 w-3.5" />}
          #N
        </button>
      </div>

      {/* Android 15 Viewport Chassis */}
      <div className="relative overflow-hidden rounded-[34px] border-[6px] border-slate-900 bg-white shadow-xl dark:border-slate-700 dark:bg-[#0B0F1D]">
        {/* Android Status Bar */}
        <div className="flex items-center justify-between bg-slate-950 px-5 py-2 text-[11px] font-medium text-slate-200">
          <span className="font-mono">17:45</span>
          <div className="h-3 w-3 rounded-full bg-slate-800" aria-hidden="true" />
          <span className="font-mono">5G · 88%</span>
        </div>

        {/* Interactive Phone Screen Canvas (9:16 coordinate space 0..1000) */}
        <div className="relative h-[610px] w-full overflow-hidden bg-slate-50 text-slate-900 dark:bg-[#101529] dark:text-slate-100">
          {/* App Top Bar */}
          <div className="flex items-center justify-between border-b border-slate-200 bg-white px-4 py-3 dark:border-slate-800 dark:bg-[#151C36]">
            <div>
              <p className="text-sm font-semibold">{phone.activeApp}</p>
              <p className="font-mono text-[11px] text-slate-500 dark:text-slate-400">
                {MOCK_APPS.find((a) => a.id === phone.activeApp)?.pkg}
              </p>
            </div>
            <div className="flex items-center gap-2">
              {privateMode && (
                <span className="inline-flex items-center gap-1 text-[11px] font-medium text-[#1FA971]">
                  <Lock className="h-3 w-3" />
                  Private
                </span>
              )}
              <button
                type="button"
                onClick={onStopPanic}
                className="inline-flex min-h-[32px] items-center gap-1 rounded-lg bg-[#E3365A] px-2.5 py-1 text-[11px] font-semibold text-white hover:opacity-90"
                title="Panic Stop (or press Esc twice)"
              >
                <Square className="h-2.5 w-2.5 fill-current" />
                Stop
              </button>
            </div>
          </div>

          {/* Private Mode Privacy Curtain when viewing outside locked app */}
          {isBlockedByPrivateMode ? (
            <div className="flex h-[510px] flex-col items-center justify-center px-6 text-center">
              <Lock className="h-9 w-9 text-[#1FA971]" />
              <p className="mt-3 text-base font-semibold">Screen Masked by Private Mode</p>
              <p className="mt-1 text-xs leading-relaxed text-slate-500 dark:text-slate-400">
                Freefall is scoped strictly to <strong>{phone.privateApp}</strong>. Non-target apps never leave this device.
              </p>
              <button
                type="button"
                onClick={() => setPhone((p) => ({ ...p, activeApp: p.privateApp }))}
                className="mt-4 min-h-[40px] rounded-lg bg-[#FF6233] px-4 py-2 text-xs font-semibold text-white"
              >
                Return to {phone.privateApp}
              </button>
            </div>
          ) : (
            <div
              className="h-[510px] overflow-y-auto px-4 py-4 transition-transform duration-200"
              style={{ transform: `translateY(${Math.max(-90, Math.min(90, phone.scrollOffset * 0.12))}px)` }}
            >
              {phone.activeApp === 'Directory' && (
                <div className="space-y-3">
                  <input
                    type="text"
                    value={phone.searchQuery}
                    onChange={(e) => setPhone((p) => ({ ...p, searchQuery: e.target.value }))}
                    placeholder="Search contacts..."
                    className="w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-sm dark:border-slate-700 dark:bg-slate-900"
                  />
                  {[
                    { name: 'Aarav Mehta', role: 'Studio Lead · +91 98201 44120' },
                    { name: 'Priya Nair', role: 'Product · +91 98112 89031' },
                    { name: 'Studio Cafe', role: 'UPI Verified · cafe@okaxis' },
                  ]
                    .filter((c) => c.name.toLowerCase().includes(phone.searchQuery.toLowerCase()))
                    .map((c) => (
                      <button
                        key={c.name}
                        type="button"
                        onClick={() => {
                          setPhone((p) => ({ ...p, activeApp: 'Messages' }));
                          onDirectUiFeedback(`Opened thread with ${c.name}`);
                        }}
                        className="flex w-full items-center justify-between rounded-xl border border-slate-200 bg-white p-3.5 text-left hover:border-[#FF6233] dark:border-slate-800 dark:bg-[#151C36]"
                      >
                        <div>
                          <p className="text-sm font-medium">{c.name}</p>
                          <p className="text-xs text-slate-500 dark:text-slate-400">{c.role}</p>
                        </div>
                        <span className="text-xs font-medium text-[#FF6233]">Message</span>
                      </button>
                    ))}
                </div>
              )}

              {phone.activeApp === 'Messages' && (
                <div className="flex h-full flex-col justify-between">
                  <div className="space-y-3">
                    <div className="border-b border-slate-200 pb-2 dark:border-slate-800">
                      <p className="text-sm font-semibold">Aarav Mehta</p>
                      <p className="text-xs text-[#1FA971]">Online · RCS encrypted</p>
                    </div>
                    <div className="space-y-2.5">
                      {phone.sentMessages.map((m, idx) => (
                        <div
                          key={idx}
                          className={`max-w-[82%] rounded-2xl px-3.5 py-2.5 text-sm ${
                            m.sender === 'You'
                              ? 'ml-auto bg-[#FF6233] text-white'
                              : 'bg-white text-slate-800 border border-slate-200 dark:bg-[#1B2342] dark:text-slate-100 dark:border-slate-700'
                          }`}
                        >
                          <p>{m.text}</p>
                          <p className="mt-1 text-[10px] opacity-75 font-mono">{m.time}</p>
                        </div>
                      ))}
                    </div>
                  </div>
                  <div className="flex items-center gap-2 pt-3">
                    <input
                      type="text"
                      value={phone.messageDraft}
                      onChange={(e) => setPhone((p) => ({ ...p, messageDraft: e.target.value }))}
                      placeholder="Reply message..."
                      className="flex-1 rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-sm dark:border-slate-700 dark:bg-slate-900"
                    />
                    <button
                      type="button"
                      onClick={() => {
                        if (!phone.messageDraft.trim()) return;
                        setPhone((p) => ({
                          ...p,
                          sentMessages: [
                            ...p.sentMessages,
                            { sender: 'You', text: p.messageDraft.trim(), time: '17:45' },
                          ],
                          messageDraft: '',
                        }));
                        onDirectUiFeedback('Sent message in Messages.');
                      }}
                      className="min-h-[42px] rounded-xl bg-[#FF6233] px-4 py-2 text-xs font-semibold text-white"
                    >
                      Send
                    </button>
                  </div>
                </div>
              )}

              {phone.activeApp === 'Wallet' && (
                <div className="space-y-4">
                  <div className="rounded-xl border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-[#151C36]">
                    <p className="text-xs text-slate-500 dark:text-slate-400">UPI Transfer · Verified Merchant</p>
                    <p className="mt-1 text-2xl font-bold font-mono">₹500.00</p>
                    <p className="mt-1 text-xs text-slate-600 dark:text-slate-300">{phone.lastPaymentStatus}</p>
                  </div>

                  {/* Password Blackout field */}
                  <div className="space-y-1.5">
                    <label className="flex items-center justify-between text-xs font-medium text-slate-600 dark:text-slate-300">
                      <span>4-digit UPI PIN</span>
                      <span className="font-mono text-[11px] text-[#E3365A]">Password Blackout Active</span>
                    </label>
                    <div className="relative">
                      <input
                        type="password"
                        value={phone.upiPin}
                        onChange={(e) => setPhone((p) => ({ ...p, upiPin: e.target.value }))}
                        className="w-full rounded-xl border border-slate-200 bg-slate-950 px-3.5 py-3 font-mono text-sm text-white"
                        aria-label="Enter 4-digit UPI PIN"
                      />
                      <span className="pointer-events-none absolute right-3 top-3 font-mono text-[11px] text-slate-400">
                        Masked to AI
                      </span>
                    </div>
                  </div>

                  <button
                    type="button"
                    onClick={() => {
                      setPhone((p) => ({ ...p, lastPaymentStatus: 'Paid ₹500 to Studio Cafe · Ref #UPI9921' }));
                      onDirectUiFeedback('Completed UPI transfer of ₹500.');
                    }}
                    className="w-full min-h-[46px] rounded-xl bg-[#1FA971] px-4 py-2.5 text-sm font-semibold text-white"
                  >
                    Pay ₹500 via UPI
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      setPhone((p) => ({ ...p, lastPaymentStatus: 'Saved card removed.' }));
                      onDirectUiFeedback('Deleted saved card.');
                    }}
                    className="w-full min-h-[42px] rounded-xl border border-[#E3365A]/40 px-4 py-2 text-xs font-semibold text-[#E3365A]"
                  >
                    Delete saved card
                  </button>
                </div>
              )}

              {phone.activeApp === 'Notes' && (
                <div className="space-y-4">
                  <textarea
                    rows={3}
                    value={phone.noteDraft}
                    onChange={(e) => setPhone((p) => ({ ...p, noteDraft: e.target.value }))}
                    placeholder="Write a new note..."
                    className="w-full rounded-xl border border-slate-200 bg-white p-3 text-sm dark:border-slate-700 dark:bg-slate-900"
                  />
                  <div className="grid grid-cols-2 gap-2">
                    <button
                      type="button"
                      onClick={() => {
                        if (!phone.noteDraft.trim()) return;
                        setPhone((p) => ({
                          ...p,
                          notesList: [p.noteDraft.trim(), ...p.notesList],
                          noteDraft: '',
                        }));
                        onDirectUiFeedback('Saved note in Notes.');
                      }}
                      className="min-h-[40px] rounded-xl bg-[#FF6233] text-xs font-semibold text-white"
                    >
                      Save Note
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setPhone((p) => ({ ...p, notesList: p.notesList.slice(1) }));
                        onDirectUiFeedback('Deleted top note.');
                      }}
                      className="min-h-[40px] rounded-xl border border-[#E3365A]/40 text-xs font-semibold text-[#E3365A]"
                    >
                      Delete selected note
                    </button>
                  </div>
                  <div className="space-y-2">
                    {phone.notesList.map((n, i) => (
                      <div key={i} className="rounded-xl border border-slate-200 bg-white p-3 text-xs dark:border-slate-800 dark:bg-[#151C36]">
                        {n}
                      </div>
                    ))}
                  </div>
                </div>
              )}

              {phone.activeApp === 'Browser' && (
                <div className="space-y-4">
                  <input
                    type="text"
                    value={phone.browserUrl}
                    onChange={(e) => setPhone((p) => ({ ...p, browserUrl: e.target.value }))}
                    className="w-full rounded-xl border border-slate-200 bg-white px-3 py-2 font-mono text-xs dark:border-slate-700 dark:bg-slate-900"
                  />
                  <div className="grid grid-cols-2 gap-2">
                    <button
                      type="button"
                      onClick={() => onDirectUiFeedback('Reloaded browser tab.')}
                      className="inline-flex min-h-[38px] items-center justify-center gap-1.5 rounded-xl border border-slate-200 bg-white text-xs font-medium dark:border-slate-700 dark:bg-slate-900"
                    >
                      <RefreshCw className="h-3.5 w-3.5" />
                      Reload page
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setPhone((p) => ({ ...p, browserUrl: 'about:blank' }));
                        onDirectUiFeedback('Closed browser tab.');
                      }}
                      className="min-h-[38px] rounded-xl border border-slate-200 bg-white text-xs font-medium text-[#E3365A] dark:border-slate-700 dark:bg-slate-900"
                    >
                      Close tab
                    </button>
                  </div>
                  <div
                    className="rounded-xl border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-[#151C36]"
                    style={{ fontSize: `${Math.round((phone.browserZoom / 100) * 13)}px` }}
                  >
                    <p className="font-semibold">walidboulanouar/freefall · v0.3.0</p>
                    <p className="mt-1.5 text-slate-600 dark:text-slate-300">
                      Zoom: {phone.browserZoom}%. Supports Guide ink drawings, Six-Clocks profiling, Password Blackout, and Safety Gate.
                    </p>
                  </div>
                </div>
              )}

              {phone.activeApp === 'Settings' && (
                <div className="space-y-3">
                  <p className="text-xs font-medium text-slate-500 dark:text-slate-400">
                    Vivo T4X · Funtouch OS 15 / Android 15
                  </p>
                  {[
                    {
                      label: 'Wi-Fi',
                      val: phone.wifiEnabled,
                      toggle: () => setPhone((p) => ({ ...p, wifiEnabled: !p.wifiEnabled })),
                    },
                    {
                      label: 'Vivo iManager Autostart',
                      val: phone.autostartEnabled,
                      toggle: () => setPhone((p) => ({ ...p, autostartEnabled: !p.autostartEnabled })),
                    },
                    {
                      label: 'Allow Restricted Settings',
                      val: phone.restrictedAllowed,
                      toggle: () => setPhone((p) => ({ ...p, restrictedAllowed: !p.restrictedAllowed })),
                    },
                  ].map((item) => (
                    <button
                      key={item.label}
                      type="button"
                      onClick={item.toggle}
                      className="flex w-full items-center justify-between rounded-xl border border-slate-200 bg-white p-3.5 text-left dark:border-slate-800 dark:bg-[#151C36]"
                    >
                      <span className="text-sm font-medium">{item.label}</span>
                      <span className={`font-mono text-xs font-semibold ${item.val ? 'text-[#1FA971]' : 'text-slate-400'}`}>
                        {item.val ? 'ON' : 'OFF'}
                      </span>
                    </button>
                  ))}
                </div>
              )}
            </div>
          )}

          {/* Accessibility #N Overlay */}
          {showAxOverlay && !isBlockedByPrivateMode && (
            <div className="pointer-events-none absolute inset-0 z-10">
              {axNodes.map((n) => {
                const [x, y, w, h] = n.bounds;
                return (
                  <div
                    key={n.id}
                    className="absolute rounded border border-[#5E9BFF] bg-[#5E9BFF]/10"
                    style={{
                      left: `${x / 10}%`,
                      top: `${y / 10}%`,
                      width: `${w / 10}%`,
                      height: `${h / 10}%`,
                    }}
                  >
                    <span className="inline-block bg-[#5E9BFF] px-1 font-mono text-[10px] font-bold text-white">
                      #{n.id}
                    </span>
                  </div>
                );
              })}
            </div>
          )}

          {/* Guide Ink Canvas Layer */}
          {inkItems.length > 0 && (
            <svg
              className="pointer-events-none absolute inset-0 z-20 h-full w-full"
              viewBox="0 0 1000 1000"
              preserveAspectRatio="none"
            >
              {inkItems.map(({ id, cmd }) => {
                const col = getInkStrokeColor(cmd.color);
                const rect = resolveInkCoords(cmd);
                if (cmd.verb === 'circle' && rect) {
                  return (
                    <ellipse
                      key={id}
                      cx={rect.x + rect.w / 2}
                      cy={rect.y + rect.h / 2}
                      rx={Math.max(55, rect.w / 2 + 18)}
                      ry={Math.max(40, rect.h / 2 + 14)}
                      fill="none"
                      stroke={col}
                      strokeWidth={cmd.width ? cmd.width * 2 : 7}
                    />
                  );
                }
                if (cmd.verb === 'box' && rect) {
                  return (
                    <rect
                      key={id}
                      x={rect.x}
                      y={rect.y}
                      width={rect.w}
                      height={rect.h}
                      rx={18}
                      fill={col}
                      fillOpacity={0.1}
                      stroke={col}
                      strokeWidth={cmd.width ? cmd.width * 2 : 6}
                    />
                  );
                }
                if ((cmd.verb === 'arrow' || cmd.verb === 'line') && cmd.points && cmd.points.length >= 2) {
                  const [p1, p2] = cmd.points;
                  return (
                    <line
                      key={id}
                      x1={p1.x}
                      y1={p1.y}
                      x2={p2.x}
                      y2={p2.y}
                      stroke={col}
                      strokeWidth={cmd.width ? cmd.width * 2 : 7}
                      strokeLinecap="round"
                    />
                  );
                }
                return null;
              })}
            </svg>
          )}

          {/* Guide Text Cards & Step Badges */}
          {inkItems.map(({ id, cmd }) => {
            const rect = resolveInkCoords(cmd);
            if (cmd.verb === 'step' && rect) {
              return (
                <button
                  key={id}
                  type="button"
                  onClick={() => onDismissInk(id)}
                  className="absolute z-30 flex items-center gap-1.5 rounded-lg bg-[#FF6233] px-2.5 py-1 text-[11px] font-semibold text-white shadow-md"
                  style={{
                    left: `${Math.min(72, Math.max(4, rect.x / 10))}%`,
                    top: `${Math.max(10, rect.y / 10 - 5)}%`,
                  }}
                >
                  <span className="font-mono">{cmd.stepNum ?? 1}</span>
                  <span>{cmd.label || 'Tap'}</span>
                </button>
              );
            }
            if ((cmd.verb === 'card' || cmd.verb === 'answer' || cmd.verb === 'label') && cmd.text) {
              return (
                <div
                  key={id}
                  onClick={() => onDismissInk(id)}
                  role="button"
                  tabIndex={0}
                  onKeyDown={(e) => e.key === 'Enter' && onDismissInk(id)}
                  className="absolute inset-x-4 bottom-12 z-30 cursor-pointer rounded-xl border border-[#5E9BFF]/40 bg-slate-950/92 p-3 text-xs leading-relaxed text-white shadow-lg backdrop-blur"
                >
                  <div className="flex items-start justify-between gap-2">
                    <p>{cmd.text}</p>
                    <span className="text-[10px] text-slate-400 shrink-0">Dismiss</span>
                  </div>
                </div>
              );
            }
            return null;
          })}

          {inkItems.length > 0 && (
            <button
              type="button"
              onClick={onClearInk}
              className="absolute right-3 top-16 z-30 rounded-lg bg-slate-900/85 px-2.5 py-1 text-[11px] font-medium text-white"
            >
              Clear Ink (Esc)
            </button>
          )}

          {/* Tap Ripple Indicator */}
          {rippleAt && (
            <span
              className="pointer-events-none absolute z-30 h-9 w-9 -translate-x-1/2 -translate-y-1/2 rounded-full border-2 border-[#FF6233] bg-[#FF6233]/20"
              style={{ left: `${rippleAt.x / 10}%`, top: `${rippleAt.y / 10}%` }}
            />
          )}

          {/* Floating Canopy Drop Companion */}
          <div
            className="pointer-events-none absolute z-40 -translate-x-1/2 -translate-y-1/2 transition-all duration-500 ease-[cubic-bezier(0.16,1,0.3,1)]"
            style={{ left: `${dropPos.x / 10}%`, top: `${dropPos.y / 10}%` }}
          >
            <CanopyDrop state={buddyState} size={36} />
          </div>

          {/* 60-Second Safety Gate Confirmation Overlay */}
          {pendingConfirm && (
            <div className="absolute inset-x-3 bottom-3 z-50 rounded-2xl border border-[#F2A600]/60 bg-slate-950/95 p-4 text-white shadow-2xl">
              <div className="flex items-start gap-2.5">
                <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-[#F2A600]" />
                <div className="min-w-0 flex-1">
                  <div className="flex items-center justify-between gap-2">
                    <p className="text-xs font-semibold text-[#F2A600]">Safety Gate Confirmation</p>
                    <span className="font-mono text-xs text-slate-300">{pendingConfirm.secondsLeft}s</span>
                  </div>
                  <p className="mt-1 text-xs text-slate-200">{pendingConfirm.reason}</p>
                  <p className="mt-1 truncate font-mono text-[11px] text-slate-400">{pendingConfirm.command}</p>
                  <div className="mt-3 flex items-center justify-end gap-2">
                    <button
                      type="button"
                      onClick={() => onResolveConfirm(false)}
                      className="min-h-[36px] rounded-lg border border-slate-700 px-3 py-1.5 text-xs font-medium text-slate-200 hover:bg-slate-800"
                    >
                      Cancel
                    </button>
                    <button
                      type="button"
                      onClick={() => onResolveConfirm(true)}
                      className="min-h-[36px] rounded-lg bg-[#FF6233] px-3.5 py-1.5 text-xs font-semibold text-white hover:bg-[#E34A1C]"
                    >
                      Allow Now
                    </button>
                  </div>
                </div>
              </div>
            </div>
          )}

          {/* Mode subtle footer bar */}
          <div className="absolute inset-x-0 bottom-0 z-10 flex items-center justify-between border-t border-slate-200 bg-white/90 px-4 py-1.5 text-[11px] text-slate-500 backdrop-blur dark:border-slate-800 dark:bg-[#151C36]/90 dark:text-slate-400">
            <span>Mode: {mode.replace('_', '-')}</span>
            <button
              type="button"
              onClick={() => setPhone((p) => ({ ...p, activeApp: 'Directory' }))}
              className="inline-flex items-center gap-1 hover:text-slate-900 dark:hover:text-slate-100"
            >
              <ArrowLeft className="h-3 w-3" />
              Launcher
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
