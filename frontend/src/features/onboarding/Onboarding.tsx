import clsx from 'clsx'
import { BrainCircuit, CalendarHeart, FileHeart, ListChecks, MessageCircleHeart, PiggyBank, ShieldCheck } from 'lucide-react'
import { AnimatePresence, motion } from 'motion/react'
import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { useAuth, useSession } from '../../app/session'
import { Nova } from '../../components/nova/Nova'
import { Button, Field, IconButton, InlineAlert, Input, Select } from '../../components/ui/primitives'
import { tintClasses, type Tint } from '../../components/ui/tints'
import { api, errorMessage } from '../../lib/api'
import { timezones } from '../../lib/timezones'
import type { User } from '../../lib/types'
import { PersonalisationFields } from './PersonalisationFields'
import type { Prefs } from './prefs'
import { X } from 'lucide-react'

const capabilities: { icon: typeof ListChecks; tint: Tint; title: string; body: string }[] = [
  { icon: ListChecks, tint: 'lavender', title: 'Keep track of tasks', body: 'Type them naturally. I’ll sort dates and priorities.' },
  { icon: CalendarHeart, tint: 'sky', title: 'Plan your days', body: 'Spot overlaps and find free time for what matters.' },
  { icon: PiggyBank, tint: 'mint', title: 'Mind your money', body: 'Bills, renewals and budgets, without touching your bank.' },
  { icon: FileHeart, tint: 'peach', title: 'File your documents', body: 'I read bills and receipts and keep them findable.' },
  { icon: MessageCircleHeart, tint: 'pink', title: 'Answer questions', body: 'Ask about your stuff. Private questions stay on your device.' },
  { icon: BrainCircuit, tint: 'butter', title: 'Remember things', body: 'Birthdays, preferences, routines: only what you tell me.' },
]

const STEPS = ['Welcome', 'What I can do', 'About you', 'All set'] as const

/**
 * First-run welcome. Name and time zone save to the profile, quiet hours to notification settings (both real);
 * interests and style stay on this device. Shown once per account on this device; skippable at any step.
 */
export function Onboarding({ prefs, onPrefs, onFinish }: { prefs: Prefs; onPrefs: (p: Prefs) => void; onFinish: (tour: boolean) => void }) {
  const { user } = useSession()
  const { updateUser } = useAuth()
  const [step, setStep] = useState(0)
  const [name, setName] = useState(user.displayName)
  const [tz, setTz] = useState(user.timezone)
  const [quietStart, setQuietStart] = useState('')
  const [quietEnd, setQuietEnd] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()
  const zones = useMemo(() => timezones(user.timezone), [user.timezone])
  const dialogRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    dialogRef.current?.querySelector<HTMLElement>('[data-autofocus]')?.focus()
  }, [step])

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onFinish(false)
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [onFinish])

  async function saveAboutYou(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(undefined)
    try {
      if (name.trim() !== user.displayName || tz !== user.timezone) updateUser(await api.patch<User>('/me', { displayName: name.trim(), timezone: tz }))
      if (quietStart && quietEnd) await api.put('/notifications/settings', { quietStart, quietEnd })
      setStep(3)
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  const firstName = (name.trim() || user.displayName).split(' ')[0]

  return (
    <div className="fixed inset-0 z-[90] flex items-end justify-center bg-fg/30 p-0 backdrop-blur-sm sm:items-center sm:p-6">
      <motion.div
        ref={dialogRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby="onboarding-title"
        initial={{ opacity: 0, y: 24, scale: 0.97 }}
        animate={{ opacity: 1, y: 0, scale: 1 }}
        transition={{ type: 'spring', stiffness: 260, damping: 26 }}
        className="relative max-h-[92dvh] w-full max-w-2xl overflow-y-auto rounded-t-hero bg-surface shadow-pop sm:rounded-hero"
      >
        <div className="flex items-center justify-between px-5 pt-4 sm:px-7">
          <ol className="flex gap-1.5" aria-label={`Step ${step + 1} of ${STEPS.length}`}>
            {STEPS.map((s, i) => (
              <li key={s} className={clsx('h-1.5 rounded-full transition-all', i === step ? 'w-8 bg-accent' : i < step ? 'w-4 bg-accent/50' : 'w-4 bg-border-strong')}>
                <span className="sr-only">{s}</span>
              </li>
            ))}
          </ol>
          <IconButton icon={X} label="Skip the welcome" onClick={() => onFinish(false)} />
        </div>

        <AnimatePresence mode="wait">
          <motion.div key={step} initial={{ opacity: 0, x: 24 }} animate={{ opacity: 1, x: 0 }} exit={{ opacity: 0, x: -24 }} transition={{ duration: 0.22 }} className="px-5 pt-2 pb-6 sm:px-7 sm:pb-7">
            {step === 0 && (
              <div className="flex flex-col items-center py-4 text-center">
                <Nova mood="excited" size={140} />
                <h2 id="onboarding-title" className="mt-3 text-[34px] leading-tight font-black">
                  Hey! I’m NOVA.
                </h2>
                <p className="mt-2 max-w-md text-base text-fg-muted">Your personal companion for tasks, plans, money and all the little things. Let’s get you set up. It takes about a minute.</p>
                <div className="mt-6 flex flex-wrap justify-center gap-2">
                  <Button size="lg" variant="primary" onClick={() => setStep(1)} data-autofocus>
                    Let’s go!
                  </Button>
                  <Button size="lg" variant="ghost" onClick={() => onFinish(false)}>
                    Skip for now
                  </Button>
                </div>
              </div>
            )}

            {step === 1 && (
              <div>
                <h2 id="onboarding-title" className="text-2xl font-black">
                  Here’s how I can help
                </h2>
                <ul className="mt-4 grid gap-3 sm:grid-cols-2">
                  {capabilities.map((c) => (
                    <li key={c.title} className={clsx('flex gap-3 rounded-2xl p-3.5', tintClasses[c.tint].bg)} style={{ backgroundColor: `color-mix(in srgb, var(--nova-${c.tint}) 55%, transparent)` }}>
                      <span className={clsx('flex size-9 shrink-0 items-center justify-center rounded-xl bg-surface', tintClasses[c.tint].ink)}>
                        <c.icon className="size-5" aria-hidden />
                      </span>
                      <span>
                        <span className="block font-display text-sm font-extrabold text-fg">{c.title}</span>
                        <span className="block text-xs text-fg-muted">{c.body}</span>
                      </span>
                    </li>
                  ))}
                </ul>
                <p className="mt-4 flex items-start gap-2 rounded-2xl bg-surface-2 px-3.5 py-2.5 text-xs text-fg-muted">
                  <ShieldCheck className="mt-0.5 size-4 shrink-0 text-success" aria-hidden />
                  Your documents, money and memories are handled by AI on your own device. I never move money and never change anything without asking.
                </p>
                <div className="mt-5 flex justify-between gap-2">
                  <Button variant="ghost" onClick={() => setStep(0)}>
                    Back
                  </Button>
                  <Button variant="primary" onClick={() => setStep(2)} data-autofocus>
                    Next
                  </Button>
                </div>
              </div>
            )}

            {step === 2 && (
              <form onSubmit={saveAboutYou}>
                <h2 id="onboarding-title" className="text-2xl font-black">
                  A little about you
                </h2>
                <p className="mt-1 text-sm text-fg-subtle">Change any of this later in Settings.</p>
                <div className="mt-4 grid gap-4 sm:grid-cols-2">
                  <Field label="What should I call you?" htmlFor="ob-name">
                    <Input id="ob-name" value={name} onChange={(e) => setName(e.target.value)} required maxLength={100} data-autofocus />
                  </Field>
                  <Field label="Your time zone" htmlFor="ob-tz">
                    <Select id="ob-tz" value={tz} onChange={(e) => setTz(e.target.value)}>
                      {zones.map((z) => (
                        <option key={z} value={z}>
                          {z.replace(/_/g, ' ')}
                        </option>
                      ))}
                    </Select>
                  </Field>
                </div>
                <fieldset className="mt-4">
                  <legend className="text-sm font-bold text-fg">Reminder quiet hours (optional)</legend>
                  <p className="text-xs text-fg-subtle">Notifications that arrive in this window wait until it ends.</p>
                  <div className="mt-2 flex flex-wrap items-end gap-3">
                    <Field label="From" htmlFor="ob-quiet-start">
                      <Input id="ob-quiet-start" type="time" value={quietStart} onChange={(e) => setQuietStart(e.target.value)} className="w-32" />
                    </Field>
                    <Field label="Until" htmlFor="ob-quiet-end">
                      <Input id="ob-quiet-end" type="time" value={quietEnd} onChange={(e) => setQuietEnd(e.target.value)} className="w-32" />
                    </Field>
                  </div>
                </fieldset>
                <p className="mt-4 rounded-2xl bg-sky/50 px-3.5 py-2.5 text-xs text-fg-muted dark:bg-sky/25">
                  <span className="font-bold text-fg">Working hours:</span> for now NOVA suggests focus time during standard daytime hours. Choosing your own working hours isn’t available yet.
                </p>
                <div className="mt-5">
                  <PersonalisationFields prefs={prefs} onChange={onPrefs} />
                </div>
                {error && (
                  <div className="mt-4">
                    <InlineAlert>{error}</InlineAlert>
                  </div>
                )}
                <div className="mt-6 flex justify-between gap-2">
                  <Button variant="ghost" onClick={() => setStep(1)}>
                    Back
                  </Button>
                  <Button type="submit" variant="primary" disabled={busy || !name.trim() || (!!quietStart !== !!quietEnd)}>
                    {busy ? 'Saving…' : 'Save and continue'}
                  </Button>
                </div>
              </form>
            )}

            {step === 3 && (
              <div className="flex flex-col items-center py-4 text-center">
                <Nova mood="proud" size={120} />
                <h2 id="onboarding-title" className="mt-3 text-3xl font-black">
                  You’re all set, {firstName}!
                </h2>
                <p className="mt-2 max-w-md text-base text-fg-muted">Want a quick tour? It’s nine short stops, and you can skip any time.</p>
                <div className="mt-6 flex flex-wrap justify-center gap-2">
                  <Button size="lg" variant="primary" onClick={() => onFinish(true)} data-autofocus>
                    Show me around
                  </Button>
                  <Button size="lg" variant="ghost" onClick={() => onFinish(false)}>
                    I’ll explore on my own
                  </Button>
                </div>
              </div>
            )}
          </motion.div>
        </AnimatePresence>
      </motion.div>
    </div>
  )
}
