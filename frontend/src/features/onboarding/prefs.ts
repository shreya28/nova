import { createContext, useContext } from 'react'

/**
 * Preferences kept on this device only (never sent to the server):
 * - style: how chatty Nova's little messages are ('cheerful' adds playful lines, 'calm' keeps them plain)
 * - interests: used to pick the suggested prompts in Chat
 */
export type Style = 'cheerful' | 'calm'
export interface Prefs {
  style: Style
  interests: string[]
}

export const INTERESTS = ['Study', 'Work', 'Fitness', 'Money', 'Family', 'Travel', 'Cooking', 'Reading'] as const

/** Chat suggestions per interest. General questions, so they may use free cloud AI. */
export const interestPrompts: Record<string, string> = {
  Study: 'How should I plan a focused study week?',
  Work: 'Help me break a big work project into small steps',
  Fitness: 'Suggest a simple 3-day home workout routine',
  Money: 'What are good habits for tracking monthly spending?',
  Family: 'Ideas for a relaxed family weekend at home',
  Travel: 'What should I pack for a 3-day work trip?',
  Cooking: 'Quick vegetarian dinner ideas for a busy weeknight',
  Reading: 'How can I build a 20-minute daily reading habit?',
}

const KEY = 'nova.prefs'
const DEFAULTS: Prefs = { style: 'cheerful', interests: [] }

export function loadPrefs(): Prefs {
  try {
    const raw = localStorage.getItem(KEY)
    return raw ? { ...DEFAULTS, ...(JSON.parse(raw) as Partial<Prefs>) } : DEFAULTS
  } catch {
    return DEFAULTS
  }
}

export function savePrefs(p: Prefs) {
  try {
    localStorage.setItem(KEY, JSON.stringify(p))
  } catch {
    /* storage full or blocked: preferences just won't persist */
  }
}

export const onboardedKey = (userId: string) => `nova.onboarding:${userId}`
export const TOUR_KEY = 'nova.tour'

export interface OnboardingApi {
  prefs: Prefs
  setPrefs: (p: Prefs) => void
  startTour: () => void
}

export const OnboardingContext = createContext<OnboardingApi | null>(null)

const fallback: OnboardingApi = { prefs: DEFAULTS, setPrefs: () => {}, startTour: () => {} }
export function useOnboarding(): OnboardingApi {
  return useContext(OnboardingContext) ?? fallback
}
