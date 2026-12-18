import { useEffect, useMemo, useState } from 'react';
import { Copy, Check, Download, FileCode2 } from 'lucide-react';

interface AndroidFileEntry {
  path: string;
  size: number;
  content: string;
}

export function AndroidProjectTab({ onDownloadZip }: { onDownloadZip: () => void }) {
  const [files, setFiles] = useState<AndroidFileEntry[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [selectedPath, setSelectedPath] = useState<string>('');
  const [query, setQuery] = useState('');
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    let active = true;
    fetch('/api/android/files')
      .then((r) => r.json())
      .then((data) => {
        if (!active) return;
        const list = (data.files ?? []) as AndroidFileEntry[];
        setFiles(list);
        const preferred = list.find((f) => f.path.endsWith('FreefallAccessibilityService.kt')) ?? list[0];
        if (preferred) setSelectedPath(preferred.path);
        setLoading(false);
      })
      .catch((err) => {
        if (!active) return;
        setError(err instanceof Error ? err.message : 'Unable to load Android codebase');
        setLoading(false);
      });
    return () => {
      active = false;
    };
  }, []);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return q ? files.filter((f) => f.path.toLowerCase().includes(q)) : files;
  }, [files, query]);

  const currentFile = files.find((f) => f.path === selectedPath) ?? filtered[0] ?? null;

  const copyCode = async () => {
    if (!currentFile) return;
    await navigator.clipboard.writeText(currentFile.content);
    setCopied(true);
    setTimeout(() => setCopied(false), 1800);
  };

  return (
    <div className="space-y-6">
      {/* Vivo T4X & Generic Android build bar */}
      <div className="flex flex-col gap-4 rounded-xl border border-slate-200 bg-white p-6 dark:border-slate-800 dark:bg-[#13182E] lg:flex-row lg:items-center lg:justify-between">
        <div className="space-y-1.5">
          <p className="text-xs font-medium text-slate-500 dark:text-slate-400">
            Native Android 8.0–15 · Kotlin + Jetpack Compose · {files.length} source files
          </p>
          <h2 className="text-xl font-semibold text-slate-900 dark:text-slate-100">
            Freefall Android Project & Vivo T4X Build Guide
          </h2>
          <p className="max-w-2xl text-sm text-slate-600 dark:text-slate-300">
            Download the complete Gradle project ZIP, open in Android Studio or run{' '}
            <code className="rounded bg-slate-100 px-1.5 py-0.5 font-mono text-xs dark:bg-slate-800">
              ./gradlew testDebugUnitTest assembleDebug
            </code>{' '}
            to generate <code className="font-mono text-xs">app-debug.apk</code> for any Android phone. On Vivo T4X (Funtouch OS 15), enable{' '}
            <strong>Allow restricted settings</strong> and <strong>iManager Autostart</strong>.
          </p>
        </div>
        <button
          type="button"
          onClick={onDownloadZip}
          className="inline-flex min-h-[44px] items-center justify-center gap-2 rounded-lg bg-[#FF6233] px-5 py-2.5 text-sm font-semibold text-white hover:bg-[#E34A1C] whitespace-nowrap shrink-0"
        >
          <Download className="h-4 w-4" />
          Download freefall-android.zip
        </button>
      </div>

      {/* File explorer + viewer */}
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
        <div className="rounded-xl border border-slate-200 bg-white p-4 dark:border-slate-800 dark:bg-[#13182E] lg:col-span-4">
          <div className="mb-3">
            <input
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Filter Android files..."
              className="w-full rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 text-sm text-slate-900 placeholder:text-slate-400 focus:border-[#FF6233] focus:outline-none dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100"
            />
          </div>
          {loading ? (
            <p className="py-8 text-center text-sm text-slate-500">Loading Android source files...</p>
          ) : error ? (
            <p className="py-8 text-center text-sm text-[#E3365A]">{error}</p>
          ) : (
            <div className="max-h-[540px] space-y-1 overflow-y-auto pr-1">
              {filtered.map((f) => {
                const active = currentFile?.path === f.path;
                return (
                  <button
                    key={f.path}
                    type="button"
                    onClick={() => setSelectedPath(f.path)}
                    className={`flex w-full items-center justify-between gap-2 rounded-lg px-3 py-2 text-left text-xs transition-colors ${
                      active
                        ? 'bg-[#FF6233]/12 font-semibold text-[#E34A1C] dark:text-[#FF8F61]'
                        : 'text-slate-700 hover:bg-slate-100 dark:text-slate-300 dark:hover:bg-slate-800/70'
                    }`}
                  >
                    <span className="flex min-w-0 items-center gap-2">
                      <FileCode2 className="h-3.5 w-3.5 shrink-0 opacity-70" />
                      <span className="truncate font-mono">{f.path}</span>
                    </span>
                    <span className="font-mono text-[11px] text-slate-400 shrink-0">
                      {(f.size / 1024).toFixed(1)}k
                    </span>
                  </button>
                );
              })}
            </div>
          )}
        </div>

        <div className="rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-[#13182E] lg:col-span-8">
          {currentFile ? (
            <div className="flex h-full flex-col">
              <div className="flex items-center justify-between gap-4 border-b border-slate-200 px-5 py-3 dark:border-slate-800">
                <span className="truncate font-mono text-xs font-medium text-slate-700 dark:text-slate-200">
                  android/{currentFile.path}
                </span>
                <button
                  type="button"
                  onClick={copyCode}
                  className="inline-flex min-h-[36px] items-center gap-1.5 rounded-lg border border-slate-200 px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50 dark:border-slate-700 dark:text-slate-200 dark:hover:bg-slate-800 whitespace-nowrap shrink-0"
                >
                  {copied ? <Check className="h-3.5 w-3.5 text-[#1FA971]" /> : <Copy className="h-3.5 w-3.5" />}
                  {copied ? 'Copied' : 'Copy file'}
                </button>
              </div>
              <pre className="max-h-[540px] flex-1 overflow-auto p-5 font-mono text-xs leading-relaxed text-slate-800 dark:text-slate-200">
                <code>{currentFile.content}</code>
              </pre>
            </div>
          ) : (
            <div className="flex h-64 items-center justify-center text-sm text-slate-500">
              Select a file from the Android tree to inspect its source code.
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
