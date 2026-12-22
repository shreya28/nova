import clsx from 'clsx'
import { CalendarClock, Info, LineChart, Search, Sparkles, TrendingUp, X } from 'lucide-react'
import { useState } from 'react'
import { Badge, Card, CardHeader, EmptyState, ErrorState, IconButton, InlineAlert, LoadingCard, PageHeader } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatINR, formatLocalDate } from '../../lib/format'
import type { AnomalyReport, ForecastView, InsightMethod, InsightsOverview, ModelStatus, Patterns, Workload } from '../../lib/types'
import { useApi } from '../../lib/useApi'
import { ScheduleSuggestionsCard, WhatIfCard } from './PlanningCards'

/** Every result says plainly whether a learned model or a simple rule produced it. */
function MethodBadge({ method }: { method: InsightMethod }) {
  return method === 'ML' ? (
    <Badge tone="accent">
      <Sparkles className="size-3" aria-hidden />
      Learned from your data
    </Badge>
  ) : (
    <Badge>Simple rule</Badge>
  )
}

const pct = (v: number) => `${Math.round(v * 100)}%`

export function InsightsPage() {
  const { data, error, loading, reload, setData } = useApi<InsightsOverview>('/insights/overview')
  const patterns = useApi<Patterns>('/insights/patterns')

  return (
    <div className="mx-auto max-w-6xl space-y-5 px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <PageHeader title="My Insights" icon={Sparkles} tint="butter" description="Discover patterns and understand yourself. Every number shows how it was worked out." />
      {loading && !data ? (
        <div className="grid gap-5 lg:grid-cols-2">
          <LoadingCard rows={4} message="Looking for patterns in your data…" />
          <LoadingCard rows={4} />
        </div>
      ) : error && !data ? (
        <Card>
          <ErrorState description={errorMessage(error)} onRetry={reload} />
        </Card>
      ) : data ? (
        <>
          {!data.mlEnabled && (
            <InlineAlert tone="accent">
              The on-device learning service is switched off, so everything below comes from simple, clearly labelled rules. Your data still never leaves this device.
            </InlineAlert>
          )}
          <div className="grid gap-5 lg:grid-cols-2">
            <ForecastCard forecast={data.forecast} />
            <WorkloadCard workload={data.workload} />
          </div>
          <AnomaliesCard
            report={data.anomalies}
            onDismissed={(id) =>
              setData(
                (prev) =>
                  prev && {
                    ...prev,
                    anomalies: {
                      ...prev.anomalies,
                      items: prev.anomalies.items.filter((a) => a.transactionId !== id),
                    },
                  },
              )
            }
          />
          <PatternsCard state={patterns} />
          <div className="grid gap-5 lg:grid-cols-2">
            <ScheduleSuggestionsCard />
            <WhatIfCard />
          </div>
          <ModelsCard models={data.models} />
        </>
      ) : null}
    </div>
  )
}

function ForecastCard({ forecast: f }: { forecast: ForecastView }) {
  const spentShare = f.forecastMinor > 0 ? Math.min(1, f.spentMinor / f.forecastMinor) : 0
  const month = formatLocalDate(`${f.month}-01`, {
    month: 'long',
    year: 'numeric',
  })
  return (
    <Card>
      <CardHeader title="Spending this month" description={month} icon={TrendingUp} action={<MethodBadge method={f.method} />} />
      <div className="px-5 pb-5">
        {f.forecastMinor === 0 && f.spentMinor === 0 ? (
          <p className="text-sm text-fg-subtle">No expenses recorded this month yet.</p>
        ) : (
          <>
            <p className="text-2xs font-medium uppercase tracking-wide text-fg-subtle">Likely total by month end</p>
            <p className="mt-1 text-2xl font-semibold tabular-nums tracking-tight">{formatINR(f.forecastMinor, { whole: true })}</p>
            {f.highMinor > f.lowMinor && (
              <p className="text-xs text-fg-subtle">
                Probably between {formatINR(f.lowMinor, { whole: true })} and {formatINR(f.highMinor, { whole: true })}
              </p>
            )}
            <div className="mt-4">
              <div className="flex justify-between text-xs text-fg-muted">
                <span>Spent so far</span>
                <span className="tabular-nums">{formatINR(f.spentMinor, { whole: true })}</span>
              </div>
              <div className="mt-1.5 h-2 overflow-hidden rounded-full bg-surface-2" role="img" aria-label={`Spent ${pct(spentShare)} of the forecast so far`}>
                <div className="h-full rounded-full bg-accent" style={{ width: `${spentShare * 100}%` }} />
              </div>
            </div>
          </>
        )}
        <p className="mt-4 flex gap-1.5 text-xs text-fg-subtle">
          <Info className="mt-px size-3.5 shrink-0" aria-hidden />
          <span>
            {f.note}
            {f.approach === 'SEASONAL_RATIO' && f.backtestMape != null && f.runRateMape != null && (
              <>
                {' '}
                On your past months this approach was off by {pct(f.backtestMape)} on average, against {pct(f.runRateMape)} for a straight-line guess.
              </>
            )}
          </span>
        </p>
      </div>
    </Card>
  )
}

function WorkloadCard({ workload: w }: { workload: Workload }) {
  const max = Math.max(60, ...w.days.map((d) => Math.max(d.estimatedTaskMinutes, d.freeMinutes)))
  const hours = (m: number) => (m >= 60 ? `${Math.round((m / 60) * 10) / 10} h` : `${m} min`)
  return (
    <Card>
      <CardHeader title="The week ahead" description="Estimated task time against free time (8 am – 9 pm)" icon={CalendarClock} action={<Badge>Simple rule</Badge>} />
      <div className="px-5 pb-5">
        <ul className="space-y-2.5">
          {w.days.map((d) => (
            <li key={d.date} className="grid grid-cols-[4.5rem_1fr_auto] items-center gap-3 text-xs">
              <span className="text-fg-muted">{formatLocalDate(d.date, { weekday: 'short', day: 'numeric' })}</span>
              <div className="space-y-1" aria-hidden>
                <div className="h-1.5 rounded-full bg-surface-2">
                  <div
                    className={clsx('h-full rounded-full', d.overloaded ? 'bg-danger' : 'bg-accent')}
                    style={{
                      width: `${(d.estimatedTaskMinutes / max) * 100}%`,
                    }}
                  />
                </div>
                <div className="h-1.5 rounded-full bg-surface-2">
                  <div className="h-full rounded-full bg-success/70" style={{ width: `${(d.freeMinutes / max) * 100}%` }} />
                </div>
              </div>
              <span className="w-28 text-right tabular-nums text-fg-muted">
                <span className="sr-only">
                  {d.tasksDue} tasks due, {hours(d.estimatedTaskMinutes)} estimated, {hours(d.freeMinutes)} free.
                </span>
                <span aria-hidden>
                  {hours(d.estimatedTaskMinutes)} / {hours(d.freeMinutes)}
                </span>
                {d.overloaded && (
                  <Badge tone="danger" className="ml-1.5">
                    Overloaded
                  </Badge>
                )}
              </span>
            </li>
          ))}
        </ul>
        <div className="mt-3 flex gap-4 text-2xs text-fg-subtle" aria-hidden>
          <span className="flex items-center gap-1.5">
            <span className="inline-block h-1.5 w-3 rounded-full bg-accent" /> Task estimates
          </span>
          <span className="flex items-center gap-1.5">
            <span className="inline-block h-1.5 w-3 rounded-full bg-success/70" /> Free time
          </span>
        </div>
        <p className="mt-3 text-xs text-fg-subtle">{w.note}</p>
      </div>
    </Card>
  )
}

function AnomaliesCard({ report, onDismissed }: { report: AnomalyReport; onDismissed: (id: string) => void }) {
  const [busy, setBusy] = useState<string>()
  const [err, setErr] = useState<string>()
  async function dismiss(id: string) {
    setBusy(id)
    setErr(undefined)
    try {
      await api.post(`/insights/anomalies/${id}/dismiss`)
      onDismissed(id)
    } catch (e) {
      setErr(errorMessage(e))
    } finally {
      setBusy(undefined)
    }
  }
  return (
    <Card>
      <CardHeader
        title="Unusual spending"
        description="Expenses from the last 60 days that stand out for their category"
        icon={Search}
        action={<MethodBadge method={report.method} />}
      />
      {err && (
        <div className="px-5 pb-3">
          <InlineAlert>{err}</InlineAlert>
        </div>
      )}
      {report.items.length === 0 ? (
        <EmptyState icon={Search} title="Nothing unusual" description={report.note} />
      ) : (
        <>
          <ul className="divide-y divide-border border-t border-border">
            {report.items.map((a) => (
              <li key={a.transactionId} className="flex items-start gap-3 px-5 py-3">
                <div className="min-w-0 flex-1">
                  <p className="flex flex-wrap items-baseline gap-x-2 text-xs">
                    <span className="truncate font-medium">{a.description}</span>
                    <span className="text-xs text-fg-subtle">
                      {a.category} ·{' '}
                      {formatLocalDate(a.date, {
                        day: 'numeric',
                        month: 'short',
                      })}
                    </span>
                  </p>
                  <p className="mt-0.5 text-xs text-fg-muted">{a.why}</p>
                </div>
                <span className="text-xs font-medium tabular-nums">{formatINR(a.amountMinor)}</span>
                <IconButton icon={X} label={`Not unusual: hide ${a.description}`} disabled={busy === a.transactionId} onClick={() => dismiss(a.transactionId)} />
              </li>
            ))}
          </ul>
          <p className="border-t border-border px-5 py-3 text-xs text-fg-subtle">{report.note}</p>
        </>
      )}
    </Card>
  )
}

function PatternsCard({
  state,
}: {
  state: {
    data?: Patterns
    error?: unknown
    loading: boolean
    reload: () => void
  }
}) {
  const p = state.data
  if (state.loading && !p) return <LoadingCard rows={3} />
  if (!p)
    return state.error ? (
      <Card>
        <ErrorState description={errorMessage(state.error)} onRetry={state.reload} />
      </Card>
    ) : null
  const max = Math.max(1, ...Object.values(p.byWeekday))
  return (
    <Card>
      <CardHeader title="When you get things done" description="Tasks completed in the last 90 days" icon={LineChart} action={<Badge>Simple rule</Badge>} />
      <div className="grid gap-6 px-5 pb-5 md:grid-cols-[1fr_16rem]">
        <ul className="flex h-28 items-end gap-2" aria-label="Completed tasks by weekday">
          {Object.entries(p.byWeekday).map(([day, n]) => (
            <li key={day} className="flex flex-1 flex-col items-center gap-1.5">
              <span className="text-2xs tabular-nums text-fg-subtle">{n}</span>
              <div
                className={clsx('w-full rounded-t', day === p.busiestWeekday ? 'bg-accent' : 'bg-surface-2')}
                style={{ height: `${Math.max(4, (n / max) * 72)}px` }}
                aria-hidden
              />
              <span className="text-2xs text-fg-muted">
                <abbr title={day} className="no-underline">
                  {day.slice(0, 3)}
                </abbr>
              </span>
            </li>
          ))}
        </ul>
        <div className="space-y-2 text-xs">
          <dl className="space-y-2">
            <div className="flex justify-between">
              <dt className="text-fg-subtle">Completed</dt>
              <dd className="tabular-nums">{p.completedLast90Days}</dd>
            </div>
            <div className="flex justify-between">
              <dt className="text-fg-subtle">Busiest time</dt>
              <dd>{p.busiestPartOfDay ?? '—'}</dd>
            </div>
            <div className="flex justify-between">
              <dt className="text-fg-subtle">Done by the due date</dt>
              <dd className="tabular-nums">{p.onTimeRate != null ? `${pct(p.onTimeRate)} of ${p.completedWithDueDate}` : '—'}</dd>
            </div>
          </dl>
          <p className="pt-1 text-fg-subtle">{p.note}</p>
        </div>
      </div>
    </Card>
  )
}

const units: Record<string, [string, string]> = {
  'task-priority': ['task', 'tasks'],
  'task-duration': ['task', 'tasks'],
  'spending-anomalies': ['expense', 'expenses'],
  'spending-forecast': ['month', 'months'],
}

function trainedOn(m: ModelStatus) {
  if (m.trainedOn <= 0) return '—'
  const [one, many] = units[m.model] ?? ['item', 'items']
  return `${m.trainedOn.toLocaleString('en-IN')} ${m.trainedOn === 1 ? one : many}`
}

const statusLabel: Record<ModelStatus['status'], { text: string; tone: 'success' | 'warning' | 'neutral' }> = {
  TRAINED: { text: 'In use', tone: 'success' },
  SEASONAL_RATIO: { text: 'In use', tone: 'success' },
  RUN_RATE: { text: 'Using a simple rule', tone: 'neutral' },
  BELOW_BASELINE: { text: 'Not better than a rule yet', tone: 'warning' },
  INSUFFICIENT_DATA: { text: 'Needs more data', tone: 'neutral' },
  NOT_EVALUATED: { text: 'Not tried yet', tone: 'neutral' },
}

function evidence(m: ModelStatus): string | null {
  const x = m.metrics
  if (!x) return null
  if (x.accuracy != null && x.baselineAccuracy != null)
    return `Right ${pct(x.accuracy)} of the time on held-out tasks, against ${pct(x.baselineAccuracy)} for always guessing your most common priority.`
  if (x.maeMinutes != null && x.baselineMaeMinutes != null)
    return `Off by ${Math.round(x.maeMinutes)} min on average, against ${Math.round(x.baselineMaeMinutes)} min for your usual estimate.`
  if (x.mape != null && x.runRateMape != null) return `Your monthly pattern was off by ${pct(x.mape)} on past months, against ${pct(x.runRateMape)} for a straight-line projection.`
  return null
}

function ModelsCard({ models }: { models: ModelStatus[] }) {
  return (
    <Card>
      <CardHeader
        title="How these are made"
        description="Each model is trained only on your data, on this device, and is used only if it beats a simple rule on data it hasn't seen."
        icon={Info}
      />
      <div className="overflow-x-auto">
        <table className="w-full text-left text-xs">
          <thead className="border-y border-border bg-surface-2/60 text-fg-subtle">
            <tr>
              <th scope="col" className="px-5 py-2 font-medium">
                Feature
              </th>
              <th scope="col" className="px-3 py-2 font-medium">
                Status
              </th>
              <th scope="col" className="px-3 py-2 font-medium">
                Trained on
              </th>
              <th scope="col" className="px-5 py-2 font-medium">
                Evidence
              </th>
            </tr>
          </thead>
          <tbody className="divide-y divide-border">
            {models.map((m) => (
              <tr key={m.model}>
                <th scope="row" className="px-5 py-2.5 font-medium text-fg">
                  {m.label}
                </th>
                <td className="px-3 py-2.5">
                  <Badge tone={statusLabel[m.status]?.tone ?? 'neutral'}>{statusLabel[m.status]?.text ?? m.status}</Badge>
                </td>
                <td className="whitespace-nowrap px-3 py-2.5 tabular-nums text-fg-muted">{trainedOn(m)}</td>
                <td className="px-5 py-2.5 text-fg-muted">{evidence(m) ?? m.reason}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </Card>
  )
}
