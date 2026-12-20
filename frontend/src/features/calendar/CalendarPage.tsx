import clsx from 'clsx'
import { AlertTriangle, CalendarDays, ChevronLeft, ChevronRight, MapPin, Plus, Trash2 } from 'lucide-react'
import { useMemo, useState, type FormEvent } from 'react'
import { useSession } from '../../app/session'
import { Badge, Button, Card, CardHeader, ErrorState, Field, IconButton, InlineAlert, Input, LoadingCard, PageHeader, Textarea } from '../../components/ui/primitives'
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

export function CalendarPage() {
  const { user } = useSession()
  const tz = user.timezone
  const today = todayIn(tz)
  const [anchor, setAnchor] = useState(() => weekStart(today))
  const [selected, setSelected] = useState(today)
  const [editing, setEditing] = useState<CalendarEvent | 'new' | null>(null)
  const days = useMemo(() => Array.from({ length: 7 }, (_, i) => addDays(anchor, i)), [anchor])
  const from = zonedToIso(anchor, '00:00', tz)
  const to = zonedToIso(addDays(anchor, 7), '00:00', tz)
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

  const weekLabel = `${formatLocalDate(days[0], { day: 'numeric', month: 'short' })} – ${formatLocalDate(days[6], { day: 'numeric', month: 'short', year: 'numeric' })}`

  return (
    <div className="mx-auto max-w-[1280px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <PageHeader
        title="Calendar"
        icon={CalendarDays}
        description={`Times shown in ${tz.replace('_', ' ')}.`}
        actions={
          <>
            <div className="flex items-center rounded-lg border border-border bg-surface shadow-card">
              <IconButton icon={ChevronLeft} label="Previous week" onClick={() => setAnchor(addDays(anchor, -7))} />
              <span className="min-w-40 px-1 text-center text-xs font-medium tabular-nums" aria-live="polite">
                {weekLabel}
              </span>
              <IconButton icon={ChevronRight} label="Next week" onClick={() => setAnchor(addDays(anchor, 7))} />
            </div>
            <Button
              onClick={() => {
                setAnchor(weekStart(today))
                setSelected(today)
              }}
            >
              Today
            </Button>
            <Button variant="primary" icon={Plus} onClick={() => setEditing('new')}>
              New event
            </Button>
          </>
        }
      />

      {(conflicts.data?.length ?? 0) > 0 && (
        <div className="mt-5 flex items-start gap-2.5 rounded-lg border border-warning/30 bg-warning-soft px-3.5 py-2.5 text-xs text-warning" role="status">
          <AlertTriangle className="mt-px size-4 shrink-0" aria-hidden />
          <div>
            <p className="font-medium">
              {conflicts.data!.length} overlapping {conflicts.data!.length === 1 ? 'pair' : 'pairs'} this week
            </p>
            <ul className="mt-1 space-y-0.5">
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

      <div className="mt-5 grid gap-5 lg:grid-cols-[1fr_280px]">
        {events.loading && !events.data ? (
          <LoadingCard rows={6} />
        ) : events.error ? (
          <Card>
            <ErrorState description={errorMessage(events.error)} onRetry={refresh} />
          </Card>
        ) : (
          <div className="grid gap-2 sm:grid-cols-2 xl:grid-cols-7" role="list" aria-label="Week">
            {days.map((d) => {
              const list = byDay.get(d) ?? []
              const isToday = d === today
              return (
                <div
                  role="listitem"
                  key={d}
                  className={clsx('flex min-h-36 flex-col rounded-card border bg-surface shadow-card', d === selected ? 'border-accent' : 'border-border')}
                >
                  <button type="button" onClick={() => setSelected(d)} aria-pressed={d === selected} className="flex items-baseline justify-between px-3 pt-2.5 pb-1.5 text-left">
                    <span className="text-2xs font-medium uppercase tracking-wide text-fg-subtle">{formatLocalDate(d, { weekday: 'short' })}</span>
                    <span className={clsx('flex size-6 items-center justify-center rounded-full text-xs font-semibold tabular-nums', isToday ? 'bg-accent text-accent-fg' : 'text-fg')}>
                      {Number(d.slice(8))}
                    </span>
                  </button>
                  <ul className="flex-1 space-y-1 px-2 pb-2">
                    {list.length === 0 && <li className="px-1 pt-1 text-2xs text-fg-subtle">No events</li>}
                    {list.map((e) => (
                      <li key={e.id}>
                        <button
                          type="button"
                          onClick={() => setEditing(e)}
                          className={clsx(
                            'w-full rounded-md border-l-2 px-2 py-1.5 text-left transition-colors hover:bg-surface-hover',
                            conflictIds.has(e.id) ? 'border-l-warning bg-warning-soft/60' : 'border-l-accent bg-accent-soft/40',
                          )}
                        >
                          <p className="truncate text-xs font-medium text-fg">{e.title}</p>
                          <p className="text-2xs tabular-nums text-fg-subtle">{e.allDay ? 'All day' : `${formatTime(e.startsAt, tz)} – ${formatTime(e.endsAt, tz)}`}</p>
                        </button>
                      </li>
                    ))}
                  </ul>
                </div>
              )
            })}
          </div>
        )}

        <Card>
          <CardHeader title="Free time" description={`${formatLocalDate(selected, { weekday: 'long', day: 'numeric', month: 'short' })} · 9:00–18:00`} />
          <div className="px-5 pb-5">
            {slots.loading && !slots.data ? (
              <p className="text-xs text-fg-subtle">Checking…</p>
            ) : slots.error ? (
              <InlineAlert>{errorMessage(slots.error)}</InlineAlert>
            ) : (slots.data?.length ?? 0) === 0 ? (
              <p className="text-xs text-fg-subtle">No free slots of 30 minutes or more.</p>
            ) : (
              <ul className="space-y-1.5">
                {slots.data!.map((s) => (
                  <li key={s.start} className="flex items-center justify-between rounded-md bg-success-soft/60 px-2.5 py-1.5 text-xs">
                    <span className="tabular-nums text-fg">
                      {formatTime(s.start, tz)} – {formatTime(s.end, tz)}
                    </span>
                    <Badge tone="success">{s.minutes >= 60 ? `${Math.floor(s.minutes / 60)}h${s.minutes % 60 ? ` ${s.minutes % 60}m` : ''}` : `${s.minutes}m`}</Badge>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </Card>
      </div>
    </div>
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
            <MapPin className="pointer-events-none absolute top-2.5 left-2.5 size-4 text-fg-subtle" aria-hidden />
            <Input id="ev-loc" value={location} onChange={(e) => setLocation(e.target.value)} maxLength={300} className="pl-8" />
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
