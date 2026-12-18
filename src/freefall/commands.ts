/**
 * Freefall Streaming Line Parser & Command Grammar
 * Supports v1 action verbs, Android hardware/global keys, and Guide ink drawing verbs.
 */

export type CommandCategory = 'action' | 'draw' | 'speech' | 'meta';

export interface ParsedCommand {
  verb: string;
  category: CommandCategory;
  raw: string;
  args: string[];
  options: Record<string, string>;
  elementRef?: number;
  points?: Array<{ x: number; y: number }>;
  text?: string;
  label?: string;
  color?: string;
  id?: string;
  keep?: boolean;
  speed?: number | 'slow' | 'normal' | 'fast';
  width?: number;
  straight?: boolean;
  stepNum?: number;
}

const DRAW_VERBS = new Set([
  'circle',
  'box',
  'line',
  'arrow',
  'stroke',
  'step',
  'label',
  'card',
  'text',
  'pen',
  'marker',
  'erase',
  'clear',
  'answer',
]);

const ACTION_VERBS = new Set([
  'click',
  'double',
  'right',
  'triple',
  'press',
  'focus',
  'move',
  'drag',
  'type',
  'key',
  'hotkey',
  'hold',
  'release',
  'scroll',
  'open',
  'close',
  'quit',
  'wait',
  'point',
  'swipe',
  'shell',
  'bash',
  'sh',
  'cmd',
]);

export function norm1000ToPx(norm: number, sizePx: number): number {
  const clamped = Math.max(0, Math.min(1000, norm));
  return Math.round((clamped / 1000) * sizePx);
}

export function pxToNorm1000(px: number, sizePx: number): number {
  if (sizePx <= 0) return 0;
  return Math.max(0, Math.min(1000, Math.round((px / sizePx) * 1000)));
}

/**
 * Tokenizes a command line respecting single/double quotes and escaped characters.
 */
export function tokenizeCommand(line: string): string[] {
  const tokens: string[] = [];
  let current = '';
  let quote: '"' | "'" | null = null;
  let escape = false;

  for (let i = 0; i < line.length; i++) {
    const ch = line[i];
    if (escape) {
      if (ch === 'n') current += '\n';
      else if (ch === 't') current += '\t';
      else current += ch;
      escape = false;
      continue;
    }
    if (ch === '\\') {
      escape = true;
      continue;
    }
    if (quote) {
      if (ch === quote) {
        quote = null;
      } else {
        current += ch;
      }
      continue;
    }
    if (ch === '"' || ch === "'") {
      quote = ch;
      continue;
    }
    if (/\s/.test(ch)) {
      if (current.length > 0) {
        tokens.push(current);
        current = '';
      }
      continue;
    }
    current += ch;
  }
  if (current.length > 0) {
    tokens.push(current);
  }
  return tokens;
}

export function parseElementRef(token: string | undefined): number | undefined {
  if (!token) return undefined;
  const match = /^#(\d+)$/.exec(token.trim());
  if (!match) return undefined;
  return Number.parseInt(match[1], 10);
}

export function parseCommandLine(rawLine: string): ParsedCommand | null {
  const trimmed = rawLine.trim();
  if (!trimmed || trimmed.startsWith('```') || trimmed.startsWith('//')) {
    return null;
  }

  // Strip optional leading bullet or numbering
  const clean = trimmed.replace(/^[-*•]\s+/, '').trim();
  if (!clean) return null;

  const tokens = tokenizeCommand(clean);
  if (tokens.length === 0) return null;

  const verb = tokens[0].toLowerCase();
  const rest = tokens.slice(1);
  const options: Record<string, string> = {};
  const positional: string[] = [];

  for (const tok of rest) {
    if (tok.startsWith('@') && tok.length > 1 && /^[A-Za-z0-9_-]{1,24}$/.test(tok.slice(1))) {
      options.id = tok.slice(1);
    } else if (tok === 'keep') {
      options.keep = 'true';
    } else if (tok === 'straight') {
      options.straight = 'true';
    } else if (/^[a-zA-Z_]+=/.test(tok)) {
      const idx = tok.indexOf('=');
      const k = tok.slice(0, idx).toLowerCase();
      const v = tok.slice(idx + 1);
      options[k] = v;
    } else {
      positional.push(tok);
    }
  }

  if (verb === 'say') {
    return {
      verb: 'say',
      category: 'speech',
      raw: clean,
      args: positional,
      options,
      text: positional.join(' '),
    };
  }

  if (verb === 'done' || verb === 'need' || verb === 'wait' && positional.length === 0) {
    return {
      verb,
      category: 'meta',
      raw: clean,
      args: positional,
      options,
      text: positional.join(' '),
    };
  }

  const category: CommandCategory = DRAW_VERBS.has(verb)
    ? 'draw'
    : ACTION_VERBS.has(verb)
      ? 'action'
      : 'meta';

  const parsed: ParsedCommand = {
    verb,
    category,
    raw: clean,
    args: positional,
    options,
    id: options.id,
    color: options.color,
    keep: options.keep === 'true',
    straight: options.straight === 'true',
  };

  if (options.width) {
    const w = Number.parseFloat(options.width);
    if (!Number.isNaN(w)) parsed.width = Math.max(1, Math.min(24, w));
  }

  if (options.speed) {
    if (options.speed === 'slow' || options.speed === 'normal' || options.speed === 'fast') {
      parsed.speed = options.speed;
    } else {
      const s = Number.parseFloat(options.speed);
      if (!Number.isNaN(s)) parsed.speed = Math.max(50, Math.min(4000, s));
    }
  }

  // Resolve #N element ref in positional args
  for (const arg of positional) {
    const ref = parseElementRef(arg);
    if (ref !== undefined) {
      parsed.elementRef = ref;
      break;
    }
  }

  // Extract points for coordinate verbs
  const nums = positional.filter((a) => /^-?\d+(\.\d+)?$/.test(a)).map(Number);
  if (category === 'draw') {
    if (verb === 'step' && nums.length >= 1) {
      parsed.stepNum = Math.max(1, Math.min(99, Math.round(nums[0])));
      if (nums.length >= 3) {
        parsed.points = [{ x: nums[1], y: nums[2] }];
      }
      const lastNonNum = positional.filter((a) => !/^-?\d+(\.\d+)?$/.test(a) && !a.startsWith('#')).pop();
      if (lastNonNum) parsed.label = lastNonNum;
    } else if ((verb === 'label' || verb === 'card' || verb === 'text' || verb === 'answer') && positional.length >= 1) {
      if (nums.length >= 2) {
        parsed.points = [{ x: nums[0], y: nums[1] }];
      }
      const textTokens = positional.filter((a) => !/^-?\d+(\.\d+)?$/.test(a) && !a.startsWith('#'));
      if (textTokens.length > 0) {
        parsed.text = textTokens.join(' ');
      }
    } else if (nums.length >= 2) {
      const pts: Array<{ x: number; y: number }> = [];
      for (let i = 0; i + 1 < nums.length; i += 2) {
        pts.push({ x: nums[i], y: nums[i + 1] });
      }
      parsed.points = pts;
    }
  } else if (category === 'action') {
    if ((verb === 'click' || verb === 'double' || verb === 'right' || verb === 'triple' || verb === 'move' || verb === 'point') && nums.length >= 2) {
      parsed.points = [{ x: nums[0], y: nums[1] }];
    } else if ((verb === 'drag' || verb === 'swipe') && nums.length >= 4) {
      parsed.points = [
        { x: nums[0], y: nums[1] },
        { x: nums[2], y: nums[3] },
      ];
    } else if (verb === 'type') {
      const textParts = positional.filter((p) => !/^#\d+$/.test(p));
      parsed.text = textParts.join(' ');
    }
  }

  return parsed;
}

/**
 * Incremental streaming parser (mirrors Freefall's LineParser).
 * Emits complete lines immediately as tokens stream in from Gemini.
 */
export class LineParser {
  private buffer = '';

  push(chunk: string): ParsedCommand[] {
    this.buffer += chunk;
    const out: ParsedCommand[] = [];
    let nlIdx = this.buffer.indexOf('\n');
    while (nlIdx !== -1) {
      const raw = this.buffer.slice(0, nlIdx);
      this.buffer = this.buffer.slice(nlIdx + 1);
      const parsed = parseCommandLine(raw);
      if (parsed) out.push(parsed);
      nlIdx = this.buffer.indexOf('\n');
    }
    return out;
  }

  flush(): ParsedCommand[] {
    if (!this.buffer.trim()) {
      this.buffer = '';
      return [];
    }
    const parsed = parseCommandLine(this.buffer);
    this.buffer = '';
    return parsed ? [parsed] : [];
  }
}

export const ANDROID_NAV_KEY_ALIASES: Record<string, string> = {
  back: 'android_back',
  home: 'android_home',
  recents: 'android_recents',
  overview: 'android_recents',
  notifications: 'android_notifications',
  notif: 'android_notifications',
  volup: 'volume_up',
  voldown: 'volume_down',
};
