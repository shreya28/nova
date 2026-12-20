import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { api, refreshOnce, setAccessToken, setSessionExpiredHandler } from '../lib/api'
import type { AuthResponse, User } from '../lib/types'

type Status = 'loading' | 'anonymous' | 'authenticated'

interface AuthValue {
  status: Status
  user: User | null
  login: (email: string, password: string) => Promise<void>
  register: (email: string, password: string, displayName: string) => Promise<void>
  logout: () => Promise<void>
  updateUser: (user: User) => void
}

const AuthContext = createContext<AuthValue | null>(null)

function browserTimezone(): string {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Kolkata'
  } catch {
    return 'Asia/Kolkata'
  }
}

export function AuthProvider({ children, initial }: { children: ReactNode; initial?: { user: User; accessToken: string } }) {
  const [status, setStatus] = useState<Status>(initial ? 'authenticated' : 'loading')
  const [user, setUser] = useState<User | null>(initial?.user ?? null)

  useEffect(() => {
    if (initial) {
      setAccessToken(initial.accessToken)
      return
    }
    let cancelled = false
    // Restore the session from the HttpOnly refresh cookie, if any.
    refreshOnce()
      .then(async (r) => {
        if (!r) throw new Error('no session')
        const me = await api.get<User>('/me')
        if (!cancelled) {
          setUser(me)
          setStatus('authenticated')
        }
      })
      .catch(() => {
        if (!cancelled) {
          setAccessToken(null)
          setStatus('anonymous')
        }
      })
    return () => {
      cancelled = true
    }
  }, [initial])

  useEffect(() => {
    setSessionExpiredHandler(() => {
      setUser(null)
      setStatus('anonymous')
    })
    return () => setSessionExpiredHandler(null)
  }, [])

  const accept = useCallback((r: AuthResponse) => {
    setAccessToken(r.accessToken)
    setUser(r.user)
    setStatus('authenticated')
  }, [])

  const login = useCallback(async (email: string, password: string) => accept(await api.post<AuthResponse>('/auth/login', { email, password })), [accept])

  const register = useCallback(
    async (email: string, password: string, displayName: string) =>
      accept(await api.post<AuthResponse>('/auth/register', { email, password, displayName, timezone: browserTimezone() })),
    [accept],
  )

  const logout = useCallback(async () => {
    try {
      await api.post('/auth/logout')
    } finally {
      setAccessToken(null)
      setUser(null)
      setStatus('anonymous')
    }
  }, [])

  const value = useMemo(() => ({ status, user, login, register, logout, updateUser: setUser }), [status, user, login, register, logout])
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

// eslint-disable-next-line react-refresh/only-export-components
export function useAuth(): AuthValue {
  const v = useContext(AuthContext)
  if (!v) throw new Error('useAuth must be used inside AuthProvider')
  return v
}

/** The signed-in user. Only use inside authenticated routes. */
// eslint-disable-next-line react-refresh/only-export-components
export function useSession(): { user: User } {
  const { user } = useAuth()
  if (!user) throw new Error('useSession used without a signed-in user')
  return { user }
}
