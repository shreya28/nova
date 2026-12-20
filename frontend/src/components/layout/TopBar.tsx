import { Bell, CalendarPlus, FilePlus2, LogOut, Menu, Moon, Plus, Search, Settings, Sparkles, Sun, SquareCheck, User } from 'lucide-react'
import { Link, useNavigate } from 'react-router'
import { useSession } from '../../app/session'
import { useTheme } from '../../theme/ThemeProvider'
import { Avatar, Button, Dot, IconButton, Kbd } from '../ui/primitives'
import { Popover } from './Popover'

const quickActions = [
  { label: 'New task', icon: SquareCheck, to: '/tasks' },
  { label: 'New event', icon: CalendarPlus, to: '/calendar' },
  { label: 'Upload document', icon: FilePlus2, to: '/documents' },
]

const sampleNotifications = [
  { id: 1, title: 'Electricity bill due in 3 days', meta: 'Finance · 2h ago', tone: 'warning' as const },
  { id: 2, title: 'Two events overlap on Thursday', meta: 'Schedule Agent · 5h ago', tone: 'danger' as const },
  { id: 3, title: 'Weekly briefing is ready', meta: 'NOVA · Yesterday', tone: 'accent' as const },
]

export function TopBar({ onOpenSearch, onOpenMobileNav }: { onOpenSearch: () => void; onOpenMobileNav: () => void }) {
  const { resolved, toggle } = useTheme()
  const { user } = useSession()
  const navigate = useNavigate()

  return (
    <header className="sticky top-0 z-20 flex h-14 items-center gap-2 border-b border-border bg-bg/85 px-4 backdrop-blur-md sm:px-6">
      <IconButton icon={Menu} label="Open navigation" onClick={onOpenMobileNav} className="lg:hidden" />

      <button
        type="button"
        onClick={onOpenSearch}
        className="flex h-8 w-full min-w-0 max-w-sm items-center gap-2 rounded-lg border border-border bg-surface px-2.5 text-[13px] text-fg-subtle shadow-card transition-colors hover:border-border-strong"
      >
        <Search className="size-4" aria-hidden />
        <span className="flex-1 truncate text-left">Search NOVA…</span>
        <span className="hidden sm:inline">
          <Kbd>Ctrl K</Kbd>
        </span>
      </button>

      <div className="ml-auto flex items-center gap-1">
        <Popover
          trigger={({ open, toggle: t, id }) => (
            <span className="hidden sm:block">
              <Button variant="secondary" icon={Plus} onClick={t} aria-expanded={open} aria-controls={id} aria-haspopup="menu">
                New
              </Button>
            </span>
          )}
          className="w-52 p-1.5"
        >
          {(close) => (
            <ul role="menu" aria-label="Quick actions">
              {quickActions.map((a) => (
                <li key={a.label} role="none">
                  <button
                    role="menuitem"
                    type="button"
                    onClick={() => {
                      close()
                      navigate(a.to)
                    }}
                    className="flex w-full items-center gap-2.5 rounded-lg px-2.5 py-2 text-left text-[13px] text-fg hover:bg-surface-hover"
                  >
                    <a.icon className="size-4 text-fg-subtle" aria-hidden />
                    {a.label}
                  </button>
                </li>
              ))}
            </ul>
          )}
        </Popover>

        <span className="hidden md:block">
          <Button variant="ghost" icon={Sparkles} onClick={() => navigate('/assistant')}>
            Ask NOVA
          </Button>
        </span>

        <Popover
          trigger={({ open, toggle: t, id }) => (
            <span className="relative">
              <IconButton icon={Bell} label="Notifications" onClick={t} aria-expanded={open} aria-controls={id} />
              <span className="pointer-events-none absolute top-1.5 right-1.5 size-1.5 rounded-full bg-accent ring-2 ring-bg" aria-hidden />
            </span>
          )}
          className="w-80"
        >
          {() => (
            <div>
              <div className="flex items-center justify-between border-b border-border px-4 py-3">
                <h2 className="text-[13px] font-semibold">Notifications</h2>
                <span className="text-2xs text-fg-subtle">Sample</span>
              </div>
              <ul className="p-1.5">
                {sampleNotifications.map((n) => (
                  <li key={n.id} className="flex gap-3 rounded-lg px-2.5 py-2.5 hover:bg-surface-hover">
                    <span className="mt-1.5">
                      <Dot tone={n.tone} />
                    </span>
                    <div>
                      <p className="text-[13px] text-fg">{n.title}</p>
                      <p className="text-2xs text-fg-subtle">{n.meta}</p>
                    </div>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </Popover>

        <IconButton icon={resolved === 'dark' ? Sun : Moon} label={resolved === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'} onClick={toggle} />

        <Popover
          trigger={({ open, toggle: t, id }) => (
            <button type="button" onClick={t} aria-expanded={open} aria-controls={id} aria-label="Account menu" className="ml-1 rounded-full">
              <Avatar name={user.displayName} />
            </button>
          )}
          className="w-60 p-1.5"
        >
          {(close) => (
            <div>
              <div className="px-2.5 py-2">
                <p className="text-[13px] font-medium">{user.displayName}</p>
                <p className="text-2xs text-fg-subtle">{user.email}</p>
              </div>
              <div className="my-1 h-px bg-border" />
              {[
                { label: 'Profile', icon: User, to: '/settings' },
                { label: 'Settings', icon: Settings, to: '/settings' },
              ].map((i) => (
                <Link key={i.label} to={i.to} onClick={close} className="flex items-center gap-2.5 rounded-lg px-2.5 py-2 text-[13px] hover:bg-surface-hover">
                  <i.icon className="size-4 text-fg-subtle" aria-hidden />
                  {i.label}
                </Link>
              ))}
              <button type="button" disabled className="flex w-full items-center gap-2.5 rounded-lg px-2.5 py-2 text-[13px] text-fg-subtle" title="Sign-in arrives in Phase 2">
                <LogOut className="size-4" aria-hidden />
                Sign out
              </button>
            </div>
          )}
        </Popover>
      </div>
    </header>
  )
}
