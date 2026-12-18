/**
 * Freefall Saved Routines Engine
 * Only learns from successful Private Mode runs; supports `run <name>` with `<arg>` substitution.
 */

import type { RoutineCandidate, SavedRoutine } from './protocol';

export function buildRoutineCandidate(params: {
  prompt: string;
  appPackage: string;
  appName: string;
  executedSteps: string[];
}): RoutineCandidate | null {
  const actionable = params.executedSteps.filter((step) => {
    const verb = step.trim().split(/\s+/)[0]?.toLowerCase();
    return verb !== 'done' && verb !== 'say' && verb !== 'wait';
  });
  if (actionable.length === 0) return null;

  // Parameterize quoted text inside `type "..."` into `<text>` placeholder
  const extractedParams: string[] = [];
  const parameterized = actionable.map((step) => {
    const match = /^type\s+(?:#\d+\s+)?["'](.+)["']$/i.exec(step.trim());
    if (match) {
      const paramName = extractedParams.length === 0 ? 'query' : `text_${extractedParams.length + 1}`;
      extractedParams.push(paramName);
      return step.replace(match[1], `<${paramName}>`);
    }
    return step;
  });

  const slug = params.prompt
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, ' ')
    .trim()
    .split(/\s+/)
    .slice(0, 4)
    .join(' ');

  return {
    id: `cand_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
    suggestedName: slug || `${params.appName.toLowerCase()} shortcut`,
    appPackage: params.appPackage,
    appName: params.appName,
    steps: parameterized,
    params: extractedParams,
    rawInput: params.prompt,
  };
}

export function matchRoutine(
  prompt: string,
  routines: SavedRoutine[],
  activeAppPackage?: string
): { routine: SavedRoutine; resolvedSteps: string[] } | null {
  const normalized = prompt.trim().toLowerCase();
  if (!normalized) return null;

  // Explicit `run <name> [arg]`
  const runMatch = /^run\s+(.+)$/.exec(normalized);
  const query = runMatch ? runMatch[1].trim() : normalized;

  // Prioritize active app routines first, then any app
  const sorted = [...routines].sort((a, b) => {
    const aActive = a.appPackage === activeAppPackage ? 1 : 0;
    const bActive = b.appPackage === activeAppPackage ? 1 : 0;
    return bActive - aActive;
  });

  for (const routine of sorted) {
    const nameLower = routine.name.toLowerCase();
    if (query === nameLower || query.startsWith(`${nameLower} `)) {
      const tail = query.slice(nameLower.length).trim();
      const resolvedSteps = routine.steps.map((step) =>
        resolveRoutineStep(step, routine.params, tail)
      );
      return { routine, resolvedSteps };
    }
  }

  return null;
}

export function resolveRoutineStep(step: string, params: string[], tailInput: string): string {
  if (params.length === 0 || !tailInput) return step;
  let out = step;
  for (const p of params) {
    out = out.replace(`<${p}>`, tailInput.replace(/"/g, '\\"'));
  }
  return out;
}
