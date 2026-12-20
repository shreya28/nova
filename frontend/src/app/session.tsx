import { createContext, useContext, type ReactNode } from 'react'

export interface SessionUser {
  displayName: string
  email: string
  timezone: string
}

interface SessionValue {
  user: SessionUser
  /** True while the app runs on built-in sample data (before sign-in exists). */
  isSample: boolean
}

/** Anonymised sample profile used until real authentication lands (Phase 2). */
const SAMPLE_USER: SessionUser = { displayName: 'Aarav Mehta', email: 'aarav@example.com', timezone: 'Asia/Kolkata' }

const SessionContext = createContext<SessionValue>({ user: SAMPLE_USER, isSample: true })

export function SessionProvider({ children, value }: { children: ReactNode; value?: SessionValue }) {
  return <SessionContext.Provider value={value ?? { user: SAMPLE_USER, isSample: true }}>{children}</SessionContext.Provider>
}

// eslint-disable-next-line react-refresh/only-export-components
export function useSession(): SessionValue {
  return useContext(SessionContext)
}
