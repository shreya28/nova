import { useState, type FormEvent } from 'react'
import { Button, Card, CardHeader, Field, InlineAlert, Input } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import type { NotificationSettings } from '../../lib/types'
import { useApi } from '../../lib/useApi'

/** Quiet hours hold in-app notifications until the window ends. Nothing is lost; it just waits. */
export function QuietHoursCard() {
  const { data, error } = useApi<NotificationSettings>('/notifications/settings')
  if (error && !data) {
    return (
      <Card className="mt-5">
        <CardHeader title="Quiet hours" />
        <div className="px-5 pb-5">
          <InlineAlert>{errorMessage(error)}</InlineAlert>
        </div>
      </Card>
    )
  }
  return data ? <QuietHoursForm key={`${data.quietStart}-${data.quietEnd}`} initial={data} /> : null
}

function QuietHoursForm({ initial }: { initial: NotificationSettings }) {
  const [start, setStart] = useState(initial.quietStart?.slice(0, 5) ?? '')
  const [end, setEnd] = useState(initial.quietEnd?.slice(0, 5) ?? '')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()
  const [saved, setSaved] = useState<string>()

  async function save(next: { quietStart: string | null; quietEnd: string | null }) {
    setBusy(true)
    setError(undefined)
    setSaved(undefined)
    try {
      const s = await api.put<NotificationSettings>('/notifications/settings', next)
      setStart(s.quietStart?.slice(0, 5) ?? '')
      setEnd(s.quietEnd?.slice(0, 5) ?? '')
      setSaved(s.quietStart ? `Notifications between ${s.quietStart.slice(0, 5)} and ${s.quietEnd?.slice(0, 5)} will wait until the window ends.` : 'Quiet hours are off.')
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  function submit(e: FormEvent) {
    e.preventDefault()
    void save({ quietStart: start || null, quietEnd: end || null })
  }

  return (
    <Card className="mt-5">
      <CardHeader title="Quiet hours" description={`Hold notifications during these hours (${initial.timezone}). They appear when the window ends.`} />
      <form onSubmit={submit} className="flex flex-wrap items-end gap-3 px-5 pb-5">
        <Field label="From" htmlFor="quiet-start">
          <Input id="quiet-start" type="time" value={start} onChange={(e) => setStart(e.target.value)} className="w-32" />
        </Field>
        <Field label="Until" htmlFor="quiet-end">
          <Input id="quiet-end" type="time" value={end} onChange={(e) => setEnd(e.target.value)} className="w-32" />
        </Field>
        <Button type="submit" variant="primary" disabled={busy || !start || !end}>
          Save
        </Button>
        {initial.quietStart && (
          <Button variant="ghost" disabled={busy} onClick={() => save({ quietStart: null, quietEnd: null })}>
            Turn off
          </Button>
        )}
        <div className="w-full">
          {error && <InlineAlert>{error}</InlineAlert>}
          {saved && <InlineAlert tone="success">{saved}</InlineAlert>}
        </div>
      </form>
    </Card>
  )
}
