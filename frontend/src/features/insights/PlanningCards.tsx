import { CalendarCheck, Calculator, CalendarPlus } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { useSession } from '../../app/session'
import { Badge, Button, Card, CardHeader, Field, InlineAlert, Input, Skeleton } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatDate, formatINR, formatTime } from '../../lib/format'
import type { ScheduleSuggestions, WhatIf } from '../../lib/types'
import { useApi } from '../../lib/useApi'

/** Suggested focus time for open tasks. Nothing is booked until the user accepts one. */
export function ScheduleSuggestionsCard() {
  const { user } = useSession()
  const { data, error, loading, reload } = useApi<ScheduleSuggestions>('/insights/schedule-suggestions')
  const [busy, setBusy] = useState<string>()
  const [booked, setBooked] = useState<string>()
  const [actionError, setActionError] = useState<string>()

  async function accept(taskId: string, start: string, end: string) {
    setBusy(taskId)
    setActionError(undefined)
    setBooked(undefined)
    try {
      const e = await api.post<{ title: string; start: string }>('/insights/schedule-suggestions/accept', { taskId, start, end })
      setBooked(`Added “${e.title}” on ${formatDate(e.start, user.timezone)} at ${formatTime(e.start, user.timezone)}.`)
      reload()
    } catch (err) {
      setActionError(errorMessage(err))
      reload()
    } finally {
      setBusy(undefined)
    }
  }

  return (
    <Card>
      <CardHeader icon={CalendarCheck} title="When to work on your tasks" description={data?.note ?? 'Free time today and the next two days, sized to each task.'} />
      <div className="px-5 pb-5">
        {loading && !data ? (
          <div className="space-y-2">
            <Skeleton className="h-10 w-full" />
            <Skeleton className="h-10 w-full" />
          </div>
        ) : error && !data ? (
          <InlineAlert>{errorMessage(error)}</InlineAlert>
        ) : data && data.items.length > 0 ? (
          <ul className="divide-y divide-border rounded-lg border border-border">
            {data.items.map((s) => (
              <li key={s.taskId} className="flex flex-wrap items-center gap-3 px-3 py-2.5">
                <div className="min-w-0 flex-1">
                  <p className="text-[13px] font-medium">{s.title}</p>
                  <p className="text-xs text-fg-subtle">
                    {formatDate(s.start, user.timezone, { weekday: 'short', day: 'numeric', month: 'short' })} · {formatTime(s.start, user.timezone)}–{formatTime(s.end, user.timezone)} · {s.reason}
                  </p>
                </div>
                <Button size="sm" variant="secondary" icon={CalendarPlus} disabled={busy !== undefined} onClick={() => accept(s.taskId, s.start, s.end)}>
                  Book it
                </Button>
              </li>
            ))}
          </ul>
        ) : null}
        {data?.preferredPartOfDay && (
          <p className="mt-2 text-2xs text-fg-subtle">
            <Badge>Simple rule</Badge> Prefers the {data.preferredPartOfDay.toLowerCase()}, when you’ve finished most tasks lately.
          </p>
        )}
        <div className="mt-2 space-y-2">
          {booked && <InlineAlert tone="success">{booked}</InlineAlert>}
          {actionError && <InlineAlert>{actionError}</InlineAlert>}
        </div>
      </div>
    </Card>
  )
}

/** "What if I spent X% less on Y?" from the last three complete months of the user's own spending. */
export function WhatIfCard() {
  const [category, setCategory] = useState('')
  const [change, setChange] = useState('-20')
  const [result, setResult] = useState<WhatIf>()
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)

  async function run(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(undefined)
    setResult(undefined)
    try {
      setResult(await api.get<WhatIf>(`/insights/what-if?category=${encodeURIComponent(category.trim())}&changePercent=${Number(change)}`))
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  const saving = result ? -result.monthlyDifferenceMinor : 0
  return (
    <Card>
      <CardHeader icon={Calculator} title="What if…" description="See what changing a spending category would mean, based on your last three complete months." />
      <form onSubmit={run} className="flex flex-wrap items-end gap-3 px-5 pb-4">
        <Field label="Category" htmlFor="whatif-category">
          <Input id="whatif-category" value={category} maxLength={60} required placeholder="e.g. Dining" onChange={(e) => setCategory(e.target.value)} className="w-44" />
        </Field>
        <Field label="Change (%)" htmlFor="whatif-change">
          <Input id="whatif-change" type="number" min={-100} max={200} step={5} required value={change} onChange={(e) => setChange(e.target.value)} className="w-28" />
        </Field>
        <Button type="submit" variant="secondary" disabled={busy || !category.trim()}>
          Work it out
        </Button>
      </form>
      <div className="px-5 pb-5" aria-live="polite">
        {error && <InlineAlert>{error}</InlineAlert>}
        {result && (
          <div className="rounded-lg border border-border bg-surface-hover/40 p-3 text-[13px]">
            <p>
              You spend about <strong>{formatINR(result.averageMonthlyMinor, { whole: true })}</strong> a month on {result.category} (average of {result.months}{' '}
              {result.months === 1 ? 'month' : 'months'}).
            </p>
            <p className="mt-1">
              Spending {Math.abs(result.changePercent)}% {result.changePercent < 0 ? 'less' : 'more'} would{' '}
              {saving >= 0 ? 'save' : 'cost'} about <strong>{formatINR(Math.abs(result.monthlyDifferenceMinor), { whole: true })}</strong> a month, or{' '}
              <strong>{formatINR(Math.abs(result.yearlyDifferenceMinor), { whole: true })}</strong> a year.
            </p>
          </div>
        )}
      </div>
    </Card>
  )
}
