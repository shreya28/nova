import clsx from 'clsx'
import { motion, useReducedMotion, type TargetAndTransition } from 'motion/react'
import { useId, type ReactNode } from 'react'
import { moodLabel, type NovaMood } from './moods'

export type { NovaMood } from './moods'

/**
 * Nova, the companion: a small mochi-shaped star creature with a spark on top.
 * Every mood is a real UI state chosen by the caller from app data (see useNovaMood); Nova never pretends to work.
 */
const INK = '#29283A'

/** Whole-body movement for each mood. Reduced motion turns all of it off. */
const bodyMotion: Record<NovaMood, TargetAndTransition> = {
  happy: { y: [0, -6, 0], rotate: 0, transition: { duration: 4.5, repeat: Infinity, ease: 'easeInOut' } },
  thinking: { y: [0, -4, 0], rotate: [0, 4, 0], transition: { duration: 3.2, repeat: Infinity, ease: 'easeInOut' } },
  working: { y: [0, -3, 0], rotate: 0, transition: { duration: 1.1, repeat: Infinity, ease: 'easeInOut' } },
  excited: { y: [0, -14, 0, -8, 0], rotate: [0, -4, 4, 0, 0], transition: { duration: 1.4, repeat: Infinity, repeatDelay: 0.6, ease: 'easeOut' } },
  sleepy: { y: [0, 3, 0], rotate: -6, transition: { duration: 6, repeat: Infinity, ease: 'easeInOut' } },
  confused: { y: [0, -3, 0], rotate: -9, transition: { duration: 3.5, repeat: Infinity, ease: 'easeInOut' } },
  supportive: { y: [0, -5, 0], rotate: 0, transition: { duration: 5, repeat: Infinity, ease: 'easeInOut' } },
  proud: { y: [0, -8, 0], rotate: 0, scale: [1, 1.04, 1], transition: { duration: 2.6, repeat: Infinity, ease: 'easeInOut' } },
  error: { x: [0, -3, 3, -2, 0], y: 0, rotate: 0, transition: { duration: 0.5, repeat: 1 } },
}

function Eye({ cx, mood, side }: { cx: number; mood: NovaMood; side: 'l' | 'r' }) {
  const cy = 61
  if (mood === 'sleepy') return <path d={`M${cx - 6} ${cy} q6 5 12 0`} stroke={INK} strokeWidth="3" strokeLinecap="round" fill="none" />
  if (mood === 'proud') return <path d={`M${cx - 6} ${cy + 2} q6 -8 12 0`} stroke={INK} strokeWidth="3.2" strokeLinecap="round" fill="none" />
  if (mood === 'excited') {
    // Sparkle eyes.
    return <path d={`M${cx} ${cy - 8} q1.6 6.4 8 8 q-6.4 1.6 -8 8 q-1.6 -6.4 -8 -8 q6.4 -1.6 8 -8Z`} fill={INK} />
  }
  const ry = mood === 'working' ? 6.2 : mood === 'confused' && side === 'l' ? 9.6 : 8.4
  const rx = mood === 'confused' && side === 'l' ? 7.6 : 6.8
  // Thinking looks up and to the side.
  const dx = mood === 'thinking' ? 1.8 : 0
  const dy = mood === 'thinking' ? -2.4 : 0
  return (
    <g className="animate-blink" style={{ transformBox: 'fill-box', transformOrigin: 'center', animationDelay: side === 'r' ? '0.02s' : '0s' }}>
      <ellipse cx={cx + dx} cy={cy + dy} rx={rx} ry={ry} fill={INK} />
      <circle cx={cx + dx + 2.4} cy={cy + dy - 3.2} r="2.7" fill="#fff" />
      <circle cx={cx + dx - 2.2} cy={cy + dy + 3.2} r="1.2" fill="#fff" opacity="0.85" />
    </g>
  )
}

function Brows({ mood }: { mood: NovaMood }) {
  if (mood === 'error') {
    return (
      <g stroke={INK} strokeWidth="2.4" strokeLinecap="round">
        <path d="M40 49 l9 -3" />
        <path d="M80 49 l-9 -3" />
      </g>
    )
  }
  if (mood === 'supportive') {
    return (
      <g stroke={INK} strokeWidth="2.2" strokeLinecap="round" fill="none" opacity="0.75">
        <path d="M38 48 q5 -3 10 -1" />
        <path d="M82 48 q-5 -3 -10 -1" />
      </g>
    )
  }
  if (mood === 'confused') return <path d="M70 47 q5 -3 10 0" stroke={INK} strokeWidth="2.2" strokeLinecap="round" fill="none" />
  return null
}

function Mouth({ mood }: { mood: NovaMood }) {
  switch (mood) {
    case 'happy':
    case 'excited':
    case 'proud':
      return (
        <g>
          <path d="M51 74 Q60 88 69 74 Z" fill={INK} />
          <path d="M55 80.5 Q60 85 65 80.5 Q60 78.5 55 80.5Z" fill="#FF8FB1" />
        </g>
      )
    case 'thinking':
      return <ellipse cx="63" cy="78" rx="2.6" ry="2.2" fill={INK} />
    case 'working':
      return <path d="M55 77 q5 2.5 10 0" stroke={INK} strokeWidth="2.6" strokeLinecap="round" fill="none" />
    case 'sleepy':
      return <ellipse cx="60" cy="79" rx="2.4" ry="3" fill={INK} />
    case 'confused':
      return <path d="M52 79 q4 -4 8 0 t8 0" stroke={INK} strokeWidth="2.6" strokeLinecap="round" fill="none" />
    case 'error':
      return <path d="M53 81 q3.5 -3.5 7 0 t7 0" stroke={INK} strokeWidth="2.6" strokeLinecap="round" fill="none" />
    default:
      return <path d="M53 76 Q60 83 67 76" stroke={INK} strokeWidth="2.8" strokeLinecap="round" fill="none" />
  }
}

/** Little extras that make each mood readable at a glance. */
function Accessory({ mood, still }: { mood: NovaMood; still: boolean }) {
  const loop = (d: number, delay = 0) => (still ? undefined : { duration: d, repeat: Infinity, delay, ease: 'easeInOut' as const })
  switch (mood) {
    case 'thinking':
      return (
        <g fill="var(--nova-lavender-ink)">
          {[0, 1, 2].map((i) => (
            <motion.circle key={i} cx={96 + i * 7} cy={36 - i * 6} r={2.4 + i * 0.8} animate={still ? undefined : { opacity: [0.25, 1, 0.25] }} transition={loop(1.2, i * 0.2)} />
          ))}
        </g>
      )
    case 'working':
      return (
        <g stroke="var(--nova-lavender-ink)" strokeWidth="2.4" strokeLinecap="round" opacity="0.8">
          <motion.path d="M100 52 h8 M102 62 h10 M100 72 h7" animate={still ? undefined : { x: [0, 4, 0], opacity: [0.3, 0.9, 0.3] }} transition={loop(0.9)} />
        </g>
      )
    case 'sleepy':
      return (
        <g fill="var(--nova-lavender-ink)" fontFamily="var(--font-display)" fontWeight="800">
          <motion.text x="92" y="38" fontSize="12" animate={still ? undefined : { y: [0, -6, 0], opacity: [0.2, 1, 0.2] }} transition={loop(3)}>
            z
          </motion.text>
          <motion.text x="102" y="26" fontSize="16" animate={still ? undefined : { y: [0, -6, 0], opacity: [0.2, 1, 0.2] }} transition={loop(3, 0.8)}>
            Z
          </motion.text>
        </g>
      )
    case 'confused':
      return (
        <motion.text x="96" y="40" fontSize="22" fontWeight="900" fontFamily="var(--font-display)" fill="var(--nova-lavender-ink)" animate={still ? undefined : { rotate: [0, 10, 0] }} transition={loop(2)}>
          ?
        </motion.text>
      )
    case 'supportive':
      return <path d="M60 104 c-6 -5 -11 -8 -11 -13 a5.5 5.5 0 0 1 11 -1.5 a5.5 5.5 0 0 1 11 1.5 c0 5 -5 8 -11 13Z" fill="#FF7FA8" />
    case 'error':
      return <path d="M90 44 q5 7 0 10 q-5 -3 0 -10Z" fill="#9FD3FF" />
    case 'proud':
    case 'excited':
      return (
        <g fill="#FFC94A">
          {[
            [18, 30, 1],
            [102, 34, 0.8],
            [96, 90, 0.7],
            [22, 88, 0.6],
          ].map(([x, y, s], i) => (
            <motion.path
              key={i}
              d={`M${x} ${y - 6 * s} q${1.2 * s} ${4.8 * s} ${6 * s} ${6 * s} q${-4.8 * s} ${1.2 * s} ${-6 * s} ${6 * s} q${-1.2 * s} ${-4.8 * s} ${-6 * s} ${-6 * s} q${4.8 * s} ${-1.2 * s} ${6 * s} ${-6 * s}Z`}
              animate={still ? undefined : { scale: [0.6, 1.1, 0.6], opacity: [0.4, 1, 0.4] }}
              style={{ originX: 0.5, originY: 0.5 }}
              transition={loop(1.6, i * 0.3)}
            />
          ))}
        </g>
      )
    default:
      return null
  }
}

export function Nova({ mood = 'happy', size = 96, className, decorative = false }: { mood?: NovaMood; size?: number; className?: string; decorative?: boolean }) {
  const reduce = useReducedMotion() ?? false
  const id = useId().replace(/:/g, '')
  const armsUp = mood === 'excited' || mood === 'proud'
  const sparkSpin = mood === 'working' && !reduce

  return (
    <motion.div
      className={clsx('relative inline-block shrink-0 select-none', className)}
      style={{ width: size, height: size }}
      animate={reduce ? undefined : bodyMotion[mood]}
      role={decorative ? undefined : 'img'}
      aria-hidden={decorative || undefined}
      aria-label={decorative ? undefined : `NOVA is ${moodLabel[mood]}`}
      data-mood={mood}
    >
      <svg viewBox="0 0 120 120" width={size} height={size} className="overflow-visible">
        <defs>
          <radialGradient id={`b-${id}`} cx="40%" cy="30%" r="80%">
            <stop offset="0%" stopColor="#F4EEFF" />
            <stop offset="55%" stopColor="#D9CCFF" />
            <stop offset="100%" stopColor="#FFC6DA" />
          </radialGradient>
        </defs>

        {/* Soft ground shadow */}
        <ellipse cx="60" cy="112" rx="26" ry="4" fill="var(--nova-accent)" opacity="0.12" />

        {/* Antenna and spark */}
        <path d="M60 30 Q61 20 67 14" stroke="#B9A8FF" strokeWidth="3" strokeLinecap="round" fill="none" />
        <motion.path
          d="M68 2 q1.8 6.6 8.4 8.4 q-6.6 1.8 -8.4 8.4 q-1.8 -6.6 -8.4 -8.4 q6.6 -1.8 8.4 -8.4Z"
          fill="#FFD25E"
          stroke="#F5B829"
          strokeWidth="1"
          style={{ originX: 0.5, originY: 0.5 }}
          animate={sparkSpin ? { rotate: 360 } : mood === 'thinking' && !reduce ? { scale: [1, 1.25, 1] } : { rotate: 0, scale: 1 }}
          transition={sparkSpin ? { duration: 1.6, repeat: Infinity, ease: 'linear' } : { duration: 1.2, repeat: mood === 'thinking' ? Infinity : 0 }}
          opacity={mood === 'sleepy' ? 0.45 : 1}
        />

        {/* Arms */}
        <motion.ellipse cx="13" cy="76" rx="7.5" ry="10" fill="#E3D8FF" style={{ originX: 0.9, originY: 0.15 }} animate={{ rotate: armsUp ? -40 : 12 }} transition={{ type: 'spring', stiffness: 200, damping: 12 }} />
        <motion.ellipse cx="107" cy="76" rx="7.5" ry="10" fill="#FFD6E4" style={{ originX: 0.1, originY: 0.15 }} animate={{ rotate: armsUp ? 40 : -12 }} transition={{ type: 'spring', stiffness: 200, damping: 12 }} />

        {/* Body */}
        <path d="M60 28 C86 28 102 44 103 66 C104 90 87 106 60 106 C33 106 16 90 17 66 C18 44 34 28 60 28 Z" fill={`url(#b-${id})`} />
        <path d="M38 40 Q46 33 56 32" stroke="#fff" strokeWidth="4" strokeLinecap="round" opacity="0.7" fill="none" />

        {/* Face */}
        <Brows mood={mood} />
        <Eye cx={45} mood={mood} side="l" />
        <Eye cx={75} mood={mood} side="r" />
        <ellipse cx="36" cy="73" rx="6.5" ry="3.8" fill="#FF8FB1" opacity={mood === 'error' ? 0.25 : 0.5} />
        <ellipse cx="84" cy="73" rx="6.5" ry="3.8" fill="#FF8FB1" opacity={mood === 'error' ? 0.25 : 0.5} />
        <Mouth mood={mood} />

        <Accessory mood={mood} still={reduce} />
      </svg>
    </motion.div>
  )
}

/** Nova with a speech bubble. The bubble text is the real message; keep it short. */
export function NovaSays({ mood, children, size = 72, className, side = 'right' }: { mood: NovaMood; children: ReactNode; size?: number; className?: string; side?: 'right' | 'left' }) {
  return (
    <div className={clsx('flex items-end gap-3', side === 'left' && 'flex-row-reverse', className)}>
      <Nova mood={mood} size={size} />
      <motion.div
        key={String(mood)}
        initial={{ opacity: 0, y: 6, scale: 0.96 }}
        animate={{ opacity: 1, y: 0, scale: 1 }}
        transition={{ duration: 0.35, ease: [0.22, 1, 0.36, 1] }}
        className={clsx('relative mb-3 max-w-xs rounded-2xl bg-surface px-4 py-3 font-display text-sm font-semibold text-fg shadow-pop', side === 'right' ? 'rounded-bl-md' : 'rounded-br-md')}
        aria-live="polite"
      >
        {children}
      </motion.div>
    </div>
  )
}
