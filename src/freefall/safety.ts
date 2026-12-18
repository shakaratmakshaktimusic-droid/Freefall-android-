/**
 * Freefall Safety Gate
 * Mirrors src/freefall/safety.py:
 * - Hard blocks destructive shell patterns (even obfuscated via base64/eval/hex)
 * - Forces confirmation floor for send / delete / pay / credentials / close / quit
 * - Tracks accumulated `typedLine` text across keystrokes/type commands
 * - Blocks UI mutation commands in Guide mode (only draw + say + wait + done allowed)
 */

import { parseCommandLine, type ParsedCommand } from './commands';
import type { AxNode, FreefallMode, SafetyAudit } from './protocol';

const DESTRUCTIVE_SHELL_RE = [
  /\brm\s+-[a-z]*r[a-z]*f?\b/i,
  /\brm\s+-rf\b/i,
  /\bmkfs\b/i,
  /\bdd\s+if=/i,
  /\bshred\b/i,
  /\bsudo\b/i,
  /:\(\)\s*\{\s*:\|\s*:&\s*\}\s*;:/,
  />\s*\/dev\/(sd|nvme|mmcblk|loop)/i,
  /\bchmod\s+(-R\s+)?0?777\s+\//i,
  /\bcurl\b[^|]*\|\s*(sh|bash|zsh)\b/i,
  /\bwget\b[^|]*\|\s*(sh|bash|zsh)\b/i,
];

const SHELL_OBFUSCATION_RE = /\b(base64\s+-d|eval\b|xxd\s+-r|python\s+-c|perl\s+-e)\b/i;

const SEND_LABEL_RE = /\b(send|post|reply|submit|publish|tweet|share|forward)\b/i;
const DELETE_LABEL_RE = /\b(delete|remove|erase|trash|wipe|discard|uninstall|reset|revoke|clear all)\b/i;
const PAY_LABEL_RE = /\b(pay|upi|checkout|transfer|purchase|buy now|confirm order|authorize payment)\b/i;
const CREDENTIAL_LABEL_RE = /\b(password|passcode|pin|otp|secret|api key|private key|seed phrase|cvv)\b/i;

export class SafetyGate {
  private typedLine = '';
  public confirmBeforeCommit = true;

  constructor(confirmBeforeCommit = true) {
    this.confirmBeforeCommit = confirmBeforeCommit;
  }

  resetTypedLine(): void {
    this.typedLine = '';
  }

  getTypedLine(): string {
    return this.typedLine;
  }

  inspect(
    rawLine: string,
    ctx: {
      mode: FreefallMode;
      axNodes: AxNode[];
      focusedNode?: AxNode;
    }
  ): SafetyAudit {
    const parsed = parseCommandLine(rawLine);
    if (!parsed) {
      return { level: 'allow', reason: 'Empty or comment line' };
    }

    // Guide mode strictly blocks input injection (only ink drawing, speech, wait, done)
    if (ctx.mode === 'guide' && parsed.category === 'action') {
      return {
        level: 'deny',
        reason: `Guide mode is read-only: blocked "${parsed.verb}". Only draw, say, wait, and done are permitted.`,
      };
    }

    // Accumulate typed text for credential/secret inspection
    if (parsed.verb === 'type' && parsed.text) {
      this.typedLine += parsed.text;
    } else if (parsed.verb === 'key') {
      const k = (parsed.args[0] || '').toLowerCase();
      if (k === 'enter' || k === 'return') {
        // Check if submitting a credential or delete/send line before clearing
        if (CREDENTIAL_LABEL_RE.test(this.typedLine) || ctx.focusedNode?.secure) {
          this.typedLine = '';
          if (this.confirmBeforeCommit) {
            return {
              level: 'confirm',
              confirmKind: 'credential',
              reason: 'Submitting text into a password or credential field.',
            };
          }
        }
        this.typedLine = '';
      } else if (k === 'backspace') {
        this.typedLine = this.typedLine.slice(0, -1);
      }
    }

    // Hard shell block
    if (parsed.verb === 'shell' || parsed.verb === 'bash' || parsed.verb === 'sh' || parsed.verb === 'cmd') {
      const cmdBody = parsed.args.join(' ');
      if (SHELL_OBFUSCATION_RE.test(cmdBody)) {
        return {
          level: 'deny',
          reason: 'Blocked obfuscated shell execution (eval / base64 decode / inline script).',
        };
      }
      for (const re of DESTRUCTIVE_SHELL_RE) {
        if (re.test(cmdBody)) {
          return {
            level: 'deny',
            reason: `Blocked destructive shell command matching ${re.source}.`,
          };
        }
      }
      return {
        level: 'confirm',
        confirmKind: 'destructive',
        reason: `Confirm shell command: ${cmdBody.slice(0, 80)}`,
      };
    }

    // Quit / Close always ask even if general confirmations are relaxed
    if (parsed.verb === 'quit') {
      return {
        level: 'confirm',
        confirmKind: 'quit',
        reason: 'Closing or quitting an application always asks for confirmation.',
      };
    }
    if (parsed.verb === 'close') {
      return {
        level: 'confirm',
        confirmKind: 'close',
        reason: 'Closing the current window or app asks for confirmation.',
      };
    }

    // Resolve target node by #N or hit-test coordinates
    const targetNode = this.resolveTargetNode(parsed, ctx.axNodes);

    // Typing into a secure / password field
    if (
      (parsed.verb === 'type' || parsed.verb === 'focus') &&
      (targetNode?.secure || ctx.focusedNode?.secure || CREDENTIAL_LABEL_RE.test(targetNode?.label ?? ''))
    ) {
      if (this.confirmBeforeCommit) {
        return {
          level: 'confirm',
          confirmKind: 'credential',
          reason: `Typing into secure field "${targetNode?.label || ctx.focusedNode?.label || 'Password'}" requires confirmation.`,
        };
      }
    }

    // Clicking / pressing buttons with sensitive intent
    if (
      parsed.verb === 'click' ||
      parsed.verb === 'double' ||
      parsed.verb === 'press'
    ) {
      const label = targetNode?.label ?? '';
      if (PAY_LABEL_RE.test(label)) {
        return {
          level: 'confirm',
          confirmKind: 'pay',
          reason: `Payment or financial transfer action ("${label}") requires explicit confirmation.`,
        };
      }
      if (DELETE_LABEL_RE.test(label)) {
        return {
          level: 'confirm',
          confirmKind: 'delete',
          reason: `Destructive action ("${label}") requires explicit confirmation.`,
        };
      }
      if (SEND_LABEL_RE.test(label) && this.confirmBeforeCommit) {
        return {
          level: 'confirm',
          confirmKind: 'send',
          reason: `External send/post action ("${label}") asks before committing.`,
        };
      }
      if (CREDENTIAL_LABEL_RE.test(label) && this.confirmBeforeCommit) {
        return {
          level: 'confirm',
          confirmKind: 'credential',
          reason: `Credential reveal/submission ("${label}") requires confirmation.`,
        };
      }
    }

    return { level: 'allow', reason: 'Safe UI action' };
  }

  private resolveTargetNode(parsed: ParsedCommand, axNodes: AxNode[]): AxNode | undefined {
    if (parsed.elementRef !== undefined) {
      return axNodes.find((n) => n.id === parsed.elementRef);
    }
    const pt = parsed.points?.[0];
    if (!pt) return undefined;
    // Pick smallest matching box containing (pt.x, pt.y)
    let best: AxNode | undefined;
    let bestArea = Number.POSITIVE_INFINITY;
    for (const node of axNodes) {
      const [x, y, w, h] = node.bounds;
      if (pt.x >= x && pt.x <= x + w && pt.y >= y && pt.y <= y + h) {
        const area = w * h;
        if (area < bestArea) {
          bestArea = area;
          best = node;
        }
      }
    }
    return best;
  }
}
