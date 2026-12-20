import clsx from 'clsx'
import { lazy, Suspense, useState } from 'react'
import { Bot, CalendarClock, CheckCircle2, Circle, Clock, FileText, Info, Lightbulb, ListChecks, Receipt, Repeat, Sparkles, TrendingUp, Wallet } from 'lucide-react'
import { Link } from 'react-router'
import { useSession } from '../../app/session'
import { Badge, Button, Card, CardHeader, Dot, Skeleton } from '../../components/ui/primitives'
import { agentActivity, briefing, deadlines, priorityTasks, recentActivity, recommendations, schedule, spending, stats } from './sampleData'

// Charts pull in Recharts; load them lazily so the shell paints first.
const ProductivityChart = lazy(() => import('./charts').then((m) => ({ default: m.ProductivityChart })))
const SpendingChart = lazy(() => import('./charts').then((m) => ({ default: m.SpendingChart })))

function greeting(date: Date) {
  const h = date.getHours()
  return h < 12 ? 'Good morning' : h < 17 ? 'Good afternoon' : 'Good evening'
}

const kindStyles = {
  meeting: 'border-l-accent',
  personal: 'border-l-success',
  focus: 'border-l-warning bg-warning-soft/50',
} as const

const priorityLabel: Record<number, { label: string; tone: 'danger' | 'warning' | 'neutral' }> = {
  1: { label: 'P1', tone: 'danger' },
  2: { label: 'P2', tone: 'warning' },
  3: { label: 'P3', tone: 'neutral' },
}

const deadlineIcon = { bill: Receipt, deadline: CalendarClock, subscription: Repeat }

function ChartFallback() {
  return <Skeleton className="h-48" />
}

export function OverviewPage() {
  const { user, isSample } = useSession()
  const [now] = useState(() => new Date())
  const firstName = user.displayName.split(' ')[0]
  const [tasks, setTasks] = useState(priorityTasks)
  const doneCount = tasks.filter((t) => t.done).length
  const spent = spending.reduce((s, c) => s + c.amount, 0)
  const over = spending.filter((c) => c.amount > c.budget)

  return (
    <div className="mx-auto max-w-[1280px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      {/* Header */}
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <p className="text-xs font-medium text-fg-subtle">
            {now.toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' })}
          </p>
          <h1 className="mt-1 text-2xl font-semibold tracking-tight text-fg sm:text-[28px]">
            {greeting(now)}, {firstName}
          </h1>
        </div>
        <div className="flex gap-2">
          <Button icon={ListChecks} onClick={() => undefined} disabled title="Available in Phase 3">
            Plan my day
          </Button>
          <Link to="/assistant" className="inline-flex h-8 items-center gap-1.5 rounded-lg bg-accent px-3 text-sm font-medium text-accent-fg shadow-card hover:bg-accent-hover">
            <Sparkles className="size-4" aria-hidden />
            Ask NOVA
          </Link>
        </div>
      </div>

      {isSample && (
        <div role="note" className="mt-5 flex items-start gap-2.5 rounded-lg border border-border bg-surface px-3.5 py-2.5 text-xs text-fg-muted">
          <Info className="mt-px size-4 shrink-0 text-accent" aria-hidden />
          <p>
            <span className="font-medium text-fg">You're viewing sample data.</span> This overview shows how NOVA will look with your information. Live tasks, events and
            finances replace it once accounts and modules are connected.
          </p>
        </div>
      )}

      {/* Briefing */}
      <Card className="mt-5 overflow-hidden">
        <div className="grid gap-0 lg:grid-cols-[1.4fr_1fr]">
          <div className="p-5 sm:p-6">
            <div className="flex items-center gap-2">
              <span className="flex size-6 items-center justify-center rounded-md bg-accent-soft">
                <Sparkles className="size-3.5 text-accent" aria-hidden />
              </span>
              <h2 className="text-[13px] font-semibold">Daily briefing</h2>
              <Badge>Generated 07:00</Badge>
            </div>
            <p className="mt-3 text-[15px] leading-relaxed text-fg">{briefing.summary}</p>
          </div>
          <ul className="space-y-3 border-t border-border bg-surface-2/50 p-5 sm:p-6 lg:border-t-0 lg:border-l">
            {briefing.highlights.map((h) => (
              <li key={h.label} className="flex gap-2.5 text-[13px] leading-snug text-fg-muted">
                <span className="mt-1.5">
                  <Dot tone={h.tone} />
                </span>
                {h.label}
              </li>
            ))}
          </ul>
        </div>
      </Card>

      {/* Stats */}
      <dl className="mt-5 grid grid-cols-2 gap-3 lg:grid-cols-4">
        {stats.map((s) => (
          <div key={s.label} className="rounded-card border border-border bg-surface px-4 py-3.5 shadow-card">
            <dt className="text-xs text-fg-subtle">{s.label}</dt>
            <dd className="mt-1 text-xl font-semibold tracking-tight tabular-nums">{s.value}</dd>
            <dd className={clsx('mt-0.5 text-2xs', s.tone === 'success' ? 'text-success' : s.tone === 'warning' ? 'text-warning' : 'text-fg-subtle')}>{s.delta}</dd>
          </div>
        ))}
      </dl>

      {/* Schedule + tasks */}
      <div className="mt-5 grid gap-5 lg:grid-cols-2">
        <Card>
          <CardHeader title="Today's schedule" icon={Clock} description={`${schedule.length} events · 3h 40m free`} action={<Link to="/calendar" className="text-xs font-medium text-accent hover:underline">Calendar</Link>} />
          <ol className="space-y-1.5 px-5 pb-5">
            {schedule.map((e) => (
              <li key={e.title} className="flex gap-3">
                <span className="w-11 shrink-0 pt-2 text-right text-2xs tabular-nums text-fg-subtle">{e.time}</span>
                <div className={clsx('flex-1 rounded-md border-l-2 px-3 py-1.5', kindStyles[e.kind])}>
                  <p className="text-[13px] font-medium text-fg">{e.title}</p>
                  <p className="text-2xs text-fg-subtle">
                    {e.time}–{e.end} · {e.meta}
                  </p>
                </div>
              </li>
            ))}
          </ol>
        </Card>

        <Card>
          <CardHeader
            title="Priority tasks"
            icon={ListChecks}
            description={`${doneCount} of ${tasks.length} done · ranked by NOVA`}
            action={<Link to="/tasks" className="text-xs font-medium text-accent hover:underline">All tasks</Link>}
          />
          <ul className="px-2 pb-3">
            {tasks.map((t) => {
              const p = priorityLabel[t.priority]
              return (
                <li key={t.id}>
                  <label className="flex cursor-pointer items-center gap-3 rounded-lg px-3 py-2 hover:bg-surface-hover">
                    <input
                      type="checkbox"
                      className="peer sr-only"
                      checked={t.done}
                      onChange={() => setTasks((all) => all.map((x) => (x.id === t.id ? { ...x, done: !x.done } : x)))}
                    />
                    {t.done ? <CheckCircle2 className="size-[18px] shrink-0 text-success" aria-hidden /> : <Circle className="size-[18px] shrink-0 text-border-strong" aria-hidden />}
                    <span className="min-w-0 flex-1">
                      <span className={clsx('block truncate text-[13px]', t.done ? 'text-fg-subtle line-through' : 'text-fg')}>{t.title}</span>
                      <span className="text-2xs text-fg-subtle">
                        {t.due} · ~{t.estimate}
                      </span>
                    </span>
                    <Badge tone={p.tone}>{p.label}</Badge>
                  </label>
                </li>
              )
            })}
          </ul>
        </Card>
      </div>

      {/* Charts + deadlines */}
      <div className="mt-5 grid gap-5 lg:grid-cols-3">
        <Card>
          <CardHeader title="Productivity" icon={TrendingUp} description="Tasks planned vs. completed, last 7 days" />
          <div className="px-3 pb-4">
            <Suspense fallback={<ChartFallback />}>
              <ProductivityChart />
            </Suspense>
          </div>
        </Card>
        <Card>
          <CardHeader title="Spending this month" icon={Wallet} description={`₹${spent.toLocaleString('en-IN')} spent · ${over.length} category over budget`} />
          <div className="px-3 pb-4">
            <Suspense fallback={<ChartFallback />}>
              <SpendingChart />
            </Suspense>
          </div>
        </Card>
        <Card>
          <CardHeader title="Upcoming deadlines" icon={CalendarClock} description="Bills, renewals and due dates" />
          <ul className="space-y-1 px-2 pb-3">
            {deadlines.map((d) => {
              const Icon = deadlineIcon[d.kind]
              return (
                <li key={d.title} className="flex items-center gap-3 rounded-lg px-3 py-2">
                  <span className={clsx('flex size-8 shrink-0 items-center justify-center rounded-lg', d.tone === 'warning' ? 'bg-warning-soft text-warning' : 'bg-surface-2 text-fg-subtle')}>
                    <Icon className="size-4" aria-hidden />
                  </span>
                  <span className="min-w-0 flex-1">
                    <span className="block truncate text-[13px] text-fg">{d.title}</span>
                    <span className="text-2xs text-fg-subtle">{d.when}</span>
                  </span>
                  {d.amount && <span className="text-[13px] font-medium tabular-nums">{d.amount}</span>}
                </li>
              )
            })}
          </ul>
        </Card>
      </div>

      {/* Agents + recommendations + activity */}
      <div className="mt-5 grid gap-5 lg:grid-cols-3">
        <Card>
          <CardHeader title="Agent activity" icon={Bot} action={<Link to="/agents" className="text-xs font-medium text-accent hover:underline">View all</Link>} />
          <ul className="space-y-3.5 px-5 pb-5">
            {agentActivity.map((a) => (
              <li key={a.action} className="flex gap-3">
                <span className="mt-1.5">
                  <Dot tone={a.status === 'awaiting' ? 'warning' : 'success'} />
                </span>
                <div className="min-w-0">
                  <p className="text-[13px] text-fg">{a.action}</p>
                  <p className="mt-0.5 flex flex-wrap items-center gap-1.5 text-2xs text-fg-subtle">
                    {a.agent} · {a.when}
                    {a.status === 'awaiting' && <Badge tone="warning">Needs approval</Badge>}
                  </p>
                </div>
              </li>
            ))}
          </ul>
        </Card>

        <Card>
          <CardHeader title="Recommendations" icon={Lightbulb} description="Suggestions only — nothing changes without you" />
          <ul className="divide-y divide-border px-5 pb-2">
            {recommendations.map((r) => (
              <li key={r.title} className="py-3">
                <p className="text-[13px] font-medium text-fg">{r.title}</p>
                <p className="mt-0.5 text-xs text-fg-subtle">{r.reason}</p>
              </li>
            ))}
          </ul>
        </Card>

        <Card>
          <CardHeader title="Recent activity" icon={FileText} action={<Link to="/activity" className="text-xs font-medium text-accent hover:underline">History</Link>} />
          <ol className="relative mx-5 mb-5 space-y-4 border-l border-border pl-4">
            {recentActivity.map((r) => (
              <li key={r.text} className="relative">
                <span className="absolute top-1.5 -left-[21px] size-2 rounded-full border-2 border-surface bg-border-strong" aria-hidden />
                <p className="text-[13px] text-fg">{r.text}</p>
                <p className="text-2xs text-fg-subtle">{r.when}</p>
              </li>
            ))}
          </ol>
        </Card>
      </div>
    </div>
  )
}
