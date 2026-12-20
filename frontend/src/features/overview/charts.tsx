import { Area, AreaChart, Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { productivity, spending } from './sampleData'

const axis = { fontSize: 11, fill: 'var(--nova-fg-subtle)' }

function ChartTooltip({ active, payload, label, format }: { active?: boolean; payload?: { name: string; value: number; color: string }[]; label?: string; format?: (v: number) => string }) {
  if (!active || !payload?.length) return null
  return (
    <div className="rounded-lg border border-border bg-surface px-3 py-2 text-xs shadow-pop">
      <p className="mb-1 font-medium text-fg">{label}</p>
      {payload.map((p) => (
        <p key={p.name} className="flex items-center gap-2 text-fg-muted">
          <span className="size-2 rounded-full" style={{ background: p.color }} />
          {p.name}: <span className="font-medium text-fg tabular-nums">{format ? format(p.value) : p.value}</span>
        </p>
      ))}
    </div>
  )
}

export function ProductivityChart() {
  return (
    <div className="h-48" role="img" aria-label="Tasks planned versus completed over the last 7 days">
      <ResponsiveContainer width="100%" height="100%">
        <AreaChart data={productivity} margin={{ top: 8, right: 8, left: -24, bottom: 0 }}>
          <defs>
            <linearGradient id="nova-completed" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="var(--nova-chart-1)" stopOpacity={0.22} />
              <stop offset="100%" stopColor="var(--nova-chart-1)" stopOpacity={0} />
            </linearGradient>
          </defs>
          <CartesianGrid vertical={false} stroke="var(--nova-chart-grid)" />
          <XAxis dataKey="day" tickLine={false} axisLine={false} tick={axis} />
          <YAxis tickLine={false} axisLine={false} tick={axis} allowDecimals={false} />
          <Tooltip content={<ChartTooltip />} cursor={{ stroke: 'var(--nova-border-strong)' }} />
          <Area type="monotone" name="Planned" dataKey="planned" stroke="var(--nova-fg-subtle)" strokeDasharray="4 4" strokeWidth={1.5} fill="none" />
          <Area type="monotone" name="Completed" dataKey="completed" stroke="var(--nova-chart-1)" strokeWidth={2} fill="url(#nova-completed)" />
        </AreaChart>
      </ResponsiveContainer>
    </div>
  )
}

const inr = (v: number) => `₹${v.toLocaleString('en-IN')}`

export function SpendingChart() {
  return (
    <div className="h-48" role="img" aria-label="Spending by category this month compared with budget">
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={spending} margin={{ top: 8, right: 8, left: -8, bottom: 0 }} barGap={2}>
          <CartesianGrid vertical={false} stroke="var(--nova-chart-grid)" />
          <XAxis dataKey="category" tickLine={false} axisLine={false} tick={axis} interval={0} tickFormatter={(v: string) => (v.length > 6 ? v.slice(0, 5) + '…' : v)} />
          <YAxis tickLine={false} axisLine={false} tick={axis} tickFormatter={(v: number) => `${v / 1000}k`} />
          <Tooltip content={<ChartTooltip format={inr} />} cursor={{ fill: 'var(--nova-surface-hover)' }} />
          <Bar name="Budget" dataKey="budget" fill="var(--nova-chart-grid)" radius={[4, 4, 0, 0]} maxBarSize={18} />
          <Bar name="Spent" dataKey="amount" fill="var(--nova-chart-1)" radius={[4, 4, 0, 0]} maxBarSize={18} />
        </BarChart>
      </ResponsiveContainer>
    </div>
  )
}
