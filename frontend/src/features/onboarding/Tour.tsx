import { X } from 'lucide-react'
import { AnimatePresence, motion } from 'motion/react'
import { useEffect } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { Nova } from '../../components/nova/Nova'
import { Button, IconButton } from '../../components/ui/primitives'
import { tourSteps } from './tourSteps'

/** The guided tour: a card that walks through each place, opening the page as it goes. */
export function Tour({ step, onStep, onEnd }: { step: number; onStep: (n: number) => void; onEnd: (finished: boolean) => void }) {
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const s = tourSteps[step]
  const last = step === tourSteps.length - 1

  useEffect(() => {
    if (s && pathname !== s.path) navigate(s.path)
    // Navigate only when the step changes, so the person can still click around mid-tour.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [step])

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onEnd(false)
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onEnd])

  if (!s) return null
  return (
    <div className="pointer-events-none fixed inset-x-0 bottom-20 z-[85] flex justify-center px-3 lg:right-6 lg:bottom-6 lg:left-auto lg:justify-end">
      <AnimatePresence mode="wait">
        <motion.section
          key={step}
          role="dialog"
          aria-label={`Tour, step ${step + 1} of ${tourSteps.length}: ${s.title}`}
          initial={{ opacity: 0, y: 16, scale: 0.96 }}
          animate={{ opacity: 1, y: 0, scale: 1 }}
          exit={{ opacity: 0, y: 8, scale: 0.98 }}
          transition={{ type: 'spring', stiffness: 320, damping: 28 }}
          className="pointer-events-auto w-full max-w-sm rounded-hero bg-surface p-4 shadow-pop ring-1 ring-border"
        >
          <div className="flex items-start gap-3">
            <Nova mood={s.mood} size={64} decorative />
            <div className="min-w-0 flex-1">
              <p className="text-xs font-bold text-accent">
                Step {step + 1} of {tourSteps.length}
              </p>
              <h2 className="font-display text-lg font-black text-fg">{s.title}</h2>
            </div>
            <IconButton icon={X} label="Skip the tour" onClick={() => onEnd(false)} />
          </div>
          <p className="mt-2 text-sm text-fg-muted">{s.body}</p>
          <div className="mt-4 flex items-center justify-between gap-2">
            <Button variant="ghost" size="sm" onClick={() => onEnd(false)}>
              Skip
            </Button>
            <div className="flex gap-2">
              <Button size="sm" disabled={step === 0} onClick={() => onStep(step - 1)}>
                Previous
              </Button>
              <Button size="sm" variant="primary" onClick={() => (last ? onEnd(true) : onStep(step + 1))}>
                {last ? 'Finish' : 'Next'}
              </Button>
            </div>
          </div>
        </motion.section>
      </AnimatePresence>
    </div>
  )
}
