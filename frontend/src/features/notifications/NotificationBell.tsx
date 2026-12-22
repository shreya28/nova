import clsx from 'clsx'
import { Bell, CheckCheck, Moon } from 'lucide-react'
import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router'
import { useSession } from '../../app/session'
import { Popover } from '../../components/layout/Popover'
import { IconButton } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatDate, formatTime } from '../../lib/format'
import type { Inbox, NovaNotification } from '../../lib/types'
import { useApi } from '../../lib/useApi'

const POLL_MS = 60_000

/** In-app notifications only: NOVA never sends email, SMS or push messages. Checks for new ones every minute. */
export function NotificationBell() {
  const { user } = useSession()
  const inbox = useApi<Inbox>('/notifications')
  const navigate = useNavigate()
  const [error, setError] = useState<string>()
  const { reload } = inbox

  useEffect(() => {
    const t = setInterval(() => {
      if (document.visibilityState === 'visible') reload()
    }, POLL_MS)
    return () => clearInterval(t)
  }, [reload])

  const unread = inbox.data?.unread ?? 0

  async function open(n: NovaNotification, close: () => void) {
    setError(undefined)
    try {
      if (!n.read) {
        await api.post(`/notifications/${n.id}/read`)
        inbox.setData((p) => p && { ...p, unread: Math.max(0, p.unread - 1), items: p.items.map((x) => (x.id === n.id ? { ...x, read: true } : x)) })
      }
      if (n.link) {
        close()
        navigate(n.link)
      }
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function readAll() {
    setError(undefined)
    try {
      await api.post('/notifications/read-all')
      inbox.setData((p) => p && { ...p, unread: 0, items: p.items.map((x) => ({ ...x, read: true })) })
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <Popover
      trigger={({ open: isOpen, toggle, id }) => (
        <span className="relative">
          <IconButton icon={Bell} label={unread > 0 ? `Notifications, ${unread} unread` : 'Notifications'} onClick={toggle} aria-expanded={isOpen} aria-controls={id} />
          {unread > 0 && (
            <span aria-hidden className="pointer-events-none absolute right-1 top-1 grid min-w-4 place-items-center rounded-full bg-danger px-1 text-[10px] font-semibold leading-4 text-white">
              {unread > 9 ? '9+' : unread}
            </span>
          )}
        </span>
      )}
      className="w-80"
    >
      {(close) => (
        <div>
          <div className="flex items-center border-b border-border px-4 py-3">
            <h2 className="text-[13px] font-semibold">Notifications</h2>
            {unread > 0 && (
              <button type="button" onClick={readAll} className="ml-auto flex items-center gap-1 text-xs text-fg-subtle hover:text-fg">
                <CheckCheck className="size-3.5" aria-hidden />
                Mark all read
              </button>
            )}
          </div>
          {error && <p className="px-4 pt-2 text-xs text-danger">{error}</p>}
          {inbox.error && !inbox.data ? (
            <p className="px-4 py-6 text-center text-xs text-danger">{errorMessage(inbox.error)}</p>
          ) : !inbox.data ? (
            <p className="px-4 py-6 text-center text-xs text-fg-subtle">Loading…</p>
          ) : inbox.data.items.length === 0 ? (
            <p className="px-4 py-6 text-center text-xs text-fg-subtle">No notifications yet. Automations and reminders you set up will show here.</p>
          ) : (
            <ul className="max-h-96 divide-y divide-border overflow-y-auto">
              {inbox.data.items.map((n) => (
                <li key={n.id}>
                  <button type="button" onClick={() => open(n, close)} className="flex w-full gap-2.5 px-4 py-3 text-left hover:bg-surface-hover">
                    <span aria-hidden className={clsx('mt-1.5 size-1.5 shrink-0 rounded-full', n.read ? 'bg-transparent' : 'bg-accent')} />
                    <span className="min-w-0 flex-1">
                      <span className={clsx('block text-[13px]', !n.read && 'font-medium')}>
                        {n.title}
                        {!n.read && <span className="sr-only"> (unread)</span>}
                      </span>
                      {n.body && <span className="mt-0.5 line-clamp-2 block text-xs text-fg-subtle">{n.body}</span>}
                      <span className="mt-0.5 block text-2xs text-fg-subtle">
                        {formatDate(n.deliveredAt, user.timezone)} {formatTime(n.deliveredAt, user.timezone)}
                      </span>
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          )}
          {(inbox.data?.heldForQuietHours ?? 0) > 0 && (
            <p className="flex items-center gap-1.5 border-t border-border px-4 py-2 text-2xs text-fg-subtle">
              <Moon className="size-3" aria-hidden />
              {inbox.data?.heldForQuietHours} held until your quiet hours end
            </p>
          )}
        </div>
      )}
    </Popover>
  )
}
