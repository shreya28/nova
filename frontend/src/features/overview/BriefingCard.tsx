import { RefreshCw, Sunrise } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'
import { useSession } from '../../app/session'
import { Card, IconButton, Skeleton } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatTime } from '../../lib/format'
import type { Briefing } from '../../lib/types'
import { useApi } from '../../lib/useApi'

/** Today's briefing, built from the user's own tasks, calendar and bills by fixed rules (no AI model writes it). */
export function BriefingCard() {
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

  if (error && !data) return null // The rest of the overview still works; the briefing is a convenience.

  return (
    <Card className="mt-5">
      <div className="flex items-start gap-3 p-4 sm:p-5">
        <span className="grid size-9 shrink-0 place-items-center rounded-lg bg-accent/10 text-accent">
          <Sunrise className="size-4.5" aria-hidden />
        </span>
        <div className="min-w-0 flex-1">
          <div className="flex items-center gap-2">
            <h2 className="text-[14px] font-semibold">Today’s briefing</h2>
            {data && <span className="text-2xs text-fg-subtle">updated {formatTime(data.generatedAt, user.timezone)}</span>}
          </div>
          {loading && !data ? (
            <div className="mt-2 space-y-1.5">
              <Skeleton className="h-4 w-3/4" />
              <Skeleton className="h-4 w-1/2" />
            </div>
          ) : data ? (
            <ul className="mt-1.5 space-y-1 text-[13px] text-fg-muted">
              {data.highlights.map((h) => (
                <li key={h} className="flex gap-2">
                  <span aria-hidden className="mt-2 size-1 shrink-0 rounded-full bg-fg-subtle" />
                  {h}
                </li>
              ))}
            </ul>
          ) : null}
          {refreshError && <p className="mt-1 text-xs text-danger">{refreshError}</p>}
          <p className="mt-2 text-2xs text-fg-subtle">
            Want this every morning? <Link to="/automations" className="text-accent underline underline-offset-2">Set up a daily briefing</Link>.
          </p>
        </div>
        <IconButton icon={RefreshCw} label="Refresh briefing" onClick={refresh} disabled={refreshing} className={refreshing ? 'animate-spin' : undefined} />
      </div>
    </Card>
  )
}
