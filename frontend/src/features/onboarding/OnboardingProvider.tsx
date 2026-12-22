import { lazy, Suspense, useCallback, useMemo, useState, type ReactNode } from 'react'
import { useSession } from '../../app/session'
import { useNova } from '../../components/nova/nova-context'
import { loadPrefs, onboardedKey, OnboardingContext, savePrefs, TOUR_KEY, type OnboardingApi, type Prefs } from './prefs'

// The welcome and tour are shown rarely, so they load only when needed.
const Onboarding = lazy(() => import('./Onboarding').then((m) => ({ default: m.Onboarding })))
const Tour = lazy(() => import('./Tour').then((m) => ({ default: m.Tour })))

function read(key: string) {
  try {
    return localStorage.getItem(key)
  } catch {
    return null
  }
}
function write(key: string, value: string | null) {
  try {
    if (value === null) localStorage.removeItem(key)
    else localStorage.setItem(key, value)
  } catch {
    /* ignore */
  }
}

/** Shows the first-run welcome once per account on this device, and runs the guided tour (progress survives reloads). */
export function OnboardingProvider({ children }: { children: ReactNode }) {
  const { user } = useSession()
  const nova = useNova()
  const [prefs, setPrefsState] = useState<Prefs>(loadPrefs)
  const [welcome, setWelcome] = useState(() => read(onboardedKey(user.id)) === null)
  const [tourStep, setTourStep] = useState<number | null>(() => {
    const saved = read(TOUR_KEY)
    return saved !== null && /^\d+$/.test(saved) ? Number(saved) : null
  })

  const setPrefs = useCallback((p: Prefs) => {
    setPrefsState(p)
    savePrefs(p)
  }, [])

  const goTo = useCallback((n: number | null) => {
    setTourStep(n)
    write(TOUR_KEY, n === null ? null : String(n))
  }, [])

  const startTour = useCallback(() => goTo(0), [goTo])

  const finishWelcome = useCallback(
    (tour: boolean) => {
      write(onboardedKey(user.id), 'done')
      setWelcome(false)
      if (tour) goTo(0)
    },
    [user.id, goTo],
  )

  const endTour = useCallback(
    (finished: boolean) => {
      goTo(null)
      if (finished) nova.flash('proud', 'Tour complete! I’m here whenever you need me.', 4500)
    },
    [goTo, nova],
  )

  const value = useMemo<OnboardingApi>(() => ({ prefs, setPrefs, startTour }), [prefs, setPrefs, startTour])

  return (
    <OnboardingContext.Provider value={value}>
      {children}
      <Suspense fallback={null}>
        {welcome && <Onboarding prefs={prefs} onPrefs={setPrefs} onFinish={finishWelcome} />}
        {!welcome && tourStep !== null && <Tour step={tourStep} onStep={goTo} onEnd={endTour} />}
      </Suspense>
    </OnboardingContext.Provider>
  )
}
