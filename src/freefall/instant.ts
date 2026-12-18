/**
 * Freefall Local Instant Matcher (~1ms zero-network execution)
 * Mirrors src/freefall/instant.py with Android-native ergonomics.
 */

export interface InstantMatch {
  commands: string[];
  say?: string;
  label: string;
}

const APP_SYNONYMS: Record<string, string> = {
  messages: 'Messages',
  sms: 'Messages',
  wallet: 'Wallet',
  upi: 'Wallet',
  pay: 'Wallet',
  browser: 'Browser',
  chrome: 'Browser',
  web: 'Browser',
  notes: 'Notes',
  directory: 'Directory',
  contacts: 'Directory',
  settings: 'Settings',
};

export function matchInstant(
  rawPrompt: string,
  opts: {
    lastScrollCmd?: string;
    cursorNorm?: { x: number; y: number };
    recentTargetText?: string;
  } = {}
): InstantMatch | null {
  const prompt = rawPrompt.trim().toLowerCase().replace(/[.!?]+$/, '').trim();
  if (!prompt) return null;

  // Android hardware / global gestures
  if (prompt === 'back' || prompt === 'go back' || prompt === 'navigate back') {
    return { commands: ['key android_back', 'done'], say: 'Going back.', label: 'Android Back' };
  }
  if (prompt === 'home' || prompt === 'go home' || prompt === 'home screen') {
    return { commands: ['key android_home', 'done'], say: 'Going home.', label: 'Android Home' };
  }
  if (prompt === 'recents' || prompt === 'recent apps' || prompt === 'app switcher') {
    return { commands: ['key android_recents', 'done'], say: 'Opening recents.', label: 'Android Recents' };
  }
  if (prompt === 'notifications' || prompt === 'notification shade' || prompt === 'pull down notifications') {
    return { commands: ['key android_notifications', 'done'], say: 'Opening notifications.', label: 'Notifications' };
  }

  // Scrolling
  if (prompt === 'scroll down' || prompt === 'page down' || prompt === 'down') {
    return { commands: ['scroll 0 -420', 'done'], label: 'Scroll down' };
  }
  if (prompt === 'scroll up' || prompt === 'page up' || prompt === 'up') {
    return { commands: ['scroll 0 420', 'done'], label: 'Scroll up' };
  }
  if (prompt === 'scroll left' || prompt === 'swipe right') {
    return { commands: ['scroll 360 0', 'done'], label: 'Scroll left' };
  }
  if (prompt === 'scroll right' || prompt === 'swipe left') {
    return { commands: ['scroll -360 0', 'done'], label: 'Scroll right' };
  }
  if ((prompt === 'again' || prompt === 'more' || prompt === 'keep scrolling') && opts.lastScrollCmd) {
    return { commands: [opts.lastScrollCmd, 'done'], label: 'Repeat scroll' };
  }

  // Click / Double / Right at current drop or recent element
  if (prompt === 'click' || prompt === 'tap' || prompt === 'tap here' || prompt === 'click here') {
    const x = opts.cursorNorm?.x ?? 500;
    const y = opts.cursorNorm?.y ?? 500;
    return { commands: [`click ${x} ${y}`, 'done'], label: 'Tap' };
  }
  if (prompt === 'double tap' || prompt === 'double click') {
    const x = opts.cursorNorm?.x ?? 500;
    const y = opts.cursorNorm?.y ?? 500;
    return { commands: [`double ${x} ${y}`, 'done'], label: 'Double tap' };
  }
  if (prompt === 'long press' || prompt === 'right click') {
    const x = opts.cursorNorm?.x ?? 500;
    const y = opts.cursorNorm?.y ?? 500;
    return { commands: [`right ${x} ${y}`, 'done'], label: 'Long press' };
  }

  // Browser / Tabs / Zoom / Clipboard / Close
  if (prompt === 'next tab' || prompt === 'switch tab') {
    return { commands: ['hotkey ctrl tab', 'done'], label: 'Next tab' };
  }
  if (prompt === 'previous tab' || prompt === 'prev tab') {
    return { commands: ['hotkey ctrl shift tab', 'done'], label: 'Previous tab' };
  }
  if (prompt === 'new tab') {
    return { commands: ['hotkey ctrl t', 'done'], label: 'New tab' };
  }
  if (prompt === 'close tab') {
    return { commands: ['hotkey ctrl w', 'done'], label: 'Close tab' };
  }
  if (prompt === 'refresh' || prompt === 'reload' || prompt === 'reload page') {
    return { commands: ['hotkey ctrl r', 'done'], label: 'Reload' };
  }
  if (prompt === 'zoom in' || prompt === 'bigger') {
    return { commands: ['hotkey ctrl equal', 'done'], label: 'Zoom in' };
  }
  if (prompt === 'zoom out' || prompt === 'smaller') {
    return { commands: ['hotkey ctrl minus', 'done'], label: 'Zoom out' };
  }
  if (prompt === 'copy' || prompt === 'copy that') {
    return { commands: ['hotkey ctrl c', 'done'], label: 'Copy' };
  }
  if (prompt === 'paste' || prompt === 'paste it') {
    return { commands: ['hotkey ctrl v', 'done'], label: 'Paste' };
  }
  if (prompt === 'undo') {
    return { commands: ['hotkey ctrl z', 'done'], label: 'Undo' };
  }
  if (prompt === 'close' || prompt === 'close app') {
    return { commands: ['close', 'done'], label: 'Close app' };
  }
  if (prompt === 'quit' || prompt === 'quit app') {
    return { commands: ['quit', 'done'], label: 'Quit app' };
  }

  // Open <app>
  const openMatch = /^(?:open|launch|switch to|go to)\s+([a-z0-9 _-]+)$/.exec(prompt);
  if (openMatch) {
    const appKey = openMatch[1].trim();
    const mapped = APP_SYNONYMS[appKey];
    if (mapped) {
      return {
        commands: [`open "${mapped}"`, 'done'],
        say: `Opening ${mapped}.`,
        label: `Open ${mapped}`,
      };
    }
  }

  // Type / Say literal quotes: `type "hello"` or `type hello`
  const typeMatch = /^type\s+["']?(.+?)["']?$/.exec(rawPrompt.trim());
  if (typeMatch && typeMatch[1].trim().length > 0) {
    const txt = typeMatch[1].replace(/"/g, '\\"');
    return {
      commands: [`type "${txt}"`, 'done'],
      label: 'Instant type',
    };
  }

  return null;
}
