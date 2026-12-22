import clsx from 'clsx'
import { AnimatePresence, motion } from 'motion/react'
import { useCallback, useMemo, useRef, useState, type ReactNode } from 'react'
import { ToastContext, type Toast } from './toast-context'
import { Nova } from '../nova/Nova'
import { loadPrefs } from '../../features/onboarding/prefs'

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([])
  const next = useRef(1)

  const dismiss = useCallback((id: number) => setToasts((ts) => ts.filter((t) => t.id !== id)), [])
  const show = useCallback(
    (t: Omit<Toast, 'id'>) => {
      const id = next.current++
      // Calm style: plain wording and no bouncing Nova for celebrations.
      const calm = loadPrefs().style === 'calm' && (t.mood === 'excited' || t.mood === 'proud')
      const shown = calm ? { ...t, title: t.calmTitle ?? 'Done.', mood: undefined } : t
      setToasts((ts) => [...ts.slice(-2), { ...shown, id }])
      setTimeout(() => dismiss(id), t.tone === 'danger' ? 7000 : 4200)
    },
    [dismiss],
  )
  const api = useMemo(() => ({ show }), [show])

  return (
    <ToastContext.Provider value={api}>
      {children}
      <div aria-live="polite" className="pointer-events-none fixed inset-x-0 bottom-20 z-[80] flex flex-col items-center gap-2 px-4 lg:bottom-6 lg:items-end lg:pr-6">
        <AnimatePresence initial={false}>
          {toasts.map((t) => (
            <motion.div
              key={t.id}
              layout
              initial={{ opacity: 0, y: 16, scale: 0.95 }}
              animate={{ opacity: 1, y: 0, scale: 1 }}
              exit={{ opacity: 0, y: 8, scale: 0.95, transition: { duration: 0.18 } }}
              transition={{ type: 'spring', stiffness: 380, damping: 28 }}
              role={t.tone === 'danger' ? 'alert' : 'status'}
              className={clsx(
                'pointer-events-auto flex w-full max-w-sm items-center gap-3 rounded-2xl bg-surface p-3 pr-4 shadow-pop ring-1',
                t.tone === 'danger' ? 'ring-danger/30' : t.tone === 'success' ? 'ring-success/25' : 'ring-border',
              )}
            >
              {t.mood && <Nova mood={t.mood} size={44} decorative />}
              <div className="min-w-0 flex-1">
                <p className={clsx('font-display text-sm font-bold', t.tone === 'danger' ? 'text-danger' : 'text-fg')}>{t.title}</p>
                {t.description && <p className="mt-0.5 text-xs text-fg-subtle">{t.description}</p>}
              </div>
              <button type="button" onClick={() => dismiss(t.id)} className="text-xs font-semibold text-fg-faint hover:text-fg" aria-label="Dismiss">
                ✕
              </button>
            </motion.div>
          ))}
        </AnimatePresence>
      </div>
    </ToastContext.Provider>
  )
}
