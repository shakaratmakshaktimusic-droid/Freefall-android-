/**
 * Freefall Protocol v1 & Visual Theme Tokens
 * Ported faithfully from walidboulanouar/freefall (v0.3.0) for Android & Web Sandbox.
 */

export const FREEFALL_THEME = {
  canopy: '#FF6233',
  canopyHi: '#FF8F61',
  canopyDeep: '#E34A1C',
  sky: '#5E9BFF',
  hold: '#F2A600',
  cutaway: '#E3365A',
  landed: '#1FA971',
  stratos: '#0E1222',
} as const;

export type FreefallMode = 'dry_run' | 'background' | 'drive' | 'guide';

export type BuddyState =
  | 'idle'
  | 'listening'
  | 'thinking'
  | 'acting'
  | 'waiting'
  | 'confirming'
  | 'done'
  | 'error'
  | 'offline';

export type BinaryKind = 0x01 | 0x02 | 0x03 | 0x04;

export interface BinaryHeader {
  kind: BinaryKind;
  ts: number;
  seq: number;
}

export interface AxNode {
  id: number;
  role: 'button' | 'text' | 'input' | 'password' | 'tab' | 'card' | 'toggle' | 'link' | 'heading';
  label: string;
  bounds: [number, number, number, number]; // [x, y, w, h] on 0..1000 normalized phone grid
  value?: string;
  secure?: boolean;
  enabled?: boolean;
}

export type AxElement = AxNode;

export interface ClockSample {
  id: string;
  command: string;
  obsMs: number;
  netMs: number;
  infMs: number;
  lineMs: number;
  dispMs: number;
  appMs: number;
  fbMs: number;
  totalMs: number;
  path: 'instant' | 'routine' | 'gemini' | 'demo';
  timestamp: number;
}

export interface SafetyAudit {
  level: 'allow' | 'confirm' | 'deny';
  reason: string;
  confirmKind?: 'send' | 'delete' | 'pay' | 'credential' | 'quit' | 'close' | 'destructive';
}

export interface RoutineStep {
  raw: string;
  args: Record<string, string>;
}

export interface SavedRoutine {
  id: string;
  name: string;
  appPackage: string;
  appName: string;
  steps: string[];
  params: string[];
  createdAt: number;
  lastRunAt?: number;
  runCount: number;
}

export interface RoutineCandidate {
  id: string;
  suggestedName: string;
  appPackage: string;
  appName: string;
  steps: string[];
  params: string[];
  rawInput: string;
}

export interface FreefallTask {
  id: string;
  prompt: string;
  mode: FreefallMode;
  appPackage: string;
  appName: string;
  status: 'active' | 'waiting' | 'confirming' | 'done' | 'stopped' | 'error';
  commands: string[];
  executed: string[];
  sayText: string;
  createdAt: number;
  finishedAt?: number;
}

export interface AppNoteEntry {
  appPackage: string;
  appName: string;
  notes: string[];
  updatedAt: number;
}

export interface MemoryFact {
  id: string;
  text: string;
  appName?: string;
  createdAt: number;
}

/**
 * Protocol v1 13-byte binary frame header:
 * [kind: uint8][ts: float64 BE][seq: uint32 BE] (matches struct.Struct(">BdI") & Android BinaryCodec)
 */
export function encodeBinaryHeader(kind: BinaryKind, tsSeconds: number, seq: number): Uint8Array {
  const buf = new ArrayBuffer(13);
  const view = new DataView(buf);
  view.setUint8(0, kind);
  view.setFloat64(1, tsSeconds, false);
  view.setUint32(9, seq >>> 0, false);
  return new Uint8Array(buf);
}

export function decodeBinaryHeader(bytes: Uint8Array): BinaryHeader {
  if (bytes.byteLength < 13) {
    throw new Error(`Binary header must be at least 13 bytes, got ${bytes.byteLength}`);
  }
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const kind = view.getUint8(0) as BinaryKind;
  const ts = view.getFloat64(1, false);
  const seq = view.getUint32(9, false);
  return { kind, ts, seq };
}
