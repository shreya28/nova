import { Bar, BarChart, CartesianGrid, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { formatINR } from '../../lib/format'
import type { FinanceSummary } from '../../lib/types'

const axis = { fontSize: 11, fill: 'var(--nova-fg-subtle)' }

function ChartTooltip({ active, payload, label }: { active?: boolean; payload?: { name: string; value: number; color: string }[]; label?: string }) {
  if (!active || !payload?.length) return null
  return (
    <div className="rounded-lg border border-border bg-surface px-3 py-2 text-xs shadow-pop">
      <p className="mb-1 font-medium text-fg">{label}</p>
      {payload.map((p) => (
        <p key={p.name} className="flex items-center gap-2 text-fg-muted">
          <span className="size-2 rounded-full" style={{ background: p.color }} />
          {p.name}: <span className="font-medium tabular-nums text-fg">{formatINR(p.value * 100, { whole: true })}</span>
        </p>
      ))}
    </div>
  )
}

const compact = (rupees: number) => (rupees >= 100000 ? `${(rupees / 100000).toFixed(1)}L` : rupees >= 1000 ? `${Math.round(rupees / 1000)}k` : `${rupees}`)

/** Spending by category this month (rupees), with budget where set. */
export function CategoryChart({ data }: { data: FinanceSummary['byCategory'] }) {
  const rows = data.slice(0, 8).map((c) => ({ category: c.category, Spent: c.spentMinor / 100, Budget: c.budgetMinor === null ? undefined : c.budgetMinor / 100 }))
  return (
    <div className="h-56" role="img" aria-label={`Spending by category: ${rows.map((r) => `${r.category} ${formatINR(r.Spent * 100, { whole: true })}`).join(', ')}`}>
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={rows} margin={{ top: 8, right: 8, left: -8, bottom: 0 }} barGap={2}>
          <CartesianGrid vertical={false} stroke="var(--nova-chart-grid)" />
          <XAxis dataKey="category" tickLine={false} axisLine={false} tick={axis} interval={0} tickFormatter={(v: string) => (v.length > 7 ? v.slice(0, 6) + '…' : v)} />
          <YAxis tickLine={false} axisLine={false} tick={axis} tickFormatter={compact} />
          <Tooltip content={<ChartTooltip />} cursor={{ fill: 'var(--nova-surface-hover)' }} />
          <Bar dataKey="Budget" fill="var(--nova-chart-grid)" radius={[4, 4, 0, 0]} maxBarSize={18} />
          <Bar dataKey="Spent" fill="var(--nova-chart-1)" radius={[4, 4, 0, 0]} maxBarSize={18} />
        </BarChart>
      </ResponsiveContainer>
    </div>
  )
}

/** Income vs expenses for the last six months. */
export function TrendChart({ data }: { data: FinanceSummary['trend'] }) {
  const rows = data.map((m) => ({
    month: new Date(`${m.month}-01T00:00:00Z`).toLocaleDateString('en-IN', { month: 'short', timeZone: 'UTC' }),
    Income: m.incomeMinor / 100,
    Expenses: m.expenseMinor / 100,
  }))
  return (
    <div className="h-56" role="img" aria-label="Income and expenses over the last six months">
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={rows} margin={{ top: 8, right: 8, left: -8, bottom: 0 }} barGap={2}>
          <CartesianGrid vertical={false} stroke="var(--nova-chart-grid)" />
          <XAxis dataKey="month" tickLine={false} axisLine={false} tick={axis} />
          <YAxis tickLine={false} axisLine={false} tick={axis} tickFormatter={compact} />
          <Tooltip content={<ChartTooltip />} cursor={{ fill: 'var(--nova-surface-hover)' }} />
          <Legend iconType="circle" iconSize={8} wrapperStyle={{ fontSize: 11 }} />
          <Bar dataKey="Income" fill="var(--nova-chart-2, var(--nova-success))" radius={[4, 4, 0, 0]} maxBarSize={16} />
          <Bar dataKey="Expenses" fill="var(--nova-chart-1)" radius={[4, 4, 0, 0]} maxBarSize={16} />
        </BarChart>
      </ResponsiveContainer>
    </div>
  )
}
