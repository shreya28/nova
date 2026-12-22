import clsx from 'clsx'
import { Bot, CalendarClock, CalendarHeart, Check, ListChecks, PiggyBank, Plus, Receipt, Repeat, Sparkles, Wand2 } from 'lucide-react'
import { AnimatePresence, motion } from 'motion/react'
import { useEffect, useMemo, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { useSession } from '../../app/session'
import { Nova } from '../../components/nova/Nova'
import { useNova } from '../../components/nova/nova-context'
import { Badge, Button, Card, CardHeader, InlineAlert, Progress, Skeleton } from '../../components/ui/primitives'
import { tintClasses, type Tint } from '../../components/ui/tints'
import { useToast } from '../../components/ui/toast-context'
import { api, errorMessage } from '../../lib/api'
import { addDays, formatINR, formatLocalDate, formatTime, relativeDue, todayIn, zonedToIso } from '../../lib/format'
import type { Bill, CalendarEvent, FinanceSummary, Page, RunView, Slot, Subscription, Task } from '../../lib/types'
import { useApi } from '../../lib/useApi'
import { BriefingCard } from './BriefingCard'
import { OrganiseDay } from './OrganiseDay'

function greeting(hour: number) {
  return hour < 5 ? 'Hello, night owl' : hour < 12 ? 'Good morning' : hour < 17 ? 'Good afternoon' : 'Good evening'
}

function currentHour(timeZone: string) {
  return Number(new Intl.DateTimeFormat('en-GB', { timeZone, hour: '2-digit', hourCycle: 'h23' }).format(new Date()))
}

function ago(iso: string, now: number) {
  const m = Math.round((now - Date.parse(iso)) / 60000)
  if (m < 1) return 'just now'
  if (m < 60) return `${m} min ago`
  const h = Math.round(m / 60)
  if (h < 24) return `${h}h ago`
  const d = Math.round(h / 24)
  return d === 1 ? 'yesterday' : `${d} days ago`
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

const runStatus: Record<RunView['status'], { label: string; tone: 'accent' | 'success' | 'warning' | 'danger' }> = {
  RUNNING: { label: 'Working on it', tone: 'accent' },
  COMPLETED: { label: 'Done', tone: 'success' },
  WAITING_APPROVAL: { label: 'Needs your OK', tone: 'warning' },
  FAILED: { label: 'Couldn’t finish', tone: 'danger' },
}

function SeeAll({ to, children }: { to: string; children: string }) {
  return (
    <Link to={to} className="rounded-full px-2.5 py-1 text-xs font-bold text-accent hover:bg-accent-soft">
      {children}
    </Link>
  )
}

export function OverviewPage() {
  const { user } = useSession()
  const nova = useNova()
  const toast = useToast()
  const navigate = useNavigate()
  const tz = user.timezone
  const today = todayIn(tz)
  const [hour] = useState(() => currentHour(tz))
  const [now] = useState(() => Date.now())
  const [planning, setPlanning] = useState(false)
  const dayFrom = zonedToIso(today, '00:00', tz)
  const dayTo = zonedToIso(addDays(today, 1), '00:00', tz)

  const tasks = useApi<Page<Task>>('/tasks?size=200')
  const events = useApi<CalendarEvent[]>(`/calendar/events?from=${encodeURIComponent(dayFrom)}&to=${encodeURIComponent(dayTo)}`)
  const slots = useApi<Slot[]>(`/calendar/availability?from=${encodeURIComponent(dayFrom)}&to=${encodeURIComponent(dayTo)}&minMinutes=30`)
  const summary = useApi<FinanceSummary>(`/finance/summary?month=${today.slice(0, 7)}`)
  const bills = useApi<Bill[]>('/finance/bills?status=DUE')
  const subs = useApi<Subscription[]>('/finance/subscriptions')
  const runs = useApi<RunView[]>('/agents/runs?limit=5')
  const [actionError, setActionError] = useState<string>()

  const open = useMemo(() => (tasks.data?.items ?? []).filter((t) => t.status !== 'DONE'), [tasks.data])
  const overdue = open.filter((t) => t.dueAt && Date.parse(t.dueAt) < now)
  const dueToday = open.filter((t) => t.dueAt && Date.parse(t.dueAt) >= now && Date.parse(t.dueAt) < Date.parse(dayTo))
  const priority = useMemo(
    () =>
      [...open]
        .sort((a, b) => a.priority - b.priority || (a.dueAt ? Date.parse(a.dueAt) : Infinity) - (b.dueAt ? Date.parse(b.dueAt) : Infinity))
        .slice(0, 5),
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

  // Nova's resting mood follows the real day: a packed or overdue day gets the supportive Nova.
  const packed = overdue.length > 0 || (events.data?.length ?? 0) >= 5
  const { setBase, busy } = nova
  useEffect(() => {
    if (!tasks.data) return
    setBase(packed ? 'supportive' : 'happy')
    return () => setBase('happy')
  }, [packed, tasks.data, setBase])

  // An agent job that is actually running right now makes Nova look busy, never otherwise.
  const runningGoal = runs.data?.find((r) => r.status === 'RUNNING')?.goal
  useEffect(() => (runningGoal ? busy('working', `Working on: ${runningGoal}`) : undefined), [runningGoal, busy])

  async function complete(t: Task) {
    setActionError(undefined)
    try {
      const u = await api.post<Task>(`/tasks/${t.id}/complete`)
      tasks.setData((p) => p && { ...p, items: p.items.map((x) => (x.id === u.id ? u : x)) })
      if (u.recurrenceRule) tasks.reload()
      const left = open.length - 1
      toast.show({ title: left === 0 ? 'All done. Look at you go!' : 'Yay! One less thing to worry about.', description: `“${t.title}” is done.`, tone: 'success', calmTitle: 'Task completed.', mood: left === 0 ? 'proud' : 'excited' })
      nova.flash(left === 0 ? 'proud' : 'excited', left === 0 ? 'Every task done. So proud of you!' : 'Nice one! Ticked off.', 4000)
    } catch (e) {
      setActionError(errorMessage(e))
      nova.flash('error', 'Oops, that didn’t save. Let’s try again.')
    }
  }

  const firstName = user.displayName.split(' ')[0]
  const loadingAny = tasks.loading && !tasks.data
  const chips = loadingAny
    ? null
    : [
        overdue.length ? { text: `${overdue.length} overdue ${overdue.length === 1 ? 'task' : 'tasks'}`, tint: 'pink' as Tint } : null,
        dueToday.length ? { text: `${dueToday.length} due later today`, tint: 'lavender' as Tint } : null,
        events.data ? { text: `${events.data.length} ${events.data.length === 1 ? 'event' : 'events'} today`, tint: 'sky' as Tint } : null,
        slots.data ? { text: `${Math.floor(freeMinutes / 60)}h ${freeMinutes % 60}m free in working hours`, tint: 'mint' as Tint } : null,
        bills.data?.length ? { text: `${bills.data.length} unpaid ${bills.data.length === 1 ? 'bill' : 'bills'}`, tint: 'peach' as Tint } : null,
      ].filter((c): c is { text: string; tint: Tint } => c !== null)

  const restingLine = loadingAny
    ? 'Getting your day ready…'
    : overdue.length
      ? 'A few things slipped. No stress, let’s take them one at a time.'
      : !open.length && !events.data?.length
        ? 'Your day looks wonderfully calm.'
        : 'You’ve got this! Here’s your day at a glance.'
  const novaLine = nova.status ?? restingLine

  return (
    <div className="mx-auto max-w-[1240px] px-4 py-5 sm:px-6 lg:px-8 lg:py-6">
      {/* Hero: greeting, Nova, and the real shape of the day */}
      <section className="relative overflow-hidden rounded-hero bg-gradient-to-br from-lavender via-pink/70 to-peach/70 p-5 sm:p-7 dark:from-lavender/60 dark:via-pink/40 dark:to-peach/30">
        <div aria-hidden className="pointer-events-none absolute -top-10 -right-10 size-56 rounded-full bg-white/30 blur-2xl dark:bg-white/5" />
        <div className="relative flex flex-col-reverse gap-5 sm:flex-row sm:items-center">
          <div className="min-w-0 flex-1">
            <p className="text-xs font-semibold text-fg-muted">{formatLocalDate(today, { weekday: 'long', day: 'numeric', month: 'long' })}</p>
            <h1 className="mt-1 text-[30px] leading-tight font-black tracking-tight text-fg sm:text-[40px]">
              {greeting(hour)}, {firstName}
            </h1>
            <div className="mt-3 flex min-h-7 flex-wrap gap-1.5">
              {chips === null ? (
                <Skeleton className="h-7 w-72 rounded-full" />
              ) : chips.length ? (
                chips.map((c) => (
                  <span key={c.text} className={clsx('rounded-full bg-surface/80 px-3 py-1 text-xs font-bold backdrop-blur-sm', tintClasses[c.tint].ink)}>
                    {c.text}
                  </span>
                ))
              ) : (
                <span className="rounded-full bg-surface/80 px-3 py-1 text-xs font-bold text-mint-ink">Nothing pressing today</span>
              )}
            </div>
            <div className="mt-5 flex flex-wrap gap-2">
              <Button size="lg" variant="primary" icon={Wand2} onClick={() => setPlanning(true)} aria-expanded={planning}>
                Help me organise my day
              </Button>
              <Button size="lg" variant="secondary" icon={Plus} onClick={() => navigate('/tasks')}>
                Add a task
              </Button>
            </div>
          </div>
          <div className="flex items-end gap-3 sm:flex-col sm:items-center">
            <Nova mood={nova.mood} size={124} className="shrink-0" />
            <AnimatePresence mode="wait">
              <motion.p
                key={novaLine}
                initial={{ opacity: 0, y: 4 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -4 }}
                transition={{ duration: 0.2 }}
                className="mb-4 max-w-[220px] rounded-2xl rounded-bl-md bg-surface px-3.5 py-2.5 font-display text-sm leading-snug font-bold text-fg shadow-card sm:mb-0 sm:rounded-bl-2xl sm:text-center"
                aria-live="polite"
              >
                {novaLine}
              </motion.p>
            </AnimatePresence>
          </div>
        </div>
      </section>

      <AnimatePresence>{planning && <OrganiseDay onClose={() => setPlanning(false)} />}</AnimatePresence>

      {actionError && (
        <div className="mt-4">
          <InlineAlert>{actionError}</InlineAlert>
        </div>
      )}

      {/* Today overview */}
      <h2 className="sr-only">Today at a glance</h2>
      <dl className="mt-5 grid grid-cols-2 gap-3 lg:grid-cols-4">
        <StatTile tint="lavender" icon={ListChecks} label="Open tasks" value={tasks.data ? String(open.length) : null} sub={tasks.data ? (overdue.length ? `${overdue.length} overdue` : 'None overdue') : undefined} alert={overdue.length > 0} />
        <StatTile tint="sky" icon={CalendarHeart} label="Events today" value={events.data ? String(events.data.length) : null} sub={slots.data ? `${Math.floor(freeMinutes / 60)}h ${freeMinutes % 60}m free` : undefined} />
        <StatTile tint="mint" icon={PiggyBank} label="Spent this month" value={summary.data ? formatINR(summary.data.expenseMinor, { whole: true }) : null} sub={summary.data ? `Income ${formatINR(summary.data.incomeMinor, { whole: true })}` : undefined} />
        <StatTile
          tint="peach"
          icon={Receipt}
          label="Bills due"
          value={bills.data ? formatINR(bills.data.reduce((s, b) => s + b.amountMinor, 0), { whole: true }) : null}
          sub={bills.data ? `${bills.data.length} unpaid` : undefined}
          alert={bills.data?.some((b) => b.overdue)}
        />
      </dl>

      <div className="mt-5 grid grid-cols-1 gap-5 lg:grid-cols-5 [&>*]:min-w-0">
        <Card className="lg:col-span-3">
          <CardHeader title="Priority tasks" tint="lavender" icon={ListChecks} description="Most urgent first, then soonest due" action={<SeeAll to="/tasks">All tasks</SeeAll>} />
          <div className="px-3 pb-4">
            {loadingAny ? (
              <Skeleton className="mx-2 h-28" />
            ) : tasks.error ? (
              <div className="px-2">
                <InlineAlert>{errorMessage(tasks.error)}</InlineAlert>
              </div>
            ) : priority.length === 0 ? (
              <div className="flex items-center gap-4 px-3 py-4">
                <Nova mood="proud" size={64} decorative />
                <div>
                  <p className="font-display text-base font-extrabold">All clear!</p>
                  <p className="text-sm text-fg-subtle">No open tasks. Enjoy it, or add one from My Tasks.</p>
                </div>
              </div>
            ) : (
              <ul>
                <AnimatePresence initial={false}>
                  {priority.map((t) => {
                    const due = t.dueAt ? relativeDue(t.dueAt) : null
                    return (
                      <motion.li
                        key={t.id}
                        layout
                        exit={{ opacity: 0, x: 24, transition: { duration: 0.25 } }}
                        className="group flex items-center gap-3 rounded-2xl px-2 py-2.5 hover:bg-surface-hover"
                      >
                        <button
                          type="button"
                          onClick={() => complete(t)}
                          aria-label={`Complete "${t.title}"`}
                          className="flex size-6 shrink-0 items-center justify-center rounded-full border-2 border-border-strong text-transparent transition-colors hover:border-success hover:bg-success-soft hover:text-success"
                        >
                          <Check className="size-3.5" strokeWidth={3} aria-hidden />
                        </button>
                        <span className="min-w-0 flex-1 truncate text-sm font-medium text-fg">{t.title}</span>
                        {t.priority <= 2 && <Badge tone={t.priority === 1 ? 'danger' : 'warning'}>{t.priority === 1 ? 'Urgent' : 'High'}</Badge>}
                        {due && <span className={clsx('shrink-0 text-xs tabular', due.overdue ? 'font-bold text-danger' : 'text-fg-subtle')}>{due.label}</span>}
                      </motion.li>
                    )
                  })}
                </AnimatePresence>
              </ul>
            )}
          </div>
        </Card>

        <BriefingCard className="lg:col-span-2" />

        <Card className="lg:col-span-2">
          <CardHeader title="Today’s schedule" tint="sky" icon={CalendarHeart} action={<SeeAll to="/calendar">Calendar</SeeAll>} />
          <div className="px-5 pb-5">
            {events.loading && !events.data ? (
              <Skeleton className="h-24" />
            ) : events.error ? (
              <InlineAlert>{errorMessage(events.error)}</InlineAlert>
            ) : !events.data?.length ? (
              <p className="rounded-2xl bg-sky/40 px-4 py-3 text-sm text-fg-muted">Nothing scheduled today. A clear runway!</p>
            ) : (
              <ol className="space-y-2">
                {events.data.map((e) => (
                  <li key={e.id} className="flex gap-3">
                    <span className="w-14 shrink-0 pt-2 text-right text-xs font-semibold text-fg-subtle tabular">{e.allDay ? 'All day' : formatTime(e.startsAt, tz)}</span>
                    <div className="flex-1 rounded-2xl bg-sky/55 px-3.5 py-2 dark:bg-sky/35">
                      <p className="text-sm font-semibold text-fg">{e.title}</p>
                      <p className="text-xs text-fg-subtle">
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

        <Card className="lg:col-span-3">
          <CardHeader title="Coming up" tint="peach" icon={CalendarClock} description="Bills, renewals and deadlines in the next two weeks" />
          <div className="px-5 pb-5">
            {deadlines.length === 0 ? (
              <p className="rounded-2xl bg-peach/40 px-4 py-3 text-sm text-fg-muted">Nothing due in the next two weeks.</p>
            ) : (
              <ul className="space-y-1">
                {deadlines.map((d) => {
                  const Icon = kindIcon[d.kind]
                  return (
                    <li key={d.key} className="flex items-center gap-3 rounded-2xl px-1 py-1.5">
                      <span className={clsx('flex size-8 shrink-0 items-center justify-center rounded-xl', d.urgent ? 'bg-danger-soft text-danger' : 'bg-surface-2 text-fg-subtle')}>
                        <Icon className="size-4" aria-hidden />
                      </span>
                      <span className="min-w-0 flex-1 truncate text-sm text-fg">{d.title}</span>
                      {d.amountMinor !== undefined && <span className="text-sm font-semibold text-fg-muted tabular">{formatINR(d.amountMinor)}</span>}
                      <span className={clsx('w-16 shrink-0 text-right text-xs tabular', d.urgent ? 'font-bold text-danger' : 'text-fg-subtle')}>
                        {d.when === today ? 'Today' : formatLocalDate(d.when, { day: 'numeric', month: 'short' })}
                      </span>
                    </li>
                  )
                })}
              </ul>
            )}
          </div>
        </Card>

        <Card className="lg:col-span-3">
          <CardHeader title="What NOVA did for you" tint="pink" icon={Bot} description="Recent jobs your AI agents ran" action={<SeeAll to="/agents">AI Agents</SeeAll>} />
          <div className="px-5 pb-5">
            {runs.loading && !runs.data ? (
              <Skeleton className="h-20" />
            ) : runs.error ? (
              <p className="text-sm text-fg-subtle">Couldn’t load recent activity right now.</p>
            ) : !runs.data?.length ? (
              <p className="rounded-2xl bg-pink/40 px-4 py-3 text-sm text-fg-muted">
                No jobs yet. Ask NOVA to plan your week or tidy your tasks, and you’ll see what it did here.{' '}
                <Link to="/agents" className="font-semibold text-pink-ink underline underline-offset-2">
                  Give NOVA a job
                </Link>
              </p>
            ) : (
              <ul className="space-y-1">
                {runs.data.slice(0, 4).map((r) => {
                  const s = runStatus[r.status]
                  return (
                    <li key={r.id} className="flex items-center gap-3 py-1.5">
                      <Sparkles className="size-4 shrink-0 text-pink-ink" aria-hidden />
                      <span className="min-w-0 flex-1 truncate text-sm text-fg" title={r.summary ?? r.goal}>
                        {r.goal}
                      </span>
                      <Badge tone={s.tone}>{s.label}</Badge>
                      <span className="w-20 shrink-0 text-right text-xs text-fg-subtle">{ago(r.createdAt, now)}</span>
                    </li>
                  )
                })}
              </ul>
            )}
          </div>
        </Card>

        <Card className="lg:col-span-2">
          <CardHeader title="Spending this month" tint="mint" icon={PiggyBank} action={<SeeAll to="/finance">My Money</SeeAll>} />
          <div className="px-5 pb-5">
            {summary.loading && !summary.data ? (
              <Skeleton className="h-24" />
            ) : summary.error ? (
              <InlineAlert>{errorMessage(summary.error)}</InlineAlert>
            ) : !summary.data?.byCategory.length ? (
              <p className="rounded-2xl bg-mint/40 px-4 py-3 text-sm text-fg-muted">No spending recorded this month.</p>
            ) : (
              <ul className="space-y-3">
                {summary.data.byCategory.slice(0, 4).map((c) => {
                  const pct = c.budgetMinor ? (c.spentMinor / c.budgetMinor) * 100 : (c.spentMinor / Math.max(1, summary.data!.expenseMinor)) * 100
                  const over = !!c.budgetMinor && pct > 100
                  return (
                    <li key={c.category}>
                      <div className="mb-1 flex justify-between text-sm">
                        <span className="font-semibold text-fg">{c.category}</span>
                        <span className={clsx('tabular', over ? 'font-semibold text-danger' : 'text-fg-subtle')}>
                          {formatINR(c.spentMinor, { whole: true })}
                          {c.budgetMinor && ` of ${formatINR(c.budgetMinor, { whole: true })}`}
                        </span>
                      </div>
                      <Progress value={pct} tone={over ? 'danger' : 'success'} label={c.budgetMinor ? `${c.category} budget used` : `${c.category} share of spending`} />
                    </li>
                  )
                })}
              </ul>
            )}
          </div>
        </Card>
      </div>
    </div>
  )
}

function StatTile({ tint, icon: Icon, label, value, sub, alert }: { tint: Tint; icon: typeof ListChecks; label: string; value: string | null; sub?: string; alert?: boolean }) {
  const t = tintClasses[tint]
  return (
    <div className="rounded-card border border-border bg-surface p-4">
      <dt className="flex items-center gap-2 text-xs font-semibold text-fg-subtle">
        <span className={clsx('flex size-7 items-center justify-center rounded-[10px]', t.bg, t.ink)}>
          <Icon className="size-4" strokeWidth={2.3} aria-hidden />
        </span>
        {label}
      </dt>
      <dd className="mt-2 font-display text-[26px] leading-none font-black tracking-tight tabular">{value ?? <Skeleton className="h-7 w-16" />}</dd>
      {sub && <dd className={clsx('mt-1.5 text-xs font-medium', alert ? 'text-danger' : 'text-fg-subtle')}>{sub}</dd>}
    </div>
  )
}
