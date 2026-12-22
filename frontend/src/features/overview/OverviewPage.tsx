import clsx from 'clsx'
import { CalendarClock, CheckCircle2, Circle, Clock, ListChecks, Receipt, Repeat, Sparkles, Wallet } from 'lucide-react'
import { useMemo, useState } from 'react'
import { Link } from 'react-router'
import { useSession } from '../../app/session'
import { Badge, Card, CardHeader, Dot, EmptyState, InlineAlert, Progress, Skeleton } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { addDays, formatINR, formatLocalDate, formatTime, relativeDue, todayIn, zonedToIso } from '../../lib/format'
import type { Bill, CalendarEvent, FinanceSummary, Page, Slot, Subscription, Task } from '../../lib/types'
import { useApi } from '../../lib/useApi'
import { BriefingCard } from './BriefingCard'

function greeting(hour: number) {
  return hour < 12 ? 'Good morning' : hour < 17 ? 'Good afternoon' : 'Good evening'
}

function currentHour(timeZone: string) {
  return Number(new Intl.DateTimeFormat('en-GB', { timeZone, hour: '2-digit', hourCycle: 'h23' }).format(new Date()))
}

interface Deadline {
  key: string
  title: string
  when: string
  kind: 'bill' | 'task' | 'subscription'
  amountMinor?: number
  urgent: boolean
}

const kindIcon = { bill: Receipt, task: CalendarClock, subscription: Repeat }

export function OverviewPage() {
  const { user } = useSession()
  const tz = user.timezone
  const today = todayIn(tz)
  const [hour] = useState(() => currentHour(tz))
  const [now] = useState(() => Date.now())
  const dayFrom = zonedToIso(today, '00:00', tz)
  const dayTo = zonedToIso(addDays(today, 1), '00:00', tz)

  const tasks = useApi<Page<Task>>('/tasks?size=200')
  const events = useApi<CalendarEvent[]>(`/calendar/events?from=${encodeURIComponent(dayFrom)}&to=${encodeURIComponent(dayTo)}`)
  const slots = useApi<Slot[]>(`/calendar/availability?from=${encodeURIComponent(dayFrom)}&to=${encodeURIComponent(dayTo)}&minMinutes=30`)
  const summary = useApi<FinanceSummary>(`/finance/summary?month=${today.slice(0, 7)}`)
  const bills = useApi<Bill[]>('/finance/bills?status=DUE')
  const subs = useApi<Subscription[]>('/finance/subscriptions')
  const [actionError, setActionError] = useState<string>()

  const open = useMemo(() => (tasks.data?.items ?? []).filter((t) => t.status !== 'DONE'), [tasks.data])
  const overdue = open.filter((t) => t.dueAt && Date.parse(t.dueAt) < now)
  const dueToday = open.filter((t) => t.dueAt && Date.parse(t.dueAt) >= now && Date.parse(t.dueAt) < Date.parse(dayTo))
  const priority = useMemo(
    () =>
      [...open]
        .sort((a, b) => a.priority - b.priority || (a.dueAt ? Date.parse(a.dueAt) : Infinity) - (b.dueAt ? Date.parse(b.dueAt) : Infinity))
        .slice(0, 6),
    [open],
  )
  const freeMinutes = (slots.data ?? []).reduce((s, x) => s + x.minutes, 0)

  const deadlines = useMemo<Deadline[]>(() => {
    const horizon = addDays(today, 14)
    const list: Deadline[] = []
    for (const b of bills.data ?? []) if (b.dueOn <= horizon) list.push({ key: `b${b.id}`, title: b.provider, when: b.dueOn, kind: 'bill', amountMinor: b.amountMinor, urgent: b.dueOn <= addDays(today, 3) })
    for (const s of subs.data ?? [])
      if (s.status === 'ACTIVE' && s.nextChargeOn <= horizon) list.push({ key: `s${s.id}`, title: `${s.name} renews`, when: s.nextChargeOn, kind: 'subscription', amountMinor: s.amountMinor, urgent: false })
    for (const t of open) {
      if (!t.dueAt) continue
      const d = todayIn(tz, new Date(t.dueAt))
      if (d <= addDays(today, 7)) list.push({ key: `t${t.id}`, title: t.title, when: d, kind: 'task', urgent: d <= today })
    }
    return list.sort((a, b) => a.when.localeCompare(b.when)).slice(0, 6)
  }, [bills.data, subs.data, open, today, tz])

  async function complete(t: Task) {
    setActionError(undefined)
    try {
      const u = await api.post<Task>(`/tasks/${t.id}/complete`)
      tasks.setData((p) => p && { ...p, items: p.items.map((x) => (x.id === u.id ? u : x)) })
      if (u.recurrenceRule) tasks.reload()
    } catch (e) {
      setActionError(errorMessage(e))
    }
  }

  const firstName = user.displayName.split(' ')[0]
  const loadingAny = tasks.loading && !tasks.data
  const summaryLine = loadingAny
    ? null
    : [
        overdue.length ? `${overdue.length} overdue ${overdue.length === 1 ? 'task' : 'tasks'}` : null,
        dueToday.length ? `${dueToday.length} due later today` : null,
        events.data ? `${events.data.length} ${events.data.length === 1 ? 'event' : 'events'} today` : null,
        slots.data ? `${Math.floor(freeMinutes / 60)}h ${freeMinutes % 60}m free in working hours` : null,
        bills.data?.length ? `${bills.data.length} unpaid ${bills.data.length === 1 ? 'bill' : 'bills'}` : null,
      ]
        .filter(Boolean)
        .join(' · ')

  return (
    <div className="mx-auto max-w-[1280px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <p className="text-xs font-medium text-fg-subtle">{formatLocalDate(today, { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' })}</p>
          <h1 className="mt-1 text-2xl font-semibold tracking-tight text-fg sm:text-[28px]">
            {greeting(hour)}, {firstName}
          </h1>
          <div className="mt-1 min-h-5 text-[13px] text-fg-muted">{summaryLine ?? <Skeleton className="h-4 w-72" />}</div>
        </div>
        <Link to="/tasks" className="inline-flex h-8 items-center gap-1.5 rounded-lg bg-accent px-3 text-sm font-medium text-accent-fg shadow-card hover:bg-accent-hover">
          <ListChecks className="size-4" aria-hidden />
          Add a task
        </Link>
      </div>

      {actionError && (
        <div className="mt-4">
          <InlineAlert>{actionError}</InlineAlert>
        </div>
      )}

      <BriefingCard />

      <dl className="mt-5 grid grid-cols-2 gap-3 lg:grid-cols-4">
        <StatTile label="Open tasks" value={tasks.data ? String(open.length) : null} sub={tasks.data ? (overdue.length ? `${overdue.length} overdue` : 'None overdue') : undefined} tone={overdue.length ? 'danger' : 'success'} />
        <StatTile label="Events today" value={events.data ? String(events.data.length) : null} sub={slots.data ? `${Math.floor(freeMinutes / 60)}h ${freeMinutes % 60}m free` : undefined} />
        <StatTile label="Spent this month" value={summary.data ? formatINR(summary.data.expenseMinor, { whole: true }) : null} sub={summary.data ? `Income ${formatINR(summary.data.incomeMinor, { whole: true })}` : undefined} />
        <StatTile
          label="Bills due"
          value={bills.data ? formatINR(bills.data.reduce((s, b) => s + b.amountMinor, 0), { whole: true }) : null}
          sub={bills.data ? `${bills.data.length} unpaid` : undefined}
          tone={bills.data?.some((b) => b.overdue) ? 'danger' : undefined}
        />
      </dl>

      <div className="mt-5 grid gap-5 lg:grid-cols-2">
        <Card>
          <CardHeader title="Today's schedule" icon={Clock} action={<Link to="/calendar" className="text-xs font-medium text-accent hover:underline">Calendar</Link>} />
          <div className="px-5 pb-5">
            {events.loading && !events.data ? (
              <Skeleton className="h-24" />
            ) : events.error ? (
              <InlineAlert>{errorMessage(events.error)}</InlineAlert>
            ) : !events.data?.length ? (
              <p className="text-[13px] text-fg-subtle">Nothing scheduled today.</p>
            ) : (
              <ol className="space-y-1.5">
                {events.data.map((e) => (
                  <li key={e.id} className="flex gap-3">
                    <span className="w-14 shrink-0 pt-1.5 text-right text-2xs tabular-nums text-fg-subtle">{e.allDay ? 'All day' : formatTime(e.startsAt, tz)}</span>
                    <div className="flex-1 rounded-md border-l-2 border-l-accent bg-accent-soft/30 px-3 py-1.5">
                      <p className="text-[13px] font-medium text-fg">{e.title}</p>
                      <p className="text-2xs text-fg-subtle">
                        {formatTime(e.startsAt, tz)}–{formatTime(e.endsAt, tz)}
                        {e.location && ` · ${e.location}`}
                      </p>
                    </div>
                  </li>
                ))}
              </ol>
            )}
          </div>
        </Card>

        <Card>
          <CardHeader title="Priority tasks" icon={ListChecks} description="Most urgent first, then soonest due" action={<Link to="/tasks" className="text-xs font-medium text-accent hover:underline">All tasks</Link>} />
          <div className="px-3 pb-4">
            {loadingAny ? (
              <Skeleton className="mx-2 h-24" />
            ) : tasks.error ? (
              <div className="px-2">
                <InlineAlert>{errorMessage(tasks.error)}</InlineAlert>
              </div>
            ) : priority.length === 0 ? (
              <EmptyState icon={CheckCircle2} title="All clear" description="No open tasks. Add one from My Tasks." />
            ) : (
              <ul>
                {priority.map((t) => {
                  const due = t.dueAt ? relativeDue(t.dueAt) : null
                  return (
                    <li key={t.id} className="flex items-center gap-3 rounded-lg px-2 py-2 hover:bg-surface-hover">
                      <button type="button" onClick={() => complete(t)} aria-label={`Complete "${t.title}"`} className="text-fg-subtle hover:text-accent">
                        <Circle className="size-[18px]" aria-hidden />
                      </button>
                      <span className="min-w-0 flex-1 truncate text-[13px] text-fg">{t.title}</span>
                      {t.priority <= 2 && <Badge tone={t.priority === 1 ? 'danger' : 'warning'}>{t.priority === 1 ? 'Urgent' : 'High'}</Badge>}
                      {due && <span className={clsx('shrink-0 text-2xs tabular-nums', due.overdue ? 'font-medium text-danger' : 'text-fg-subtle')}>{due.label}</span>}
                    </li>
                  )
                })}
              </ul>
            )}
          </div>
        </Card>

        <Card>
          <CardHeader title="Coming up" icon={CalendarClock} description="Next 14 days: bills, renewals and task deadlines" />
          <div className="px-5 pb-5">
            {deadlines.length === 0 ? (
              <p className="text-[13px] text-fg-subtle">Nothing due in the next two weeks.</p>
            ) : (
              <ul className="space-y-2">
                {deadlines.map((d) => {
                  const Icon = kindIcon[d.kind]
                  return (
                    <li key={d.key} className="flex items-center gap-3">
                      <span className={clsx('flex size-7 shrink-0 items-center justify-center rounded-md', d.urgent ? 'bg-danger-soft' : 'bg-surface-2')}>
                        <Icon className={clsx('size-3.5', d.urgent ? 'text-danger' : 'text-fg-subtle')} aria-hidden />
                      </span>
                      <span className="min-w-0 flex-1 truncate text-[13px] text-fg">{d.title}</span>
                      {d.amountMinor !== undefined && <span className="text-xs tabular-nums text-fg-muted">{formatINR(d.amountMinor)}</span>}
                      <span className={clsx('w-16 shrink-0 text-right text-2xs tabular-nums', d.urgent ? 'font-medium text-danger' : 'text-fg-subtle')}>
                        {d.when === today ? 'Today' : formatLocalDate(d.when, { day: 'numeric', month: 'short' })}
                      </span>
                    </li>
                  )
                })}
              </ul>
            )}
          </div>
        </Card>

        <Card>
          <CardHeader title="Spending this month" icon={Wallet} action={<Link to="/finance" className="text-xs font-medium text-accent hover:underline">Finance</Link>} />
          <div className="px-5 pb-5">
            {summary.loading && !summary.data ? (
              <Skeleton className="h-24" />
            ) : summary.error ? (
              <InlineAlert>{errorMessage(summary.error)}</InlineAlert>
            ) : !summary.data?.byCategory.length ? (
              <p className="text-[13px] text-fg-subtle">No spending recorded this month.</p>
            ) : (
              <ul className="space-y-3">
                {summary.data.byCategory.slice(0, 5).map((c) => {
                  const pct = c.budgetMinor ? (c.spentMinor / c.budgetMinor) * 100 : (c.spentMinor / Math.max(1, summary.data!.expenseMinor)) * 100
                  return (
                    <li key={c.category}>
                      <div className="mb-1 flex justify-between text-xs">
                        <span className="flex items-center gap-1.5 font-medium text-fg">
                          <Dot tone={c.budgetMinor && pct > 100 ? 'danger' : 'accent'} />
                          {c.category}
                        </span>
                        <span className="tabular-nums text-fg-subtle">
                          {formatINR(c.spentMinor, { whole: true })}
                          {c.budgetMinor && ` of ${formatINR(c.budgetMinor, { whole: true })}`}
                        </span>
                      </div>
                      <Progress value={pct} tone={c.budgetMinor && pct > 100 ? 'danger' : 'accent'} label={c.budgetMinor ? `${c.category} budget used` : `${c.category} share of spending`} />
                    </li>
                  )
                })}
              </ul>
            )}
          </div>
        </Card>
      </div>

      <div className="mt-5 flex items-start gap-2.5 rounded-lg border border-border bg-surface px-3.5 py-2.5 text-xs text-fg-muted" role="note">
        <Sparkles className="mt-px size-4 shrink-0 text-accent" aria-hidden />
        <p>The AI assistant, daily AI briefing and agents are in development (Phases 5–6). Everything on this page comes straight from your own data.</p>
      </div>
    </div>
  )
}

function StatTile({ label, value, sub, tone }: { label: string; value: string | null; sub?: string; tone?: 'success' | 'danger' }) {
  return (
    <div className="rounded-card border border-border bg-surface px-4 py-3.5 shadow-card">
      <dt className="text-xs text-fg-subtle">{label}</dt>
      <dd className="mt-1 text-xl font-semibold tracking-tight tabular-nums">{value ?? <Skeleton className="h-6 w-16" />}</dd>
      {sub && <dd className={clsx('mt-0.5 text-2xs', tone === 'danger' ? 'text-danger' : tone === 'success' ? 'text-success' : 'text-fg-subtle')}>{sub}</dd>}
    </div>
  )
}
