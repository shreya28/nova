import { RefreshCw, Sun } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'
import { useSession } from '../../app/session'
import { IconButton, Skeleton } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatTime } from '../../lib/format'
import type { Briefing } from '../../lib/types'
import { useApi } from '../../lib/useApi'

/** Today's briefing, built from the person's own tasks, calendar and bills by fixed rules (no AI model writes it). */
export function BriefingCard({ className }: { className?: string }) {
  const { user } = useSession()
  const { data, error, loading, setData } = useApi<Briefing>('/briefings/today')
  const [refreshing, setRefreshing] = useState(false)
  const [refreshError, setRefreshError] = useState<string>()

  async function refresh() {
    setRefreshing(true)
    setRefreshError(undefined)
    try {
      const b = await api.get<Briefing>('/briefings/today?refresh=true')
      setData(() => b)
    } catch (e) {
      setRefreshError(errorMessage(e))
    } finally {
      setRefreshing(false)
    }
  }

  if (error && !data) return null // The rest of Home still works; the briefing is a convenience.

  return (
    <section className={className} aria-labelledby="briefing-title">
      <div className="h-full rounded-card bg-butter/70 p-5 dark:bg-butter/40">
        <div className="flex items-start gap-3">
          <span className="flex size-10 shrink-0 -rotate-6 items-center justify-center rounded-2xl bg-surface text-butter-ink shadow-card">
            <Sun className="size-5" strokeWidth={2.4} aria-hidden />
          </span>
          <div className="min-w-0 flex-1">
            <h2 id="briefing-title" className="text-base font-extrabold text-fg">
              Your little daily briefing
            </h2>
            {data && <p className="text-2xs text-fg-subtle">Put together at {formatTime(data.generatedAt, user.timezone)} from your tasks, calendar and bills</p>}
          </div>
          <IconButton icon={RefreshCw} label="Refresh briefing" onClick={refresh} disabled={refreshing} className={refreshing ? 'animate-spin' : undefined} />
        </div>
        {loading && !data ? (
          <div className="mt-4 space-y-2">
            <Skeleton className="h-4 w-3/4" />
            <Skeleton className="h-4 w-1/2" />
          </div>
        ) : data ? (
          <ul className="mt-4 space-y-2">
            {data.highlights.map((h) => (
              <li key={h} className="flex gap-2.5 text-sm text-fg">
                <span aria-hidden className="mt-[7px] size-2 shrink-0 rounded-full bg-butter-ink/60" />
                {h}
              </li>
            ))}
          </ul>
        ) : null}
        {refreshError && <p className="mt-2 text-xs text-danger">{refreshError}</p>}
        <p className="mt-4 text-xs text-fg-subtle">
          Want this every morning? <Link to="/automations" className="font-semibold text-butter-ink underline underline-offset-2">Set up a daily briefing</Link>
        </p>
      </div>
    </section>
  )
}
