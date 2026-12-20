import type { ReactNode } from 'react'
import { Navigate, useLocation } from 'react-router'
import { SessionLoading } from '../features/auth/AuthPage'
import { useAuth } from './session'

export function RequireAuth({ children }: { children: ReactNode }) {
  const { status } = useAuth()
  const location = useLocation()
  if (status === 'loading') return <SessionLoading />
  if (status === 'anonymous') return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />
  return children
}
