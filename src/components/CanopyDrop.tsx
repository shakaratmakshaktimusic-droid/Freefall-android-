import { FREEFALL_THEME, type BuddyState } from '../freefall/protocol';

interface CanopyDropProps {
  state: BuddyState;
  size?: number;
  className?: string;
}

const STATE_COLOR: Record<BuddyState, string> = {
  idle: FREEFALL_THEME.canopy,
  listening: FREEFALL_THEME.canopyHi,
  thinking: FREEFALL_THEME.sky,
  acting: FREEFALL_THEME.sky,
  waiting: FREEFALL_THEME.hold,
  confirming: FREEFALL_THEME.hold,
  done: FREEFALL_THEME.landed,
  error: FREEFALL_THEME.cutaway,
  offline: '#64748B',
};

export function CanopyDrop({ state, size = 34, className = '' }: CanopyDropProps) {
  const fill = STATE_COLOR[state] ?? FREEFALL_THEME.canopy;
  const motionClass =
    state === 'listening'
      ? 'companion-listen'
      : state === 'thinking' || state === 'acting'
        ? 'companion-tilt'
        : state === 'idle'
          ? 'companion-bob'
          : '';

  return (
    <div className={`relative inline-flex items-center justify-center ${className}`} style={{ width: size, height: size }}>
      {(state === 'listening' || state === 'acting') && (
        <span
          className="companion-ripple absolute inset-0 rounded-full border-2"
          style={{ borderColor: fill }}
        />
      )}
      <svg
        width={size}
        height={size}
        viewBox="0 0 28 28"
        fill="none"
        className={`${motionClass} drop-shadow-md`}
        aria-hidden="true"
      >
        <defs>
          <linearGradient id={`dropGrad_${state}`} x1="3" y1="3" x2="24" y2="25" gradientUnits="userSpaceOnUse">
            <stop offset="0%" stopColor={state === 'idle' ? FREEFALL_THEME.canopyHi : fill} />
            <stop offset="100%" stopColor={state === 'idle' ? FREEFALL_THEME.canopyDeep : fill} />
          </linearGradient>
        </defs>
        {/* Teardrop geometry anchored to upstream Freefall Theme.swift tip (3,3) -> tangent (18.43, 7.34) -> circle (16,16) r=9 */}
        <path
          d="M 3 3 L 18.43 7.34 A 9 9 0 1 1 7.34 18.43 Z"
          fill={`url(#dropGrad_${state})`}
        />
        <circle cx="16" cy="16" r="3.1" fill="#FFFFFF" fillOpacity="0.9" />
      </svg>
    </div>
  );
}
