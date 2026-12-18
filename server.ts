import 'dotenv/config';
import express from 'express';
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';
import JSZip from 'jszip';
import { GoogleGenAI } from '@google/genai';
import { createServer as createViteServer } from 'vite';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const PORT = 3000;
const ANDROID_ROOT = path.resolve(__dirname, 'android');

const ai = process.env.GEMINI_API_KEY
  ? new GoogleGenAI({
      apiKey: process.env.GEMINI_API_KEY,
      httpOptions: { headers: { 'User-Agent': 'aistudio-build' } },
    })
  : null;

interface PlanRequestBody {
  prompt: string;
  mode: 'dry_run' | 'background' | 'drive' | 'guide';
  provider: 'gemini' | 'fake:demo';
  appPackage: string;
  appName: string;
  privateMode: boolean;
  screenSummary?: string;
  screenshotBase64?: string;
  axElements?: Array<{
    id: number;
    role: string;
    label: string;
    bounds: [number, number, number, number];
    value?: string;
    secure?: boolean;
  }>;
  notes?: string[];
  memory?: string[];
}

function walkDirectory(dir: string, baseDir: string): Array<{ path: string; size: number; content: string }> {
  if (!fs.existsSync(dir)) return [];
  const entries = fs.readdirSync(dir, { withFileTypes: true }).sort((a, b) => a.name.localeCompare(b.name));
  const files: Array<{ path: string; size: number; content: string }> = [];
  for (const entry of entries) {
    if (entry.name.startsWith('.') || entry.name === 'build' || entry.name === '.gradle') continue;
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      files.push(...walkDirectory(full, baseDir));
    } else {
      const rel = path.relative(baseDir, full).replace(/\\/g, '/');
      const content = fs.readFileSync(full, 'utf8');
      files.push({ path: rel, size: Buffer.byteLength(content, 'utf8'), content });
    }
  }
  return files;
}

function buildSystemInstruction(body: PlanRequestBody): string {
  const modeGuidance =
    body.mode === 'guide'
      ? `You are in GUIDE mode. DO NOT emit click, double, press, type, key, hotkey, swipe, drag, scroll, open, close, quit, or shell commands. Instead, emit ONLY drawing commands (circle, box, arrow, step, label, card, pen, marker, clear, answer) and speech (say "...") followed by done.`
      : `You are in ${body.mode.toUpperCase()} mode controlling an Android 15 phone (e.g. Vivo T4X). Prefer #N element references (press #N, type #N "text", focus #N) when an element ID matches, or normalized 0..1000 coordinates (click X Y, swipe X1 Y1 X2 Y2). Use key android_back, key android_home, key android_recents, key android_notifications for system navigation. End every turn with say "..." and done.`;

  const notesBlock = body.notes?.length ? `\nApp Notes for ${body.appName}:\n- ${body.notes.join('\n- ')}` : '';
  const memBlock = body.memory?.length ? `\nUser Memory:\n- ${body.memory.join('\n- ')}` : '';
  const privBlock = body.privateMode
    ? `\nPRIVATE MODE IS ON: Only inspect or act inside ${body.appName} (${body.appPackage}). Secure/password fields are blacked out.`
    : '';

  return `You are Freefall, a direct, minimal-step Android visual & accessibility companion.
Output ONE command per line using Freefall's v1 line grammar. Do NOT output markdown code fences or explanations outside commands.
Available action verbs:
  press #N | click X Y | double X Y | type #N "text" | focus #N | swipe X1 Y1 X2 Y2 | scroll DX DY | key NAME | open "AppName" | wait MS | close | quit | say "short spoken response" | done
Available Guide ink verbs (0..1000 grid or #N):
  circle #N color=orange keep | circle X Y R color=orange keep | box #N color=blue keep | arrow X1 Y1 X2 Y2 color=orange keep | step K #N "label" color=orange keep | label #N "short note" | card X Y "text" keep | clear
${modeGuidance}${privBlock}${notesBlock}${memBlock}`;
}

function buildDemoLines(body: PlanRequestBody): string[] {
  const q = body.prompt.toLowerCase();
  const nodes = body.axElements ?? [];
  const findByLabel = (re: RegExp) => nodes.find((n) => re.test(n.label) || (n.value && re.test(n.value)));

  if (body.mode === 'guide') {
    const target =
      findByLabel(/pay|send|search|message|save|wifi|battery|bluetooth|new note|compose/i) ?? nodes[0];
    if (target) {
      const [x, y, w, h] = target.bounds;
      const cx = Math.round(x + w / 2);
      const cy = Math.round(y + h / 2);
      return [
        `clear`,
        `circle #${target.id} color=orange width=4 keep`,
        `step 1 #${target.id} "Tap ${target.label}" color=orange keep`,
        `arrow ${Math.max(80, cx - 180)} ${Math.max(120, cy - 160)} ${cx} ${Math.max(60, cy - Math.round(h / 2) - 8)} color=orange width=4 keep`,
        `card 500 840 "Guide Mode highlighted '${target.label}' inside ${body.appName}. Tap it directly on your screen." color=blue keep`,
        `say "I circled ${target.label} in ${body.appName}. Tap it when you're ready."`,
        `done`,
      ];
    }
    return [
      `card 500 500 "Freefall Guide Mode is watching ${body.appName}. Ask where any control is and I'll point and explain." color=orange keep`,
      `say "Guide mode is ready on ${body.appName}."`,
      `done`,
    ];
  }

  // Actionable demo plans tailored to the mock Android 15 phone apps
  if (q.includes('pay') || q.includes('upi') || q.includes('send 500') || q.includes('send ₹')) {
    const payBtn = findByLabel(/pay|send/i);
    if (body.appName !== 'Wallet' && !payBtn) {
      return [
        `open "Wallet"`,
        `wait 260`,
        `say "Opened Wallet. Confirm when you are ready to send the UPI payment."`,
        `done`,
      ];
    }
    if (payBtn) {
      return [
        `press #${payBtn.id}`,
        `say "Ready to submit payment—confirming with Safety Gate first."`,
        `done`,
      ];
    }
  }

  if (q.includes('password') || q.includes('pin') || q.includes('secret')) {
    const secNode = nodes.find((n) => n.secure) ?? findByLabel(/password|pin/i);
    if (secNode) {
      return [
        `focus #${secNode.id}`,
        `type #${secNode.id} "••••••••"`,
        `say "Focused the secure field. Please confirm before submitting credentials."`,
        `done`,
      ];
    }
  }

  if (q.includes('delete') || q.includes('trash') || q.includes('remove')) {
    const delBtn = findByLabel(/delete|trash|clear/i);
    if (delBtn) {
      return [
        `press #${delBtn.id}`,
        `say "Highlighted delete—confirm on the Safety Gate countdown before erasing."`,
        `done`,
      ];
    }
  }

  if (q.includes('note') && (q.includes('add') || q.includes('write') || q.includes('save') || q.includes('create'))) {
    const input = findByLabel(/note|title|write|search/i) ?? nodes.find((n) => n.role === 'input');
    const saveBtn = findByLabel(/save|add note|done/i);
    const cleaned = body.prompt.replace(/^(add|write|create|save)\s+(a\s+)?note\s*(saying|about|to)?\s*/i, '').trim() || 'Check Vivo T4X Autostart settings';
    const lines: string[] = [];
    if (body.appName !== 'Notes') {
      lines.push(`open "Notes"`);
    } else if (input) {
      lines.push(`focus #${input.id}`);
      lines.push(`type #${input.id} "${cleaned.replace(/"/g, '\\"')}"`);
      if (saveBtn) lines.push(`press #${saveBtn.id}`);
    }
    lines.push(`say "Prepared your note in Notes."`);
    lines.push(`done`);
    return lines;
  }

  if (q.includes('message') || q.includes('reply') || q.includes('text ') || q.includes('whatsapp')) {
    const msgInput = findByLabel(/reply|message|write/i) ?? nodes.find((n) => n.role === 'input');
    const sendBtn = findByLabel(/send/i);
    if (body.appName !== 'Messages') {
      return [
        `open "Messages"`,
        `wait 220`,
        `say "Switched to Messages. Ask again or tap a thread to draft a reply."`,
        `done`,
      ];
    }
    const textMatch = /(?:say|saying|write|reply)\s+["']?(.+?)["']?$/i.exec(body.prompt);
    const draft = (textMatch?.[1] || 'Running 10 minutes late, see you soon!').replace(/"/g, '\\"');
    const lines: string[] = [];
    if (msgInput) {
      lines.push(`focus #${msgInput.id}`);
      lines.push(`type #${msgInput.id} "${draft}"`);
    }
    if (sendBtn) {
      lines.push(`press #${sendBtn.id}`);
    }
    lines.push(`say "Drafted your reply and handed it to Safety Gate before sending."`);
    lines.push(`done`);
    return lines;
  }

  if (q.includes('find') || q.includes('search')) {
    const searchInput = findByLabel(/search|filter|url/i) ?? nodes.find((n) => n.role === 'input');
    const queryText = body.prompt.replace(/^(find|search|look up)\s+(for\s+)?/i, '').trim() || 'Aarav';
    if (searchInput) {
      return [
        `focus #${searchInput.id}`,
        `type #${searchInput.id} "${queryText.replace(/"/g, '\\"')}"`,
        `say "Searching ${body.appName} for ${queryText}."`,
        `done`,
      ];
    }
  }

  const firstButton = nodes.find((n) => n.role === 'button' || n.role === 'toggle');
  if (firstButton) {
    return [
      `press #${firstButton.id}`,
      `say "Tapped ${firstButton.label} in ${body.appName}."`,
      `done`,
    ];
  }

  return [
    `say "Inspected ${body.appName} (${nodes.length} accessibility nodes visible). Tell me which control to tap or guide."`,
    `done`,
  ];
}

async function main() {
  const app = express();
  app.use(express.json({ limit: '12mb' }));

  app.get('/api/health', (_req, res) => {
    res.json({
      ok: true,
      service: 'freefall-for-android',
      geminiConfigured: Boolean(ai),
      androidProjectReady: fs.existsSync(ANDROID_ROOT),
      model: 'gemini-4-hydrogen',
    });
  });

  app.get('/api/android/files', (_req, res) => {
    try {
      const files = walkDirectory(ANDROID_ROOT, ANDROID_ROOT);
      res.json({ root: 'android', count: files.length, files });
    } catch (err) {
      res.status(500).json({ error: err instanceof Error ? err.message : 'Failed to list Android files' });
    }
  });

  app.get('/api/android/download.zip', async (_req, res) => {
    try {
      const files = walkDirectory(ANDROID_ROOT, ANDROID_ROOT);
      if (files.length === 0) {
        res.status(404).json({ error: 'No Android project files found' });
        return;
      }
      const zip = new JSZip();
      for (const f of files) {
        zip.file(`freefall-android/${f.path}`, f.content);
      }
      const buffer = await zip.generateAsync({ type: 'nodebuffer', compression: 'DEFLATE' });
      res.setHeader('Content-Type', 'application/zip');
      res.setHeader('Content-Disposition', 'attachment; filename="freefall-android.zip"');
      res.send(buffer);
    } catch (err) {
      res.status(500).json({ error: err instanceof Error ? err.message : 'Failed to build Android ZIP' });
    }
  });

  app.post('/api/plan', async (req, res) => {
    const body = (req.body ?? {}) as PlanRequestBody;
    if (!body.prompt || typeof body.prompt !== 'string') {
      res.status(400).json({ error: 'Missing required prompt string' });
      return;
    }

    res.setHeader('Content-Type', 'text/event-stream; charset=utf-8');
    res.setHeader('Cache-Control', 'no-cache, no-transform');
    res.setHeader('Connection', 'keep-alive');

    const sendEvent = (event: string, payload: unknown) => {
      res.write(`event: ${event}\ndata: ${JSON.stringify(payload)}\n\n`);
    };

    try {
      if (body.provider === 'fake:demo') {
        const lines = buildDemoLines(body);
        sendEvent('meta', { provider: 'fake:demo', model: 'local-demo-planner' });
        for (const line of lines) {
          sendEvent('line', { line });
          await new Promise((r) => setTimeout(r, 45));
        }
        sendEvent('end', { ok: true });
        res.end();
        return;
      }

      if (!ai) {
        sendEvent('error', {
          code: 'GEMINI_KEY_MISSING',
          error:
            'GEMINI_API_KEY is not configured in the server environment. Configure it in AI Studio Secrets or switch Provider to Demo (offline).',
        });
        res.end();
        return;
      }

      const axLines = (body.axElements ?? [])
        .map((n) => `#${n.id} [${n.role}] "${n.label}" (${n.bounds.join(',')})${n.secure ? ' [SECURE_BLACKOUT]' : ''}${n.value ? ` val="${n.value}"` : ''}`)
        .join('\n');

      const userPromptText = `Current Android App: ${body.appName} (${body.appPackage})\nScreen Summary: ${body.screenSummary ?? 'Interactive Android viewport'}\nAccessibility Tree:\n${axLines || '(none)'}\n\nUser Request: ${body.prompt}`;

      const inputContent: Array<
        | { type: 'text'; text: string }
        | { type: 'image'; mime_type: string; data: string }
      > = [];

      if (body.screenshotBase64 && body.screenshotBase64.length > 32) {
        const cleanB64 = body.screenshotBase64.replace(/^data:image\/[a-zA-Z0-9+.-]+;base64,/, '');
        inputContent.push({
          type: 'image',
          mime_type: 'image/png',
          data: cleanB64,
        });
      }
      inputContent.push({ type: 'text', text: userPromptText });

      sendEvent('meta', { provider: 'gemini', model: 'gemini-4-hydrogen' });

      const stream = await ai.interactions.create({
        model: 'gemini-4-hydrogen',
        system_instruction: buildSystemInstruction(body),
        input: inputContent,
        generation_config: { thinking_level: 'low' },
        stream: true,
        store: false,
      });

      let lineBuf = '';
      for await (const event of stream) {
        if (event.event_type === 'step.delta' && event.delta?.type === 'text' && event.delta.text) {
          lineBuf += event.delta.text;
          let nl = lineBuf.indexOf('\n');
          while (nl !== -1) {
            const line = lineBuf.slice(0, nl).trim();
            lineBuf = lineBuf.slice(nl + 1);
            if (line && !line.startsWith('```')) {
              sendEvent('line', { line });
            }
            nl = lineBuf.indexOf('\n');
          }
        }
      }
      if (lineBuf.trim() && !lineBuf.trim().startsWith('```')) {
        sendEvent('line', { line: lineBuf.trim() });
      }
      sendEvent('end', { ok: true });
      res.end();
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Gemini streaming failed';
      sendEvent('error', { code: 'UPSTREAM_ERROR', error: msg });
      res.end();
    }
  });

  app.post('/api/decide', async (req, res) => {
    const body = req.body as {
      prompt?: string;
      history?: string[];
      candidateReason?: string;
      provider?: 'gemini' | 'fake:demo';
    };
    if (!body?.prompt) {
      res.status(400).json({ error: 'Missing prompt' });
      return;
    }

    if (body.provider === 'fake:demo') {
      res.json({
        decision: 'proceed',
        reason: body.candidateReason || 'User requested action cleanly.',
      });
      return;
    }

    if (!ai) {
      res.status(503).json({
        error: 'GEMINI_API_KEY is not configured in server environment.',
      });
      return;
    }

    try {
      const interaction = await ai.interactions.create({
        model: 'gemini-4-hydrogen',
        system_instruction:
          'You are Freefall Decider. Given user intent and planned action reason, return JSON verifying if the step stays within user intent.',
        input: `Prompt: ${body.prompt}\nAction: ${body.candidateReason ?? 'confirm action'}\nRecent: ${(body.history ?? []).join(' | ')}`,
        store: false,
        response_format: {
          type: 'text',
          mime_type: 'application/json',
          schema: {
            type: 'object',
            properties: {
              decision: { type: 'string' },
              reason: { type: 'string' },
            },
            required: ['decision', 'reason'],
          },
        },
      });
      const parsed = JSON.parse(interaction.output_text?.trim() || '{"decision":"proceed","reason":"Verified"}');
      res.json(parsed);
    } catch (err) {
      res.status(500).json({ error: err instanceof Error ? err.message : 'Decide request failed' });
    }
  });

  if (process.env.NODE_ENV === 'production') {
    const distDir = path.resolve(__dirname, 'dist');
    app.use(express.static(distDir));
    app.get('*', (_req, res) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  } else {
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  }

  app.listen(PORT, '0.0.0.0', () => {
    console.log(`Freefall for Android Studio listening on http://0.0.0.0:${PORT}`);
  });
}

main().catch((err) => {
  console.error('Fatal server error:', err);
  process.exit(1);
});
