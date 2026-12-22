import { CalendarPlus, FilePlus2, LogOut, Menu, MessageCircleHeart, Moon, Plus, Search, Settings, Sun, SquareCheck, User } from 'lucide-react'
import { Link, useNavigate } from 'react-router'
import { useAuth, useSession } from '../../app/session'
import { useTheme } from '../../theme/ThemeProvider'
import { initialsOf } from '../../lib/format'
import { Avatar, Button, IconButton, Kbd } from '../ui/primitives'
import { NotificationBell } from '../../features/notifications/NotificationBell'
import { Popover } from './Popover'
import { TourMenuItem } from '../../features/onboarding/TourMenuItem'

const quickActions = [
  { label: 'New task', icon: SquareCheck, to: '/tasks', tint: 'bg-lavender text-lavender-ink' },
  { label: 'New event', icon: CalendarPlus, to: '/calendar', tint: 'bg-sky text-sky-ink' },
  { label: 'Upload document', icon: FilePlus2, to: '/documents', tint: 'bg-peach text-peach-ink' },
]

export function TopBar({ onOpenSearch, onOpenMobileNav }: { onOpenSearch: () => void; onOpenMobileNav: () => void }) {
  const { resolved, toggle } = useTheme()
  const { user } = useSession()
  const { logout } = useAuth()
  const navigate = useNavigate()

  return (
    <header className="sticky top-0 z-20 flex h-16 items-center gap-2 bg-bg/80 px-4 backdrop-blur-md sm:px-6 lg:px-8">
      <IconButton icon={Menu} label="Open navigation" onClick={onOpenMobileNav} className="lg:hidden" />

      <button
        type="button"
        onClick={onOpenSearch}
        className="flex h-10 w-full min-w-0 max-w-md items-center gap-2.5 rounded-full border border-border bg-surface px-4 text-sm text-fg-faint transition-[border-color,box-shadow] hover:border-accent/30 hover:shadow-card"
      >
        <Search className="size-4" aria-hidden />
        <span className="flex-1 truncate text-left">Search NOVA…</span>
        <span className="hidden sm:inline">
          <Kbd>Ctrl K</Kbd>
        </span>
      </button>

      <div className="ml-auto flex items-center gap-1.5">
        <Popover
          trigger={({ open, toggle: t, id }) => (
            <span className="hidden sm:block">
              <Button variant="secondary" icon={Plus} onClick={t} aria-expanded={open} aria-controls={id} aria-haspopup="menu">
                New
              </Button>
            </span>
          )}
          className="w-56 p-1.5"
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
                    className="flex w-full items-center gap-3 rounded-xl px-2.5 py-2 text-left text-sm font-medium text-fg hover:bg-surface-hover"
                  >
                    <span className={`flex size-7 items-center justify-center rounded-[10px] ${a.tint}`}>
                      <a.icon className="size-4" aria-hidden />
                    </span>
                    {a.label}
                  </button>
                </li>
              ))}
            </ul>
          )}
        </Popover>

        <span className="hidden md:block">
          <Button variant="soft" icon={MessageCircleHeart} onClick={() => navigate('/assistant')} className="bg-pink text-pink-ink hover:bg-pink/80">
            Ask NOVA
          </Button>
        </span>

        <NotificationBell />

        <IconButton icon={resolved === 'dark' ? Sun : Moon} label={resolved === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'} onClick={toggle} />

        <Popover
          trigger={({ open, toggle: t, id }) => (
            <button type="button" onClick={t} aria-expanded={open} aria-controls={id} aria-label={`${initialsOf(user.displayName)}, account menu`} className="ml-1 rounded-full transition-transform hover:scale-105">
              <Avatar name={user.displayName} />
            </button>
          )}
          className="w-64 p-1.5"
        >
          {(close) => (
            <div>
              <div className="px-3 py-2.5">
                <p className="font-display text-sm font-bold">{user.displayName}</p>
                <p className="text-2xs text-fg-subtle">{user.email}</p>
              </div>
              <div className="my-1 h-px bg-border" />
              {[
                { label: 'Profile', icon: User, to: '/settings' },
                { label: 'Settings', icon: Settings, to: '/settings' },
              ].map((i) => (
                <Link key={i.label} to={i.to} onClick={close} className="flex items-center gap-2.5 rounded-xl px-3 py-2 text-sm hover:bg-surface-hover">
                  <i.icon className="size-4 text-fg-subtle" aria-hidden />
                  {i.label}
                </Link>
              ))}
              <TourMenuItem onDone={close} />
              <div className="my-1 h-px bg-border" />
              <button
                type="button"
                onClick={() => {
                  close()
                  logout()
                }}
                className="flex w-full items-center gap-2.5 rounded-xl px-3 py-2 text-sm text-fg hover:bg-surface-hover"
              >
                <LogOut className="size-4 text-fg-subtle" aria-hidden />
                Sign out
              </button>
            </div>
          )}
        </Popover>
      </div>
    </header>
  )
}
