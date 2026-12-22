import { CalendarPlus, X } from 'lucide-react'
import { motion } from 'motion/react'
import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { useSession } from '../../app/session'
import { useNova } from '../../components/nova/nova-context'
import { Button, IconButton, InlineAlert, Skeleton } from '../../components/ui/primitives'
import { useToast } from '../../components/ui/toast-context'
import { api, errorMessage } from '../../lib/api'
import { formatDate, formatTime } from '../../lib/format'
import type { ScheduleSuggestions } from '../../lib/types'

/**
 * "Help me organise my day": real suggestions from the scheduling service (free time sized to each open task).
 * These are suggestions only: nothing goes on the calendar until the person taps "Book it".
 */
export function OrganiseDay({ onClose }: { onClose: () => void }) {
  const { user } = useSession()
  const nova = useNova()
  const toast = useToast()
  const [data, setData] = useState<ScheduleSuggestions>()
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState<string>()

  useEffect(() => {
    let alive = true
    const done = nova.busy('thinking', 'Looking for good times for your tasks…')
    api
      .get<ScheduleSuggestions>('/insights/schedule-suggestions')
      .then((d) => alive && setData(d))
      .catch((e) => alive && setError(errorMessage(e)))
      .finally(done)
    return () => {
      alive = false
      done()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- load once when opened
  }, [])

  async function book(taskId: string, start: string, end: string) {
    setBusy(taskId)
    try {
      const e = await api.post<{ title: string; start: string }>('/insights/schedule-suggestions/accept', { taskId, start, end })
      setData((d) => d && { ...d, items: d.items.filter((s) => s.taskId !== taskId) })
      toast.show({ title: 'Booked!', description: `“${e.title}” is on your calendar, ${formatDate(e.start, user.timezone, { weekday: 'short' })} at ${formatTime(e.start, user.timezone)}.`, tone: 'success', calmTitle: 'Added to your calendar.', mood: 'proud' })
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(undefined)
    }
  }

  return (
    <motion.section
      initial={{ opacity: 0, height: 0 }}
      animate={{ opacity: 1, height: 'auto' }}
      transition={{ duration: 0.35, ease: [0.22, 1, 0.36, 1] }}
      className="overflow-hidden"
      aria-label="Suggested plan for your day"
    >
      <div className="mt-4 rounded-card border border-border bg-surface p-4 sm:p-5">
        <div className="flex items-start justify-between gap-3">
          <div>
            <h2 className="text-base font-extrabold">Here’s a plan I’d suggest</h2>
            <p className="mt-0.5 text-xs text-fg-subtle">{data?.note ?? 'Free time today and the next two days, sized to each task. Nothing is booked until you say so.'}</p>
          </div>
          <IconButton icon={X} label="Close plan" onClick={onClose} />
        </div>
        <div className="mt-3">
          {!data && !error ? (
            <div className="space-y-2">
              <Skeleton className="h-14 w-full" />
              <Skeleton className="h-14 w-full" />
            </div>
          ) : error ? (
            <InlineAlert>{error}</InlineAlert>
          ) : data && data.items.length ? (
            <ul className="space-y-2">
              {data.items.map((s) => (
                <li key={s.taskId} className="flex flex-wrap items-center gap-3 rounded-2xl bg-lavender/45 px-4 py-3">
                  <div className="w-16 shrink-0 font-display text-sm font-extrabold text-lavender-ink tabular">{formatTime(s.start, user.timezone)}</div>
                  <div className="min-w-0 flex-1">
                    <p className="text-sm font-semibold text-fg">{s.title}</p>
                    <p className="text-xs text-fg-subtle">
                      {formatDate(s.start, user.timezone, { weekday: 'short', day: 'numeric', month: 'short' })}, until {formatTime(s.end, user.timezone)} · {s.reason}
                    </p>
                  </div>
                  <Button size="sm" variant="secondary" icon={CalendarPlus} disabled={busy !== undefined} onClick={() => book(s.taskId, s.start, s.end)}>
                    Book it
                  </Button>
                </li>
              ))}
            </ul>
          ) : (
            <p className="text-sm text-fg-muted">
              Nothing to slot in right now: either your open tasks are already planned, or there’s no free time left in your working hours. <Link to="/tasks" className="font-semibold text-accent underline underline-offset-2">Review tasks</Link>
            </p>
          )}
        </div>
      </div>
    </motion.section>
  )
}
