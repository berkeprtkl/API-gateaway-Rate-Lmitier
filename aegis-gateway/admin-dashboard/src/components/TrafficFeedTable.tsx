import { usePreferences } from '../context/PreferencesContext';
import type { TrafficEvent } from '../types/aegis';

interface Props {
  events: TrafficEvent[];
}

export function TrafficFeedTable({ events }: Props) {
  const { locale, t } = usePreferences();

  return (
    <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900/60">
      <div className="mb-3 flex items-center justify-between">
        <div>
          <h2 className="text-sm font-semibold text-slate-900 dark:text-slate-100">
            {t.feedTitlePrefix} {events.length} {t.feedTitleSuffix}
          </h2>
          <p className="text-xs text-slate-500 dark:text-slate-400">
            {t.feedSubtitle}
          </p>
        </div>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full text-left text-xs">
          <thead className="border-b border-slate-200 text-slate-500 dark:border-slate-800 dark:text-slate-400">
            <tr>
              <th className="py-2 pr-3 font-medium">{t.colTime}</th>
              <th className="py-2 pr-3 font-medium">{t.colGateway}</th>
              <th className="py-2 pr-3 font-medium">{t.colRequest}</th>
              <th className="py-2 pr-3 font-medium">{t.colSubject}</th>
              <th className="py-2 pr-3 font-medium">{t.colRuleAlgo}</th>
              <th className="py-2 pr-3 font-medium">{t.colRemaining}</th>
              <th className="py-2 pr-3 font-medium">{t.colStatus}</th>
              <th className="py-2 font-medium">{t.colLatency}</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-200/80 dark:divide-slate-800/70">
            {events.length === 0 ? (
              <tr>
                <td colSpan={8} className="py-8 text-center text-slate-500">
                  {t.feedEmpty}
                </td>
              </tr>
            ) : (
              events.map((ev) => {
                const timeStr = new Date(ev.timestamp).toLocaleTimeString(
                  locale === 'tr' ? 'tr-TR' : 'en-GB',
                  { hour12: false }
                );
                return (
                  <tr
                    key={`${ev.id}-${ev.timestamp}`}
                    className="hover:bg-slate-100/80 dark:hover:bg-slate-800/40"
                  >
                    <td className="py-2 pr-3 font-mono text-slate-500 dark:text-slate-400">
                      {timeStr}
                    </td>
                    <td className="py-2 pr-3">
                      <span className="rounded bg-sky-500/15 px-2 py-0.5 font-mono text-[11px] font-medium text-sky-700 dark:text-sky-300">
                        {ev.instanceId}
                      </span>
                    </td>
                    <td className="py-2 pr-3 font-mono">
                      <span className="mr-1.5 font-semibold text-slate-700 dark:text-slate-300">
                        {ev.method}
                      </span>
                      <span className="text-slate-900 dark:text-slate-200">
                        {ev.path}
                      </span>
                    </td>
                    <td
                      className="max-w-[180px] truncate py-2 pr-3 font-mono text-slate-500 dark:text-slate-400"
                      title={ev.subjectKey}
                    >
                      {ev.subjectKey}
                    </td>
                    <td className="py-2 pr-3">
                      <span className="text-slate-800 dark:text-slate-200">
                        {ev.ruleId}
                      </span>
                      <span className="ml-1.5 text-[10px] text-slate-500">
                        ({ev.algorithm})
                      </span>
                    </td>
                    <td className="py-2 pr-3 font-mono text-slate-800 dark:text-slate-200">
                      {ev.remaining} / {ev.limit}
                    </td>
                    <td className="py-2 pr-3">
                      {ev.allowed ? (
                        <span className="inline-flex items-center gap-1 rounded-full bg-emerald-500/15 px-2 py-0.5 font-medium text-emerald-700 dark:text-emerald-300">
                          {ev.statusCode} OK
                          {ev.fallbackTriggered && (
                            <span className="ml-1 rounded bg-amber-500/20 px-1 text-[10px] text-amber-700 dark:text-amber-300">
                              FAIL_OPEN
                            </span>
                          )}
                        </span>
                      ) : (
                        <span className="inline-flex items-center gap-1 rounded-full bg-rose-500/15 px-2 py-0.5 font-medium text-rose-700 dark:text-rose-300">
                          {ev.statusCode} {ev.fallbackTriggered ? 'FAIL_CLOSED' : 'LIMITED'}
                        </span>
                      )}
                    </td>
                    <td className="py-2 font-mono text-slate-500 dark:text-slate-400">
                      {ev.latencyMs} ms
                    </td>
                  </tr>
                );
              })
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
}
