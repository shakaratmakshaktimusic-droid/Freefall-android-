import { useState } from 'react';
import { X } from 'lucide-react';

interface OnboardingModalProps {
  open: boolean;
  onClose: () => void;
  deviceProfile: 'vivo' | 'pixel' | 'samsung' | 'xiaomi';
  onChangeDeviceProfile: (p: 'vivo' | 'pixel' | 'samsung' | 'xiaomi') => void;
  onTryQuickPrompt: (prompt: string) => void;
}

const STEPS = [
  {
    title: 'Welcome to Freefall for Android',
    body: 'Freefall pairs your phone Accessibility tree (#N nodes) and privacy-guarded screen vision with real-time voice/text commands, a 60-second Safety Gate, and non-destructive Guide ink annotations.',
  },
  {
    title: 'Enable Accessibility (Android 13–15)',
    body: 'Because sideloaded APKs restrict Accessibility by default on Android 13–15, open App Info -> top-right menu -> Allow restricted settings, then toggle Accessibility -> Freefall On.',
  },
  {
    title: 'Vivo T4X & Funtouch OS 15 Tuning',
    body: 'On Vivo / iQOO devices, set Battery -> Background power consumption to High, and toggle Freefall On under iManager -> Autostart so the Canopy Drop overlay never drops in the background.',
  },
  {
    title: 'Canopy Drop Overlay & Microphone',
    body: 'Grant Display over other apps so the Canopy Drop teardrop can float smoothly over Messages, Wallet, or Browser. Hold the Mic button (or type) to speak natural commands.',
  },
  {
    title: 'Password Blackout & Private Mode',
    body: 'Any secure or UPI PIN field is automatically masked in black rectangles before screenshots leave the phone. Turning on Private Mode locks Freefall strictly inside your selected app and enables Routine learning.',
  },
  {
    title: 'Safety Gate & Double-Esc Stop',
    body: 'Sending messages, paying UPI, deleting data, credentials, and closing apps ask for confirmation first. Press Esc twice within 1 second (or Volume Down twice on Android) or tap Stop anytime.',
  },
];

export function OnboardingModal({
  open,
  onClose,
  deviceProfile,
  onChangeDeviceProfile,
  onTryQuickPrompt,
}: OnboardingModalProps) {
  const [step, setStep] = useState(0);

  if (!open) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/60 p-4 backdrop-blur-sm"
      role="dialog"
      aria-modal="true"
      aria-label="Freefall Android Setup Guide"
    >
      <div className="w-full max-w-xl rounded-2xl border border-slate-200 bg-white p-6 shadow-2xl dark:border-slate-800 dark:bg-[#13182E]">
        <div className="flex items-center justify-between gap-4 border-b border-slate-200 pb-4 dark:border-slate-800">
          <div>
            <p className="text-xs font-medium text-slate-500 dark:text-slate-400">
              Setup Guide · Step {step + 1} of {STEPS.length}
            </p>
            <h2 className="mt-1 text-lg font-semibold text-slate-900 dark:text-slate-100">
              {STEPS[step].title}
            </h2>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="flex min-h-[40px] min-w-[40px] items-center justify-center rounded-lg text-slate-500 hover:bg-slate-100 hover:text-slate-900 dark:text-slate-400 dark:hover:bg-slate-800 dark:hover:text-slate-100"
            aria-label="Close setup guide"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="py-5 space-y-4">
          <p className="text-sm leading-relaxed text-slate-600 dark:text-slate-300">
            {STEPS[step].body}
          </p>

          {step === 2 && (
            <div className="space-y-2 rounded-xl border border-slate-200 bg-slate-50 p-4 dark:border-slate-800 dark:bg-slate-900/60">
              <p className="text-xs font-medium text-slate-500 dark:text-slate-400">Target OEM Profile</p>
              <div className="flex flex-wrap gap-2">
                {(
                  [
                    ['vivo', 'Vivo T4X (Funtouch 15)'],
                    ['pixel', 'Pixel / Stock'],
                    ['samsung', 'Samsung One UI'],
                    ['xiaomi', 'Xiaomi HyperOS'],
                  ] as const
                ).map(([id, label]) => (
                  <button
                    key={id}
                    type="button"
                    onClick={() => onChangeDeviceProfile(id)}
                    className={`min-h-[36px] rounded-lg px-3 py-1.5 text-xs font-medium whitespace-nowrap shrink-0 transition-colors ${
                      deviceProfile === id
                        ? 'bg-[#FF6233] text-white'
                        : 'bg-white text-slate-700 border border-slate-200 hover:bg-slate-100 dark:bg-slate-800 dark:text-slate-200 dark:border-slate-700'
                    }`}
                  >
                    {label}
                  </button>
                ))}
              </div>
            </div>
          )}

          {step === 5 && (
            <div className="rounded-xl border border-slate-200 bg-slate-50 p-4 dark:border-slate-800 dark:bg-slate-900/60">
              <p className="text-xs font-medium text-slate-500 dark:text-slate-400">Try a protected test run</p>
              <button
                type="button"
                onClick={() => {
                  onTryQuickPrompt('reply saying Running 10 minutes late');
                  onClose();
                }}
                className="mt-2 min-h-[40px] rounded-lg bg-[#FF6233] px-4 py-2 text-xs font-semibold text-white hover:bg-[#E34A1C] whitespace-nowrap shrink-0"
              >
                Draft & Test Safety Gate in Messages
              </button>
            </div>
          )}
        </div>

        <div className="flex items-center justify-between gap-4 border-t border-slate-200 pt-4 dark:border-slate-800">
          <button
            type="button"
            onClick={onClose}
            className="min-h-[40px] rounded-lg px-3 py-2 text-xs font-medium text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100 whitespace-nowrap shrink-0"
          >
            Skip
          </button>
          <div className="flex items-center gap-2">
            {step > 0 && (
              <button
                type="button"
                onClick={() => setStep((s) => s - 1)}
                className="min-h-[40px] rounded-lg border border-slate-200 px-4 py-2 text-xs font-medium text-slate-700 hover:bg-slate-50 dark:border-slate-700 dark:text-slate-200 dark:hover:bg-slate-800 whitespace-nowrap shrink-0"
              >
                Back
              </button>
            )}
            <button
              type="button"
              onClick={() => (step < STEPS.length - 1 ? setStep((s) => s + 1) : onClose())}
              className="min-h-[40px] rounded-lg bg-[#FF6233] px-4 py-2 text-xs font-semibold text-white hover:bg-[#E34A1C] whitespace-nowrap shrink-0"
            >
              {step < STEPS.length - 1 ? 'Next' : 'Done'}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
