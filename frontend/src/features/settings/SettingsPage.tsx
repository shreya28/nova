import { LogOut, Settings } from 'lucide-react'
import { useMemo, useState, type FormEvent } from 'react'
import { useAuth, useSession } from '../../app/session'
import { Button, Card, CardHeader, Field, InlineAlert, Input, PageHeader, Select } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import type { User } from '../../lib/types'
import { useTheme } from '../../theme/ThemeProvider'
import { AiPrivacyCard } from './AiPrivacyCard'
import { QuietHoursCard } from './QuietHoursCard'

function timezones(current: string): string[] {
  try {
    const all = (Intl as unknown as { supportedValuesOf?: (k: string) => string[] }).supportedValuesOf?.('timeZone') ?? []
    return all.includes(current) ? all : [current, ...all]
  } catch {
    return [current]
  }
}

export function SettingsPage() {
  const { user } = useSession()
  const { logout, updateUser } = useAuth()
  const { preference, setPreference } = useTheme()
  const [displayName, setDisplayName] = useState(user.displayName)
  const [timezone, setTimezone] = useState(user.timezone)
  const [saved, setSaved] = useState(false)
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)
  const zones = useMemo(() => timezones(user.timezone), [user.timezone])
  const [confirmEmail, setConfirmEmail] = useState('')
  const [deleteError, setDeleteError] = useState<string>()

  async function save(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(undefined)
    setSaved(false)
    try {
      updateUser(await api.patch<User>('/me', { displayName: displayName.trim(), timezone }))
      setSaved(true)
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  async function deleteAccount(e: FormEvent) {
    e.preventDefault()
    if (confirmEmail.trim().toLowerCase() !== user.email.toLowerCase()) return
    setDeleteError(undefined)
    try {
      await api.delete('/me')
      await logout().catch(() => undefined)
    } catch (err) {
      setDeleteError(errorMessage(err))
    }
  }

  return (
    <div className="mx-auto max-w-[720px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <PageHeader title="Settings" icon={Settings} tint="lavender" description="Your profile, theme, privacy and reminders." />

      <Card className="mt-6">
        <CardHeader title="Profile" />
        <form onSubmit={save} className="space-y-3 px-5 pb-5">
          <Field label="Name" htmlFor="set-name">
            <Input id="set-name" value={displayName} onChange={(e) => setDisplayName(e.target.value)} required maxLength={80} />
          </Field>
          <Field label="Email" htmlFor="set-email" hint="Email can't be changed yet.">
            <Input id="set-email" value={user.email} disabled readOnly />
          </Field>
          <Field label="Timezone" htmlFor="set-tz" hint="Due dates, the calendar and free-time suggestions use this.">
            <Select id="set-tz" value={timezone} onChange={(e) => setTimezone(e.target.value)}>
              {zones.map((z) => (
                <option key={z} value={z}>
                  {z.replace(/_/g, ' ')}
                </option>
              ))}
            </Select>
          </Field>
          {error && <InlineAlert>{error}</InlineAlert>}
          {saved && <InlineAlert tone="success">Profile saved.</InlineAlert>}
          <div className="flex justify-end">
            <Button type="submit" variant="primary" disabled={busy || !displayName.trim()}>
              {busy ? 'Saving…' : 'Save profile'}
            </Button>
          </div>
        </form>
      </Card>

      <Card className="mt-5">
        <CardHeader title="Appearance" />
        <div className="px-5 pb-5">
          <Field label="Theme" htmlFor="set-theme">
            <Select id="set-theme" value={preference} onChange={(e) => setPreference(e.target.value as typeof preference)} className="sm:w-60">
              <option value="system">Match system</option>
              <option value="light">Light</option>
              <option value="dark">Dark</option>
            </Select>
          </Field>
        </div>
      </Card>

      <QuietHoursCard />

      <AiPrivacyCard />

      <Card className="mt-5">
        <CardHeader title="Session" />
        <div className="px-5 pb-5">
          <Button icon={LogOut} onClick={() => logout()}>
            Sign out
          </Button>
        </div>
      </Card>

      <Card className="mt-5 border-danger/40">
        <CardHeader title="Delete account" description="Permanently deletes your account, tasks, events, finances and documents. This can't be undone." />
        <form onSubmit={deleteAccount} className="space-y-3 px-5 pb-5">
          <Field label={`Type ${user.email} to confirm`} htmlFor="set-del">
            <Input id="set-del" value={confirmEmail} onChange={(e) => setConfirmEmail(e.target.value)} autoComplete="off" />
          </Field>
          {deleteError && <InlineAlert>{deleteError}</InlineAlert>}
          <Button type="submit" variant="danger" disabled={confirmEmail.trim().toLowerCase() !== user.email.toLowerCase()}>
            Delete my account
          </Button>
        </form>
      </Card>
    </div>
  )
}
