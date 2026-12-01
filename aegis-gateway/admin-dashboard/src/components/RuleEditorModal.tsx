import { useState } from 'react';
import { usePreferences } from '../context/PreferencesContext';
import type {
  FailureMode,
  RateLimitAlgorithm,
  RateLimitRule,
  RateLimitScope,
} from '../types/aegis';

interface Props {
  initialRule: RateLimitRule | null;
  onClose: () => void;
  onSubmit: (draft: Omit<RateLimitRule, 'id'> & { id?: string }) => Promise<void>;
}

export function RuleEditorModal({ initialRule, onClose, onSubmit }: Props) {
  const { t } = usePreferences();

  const [name, setName] = useState(initialRule?.name ?? '');
  const [pathPattern, setPathPattern] = useState(initialRule?.pathPattern ?? '/api/**');
  const [httpMethod, setHttpMethod] = useState(initialRule?.httpMethod ?? '*');
  const [scope, setScope] = useState<RateLimitScope>(initialRule?.scope ?? 'IP_AND_ENDPOINT');
  const [algorithm, setAlgorithm] = useState<RateLimitAlgorithm>(
    initialRule?.algorithm ?? 'TOKEN_BUCKET'
  );
  const [limit, setLimit] = useState(initialRule?.limit ?? 15);
  const [windowSeconds, setWindowSeconds] = useState(initialRule?.windowSeconds ?? 60);
  const [failureMode, setFailureMode] = useState<FailureMode>(
    initialRule?.failureMode ?? 'FAIL_OPEN'
  );
  const [priority, setPriority] = useState(initialRule?.priority ?? 50);
  const [enabled, setEnabled] = useState(initialRule?.enabled ?? true);
  const [saving, setSaving] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  async function handleSave(e: React.FormEvent) {
    e.preventDefault();
    setSaving(true);
    setErrorMsg(null);
    try {
      await onSubmit({
        id: initialRule?.id,
        name: name.trim() || 'Custom Rule',
        pathPattern: pathPattern.trim(),
        httpMethod,
        scope,
        algorithm,
        limit: Number(limit),
        windowSeconds: Number(windowSeconds),
        failureMode,
        enabled,
        priority: Number(priority),
      });
      onClose();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : t.modalSaveError);
    } finally {
      setSaving(false);
    }
  }

  const inputClasses =
    'w-full rounded-lg border border-slate-300 bg-slate-50 px-3 py-2 text-slate-900 dark:border-slate-700 dark:bg-slate-950 dark:text-slate-100';

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4 backdrop-blur-xs">
      <div className="w-full max-w-lg rounded-xl border border-slate-200 bg-white p-6 shadow-2xl dark:border-slate-700 dark:bg-slate-900">
        <h3 className="text-base font-semibold text-slate-900 dark:text-slate-100">
          {initialRule ? `${t.modalEditTitle} ${initialRule.id}` : t.modalCreateTitle}
        </h3>
        <p className="mt-1 text-xs text-slate-500 dark:text-slate-400">
          {t.modalDesc}
        </p>

        {errorMsg && (
          <div className="mt-3 rounded-lg border border-rose-500/40 bg-rose-500/10 px-3 py-2 text-xs text-rose-600 dark:text-rose-300">
            {errorMsg}
          </div>
        )}

        <form onSubmit={handleSave} className="mt-4 space-y-3 text-xs">
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-slate-700 dark:text-slate-300">
                {t.fieldRuleName}
              </label>
              <input
                required
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder={t.fieldRuleNamePlaceholder}
                className={inputClasses}
              />
            </div>
            <div>
              <label className="mb-1 block text-slate-700 dark:text-slate-300">
                {t.fieldPathPattern}
              </label>
              <input
                required
                value={pathPattern}
                onChange={(e) => setPathPattern(e.target.value)}
                placeholder="/api/products/**"
                className={`${inputClasses} font-mono`}
              />
            </div>
          </div>

          <div className="grid grid-cols-3 gap-3">
            <div>
              <label className="mb-1 block text-slate-700 dark:text-slate-300">
                {t.fieldHttpMethod}
              </label>
              <select
                value={httpMethod}
                onChange={(e) => setHttpMethod(e.target.value)}
                className={inputClasses}
              >
                <option value="*">{t.methodAll}</option>
                <option value="GET">GET</option>
                <option value="POST">POST</option>
                <option value="PUT">PUT</option>
                <option value="DELETE">DELETE</option>
              </select>
            </div>
            <div>
              <label className="mb-1 block text-slate-700 dark:text-slate-300">
                {t.fieldScope}
              </label>
              <select
                value={scope}
                onChange={(e) => setScope(e.target.value as RateLimitScope)}
                className={inputClasses}
              >
                <option value="IP">IP</option>
                <option value="USER">USER (X-User-Id)</option>
                <option value="ENDPOINT">ENDPOINT</option>
                <option value="IP_AND_ENDPOINT">IP + ENDPOINT</option>
                <option value="USER_AND_ENDPOINT">USER + ENDPOINT</option>
              </select>
            </div>
            <div>
              <label className="mb-1 block text-slate-700 dark:text-slate-300">
                {t.fieldAlgorithm}
              </label>
              <select
                value={algorithm}
                onChange={(e) => setAlgorithm(e.target.value as RateLimitAlgorithm)}
                className={inputClasses}
              >
                <option value="TOKEN_BUCKET">TOKEN_BUCKET</option>
                <option value="SLIDING_WINDOW">SLIDING_WINDOW</option>
              </select>
            </div>
          </div>

          <div className="grid grid-cols-3 gap-3">
            <div>
              <label className="mb-1 block text-slate-700 dark:text-slate-300">
                {t.fieldLimit}
              </label>
              <input
                type="number"
                min={1}
                required
                value={limit}
                onChange={(e) => setLimit(Number(e.target.value))}
                className={`${inputClasses} font-mono`}
              />
            </div>
            <div>
              <label className="mb-1 block text-slate-700 dark:text-slate-300">
                {t.fieldWindow}
              </label>
              <input
                type="number"
                min={1}
                required
                value={windowSeconds}
                onChange={(e) => setWindowSeconds(Number(e.target.value))}
                className={`${inputClasses} font-mono`}
              />
            </div>
            <div>
              <label className="mb-1 block text-slate-700 dark:text-slate-300">
                {t.fieldPriority}
              </label>
              <input
                type="number"
                min={1}
                required
                value={priority}
                onChange={(e) => setPriority(Number(e.target.value))}
                className={`${inputClasses} font-mono`}
              />
            </div>
          </div>

          <div className="grid grid-cols-2 items-center gap-3 pt-1">
            <div>
              <label className="mb-1 block text-slate-700 dark:text-slate-300">
                {t.fieldFailurePolicy}
              </label>
              <select
                value={failureMode}
                onChange={(e) => setFailureMode(e.target.value as FailureMode)}
                className={inputClasses}
              >
                <option value="FAIL_OPEN">{t.failOpenOption}</option>
                <option value="FAIL_CLOSED">{t.failClosedOption}</option>
              </select>
            </div>
            <label className="mt-4 flex cursor-pointer items-center gap-2 font-medium text-slate-800 dark:text-slate-200">
              <input
                type="checkbox"
                checked={enabled}
                onChange={(e) => setEnabled(e.target.checked)}
                className="h-4 w-4 accent-emerald-500"
              />
              {t.fieldRuleEnabled}
            </label>
          </div>

          <div className="flex justify-end gap-2 pt-4">
            <button
              type="button"
              onClick={onClose}
              className="rounded-lg border border-slate-300 px-4 py-2 text-slate-700 hover:bg-slate-100 dark:border-slate-700 dark:text-slate-300 dark:hover:bg-slate-800"
            >
              {t.btnCancel}
            </button>
            <button
              type="submit"
              disabled={saving}
              className="rounded-lg bg-emerald-500 px-4 py-2 font-semibold text-slate-950 hover:bg-emerald-400 disabled:opacity-50"
            >
              {saving ? t.btnSaving : t.btnSavePublish}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
