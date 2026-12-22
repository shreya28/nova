import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import type { NovaMood } from './moods'
import { loadPrefs } from '../../features/onboarding/prefs'
import { NovaContext, type BusyKind, type NovaState } from './nova-context'

const IDLE_MS = 3 * 60_000

export function NovaProvider({ children }: { children: ReactNode }) {
  const [busyList, setBusyList] = useState<{ id: number; kind: BusyKind; status: string }[]>([])
  const [flashState, setFlashState] = useState<{ mood: NovaMood; status: string } | null>(null)
  const [base, setBaseState] = useState<{ mood: 'happy' | 'supportive'; status: string | null }>({ mood: 'happy', status: null })
  const [idle, setIdle] = useState(false)
  const nextId = useRef(1)
  const flashTimer = useRef<ReturnType<typeof setTimeout> | null>(null)

  // Sleepy only after real inactivity; any input wakes Nova.
  useEffect(() => {
    let timer = setTimeout(() => setIdle(true), IDLE_MS)
    const wake = () => {
      setIdle(false)
      clearTimeout(timer)
      timer = setTimeout(() => setIdle(true), IDLE_MS)
    }
    const events = ['pointermove', 'keydown', 'pointerdown', 'scroll'] as const
    events.forEach((e) => window.addEventListener(e, wake, { passive: true }))
    return () => {
      clearTimeout(timer)
      events.forEach((e) => window.removeEventListener(e, wake))
    }
  }, [])

  const busy = useCallback((kind: BusyKind, status: string) => {
    const id = nextId.current++
    setBusyList((l) => [...l, { id, kind, status }])
    return () => setBusyList((l) => l.filter((b) => b.id !== id))
  }, [])

  const flash = useCallback((mood: NovaMood, status: string, ms = 5000) => {
    // Calm style skips celebratory reactions; problems are always shown.
    if ((mood === 'excited' || mood === 'proud') && loadPrefs().style === 'calm') return
    if (flashTimer.current) clearTimeout(flashTimer.current)
    setFlashState({ mood, status })
    flashTimer.current = setTimeout(() => setFlashState(null), ms)
  }, [])

  const setBase = useCallback((mood: 'happy' | 'supportive', status: string | null = null) => setBaseState({ mood, status }), [])

  const value = useMemo<NovaState>(() => {
    const working = busyList.find((b) => b.kind === 'working')
    const thinking = busyList.find((b) => b.kind === 'thinking')
    let mood: NovaMood = base.mood
    let status = base.status
    if (flashState?.mood === 'error') ({ mood, status } = flashState)
    else if (working) [mood, status] = ['working', working.status]
    else if (thinking) [mood, status] = ['thinking', thinking.status]
    else if (flashState) ({ mood, status } = flashState)
    else if (idle) [mood, status] = ['sleepy', 'Taking a tiny nap. Move the mouse and I’m back.']
    return { mood, status, busy, flash, setBase }
  }, [busyList, flashState, base, idle, busy, flash, setBase])

  return <NovaContext.Provider value={value}>{children}</NovaContext.Provider>
}
