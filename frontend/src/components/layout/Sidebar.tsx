import clsx from 'clsx'
import { ChevronsLeft, ChevronsRight, X } from 'lucide-react'
import { NavLink } from 'react-router'
import { footerNav, navSections, type NavItem } from '../../app/navigation'
import { Logo } from '../brand/Logo'
import { Avatar } from '../ui/primitives'
import { useSession } from '../../app/session'

interface SidebarProps {
  collapsed: boolean
  onToggleCollapsed: () => void
  mobileOpen: boolean
  onCloseMobile: () => void
}

function NavEntry({ item, collapsed, onNavigate }: { item: NavItem; collapsed: boolean; onNavigate: () => void }) {
  const Icon = item.icon
  return (
    <li>
      <NavLink
        to={item.path}
        end={item.path === '/'}
        onClick={onNavigate}
        title={collapsed ? item.label : undefined}
        className={({ isActive }) =>
          clsx(
            'group flex h-8 items-center gap-2.5 rounded-lg px-2.5 text-[13px] transition-colors',
            collapsed && 'justify-center px-0',
            isActive ? 'bg-surface text-fg font-medium shadow-card ring-1 ring-border' : 'text-fg-muted hover:bg-surface-hover hover:text-fg',
          )
        }
      >
        {({ isActive }) => (
          <>
            <Icon className={clsx('size-4 shrink-0', isActive ? 'text-accent' : 'text-fg-subtle group-hover:text-fg-muted')} aria-hidden />
            {collapsed ? <span className="sr-only">{item.label}</span> : <span className="truncate">{item.label}</span>}
          </>
        )}
      </NavLink>
    </li>
  )
}

export function Sidebar({ collapsed, onToggleCollapsed, mobileOpen, onCloseMobile }: SidebarProps) {
  const { user } = useSession()
  // On mobile the drawer always shows labels.
  const isCollapsed = collapsed && !mobileOpen

  return (
    <>
      {mobileOpen && <div className="fixed inset-0 z-30 bg-black/30 backdrop-blur-[1px] lg:hidden" onClick={onCloseMobile} aria-hidden />}
      <aside
        aria-label="Primary"
        className={clsx(
          'fixed inset-y-0 left-0 z-40 flex flex-col border-r border-border bg-bg transition-[width,transform] duration-200 lg:sticky lg:top-0 lg:h-dvh lg:translate-x-0',
          isCollapsed ? 'w-[60px]' : 'w-[248px]',
          mobileOpen ? 'translate-x-0 shadow-pop' : '-translate-x-full',
        )}
      >
        <div className={clsx('flex h-14 items-center', isCollapsed ? 'justify-center' : 'justify-between px-4')}>
          <NavLink to="/" aria-label="NOVA home" onClick={onCloseMobile}>
            <Logo collapsed={isCollapsed} />
          </NavLink>
          <button type="button" onClick={onCloseMobile} aria-label="Close navigation" className="rounded-md p-1 text-fg-subtle hover:text-fg lg:hidden">
            <X className="size-4" />
          </button>
        </div>

        <nav className="flex-1 overflow-y-auto px-2.5 pb-3">
          {navSections.map((section, i) => (
            <div key={section.title ?? i} className={i > 0 ? 'mt-5' : 'mt-1'}>
              {section.title &&
                (isCollapsed ? (
                  <div className="mx-auto mb-2 h-px w-6 bg-border" aria-hidden />
                ) : (
                  <p id={`nav-${i}`} className="mb-1 px-2.5 text-2xs font-medium uppercase tracking-wider text-fg-subtle">
                    {section.title}
                  </p>
                ))}
              <ul className="space-y-0.5" aria-label={section.title ?? 'Main'}>
                {section.items.map((item) => (
                  <NavEntry key={item.path} item={item} collapsed={isCollapsed} onNavigate={onCloseMobile} />
                ))}
              </ul>
            </div>
          ))}
        </nav>

        <div className="border-t border-border px-2.5 py-2.5">
          <ul className="space-y-0.5">
            {footerNav.map((item) => (
              <NavEntry key={item.path} item={item} collapsed={isCollapsed} onNavigate={onCloseMobile} />
            ))}
          </ul>
          <div className={clsx('mt-2 flex items-center gap-2.5 rounded-lg p-1.5', isCollapsed && 'justify-center')}>
            <Avatar name={user.displayName} />
            {!isCollapsed && (
              <div className="min-w-0 flex-1">
                <p className="truncate text-[13px] font-medium text-fg">{user.displayName}</p>
                <p className="truncate text-2xs text-fg-subtle">{user.email}</p>
              </div>
            )}
          </div>
          <button
            type="button"
            onClick={onToggleCollapsed}
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
            className={clsx('mt-1 hidden h-8 w-full items-center gap-2 rounded-lg px-2.5 text-xs text-fg-subtle hover:bg-surface-hover hover:text-fg lg:flex', isCollapsed && 'justify-center px-0')}
          >
            {collapsed ? <ChevronsRight className="size-4" aria-hidden /> : <ChevronsLeft className="size-4" aria-hidden />}
            {!isCollapsed && 'Collapse'}
          </button>
        </div>
      </aside>
    </>
  )
}
