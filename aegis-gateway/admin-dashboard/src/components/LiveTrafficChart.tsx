import {
  Area,
  AreaChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { usePreferences } from '../context/PreferencesContext';
import type { ChartPoint } from '../types/aegis';

interface Props {
  points: ChartPoint[];
}

export function LiveTrafficChart({ points }: Props) {
  const { theme, t } = usePreferences();
  const isDark = theme === 'dark';

  return (
    <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs dark:border-slate-800 dark:bg-slate-900/60">
      <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
        <div>
          <h2 className="text-sm font-semibold text-slate-900 dark:text-slate-100">
            {t.chartTitle}
          </h2>
          <p className="text-xs text-slate-500 dark:text-slate-400">
            {t.chartSubtitle}
          </p>
        </div>
        <div className="flex items-center gap-4 text-xs">
          <span className="flex items-center gap-1.5 font-medium text-emerald-600 dark:text-emerald-400">
            <span className="h-2.5 w-2.5 rounded-full bg-emerald-500 dark:bg-emerald-400" />
            {t.chartAllowed}
          </span>
          <span className="flex items-center gap-1.5 font-medium text-rose-600 dark:text-rose-400">
            <span className="h-2.5 w-2.5 rounded-full bg-rose-500 dark:bg-rose-400" />
            {t.chartBlocked}
          </span>
        </div>
      </div>

      <div className="h-60 w-full">
        <ResponsiveContainer width="100%" height="100%">
          <AreaChart data={points}>
            <defs>
              <linearGradient id="aegisAllowed" x1="0" y1="0" x2="0" y2="1">
                <stop offset="5%" stopColor="#10b981" stopOpacity={0.35} />
                <stop offset="95%" stopColor="#10b981" stopOpacity={0} />
              </linearGradient>
              <linearGradient id="aegisBlocked" x1="0" y1="0" x2="0" y2="1">
                <stop offset="5%" stopColor="#f43f5e" stopOpacity={0.4} />
                <stop offset="95%" stopColor="#f43f5e" stopOpacity={0} />
              </linearGradient>
            </defs>
            <CartesianGrid
              strokeDasharray="3 3"
              stroke={isDark ? '#1e293b' : '#e2e8f0'}
            />
            <XAxis
              dataKey="timeLabel"
              stroke={isDark ? '#64748b' : '#475569'}
              fontSize={11}
            />
            <YAxis
              allowDecimals={false}
              stroke={isDark ? '#64748b' : '#475569'}
              fontSize={11}
            />
            <Tooltip
              contentStyle={{
                backgroundColor: isDark ? '#0f172a' : '#ffffff',
                borderColor: isDark ? '#334155' : '#cbd5e1',
                color: isDark ? '#f1f5f9' : '#0f172a',
                borderRadius: '0.5rem',
                fontSize: '12px',
              }}
            />
            <Area
              type="monotone"
              dataKey="allowed"
              name={t.chartAllowedShort}
              stroke="#10b981"
              strokeWidth={2}
              fill="url(#aegisAllowed)"
              isAnimationActive={false}
            />
            <Area
              type="monotone"
              dataKey="blocked"
              name={t.chartBlockedShort}
              stroke="#f43f5e"
              strokeWidth={2}
              fill="url(#aegisBlocked)"
              isAnimationActive={false}
            />
          </AreaChart>
        </ResponsiveContainer>
      </div>
    </div>
  );
}
