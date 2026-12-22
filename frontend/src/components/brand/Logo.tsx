import clsx from 'clsx'

/** NOVA mark: Nova's face (static) — the same character as the animated companion. */
export function LogoMark({ className }: { className?: string }) {
  return (
    <svg viewBox="0 0 40 40" className={clsx('shrink-0', className)} aria-hidden>
      <defs>
        <radialGradient id="nova-logo-body" cx="40%" cy="30%" r="80%">
          <stop offset="0%" stopColor="#F4EEFF" />
          <stop offset="55%" stopColor="#D2C3FF" />
          <stop offset="100%" stopColor="#FFC0D6" />
        </radialGradient>
      </defs>
      <path d="M20 4.5 Q20.5 1.5 23 0.8" stroke="#B9A8FF" strokeWidth="1.6" strokeLinecap="round" fill="none" />
      <path d="M24 -1.2 q.7 2.5 3.2 3.2 q-2.5 .7 -3.2 3.2 q-.7 -2.5 -3.2 -3.2 q2.5 -.7 3.2 -3.2Z" fill="#FFD25E" transform="translate(0 2)" />
      <path d="M20 7 C31 7 37 14 37.4 23 C37.8 33 31 39 20 39 C9 39 2.2 33 2.6 23 C3 14 9 7 20 7Z" fill="url(#nova-logo-body)" />
      <ellipse cx="14" cy="22.5" rx="2.6" ry="3.2" fill="#29283A" />
      <ellipse cx="26" cy="22.5" rx="2.6" ry="3.2" fill="#29283A" />
      <circle cx="15" cy="21.2" r="1" fill="#fff" />
      <circle cx="27" cy="21.2" r="1" fill="#fff" />
      <ellipse cx="10" cy="27" rx="2.4" ry="1.4" fill="#FF8FB1" opacity="0.55" />
      <ellipse cx="30" cy="27" rx="2.4" ry="1.4" fill="#FF8FB1" opacity="0.55" />
      <path d="M17.5 27.5 Q20 30.5 22.5 27.5" stroke="#29283A" strokeWidth="1.4" strokeLinecap="round" fill="none" />
    </svg>
  )
}

export function Logo({ collapsed = false }: { collapsed?: boolean }) {
  return (
    <span className="flex items-center gap-2">
      <LogoMark className="size-8" />
      {!collapsed && <span className="font-display text-[19px] font-black tracking-wide text-fg">NOVA</span>}
    </span>
  )
}
