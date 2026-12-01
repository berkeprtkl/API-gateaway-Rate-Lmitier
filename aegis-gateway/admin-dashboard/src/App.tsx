import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  Edit3,
  Globe,
  Moon,
  Plus,
  Send,
  ShieldAlert,
  ShieldCheck,
  Sun,
  Trash2,
  Zap,
} from 'lucide-react';
import {
  fetchClusterStatus,
  fetchRules,
  fetchTelemetrySnapshot,
  fireTestBurst,
  removeRule,
  saveRule,
  type BurstResult,
} from './api/aegisClient';
import { LiveTrafficChart } from './components/LiveTrafficChart';
import { RuleEditorModal } from './components/RuleEditorModal';
import { TrafficFeedTable } from './components/TrafficFeedTable';
import { usePreferences } from './context/PreferencesContext';
import type {
  ChartPoint,
  ClusterStatus,
  RateLimitRule,
  TrafficEvent,
} from './types/aegis';

export default function App() {
  const { theme, toggleTheme, locale, setLocale, t } = usePreferences();

  const [status, setStatus] = useState<ClusterStatus | null>(null);
  const [rules, setRules] = useState<RateLimitRule[]>([]);
  const [events, setEvents] = useState<TrafficEvent[]>([]);
  const [totals, setTotals] = useState({
    allowed: 0,
    blocked: 0,
    fallback: 0,
  });
  const [sseConnected, setSseConnected] = useState(false);
  const [modalOpen, setModalOpen] = useState(false);
  const [editingRule, setEditingRule] = useState<RateLimitRule | null>(null);

  const [simTarget, setSimTarget] = useState('/api/products');
  const [simMethod, setSimMethod] = useState<'GET' | 'POST'>('GET');
  const [simUser, setSimUser] = useState('user-101');
  const [simBusy, setSimBusy] = useState(false);
  const [lastBurst, setLastBurst] = useState<BurstResult | null>(null);

  const loadInitialData = useCallback(async () => {
    try {
      const [st, rl, snap] = await Promise.all([
        fetchClusterStatus(),
        fetchRules(),
        fetchTelemetrySnapshot(),
      ]);
      setStatus(st);
      setRules(rl);
      setEvents(snap.recentEvents);
      setTotals({
        allowed: snap.allowedRequests,
        blocked: snap.blockedRequests,
        fallback: snap.fallbackRequests,
      });
    } catch {
      // Gateway may not be running yet
    }
  }, []);

  useEffect(() => {
    loadInitialData();
    const timer = setInterval(() => {
      fetchClusterStatus()
        .then(setStatus)
        .catch(() => setStatus(null));
    }, 4000);
    return () => clearInterval(timer);
  }, [loadInitialData]);

  useEffect(() => {
    const es = new EventSource('/admin/telemetry/stream');

    es.onopen = () => setSseConnected(true);
    es.onerror = () => setSseConnected(false);

    es.addEventListener('traffic', (msg) => {
      try {
        const incoming: TrafficEvent = JSON.parse((msg as MessageEvent).data);
        setEvents((prev) => [incoming, ...prev].slice(0, 60));
        setTotals((prev) => ({
          allowed: prev.allowed + (incoming.allowed ? 1 : 0),
          blocked: prev.blocked + (incoming.allowed ? 0 : 1),
          fallback: prev.fallback + (incoming.fallbackTriggered ? 1 : 0),
        }));
      } catch {
        // ignore malformed frame
      }
    });

    return () => es.close();
  }, []);

  const chartData = useMemo<ChartPoint[]>(() => {
    const buckets = new Map<string, { allowed: number; blocked: number }>();
    const chronological = [...events].reverse();
    for (const ev of chronological) {
      const label = new Date(ev.timestamp).toLocaleTimeString(
        locale === 'tr' ? 'tr-TR' : 'en-GB',
        { hour12: false }
      );
      const cur = buckets.get(label) ?? { allowed: 0, blocked: 0 };
      if (ev.allowed) cur.allowed += 1;
      else cur.blocked += 1;
      buckets.set(label, cur);
    }
    return Array.from(buckets.entries())
      .slice(-15)
      .map(([timeLabel, counts]) => ({
        timeLabel,
        allowed: counts.allowed,
        blocked: counts.blocked,
      }));
  }, [events, locale]);

  async function handleSaveRule(draft: Omit<RateLimitRule, 'id'> & { id?: string }) {
    await saveRule(draft);
    const updated = await fetchRules();
    setRules(updated);
  }

  async function handleToggleRule(rule: RateLimitRule) {
    await saveRule({ ...rule, enabled: !rule.enabled });
    const updated = await fetchRules();
    setRules(updated);
  }

  async function handleDeleteRule(id: string) {
    await removeRule(id);
    const updated = await fetchRules();
    setRules(updated);
  }

  async function runSimulator(count: number) {
    setSimBusy(true);
    try {
      const result = await fireTestBurst(simTarget, simMethod, count, simUser);
      setLastBurst(result);
      const st = await fetchClusterStatus().catch(() => null);
      if (st) setStatus(st);
    } finally {
      setSimBusy(false);
    }
  }

  const cbState = status?.redisCircuitBreaker ?? 'UNKNOWN';
  const cardClass =
    'rounded-xl border border-slate-200 bg-white p-4 shadow-xs dark:border-slate-800 dark:bg-slate-900/60';

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900 transition-colors duration-200 dark:bg-slate-950 dark:text-slate-100">
      {/* Top Bar */}
      <header className="sticky top-0 z-30 border-b border-slate-200 bg-white/85 backdrop-blur dark:border-slate-800 dark:bg-slate-900/85">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-4 px-6 py-3.5">
          <div className="flex items-center gap-3">
            <ShieldCheck className="h-7 w-7 text-emerald-500 dark:text-emerald-400" />
            <div>
              <h1 className="text-base font-semibold tracking-tight">
                {t.appTitle}
              </h1>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                {t.appSubtitle}
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2.5 text-xs">
            <span
              className={`inline-flex items-center gap-1.5 rounded-full border px-3 py-1 font-medium ${
                sseConnected
                  ? 'border-emerald-500/30 bg-emerald-500/10 text-emerald-700 dark:text-emerald-300'
                  : 'border-rose-500/30 bg-rose-500/10 text-rose-700 dark:text-rose-300'
              }`}
            >
              <span
                className={`h-2 w-2 rounded-full ${
                  sseConnected ? 'animate-pulse bg-emerald-500' : 'bg-rose-500'
                }`}
              />
              {sseConnected ? t.sseActive : t.sseWaiting}
            </span>

            <span
              className={`inline-flex items-center gap-1.5 rounded-full border px-3 py-1 font-mono ${
                cbState === 'CLOSED'
                  ? 'border-sky-500/30 bg-sky-500/10 text-sky-700 dark:text-sky-300'
                  : 'border-amber-500/40 bg-amber-500/15 text-amber-700 dark:text-amber-300'
              }`}
            >
              Redis CB: {cbState}
            </span>

            {/* Language Switcher (TR | EN) */}
            <div className="inline-flex items-center rounded-lg border border-slate-200 bg-slate-100 p-0.5 dark:border-slate-700 dark:bg-slate-800">
              <Globe className="mx-1.5 h-3.5 w-3.5 text-slate-500 dark:text-slate-400" />
              <button
                type="button"
                onClick={() => setLocale('tr')}
                className={`rounded-md px-2 py-1 font-semibold transition ${
                  locale === 'tr'
                    ? 'bg-white text-slate-900 shadow-xs dark:bg-slate-950 dark:text-emerald-300'
                    : 'text-slate-500 hover:text-slate-800 dark:text-slate-400 dark:hover:text-slate-200'
                }`}
              >
                TR
              </button>
              <button
                type="button"
                onClick={() => setLocale('en')}
                className={`rounded-md px-2 py-1 font-semibold transition ${
                  locale === 'en'
                    ? 'bg-white text-slate-900 shadow-xs dark:bg-slate-950 dark:text-emerald-300'
                    : 'text-slate-500 hover:text-slate-800 dark:text-slate-400 dark:hover:text-slate-200'
                }`}
              >
                EN
              </button>
            </div>

            {/* Theme Switcher (Light | Dark) */}
            <button
              type="button"
              onClick={toggleTheme}
              title={theme === 'dark' ? t.themeLight : t.themeDark}
              className="inline-flex items-center gap-1.5 rounded-lg border border-slate-200 bg-slate-100 px-2.5 py-1.5 font-medium text-slate-700 hover:bg-slate-200 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
            >
              {theme === 'dark' ? (
                <>
                  <Sun className="h-3.5 w-3.5 text-amber-400" />
                  <span>{t.themeLight}</span>
                </>
              ) : (
                <>
                  <Moon className="h-3.5 w-3.5 text-indigo-600" />
                  <span>{t.themeDark}</span>
                </>
              )}
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-7xl space-y-6 px-6 py-6">
        {/* KPI Row */}
        <section className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <div className={cardClass}>
            <div className="flex items-center justify-between text-xs text-slate-500 dark:text-slate-400">
              <span>{t.kpiTotal}</span>
              <Activity className="h-4 w-4 text-sky-500 dark:text-sky-400" />
            </div>
            <p className="mt-2 font-mono text-2xl font-bold">
              {totals.allowed + totals.blocked}
            </p>
            <p className="mt-1 text-[11px] text-slate-500">
              {t.kpiActiveRules}: {rules.filter((r) => r.enabled).length}
            </p>
          </div>

          <div className={cardClass}>
            <div className="flex items-center justify-between text-xs text-slate-500 dark:text-slate-400">
              <span>{t.kpiAllowed}</span>
              <CheckCircle2 className="h-4 w-4 text-emerald-500 dark:text-emerald-400" />
            </div>
            <p className="mt-2 font-mono text-2xl font-bold text-emerald-600 dark:text-emerald-400">
              {totals.allowed}
            </p>
            <p className="mt-1 text-[11px] text-slate-500">{t.kpiAllowedSub}</p>
          </div>

          <div className={cardClass}>
            <div className="flex items-center justify-between text-xs text-slate-500 dark:text-slate-400">
              <span>{t.kpiBlocked}</span>
              <ShieldAlert className="h-4 w-4 text-rose-500 dark:text-rose-400" />
            </div>
            <p className="mt-2 font-mono text-2xl font-bold text-rose-600 dark:text-rose-400">
              {totals.blocked}
            </p>
            <p className="mt-1 text-[11px] text-slate-500">{t.kpiBlockedSub}</p>
          </div>

          <div className={cardClass}>
            <div className="flex items-center justify-between text-xs text-slate-500 dark:text-slate-400">
              <span>{t.kpiFallback}</span>
              <AlertTriangle className="h-4 w-4 text-amber-500 dark:text-amber-400" />
            </div>
            <p className="mt-2 font-mono text-2xl font-bold text-amber-600 dark:text-amber-400">
              {totals.fallback}
            </p>
            <p className="mt-1 text-[11px] text-slate-500">{t.kpiFallbackSub}</p>
          </div>
        </section>

        {/* Interactive Traffic Simulator */}
        <section className={cardClass}>
          <div className="flex flex-wrap items-end justify-between gap-4">
            <div className="flex flex-wrap items-end gap-3 text-xs">
              <div>
                <label className="mb-1 block text-slate-500 dark:text-slate-400">
                  {t.simEndpoint}
                </label>
                <select
                  value={`${simMethod}:${simTarget}`}
                  onChange={(e) => {
                    const [m, p] = e.target.value.split(':');
                    setSimMethod(m as 'GET' | 'POST');
                    setSimTarget(p);
                  }}
                  className="rounded-lg border border-slate-300 bg-slate-50 px-3 py-2 font-mono text-slate-900 dark:border-slate-700 dark:bg-slate-950 dark:text-slate-100"
                >
                  <option value="GET:/api/products">{t.simOptProducts}</option>
                  <option value="POST:/api/payments">{t.simOptPayments}</option>
                  <option value="POST:/api/auth/login">{t.simOptAuth}</option>
                </select>
              </div>

              <div>
                <label className="mb-1 block text-slate-500 dark:text-slate-400">
                  {t.simUserHeader}
                </label>
                <input
                  value={simUser}
                  onChange={(e) => setSimUser(e.target.value)}
                  placeholder="user-101"
                  className="w-36 rounded-lg border border-slate-300 bg-slate-50 px-3 py-2 font-mono text-slate-900 dark:border-slate-700 dark:bg-slate-950 dark:text-slate-100"
                />
              </div>

              <button
                disabled={simBusy}
                onClick={() => runSimulator(1)}
                className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-slate-100 px-3.5 py-2 font-medium text-slate-800 hover:bg-slate-200 disabled:opacity-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-100 dark:hover:bg-slate-700"
              >
                <Send className="h-3.5 w-3.5 text-sky-600 dark:text-sky-400" />
                {t.simSendOne}
              </button>

              <button
                disabled={simBusy}
                onClick={() => runSimulator(15)}
                className="inline-flex items-center gap-1.5 rounded-lg bg-emerald-500 px-3.5 py-2 font-semibold text-slate-950 hover:bg-emerald-400 disabled:opacity-50"
              >
                <Zap className="h-3.5 w-3.5" />
                {t.simSendBurst}
              </button>
            </div>

            {lastBurst && (
              <div className="rounded-lg border border-slate-200 bg-slate-50 px-3.5 py-2 text-xs dark:border-slate-800 dark:bg-slate-950/80">
                <span className="text-slate-500 dark:text-slate-400">
                  {t.simLastTest} ({lastBurst.total} {t.simReqUnit}):{' '}
                </span>
                <span className="font-mono font-semibold text-emerald-600 dark:text-emerald-400">
                  {lastBurst.okCount} OK
                </span>
                {' · '}
                <span className="font-mono font-semibold text-rose-600 dark:text-rose-400">
                  {lastBurst.rateLimitedCount} 429
                </span>
                {lastBurst.unavailableCount > 0 && (
                  <>
                    {' · '}
                    <span className="font-mono font-semibold text-amber-600 dark:text-amber-400">
                      {lastBurst.unavailableCount} 503
                    </span>
                  </>
                )}
                {lastBurst.instancesSeen.length > 0 && (
                  <span className="ml-2 text-slate-500 dark:text-slate-400">
                    [{lastBurst.instancesSeen.join(', ')}]
                  </span>
                )}
              </div>
            )}
          </div>
        </section>

        {/* Chart + Rules Grid */}
        <div className="grid gap-6 lg:grid-cols-12">
          <div className="lg:col-span-5">
            <LiveTrafficChart points={chartData} />
          </div>

          <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs lg:col-span-7 dark:border-slate-800 dark:bg-slate-900/60">
            <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
              <div>
                <h2 className="text-sm font-semibold text-slate-900 dark:text-slate-100">
                  {t.rulesTitle}
                </h2>
                <p className="text-xs text-slate-500 dark:text-slate-400">
                  {t.rulesSubtitle}
                </p>
              </div>
              <button
                onClick={() => {
                  setEditingRule(null);
                  setModalOpen(true);
                }}
                className="inline-flex items-center gap-1.5 rounded-lg bg-sky-500 px-3 py-1.5 text-xs font-semibold text-slate-950 hover:bg-sky-400"
              >
                <Plus className="h-3.5 w-3.5" />
                {t.newRuleBtn}
              </button>
            </div>

            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-slate-200 text-slate-500 dark:border-slate-800 dark:text-slate-400">
                  <tr>
                    <th className="py-2 pr-2 font-medium">{t.colActive}</th>
                    <th className="py-2 pr-2 font-medium">{t.colRulePath}</th>
                    <th className="py-2 pr-2 font-medium">{t.colAlgoScope}</th>
                    <th className="py-2 pr-2 font-medium">{t.colQuota}</th>
                    <th className="py-2 pr-2 font-medium">{t.colFailureMode}</th>
                    <th className="py-2 text-right font-medium">{t.colActions}</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-200/80 dark:divide-slate-800/70">
                  {rules.map((rule) => (
                    <tr
                      key={rule.id}
                      className="hover:bg-slate-100/80 dark:hover:bg-slate-800/40"
                    >
                      <td className="py-2.5 pr-2">
                        <input
                          type="checkbox"
                          checked={rule.enabled}
                          onChange={() => handleToggleRule(rule)}
                          className="h-4 w-4 cursor-pointer accent-emerald-500"
                        />
                      </td>
                      <td className="py-2.5 pr-2">
                        <div className="font-medium text-slate-900 dark:text-slate-200">
                          {rule.name}
                        </div>
                        <div className="font-mono text-[11px] text-slate-500 dark:text-slate-400">
                          {rule.httpMethod} {rule.pathPattern}
                        </div>
                      </td>
                      <td className="py-2.5 pr-2">
                        <div className="font-mono text-[11px] font-medium text-sky-700 dark:text-sky-300">
                          {rule.algorithm}
                        </div>
                        <div className="text-[11px] text-slate-500 dark:text-slate-400">
                          {rule.scope}
                        </div>
                      </td>
                      <td className="py-2.5 pr-2 font-mono text-slate-800 dark:text-slate-200">
                        {rule.limit} / {rule.windowSeconds}s
                      </td>
                      <td className="py-2.5 pr-2">
                        <span
                          className={`rounded px-2 py-0.5 font-mono text-[10px] font-medium ${
                            rule.failureMode === 'FAIL_CLOSED'
                              ? 'bg-amber-500/15 text-amber-700 dark:text-amber-300'
                              : 'bg-emerald-500/15 text-emerald-700 dark:text-emerald-300'
                          }`}
                        >
                          {rule.failureMode}
                        </span>
                      </td>
                      <td className="py-2.5 text-right">
                        <div className="inline-flex items-center gap-1">
                          <button
                            onClick={() => {
                              setEditingRule(rule);
                              setModalOpen(true);
                            }}
                            title={t.editTooltip}
                            className="rounded p-1.5 text-slate-500 hover:bg-slate-200 hover:text-slate-900 dark:text-slate-400 dark:hover:bg-slate-800 dark:hover:text-slate-100"
                          >
                            <Edit3 className="h-3.5 w-3.5" />
                          </button>
                          <button
                            onClick={() => handleDeleteRule(rule.id)}
                            title={t.deleteTooltip}
                            className="rounded p-1.5 text-slate-500 hover:bg-rose-500/20 hover:text-rose-600 dark:text-slate-400 dark:hover:text-rose-300"
                          >
                            <Trash2 className="h-3.5 w-3.5" />
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        </div>

        {/* Live SSE Request Feed */}
        <TrafficFeedTable events={events} />
      </main>

      {modalOpen && (
        <RuleEditorModal
          initialRule={editingRule}
          onClose={() => setModalOpen(false)}
          onSubmit={handleSaveRule}
        />
      )}
    </div>
  );
}
