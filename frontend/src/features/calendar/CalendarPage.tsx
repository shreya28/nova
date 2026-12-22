import clsx from 'clsx'
import { CalendarHeart, ChevronLeft, ChevronRight, Clock, MapPin, Plus, Trash2 } from 'lucide-react'
import { useMemo, useState, type FormEvent } from 'react'
import { useSession } from '../../app/session'
import { Badge, Button, Card, CardHeader, EmptyState, ErrorState, Field, IconButton, InlineAlert, Input, LoadingCard, PageHeader, Tabs, Textarea } from '../../components/ui/primitives'
import { Nova } from '../../components/nova/Nova'
import { ScheduleSuggestionsCard } from '../insights/PlanningCards'
import { api, errorMessage } from '../../lib/api'
import { addDays, formatLocalDate, formatTime, isoToZoned, todayIn, zonedToIso } from '../../lib/format'
import type { CalendarEvent, Conflict, Slot } from '../../lib/types'
import { useApi } from '../../lib/useApi'

/** Monday of the week containing `date` (YYYY-MM-DD). */
function weekStart(date: string): string {
  const [y, m, d] = date.split('-').map(Number)
  const dow = new Date(Date.UTC(y, m - 1, d)).getUTCDay() // 0 = Sunday
  return addDays(date, dow === 0 ? -6 : 1 - dow)
}

type View = 'day' | 'week' | 'month'

/** The days a view shows, for the day the person has selected. */
function daysFor(view: View, selected: string): string[] {
  if (view === 'day') return [selected]
  if (view === 'week') return Array.from({ length: 7 }, (_, i) => addDays(weekStart(selected), i))
  const first = weekStart(selected.slice(0, 8) + '01')
  return Array.from({ length: 42 }, (_, i) => addDays(first, i))
}

function addMonths(date: string, n: number): string {
  const [y, m] = date.split('-').map(Number)
  const t = new Date(Date.UTC(y, m - 1 + n, 1))
  return t.toISOString().slice(0, 10)
}

function duration(minutes: number) {
  return minutes >= 60 ? `${Math.floor(minutes / 60)}h${minutes % 60 ? ` ${minutes % 60}m` : ''}` : `${minutes}m`
}

export function CalendarPage() {
  const { user } = useSession()
  const tz = user.timezone
  const today = todayIn(tz)
  const [view, setView] = useState<View>('week')
  const [selected, setSelected] = useState(today)
  const [editing, setEditing] = useState<CalendarEvent | 'new' | null>(null)
  const days = useMemo(() => daysFor(view, selected), [view, selected])
  const from = zonedToIso(days[0], '00:00', tz)
  const to = zonedToIso(addDays(days[days.length - 1], 1), '00:00', tz)
  const range = `from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`
  const events = useApi<CalendarEvent[]>(`/calendar/events?${range}`)
  const conflicts = useApi<Conflict[]>(`/calendar/conflicts?${range}`)
  const dayFrom = zonedToIso(selected, '00:00', tz)
  const dayTo = zonedToIso(addDays(selected, 1), '00:00', tz)
  const slots = useApi<Slot[]>(`/calendar/availability?from=${encodeURIComponent(dayFrom)}&to=${encodeURIComponent(dayTo)}&minMinutes=30`)

  const byDay = useMemo(() => {
    const map = new Map<string, CalendarEvent[]>(days.map((d) => [d, []]))
    for (const e of events.data ?? []) {
      // An event is listed on every day it touches.
      for (const d of days) {
        const dStart = Date.parse(zonedToIso(d, '00:00', tz))
        const dEnd = Date.parse(zonedToIso(addDays(d, 1), '00:00', tz))
        if (Date.parse(e.startsAt) < dEnd && Date.parse(e.endsAt) > dStart) map.get(d)!.push(e)
      }
    }
    return map
  }, [events.data, days, tz])

  const conflictIds = useMemo(() => new Set((conflicts.data ?? []).flatMap((c) => [c.first.id, c.second.id])), [conflicts.data])

  function refresh() {
    events.reload()
    conflicts.reload()
    slots.reload()
  }

  function step(dir: -1 | 1) {
    setSelected(view === 'day' ? addDays(selected, dir) : view === 'week' ? addDays(selected, 7 * dir) : addMonths(selected, dir))
  }

  const label =
    view === 'day'
      ? formatLocalDate(selected, { weekday: 'long', day: 'numeric', month: 'long' })
      : view === 'week'
        ? `${formatLocalDate(days[0], { day: 'numeric', month: 'short' })} – ${formatLocalDate(days[6], { day: 'numeric', month: 'short', year: 'numeric' })}`
        : formatLocalDate(selected, { month: 'long', year: 'numeric' })
  const unit = view === 'day' ? 'day' : view === 'week' ? 'week' : 'month'

  return (
    <div className="mx-auto max-w-[1280px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <PageHeader
        title="My Calendar"
        icon={CalendarHeart}
        tint="sky"
        description={`Know what’s happening and when. Times shown in ${tz.replace('_', ' ')}.`}
        actions={
          <Button variant="primary" icon={Plus} onClick={() => setEditing('new')}>
            New event
          </Button>
        }
      />

      <div className="mt-5 flex flex-wrap items-center gap-2">
        <Tabs<View>
          label="Calendar view"
          value={view}
          onChange={setView}
          items={[
            { value: 'day', label: 'Day' },
            { value: 'week', label: 'Week' },
            { value: 'month', label: 'Month' },
          ]}
        />
        <div className="flex items-center rounded-full border border-border bg-surface">
          <IconButton icon={ChevronLeft} label={`Previous ${unit}`} onClick={() => step(-1)} />
          <span className="min-w-44 px-1 text-center text-sm font-bold tabular" aria-live="polite">
            {label}
          </span>
          <IconButton icon={ChevronRight} label={`Next ${unit}`} onClick={() => step(1)} />
        </div>
        <Button onClick={() => setSelected(today)} disabled={days.includes(today) && selected === today}>
          Today
        </Button>
      </div>

      {(conflicts.data?.length ?? 0) > 0 && (
        <div className="mt-4 flex items-start gap-3 rounded-card bg-butter/70 px-4 py-3 text-sm dark:bg-butter/40" role="status">
          <Nova mood="confused" size={44} decorative />
          <div>
            <p className="font-display font-extrabold text-fg">
              Heads up! {conflicts.data!.length === 1 ? 'Two things overlap' : `${conflicts.data!.length} pairs of things overlap`} here
            </p>
            <ul className="mt-1 space-y-0.5 text-fg-muted">
              {conflicts.data!.map((c) => (
                <li key={c.first.id + c.second.id}>
                  “{c.first.title}” and “{c.second.title}” overlap {formatTime(c.overlapStart, tz)}–{formatTime(c.overlapEnd, tz)} on{' '}
                  {formatLocalDate(isoToZoned(c.overlapStart, tz).date, { weekday: 'short', day: 'numeric', month: 'short' })}
                </li>
              ))}
            </ul>
          </div>
        </div>
      )}

      {editing && (
        <div className="mt-5">
          <EventEditor
            event={editing === 'new' ? null : editing}
            defaultDate={selected}
            timezone={tz}
            onDone={() => {
              setEditing(null)
              refresh()
            }}
            onCancel={() => setEditing(null)}
          />
        </div>
      )}

      <div className="mt-5 grid gap-5 lg:grid-cols-[1fr_300px]">
        <div className="min-w-0">
          {events.loading && !events.data ? (
            <LoadingCard rows={6} message="Fetching your calendar…" />
          ) : events.error ? (
            <Card>
              <ErrorState description={errorMessage(events.error)} onRetry={refresh} />
            </Card>
          ) : view === 'month' ? (
            <MonthGrid days={days} selected={selected} today={today} byDay={byDay} conflictIds={conflictIds} onPick={(d) => setSelected(d)} onOpenDay={(d) => { setSelected(d); setView('day') }} />
          ) : view === 'week' ? (
            <div className="grid gap-2 sm:grid-cols-2 xl:grid-cols-7" role="list" aria-label="Week">
              {days.map((d) => (
                <div role="listitem" key={d} className={clsx('flex min-h-40 flex-col rounded-card border bg-surface', d === selected ? 'border-sky-ink/40 ring-2 ring-sky' : 'border-border')}>
                  <button type="button" onClick={() => setSelected(d)} aria-pressed={d === selected} className="flex items-center justify-between px-3 pt-3 pb-2 text-left">
                    <span className="text-xs font-bold text-fg-subtle">{formatLocalDate(d, { weekday: 'short' })}</span>
                    <span className={clsx('flex size-7 items-center justify-center rounded-full font-display text-sm font-extrabold tabular', d === today ? 'bg-sky-ink text-white dark:text-bg' : 'text-fg')}>{Number(d.slice(8))}</span>
                  </button>
                  <ul className="flex-1 space-y-1.5 px-2 pb-2">
                    {(byDay.get(d) ?? []).length === 0 && <li className="px-1.5 pt-1 text-xs text-fg-faint">Free</li>}
                    {(byDay.get(d) ?? []).map((e) => (
                      <li key={e.id}>
                        <EventChip event={e} tz={tz} conflict={conflictIds.has(e.id)} onOpen={() => setEditing(e)} />
                      </li>
                    ))}
                  </ul>
                </div>
              ))}
            </div>
          ) : (
            <DayAgenda events={byDay.get(selected) ?? []} slots={slots.data ?? []} tz={tz} conflictIds={conflictIds} onOpen={(e) => setEditing(e)} />
          )}
        </div>

        <div className="space-y-5">
          <Card tint="sky">
            <CardHeader title="Free time" tint="mint" icon={Clock} description={`${formatLocalDate(selected, { weekday: 'long', day: 'numeric', month: 'short' })}, in your working hours`} />
            <div className="px-5 pb-5">
              {slots.loading && !slots.data ? (
                <p className="text-sm text-fg-subtle">Checking…</p>
              ) : slots.error ? (
                <InlineAlert>{errorMessage(slots.error)}</InlineAlert>
              ) : (slots.data?.length ?? 0) === 0 ? (
                <p className="text-sm text-fg-subtle">No free gaps of 30 minutes or more. A full day!</p>
              ) : (
                <ul className="space-y-1.5">
                  {slots.data!.map((s) => (
                    <li key={s.start} className="flex items-center justify-between rounded-2xl bg-mint/60 px-3 py-2 text-sm dark:bg-mint/30">
                      <span className="font-semibold text-fg tabular">
                        {formatTime(s.start, tz)} – {formatTime(s.end, tz)}
                      </span>
                      <Badge tone="success">{duration(s.minutes)}</Badge>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </Card>
          <ScheduleSuggestionsCard />
        </div>
      </div>
    </div>
  )
}

function EventChip({ event: e, tz, conflict, onOpen }: { event: CalendarEvent; tz: string; conflict: boolean; onOpen: () => void }) {
  return (
    <button
      type="button"
      onClick={onOpen}
      className={clsx('w-full rounded-xl px-2.5 py-1.5 text-left transition-transform hover:-translate-y-px', conflict ? 'bg-butter ring-1 ring-butter-ink/30' : 'bg-sky/70 dark:bg-sky/40')}
    >
      <p className="truncate text-xs font-bold text-fg">{e.title}</p>
      <p className="text-2xs text-fg-subtle tabular">{e.allDay ? 'All day' : `${formatTime(e.startsAt, tz)} – ${formatTime(e.endsAt, tz)}`}</p>
      {conflict && <span className="sr-only">Overlaps another event</span>}
    </button>
  )
}

/** One day as a timeline: events and free gaps in order. */
function DayAgenda({ events, slots, tz, conflictIds, onOpen }: { events: CalendarEvent[]; slots: Slot[]; tz: string; conflictIds: Set<string>; onOpen: (e: CalendarEvent) => void }) {
  const items = [
    ...events.map((e) => ({ kind: 'event' as const, at: e.allDay ? '' : e.startsAt, e })),
    ...slots.map((s) => ({ kind: 'free' as const, at: s.start, s })),
  ].sort((a, b) => a.at.localeCompare(b.at))
  if (!items.length) {
    return (
      <Card>
        <EmptyState icon={CalendarHeart} tint="sky" art={<Nova mood="happy" size={80} decorative />} title="Nothing planned" description="A whole open day. Add an event, or let NOVA suggest when to work on your tasks." />
      </Card>
    )
  }
  return (
    <Card>
      <ol className="relative space-y-2 p-4 sm:p-5" aria-label="Day timeline">
        {items.map((it) =>
          it.kind === 'event' ? (
            <li key={it.e.id} className="flex gap-3">
              <span className="w-16 shrink-0 pt-2.5 text-right text-xs font-bold text-fg-subtle tabular">{it.e.allDay ? 'All day' : formatTime(it.e.startsAt, tz)}</span>
              <div className="flex-1">
                <EventChip event={it.e} tz={tz} conflict={conflictIds.has(it.e.id)} onOpen={() => onOpen(it.e)} />
                {it.e.location && (
                  <p className="mt-1 flex items-center gap-1 px-1 text-xs text-fg-subtle">
                    <MapPin className="size-3" aria-hidden />
                    {it.e.location}
                  </p>
                )}
              </div>
            </li>
          ) : (
            <li key={it.s.start} className="flex gap-3">
              <span className="w-16 shrink-0 pt-1.5 text-right text-xs text-fg-faint tabular">{formatTime(it.s.start, tz)}</span>
              <p className="flex-1 rounded-xl border-2 border-dashed border-mint-ink/25 px-3 py-1.5 text-xs font-semibold text-mint-ink">Free for {duration(it.s.minutes)}</p>
            </li>
          ),
        )}
      </ol>
    </Card>
  )
}

function MonthGrid({
  days,
  selected,
  today,
  byDay,
  conflictIds,
  onPick,
  onOpenDay,
}: {
  days: string[]
  selected: string
  today: string
  byDay: Map<string, CalendarEvent[]>
  conflictIds: Set<string>
  onPick: (d: string) => void
  onOpenDay: (d: string) => void
}) {
  const month = selected.slice(0, 7)
  return (
    <Card className="overflow-hidden">
      <div className="grid grid-cols-7 border-b border-border text-center text-xs font-bold text-fg-subtle">
        {days.slice(0, 7).map((d) => (
          <div key={d} className="py-2">
            {formatLocalDate(d, { weekday: 'short' })}
          </div>
        ))}
      </div>
      <div className="grid grid-cols-7" role="grid" aria-label="Month">
        {days.map((d) => {
          const list = byDay.get(d) ?? []
          const inMonth = d.startsWith(month)
          return (
            <button
              key={d}
              type="button"
              onClick={() => onPick(d)}
              onDoubleClick={() => onOpenDay(d)}
              aria-pressed={d === selected}
              aria-label={`${formatLocalDate(d, { weekday: 'long', day: 'numeric', month: 'long' })}, ${list.length} ${list.length === 1 ? 'event' : 'events'}`}
              className={clsx(
                'min-h-20 border-r border-b border-border p-1.5 text-left align-top transition-colors last:border-r-0 hover:bg-surface-hover sm:min-h-24',
                !inMonth && 'bg-surface-2/60 text-fg-faint',
                d === selected && 'bg-sky/40',
              )}
            >
              <span className={clsx('inline-flex size-6 items-center justify-center rounded-full text-xs font-extrabold tabular', d === today && 'bg-sky-ink text-white dark:text-bg')}>{Number(d.slice(8))}</span>
              <span className="mt-0.5 hidden space-y-0.5 sm:block">
                {list.slice(0, 2).map((e) => (
                  <span key={e.id} className={clsx('block truncate rounded-md px-1.5 py-0.5 text-2xs font-semibold', conflictIds.has(e.id) ? 'bg-butter text-butter-ink' : 'bg-sky text-sky-ink')}>
                    {e.title}
                  </span>
                ))}
                {list.length > 2 && <span className="block px-1.5 text-2xs text-fg-subtle">+{list.length - 2} more</span>}
              </span>
              {list.length > 0 && <span className="mt-1 block size-1.5 rounded-full bg-sky-ink sm:hidden" aria-hidden />}
            </button>
          )
        })}
      </div>
    </Card>
  )
}

function EventEditor({ event, defaultDate, timezone, onDone, onCancel }: { event: CalendarEvent | null; defaultDate: string; timezone: string; onDone: () => void; onCancel: () => void }) {
  const start = event ? isoToZoned(event.startsAt, timezone) : { date: defaultDate, time: '10:00' }
  const end = event ? isoToZoned(event.endsAt, timezone) : { date: defaultDate, time: '11:00' }
  const [title, setTitle] = useState(event?.title ?? '')
  const [date, setDate] = useState(start.date)
  const [startTime, setStartTime] = useState(start.time)
  const [endDate, setEndDate] = useState(end.date)
  const [endTime, setEndTime] = useState(end.time)
  const [location, setLocation] = useState(event?.location ?? '')
  const [description, setDescription] = useState(event?.description ?? '')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()

  async function save(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(undefined)
    const body = {
      title: title.trim(),
      startsAt: zonedToIso(date, startTime, timezone),
      endsAt: zonedToIso(endDate < date ? date : endDate, endTime, timezone),
      location,
      description,
    }
    try {
      if (event) await api.patch(`/calendar/events/${event.id}`, body, { 'If-Match': `"${event.version}"` })
      else await api.post('/calendar/events', body)
      onDone()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  async function remove() {
    if (!event || !window.confirm(`Delete "${event.title}"? This can't be undone.`)) return
    setBusy(true)
    try {
      await api.delete(`/calendar/events/${event.id}`)
      onDone()
    } catch (err) {
      setError(errorMessage(err))
      setBusy(false)
    }
  }

  return (
    <Card>
      <CardHeader title={event ? 'Edit event' : 'New event'} />
      <form onSubmit={save} className="space-y-3 px-5 pb-5">
        <Field label="Title" htmlFor="ev-title">
          <Input id="ev-title" value={title} onChange={(e) => setTitle(e.target.value)} required maxLength={200} autoFocus />
        </Field>
        <div className="grid gap-3 sm:grid-cols-4">
          <Field label="Starts" htmlFor="ev-date">
            <Input
              id="ev-date"
              type="date"
              value={date}
              onChange={(e) => {
                setDate(e.target.value)
                if (endDate < e.target.value) setEndDate(e.target.value)
              }}
              required
            />
          </Field>
          <Field label="Start time" htmlFor="ev-start">
            <Input id="ev-start" type="time" value={startTime} onChange={(e) => setStartTime(e.target.value)} required />
          </Field>
          <Field label="Ends" htmlFor="ev-end-date">
            <Input id="ev-end-date" type="date" value={endDate} min={date} onChange={(e) => setEndDate(e.target.value)} required />
          </Field>
          <Field label="End time" htmlFor="ev-end">
            <Input id="ev-end" type="time" value={endTime} onChange={(e) => setEndTime(e.target.value)} required />
          </Field>
        </div>
        <Field label="Location" htmlFor="ev-loc">
          <div className="relative">
            <MapPin className="pointer-events-none absolute top-3 left-3 size-4 text-fg-subtle" aria-hidden />
            <Input id="ev-loc" value={location} onChange={(e) => setLocation(e.target.value)} maxLength={300} className="pl-9" />
          </div>
        </Field>
        <Field label="Description" htmlFor="ev-desc">
          <Textarea id="ev-desc" value={description} onChange={(e) => setDescription(e.target.value)} maxLength={5000} />
        </Field>
        {error && <InlineAlert>{error}</InlineAlert>}
        <div className="flex items-center gap-2">
          {event && (
            <Button variant="ghost" icon={Trash2} onClick={remove} disabled={busy} className="text-danger">
              Delete
            </Button>
          )}
          <div className="ml-auto flex gap-2">
            <Button variant="ghost" onClick={onCancel}>
              Cancel
            </Button>
            <Button type="submit" variant="primary" disabled={busy || !title.trim()}>
              {busy ? 'Saving…' : 'Save'}
            </Button>
          </div>
        </div>
      </form>
    </Card>
  )
}
