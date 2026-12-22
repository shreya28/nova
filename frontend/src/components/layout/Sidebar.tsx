import clsx from 'clsx'
import { motion } from 'motion/react'
import { ChevronsLeft, ChevronsRight, X } from 'lucide-react'
import { NavLink, useLocation } from 'react-router'
import { footerNav, navSections, type NavItem } from '../../app/navigation'
import { Logo } from '../brand/Logo'
import { Avatar } from '../ui/primitives'
import { tintClasses } from '../ui/tints'
import { useSession } from '../../app/session'
import { SidebarCompanion } from '../nova/SidebarCompanion'

interface SidebarProps {
  collapsed: boolean
  onToggleCollapsed: () => void
  mobileOpen: boolean
  onCloseMobile: () => void
}

function isActivePath(item: NavItem, pathname: string) {
  return item.path === '/' ? pathname === '/' : pathname === item.path || pathname.startsWith(item.path + '/')
}

function NavEntry({ item, collapsed, onNavigate, active }: { item: NavItem; collapsed: boolean; onNavigate: () => void; active: boolean }) {
  const Icon = item.icon
  const t = tintClasses[item.tint]
  return (
    <li className="relative">
      {active && <motion.span layoutId="nav-active" className="absolute inset-0 rounded-2xl bg-surface shadow-card ring-1 ring-border" transition={{ type: 'spring', stiffness: 420, damping: 34 }} aria-hidden />}
      <NavLink
        to={item.path}
        end={item.path === '/'}
        onClick={onNavigate}
        title={collapsed ? `${item.label}: ${item.description}` : item.description}
        className={clsx(
          'group relative flex h-10 items-center gap-3 rounded-2xl px-2 text-sm transition-colors',
          collapsed && 'justify-center px-0',
          active ? 'font-bold text-fg' : 'font-medium text-fg-muted hover:bg-surface-hover/70 hover:text-fg',
        )}
      >
        <span
          className={clsx(
            'flex size-7 shrink-0 items-center justify-center rounded-[10px] transition-[background-color,color,transform] duration-200 group-hover:scale-105',
            active ? clsx(t.bg, t.ink) : 'text-fg-faint group-hover:text-fg-muted',
          )}
        >
          <Icon className="size-[17px]" strokeWidth={2.2} aria-hidden />
        </span>
        {collapsed ? <span className="sr-only">{item.label}</span> : <span className="truncate">{item.label}</span>}
      </NavLink>
    </li>
  )
}

export function Sidebar({ collapsed, onToggleCollapsed, mobileOpen, onCloseMobile }: SidebarProps) {
  const { user } = useSession()
  const { pathname } = useLocation()
  // On mobile the drawer always shows labels.
  const isCollapsed = collapsed && !mobileOpen

  return (
    <>
      {mobileOpen && <div className="fixed inset-0 z-30 bg-fg/25 backdrop-blur-[2px] lg:hidden" onClick={onCloseMobile} aria-hidden />}
      <aside
        aria-label="Primary"
        className={clsx(
          'fixed inset-y-0 left-0 z-40 flex flex-col bg-bg transition-[width,transform] duration-300 ease-[var(--ease-soft)] lg:sticky lg:top-0 lg:h-dvh lg:translate-x-0',
          isCollapsed ? 'w-[76px]' : 'w-[264px]',
          mobileOpen ? 'translate-x-0 shadow-pop' : '-translate-x-full',
        )}
      >
        <div className={clsx('flex h-16 items-center', isCollapsed ? 'justify-center' : 'justify-between px-5')}>
          <NavLink to="/" aria-label="NOVA home" onClick={onCloseMobile}>
            <Logo collapsed={isCollapsed} />
          </NavLink>
          <button type="button" onClick={onCloseMobile} aria-label="Close navigation" className="rounded-full p-1.5 text-fg-subtle hover:bg-surface-hover hover:text-fg lg:hidden">
            <X className="size-4" />
          </button>
        </div>

        <nav className="flex-1 overflow-y-auto px-3 pb-3">
          {navSections.map((section, i) => (
            <div key={section.title ?? i} className={i > 0 ? 'mt-6' : 'mt-1'}>
              {section.title &&
                (isCollapsed ? (
                  <div className="mx-auto mb-2 h-px w-6 bg-border-strong" aria-hidden />
                ) : (
                  <p className="mb-1.5 px-3 font-display text-xs font-bold text-fg-faint">{section.title}</p>
                ))}
              <ul className="space-y-0.5" aria-label={section.title ?? 'Main'}>
                {section.items.map((item) => (
                  <NavEntry key={item.path} item={item} collapsed={isCollapsed} onNavigate={onCloseMobile} active={isActivePath(item, pathname)} />
                ))}
              </ul>
            </div>
          ))}
        </nav>

        <div className="px-3 pb-3">
          {!isCollapsed && <SidebarCompanion onNavigate={onCloseMobile} />}
          <ul className="mt-2 space-y-0.5">
            {footerNav.map((item) => (
              <NavEntry key={item.path} item={item} collapsed={isCollapsed} onNavigate={onCloseMobile} active={isActivePath(item, pathname)} />
            ))}
          </ul>
          <div className={clsx('mt-2 flex items-center gap-2.5 rounded-2xl p-2', isCollapsed && 'justify-center')}>
            <Avatar name={user.displayName} />
            {!isCollapsed && (
              <div className="min-w-0 flex-1">
                <p className="truncate text-sm font-bold text-fg">{user.displayName}</p>
                <p className="truncate text-2xs text-fg-subtle">{user.email}</p>
              </div>
            )}
          </div>
          <button
            type="button"
            onClick={onToggleCollapsed}
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
            className={clsx('mt-1 hidden h-9 w-full items-center gap-2 rounded-2xl px-3 text-xs font-semibold text-fg-faint hover:bg-surface-hover hover:text-fg lg:flex', isCollapsed && 'justify-center px-0')}
          >
            {collapsed ? <ChevronsRight className="size-4" aria-hidden /> : <ChevronsLeft className="size-4" aria-hidden />}
            {!isCollapsed && 'Collapse'}
          </button>
        </div>
      </aside>
    </>
  )
}
