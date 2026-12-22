import { createContext, useContext } from 'react'
import type { NovaMood } from './moods'

/**
 * Nova's mood comes only from real signals that screens report:
 *  - busy: something is actually running (a chat reply streaming = thinking, an agent run or document reading = working)
 *  - flash: a short reaction to a real event (task done, request failed, agent needs clarification)
 *  - base: the day's tone, set by Home from real data (busy day = supportive)
 * Priority: error flash > working > thinking > other flashes > sleepy (idle) > base.
 */
export type BusyKind = 'thinking' | 'working'

export interface NovaState {
  mood: NovaMood
  /** Short status line that matches the mood, or null when there's nothing to say. */
  status: string | null
  /** Mark a real activity as running (returns a function that ends it). */
  busy: (kind: BusyKind, status: string) => () => void
  /** React briefly to something that just happened. */
  flash: (mood: NovaMood, status: string, ms?: number) => void
  /** Set the resting mood (Home sets 'supportive' on a packed day). */
  setBase: (mood: 'happy' | 'supportive', status?: string | null) => void
}

export const NovaContext = createContext<NovaState | null>(null)

const fallback: NovaState = { mood: 'happy', status: null, busy: () => () => {}, flash: () => {}, setBase: () => {} }

/** Safe outside the provider (page tests render pages alone): Nova just stays happy there. */
export function useNova(): NovaState {
  return useContext(NovaContext) ?? fallback
}
