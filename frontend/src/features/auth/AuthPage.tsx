import { useState, type FormEvent } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router'
import { useAuth } from '../../app/session'
import { Logo } from '../../components/brand/Logo'
import { Button, Field, InlineAlert, Input } from '../../components/ui/primitives'
import { ApiError, errorMessage } from '../../lib/api'

export function AuthPage({ mode }: { mode: 'login' | 'register' }) {
  const { status, login, register } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const from = (location.state as { from?: string } | null)?.from ?? '/'
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [displayName, setDisplayName] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>()

  if (status === 'authenticated') return <Navigate to={from} replace />

  const isRegister = mode === 'register'
  const apiErr = error instanceof ApiError ? error : undefined

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(undefined)
    try {
      if (isRegister) await register(email.trim(), password, displayName.trim())
      else await login(email.trim(), password)
      navigate(from, { replace: true })
    } catch (err) {
      setError(err)
    } finally {
      setBusy(false)
    }
  }

  return (
    <main className="flex min-h-dvh items-center justify-center bg-bg px-4 py-10">
      <div className="w-full max-w-sm">
        <div className="mb-8 flex justify-center">
          <Logo />
        </div>
        <div className="rounded-card border border-border bg-surface p-6 shadow-card">
          <h1 className="text-lg font-semibold tracking-tight">{isRegister ? 'Create your account' : 'Sign in to NOVA'}</h1>
          <p className="mt-1 text-[13px] text-fg-subtle">
            {isRegister ? 'Your data stays in your own NOVA instance.' : 'Welcome back. Pick up where you left off.'}
          </p>
          <form className="mt-5 space-y-3.5" onSubmit={submit} noValidate>
            {isRegister && (
              <Field label="Name" htmlFor="displayName" error={apiErr?.fieldError('displayName')}>
                <Input id="displayName" autoComplete="name" required value={displayName} onChange={(e) => setDisplayName(e.target.value)} invalid={!!apiErr?.fieldError('displayName')} />
              </Field>
            )}
            <Field label="Email" htmlFor="email" error={apiErr?.fieldError('email')}>
              <Input id="email" type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} invalid={!!apiErr?.fieldError('email')} />
            </Field>
            <Field label="Password" htmlFor="password" error={apiErr?.fieldError('password')} hint={isRegister ? 'At least 10 characters.' : undefined}>
              <Input
                id="password"
                type="password"
                autoComplete={isRegister ? 'new-password' : 'current-password'}
                required
                minLength={isRegister ? 10 : undefined}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                invalid={!!apiErr?.fieldError('password')}
              />
            </Field>
            {error !== undefined && !apiErr?.errors.length && <InlineAlert>{errorMessage(error)}</InlineAlert>}
            <Button type="submit" variant="primary" className="w-full" disabled={busy}>
              {busy ? (isRegister ? 'Creating account…' : 'Signing in…') : isRegister ? 'Create account' : 'Sign in'}
            </Button>
          </form>
        </div>
        <p className="mt-5 text-center text-[13px] text-fg-subtle">
          {isRegister ? 'Already have an account? ' : 'New to NOVA? '}
          <Link to={isRegister ? '/login' : '/register'} state={location.state} className="font-medium text-accent hover:underline">
            {isRegister ? 'Sign in' : 'Create an account'}
          </Link>
        </p>
      </div>
    </main>
  )
}

export function SessionLoading() {
  return (
    <div className="flex min-h-dvh items-center justify-center bg-bg" role="status" aria-label="Loading NOVA">
      <div className="size-6 animate-spin rounded-full border-2 border-border border-t-accent" />
    </div>
  )
}
