import { Play, Trash2 } from 'lucide-react';
import type { ClockSample, FreefallTask, RoutineCandidate, SavedRoutine } from '../freefall/protocol';

interface TasksClocksTabProps {
  tasks: FreefallTask[];
  clocks: ClockSample[];
  routines: SavedRoutine[];
  candidate: RoutineCandidate | null;
  onSaveCandidate: (name: string) => void;
  onDismissCandidate: () => void;
  onRunRoutine: (routine: SavedRoutine) => void;
  onDeleteRoutine: (id: string) => void;
}

export function TasksClocksTab({
  tasks,
  clocks,
  routines,
  candidate,
  onSaveCandidate,
  onDismissCandidate,
  onRunRoutine,
  onDeleteRoutine,
}: TasksClocksTabProps) {
  return (
    <div className="space-y-6">
      {/* Private-mode Routine Candidate prompt */}
      {candidate && (
        <div className="flex flex-col gap-4 rounded-xl border border-slate-200 bg-white p-5 dark:border-slate-800 dark:bg-[#13182E] sm:flex-row sm:items-center sm:justify-between">
          <div>
            <p className="text-xs font-medium text-[#1FA971]">
              Learned in Private Mode · {candidate.appName}
            </p>
            <h3 className="mt-1 text-base font-semibold text-slate-900 dark:text-slate-100">
              Save "{candidate.suggestedName}" as a reusable routine?
            </h3>
            <p className="mt-1 font-mono text-xs text-slate-500 dark:text-slate-400">
              {candidate.steps.join('  ->  ')}
            </p>
          </div>
          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={onDismissCandidate}
              className="min-h-[40px] rounded-lg border border-slate-200 px-3 py-2 text-xs font-medium text-slate-700 hover:bg-slate-50 dark:border-slate-700 dark:text-slate-200 dark:hover:bg-slate-800 whitespace-nowrap"
            >
              Dismiss
            </button>
            <button
              type="button"
              onClick={() => onSaveCandidate(candidate.suggestedName)}
              className="min-h-[40px] rounded-lg bg-[#FF6233] px-4 py-2 text-xs font-semibold text-white hover:bg-[#E34A1C] whitespace-nowrap"
            >
              Save Routine
            </button>
          </div>
        </div>
      )}

      {/* Saved Routines & Active Tasks */}
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
        <section className="rounded-xl border border-slate-200 bg-white p-6 dark:border-slate-800 dark:bg-[#13182E] lg:col-span-5">
          <div className="flex items-baseline justify-between gap-4 border-b border-slate-200 pb-3 dark:border-slate-800">
            <h2 className="text-base font-semibold text-slate-900 dark:text-slate-100">Saved Routines</h2>
            <span className="font-mono text-xs text-slate-500">{routines.length} saved</span>
          </div>
          {routines.length === 0 ? (
            <p className="py-8 text-sm text-slate-500 dark:text-slate-400">
              Turn on <strong>Private Mode</strong> in the Simulator and run a workflow to learn a one-word{' '}
              <code className="font-mono text-xs">run &lt;name&gt;</code> shortcut.
            </p>
          ) : (
            <div className="divide-y divide-slate-200 dark:divide-slate-800">
              {routines.map((r) => (
                <div key={r.id} className="flex items-center justify-between gap-3 py-3.5">
                  <div className="min-w-0">
                    <p className="truncate text-sm font-medium text-slate-900 dark:text-slate-100">
                      run {r.name}
                    </p>
                    <p className="truncate text-xs text-slate-500 dark:text-slate-400">
                      {r.appName} · {r.steps.length} steps · {r.runCount} runs
                    </p>
                  </div>
                  <div className="flex items-center gap-1.5 shrink-0">
                    <button
                      type="button"
                      onClick={() => onRunRoutine(r)}
                      className="inline-flex min-h-[36px] items-center gap-1 rounded-lg bg-slate-900 px-3 py-1.5 text-xs font-medium text-white hover:bg-slate-800 dark:bg-[#FF6233] dark:hover:bg-[#E34A1C]"
                    >
                      <Play className="h-3 w-3" />
                      Run
                    </button>
                    <button
                      type="button"
                      onClick={() => onDeleteRoutine(r.id)}
                      className="flex min-h-[36px] min-w-[36px] items-center justify-center rounded-lg text-slate-400 hover:bg-slate-100 hover:text-[#E3365A] dark:hover:bg-slate-800"
                      aria-label={`Delete routine ${r.name}`}
                    >
                      <Trash2 className="h-4 w-4" />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </section>

        <section className="rounded-xl border border-slate-200 bg-white p-6 dark:border-slate-800 dark:bg-[#13182E] lg:col-span-7">
          <div className="flex items-baseline justify-between gap-4 border-b border-slate-200 pb-3 dark:border-slate-800">
            <h2 className="text-base font-semibold text-slate-900 dark:text-slate-100">Task History</h2>
            <span className="font-mono text-xs text-slate-500">{tasks.length} runs</span>
          </div>
          {tasks.length === 0 ? (
            <p className="py-8 text-sm text-slate-500 dark:text-slate-400">
              No runs logged yet. Send any voice or text request in the Simulator.
            </p>
          ) : (
            <div className="divide-y divide-slate-200 dark:divide-slate-800">
              {tasks.slice(0, 8).map((t) => (
                <div key={t.id} className="py-3.5">
                  <div className="flex items-baseline justify-between gap-3">
                    <p className="truncate text-sm font-medium text-slate-900 dark:text-slate-100">{t.prompt}</p>
                    <span className="font-mono text-xs text-slate-500 shrink-0">
                      {t.appName} · {t.mode.replace('_', '-')} · {t.status}
                    </span>
                  </div>
                  {t.executed.length > 0 && (
                    <p className="mt-1 truncate font-mono text-xs text-slate-500 dark:text-slate-400">
                      {t.executed.join(' ; ')}
                    </p>
                  )}
                </div>
              ))}
            </div>
          )}
        </section>
      </div>

      {/* Six-Clocks Telemetry Table */}
      <section className="rounded-xl border border-slate-200 bg-white p-6 dark:border-slate-800 dark:bg-[#13182E]">
        <div className="flex items-baseline justify-between gap-4 border-b border-slate-200 pb-3 dark:border-slate-800">
          <div>
            <h2 className="text-base font-semibold text-slate-900 dark:text-slate-100">Six-Clocks Pipeline Latency</h2>
            <p className="text-xs text-slate-500 dark:text-slate-400">
              Measured across observe, network, inference, line parse, dispatch, app settle, and feedback (ms).
            </p>
          </div>
          <span className="font-mono text-xs text-slate-500">{clocks.length} samples</span>
        </div>
        {clocks.length === 0 ? (
          <p className="py-8 text-sm text-slate-500 dark:text-slate-400">
            Execute a command to record live Six-Clocks timing breakdowns.
          </p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-slate-200 text-slate-500 dark:border-slate-800 dark:text-slate-400">
                  <th className="py-2.5 pr-4 font-medium">Command</th>
                  <th className="py-2.5 pr-4 font-medium">Path</th>
                  <th className="py-2.5 px-2 text-right font-mono font-medium">obs</th>
                  <th className="py-2.5 px-2 text-right font-mono font-medium">net</th>
                  <th className="py-2.5 px-2 text-right font-mono font-medium">inf</th>
                  <th className="py-2.5 px-2 text-right font-mono font-medium">line</th>
                  <th className="py-2.5 px-2 text-right font-mono font-medium">disp</th>
                  <th className="py-2.5 px-2 text-right font-mono font-medium">app</th>
                  <th className="py-2.5 px-2 text-right font-mono font-medium">fb</th>
                  <th className="py-2.5 pl-2 text-right font-mono font-semibold text-slate-900 dark:text-slate-100">
                    total
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-200 dark:divide-slate-800">
                {clocks.slice(0, 12).map((c) => (
                  <tr key={c.id} className="hover:bg-slate-50 dark:hover:bg-slate-800/40">
                    <td className="max-w-[220px] truncate py-2.5 pr-4 font-mono text-slate-800 dark:text-slate-200">
                      {c.command}
                    </td>
                    <td className="py-2.5 pr-4 text-slate-500 dark:text-slate-400">{c.path}</td>
                    <td className="py-2.5 px-2 text-right font-mono">{c.obsMs}</td>
                    <td className="py-2.5 px-2 text-right font-mono">{c.netMs}</td>
                    <td className="py-2.5 px-2 text-right font-mono">{c.infMs}</td>
                    <td className="py-2.5 px-2 text-right font-mono">{c.lineMs}</td>
                    <td className="py-2.5 px-2 text-right font-mono">{c.dispMs}</td>
                    <td className="py-2.5 px-2 text-right font-mono">{c.appMs}</td>
                    <td className="py-2.5 px-2 text-right font-mono">{c.fbMs}</td>
                    <td className="py-2.5 pl-2 text-right font-mono font-semibold text-[#E34A1C] dark:text-[#FF8F61]">
                      {c.totalMs} ms
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
