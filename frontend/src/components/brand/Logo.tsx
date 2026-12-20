import clsx from 'clsx'

/** NOVA mark: a four-point star inside a rounded square. */
export function LogoMark({ className }: { className?: string }) {
  return (
    <svg viewBox="0 0 32 32" className={clsx('shrink-0', className)} aria-hidden>
      <rect width="32" height="32" rx="8" fill="var(--nova-fg)" />
      <path d="M16 6.5c.6 4.9 4.6 8.9 9.5 9.5-4.9.6-8.9 4.6-9.5 9.5-.6-4.9-4.6-8.9-9.5-9.5 4.9-.6 8.9-4.6 9.5-9.5Z" fill="var(--nova-bg)" />
      <circle cx="23.5" cy="8.5" r="1.6" fill="var(--nova-accent)" />
    </svg>
  )
}

export function Logo({ collapsed = false }: { collapsed?: boolean }) {
  return (
    <span className="flex items-center gap-2.5">
      <LogoMark className="size-7" />
      {!collapsed && <span className="text-[15px] font-semibold tracking-[0.14em] text-fg">NOVA</span>}
    </span>
  )
}
