import clsx from 'clsx'
import { motion } from 'motion/react'
import { LayoutGrid } from 'lucide-react'
import { NavLink, useLocation } from 'react-router'
import { mobileTabs, navItemFor } from '../../app/navigation'
import { tintClasses } from '../ui/tints'

/** Phone navigation: the five everyday places, plus "More" for everything else. */
export function MobileTabBar({ onOpenMore }: { onOpenMore: () => void }) {
  const { pathname } = useLocation()
  const tabs = mobileTabs.map(navItemFor)
  const inTabs = tabs.some((t) => (t.path === '/' ? pathname === '/' : pathname.startsWith(t.path)))

  return (
    <nav aria-label="Quick navigation" className="fixed inset-x-0 bottom-0 z-30 border-t border-border bg-surface/95 pb-[env(safe-area-inset-bottom)] backdrop-blur-md lg:hidden">
      <ul className="mx-auto flex max-w-lg items-stretch justify-around px-1">
        {tabs.map((item) => {
          const active = item.path === '/' ? pathname === '/' : pathname.startsWith(item.path)
          const Icon = item.icon
          const t = tintClasses[item.tint]
          return (
            <li key={item.path} className="flex-1">
              <NavLink to={item.path} end={item.path === '/'} className="flex flex-col items-center gap-0.5 py-2 text-2xs font-semibold" aria-label={item.label}>
                <span className="relative flex h-7 w-12 items-center justify-center">
                  {active && <motion.span layoutId="tab-active" className={clsx('absolute inset-0 rounded-full', t.bg)} transition={{ type: 'spring', stiffness: 420, damping: 32 }} aria-hidden />}
                  <Icon className={clsx('relative size-5', active ? t.ink : 'text-fg-faint')} strokeWidth={2.2} aria-hidden />
                </span>
                <span className={active ? 'text-fg' : 'text-fg-faint'}>{item.short}</span>
              </NavLink>
            </li>
          )
        })}
        <li className="flex-1">
          <button type="button" onClick={onOpenMore} className="flex w-full flex-col items-center gap-0.5 py-2 text-2xs font-semibold" aria-label="More places">
            <span className={clsx('flex h-7 w-12 items-center justify-center rounded-full', !inTabs && 'bg-lavender')}>
              <LayoutGrid className={clsx('size-5', !inTabs ? 'text-lavender-ink' : 'text-fg-faint')} strokeWidth={2.2} aria-hidden />
            </span>
            <span className={!inTabs ? 'text-fg' : 'text-fg-faint'}>More</span>
          </button>
        </li>
      </ul>
    </nav>
  )
}
