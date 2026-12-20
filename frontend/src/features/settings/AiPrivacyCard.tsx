import { Cloud, Cpu } from 'lucide-react'
import { useState } from 'react'
import { useAuth, useSession } from '../../app/session'
import { Badge, Card, CardHeader, InlineAlert } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import type { AiStatus, User } from '../../lib/types'
import { useApi } from '../../lib/useApi'

/** Where AI runs, and the switch that keeps everything on this device. */
export function AiPrivacyCard() {
  const { user } = useSession()
  const { updateUser } = useAuth()
  const status = useApi<AiStatus>('/assistant/status')
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)

  async function toggle(next: boolean) {
    setBusy(true)
    setError(undefined)
    try {
      updateUser(await api.patch<User>('/me', { aiLocalOnly: next }))
      status.reload()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  const s = status.data
  return (
    <Card className="mt-5">
      <CardHeader title="AI & privacy" description="Questions about your documents, money, tasks, calendar or memory are always answered on this device. Only general questions can use free cloud AI." />
      <div className="space-y-4 px-5 pb-5">
        <label className="flex cursor-pointer items-start gap-3">
          <input type="checkbox" className="mt-0.5 accent-[var(--color-accent)]" checked={!!user.aiLocalOnly} disabled={busy} onChange={(e) => toggle(e.target.checked)} />
          <span>
            <span className="block text-[13px] font-medium text-fg">Keep all AI on this device</span>
            <span className="block text-2xs text-fg-subtle">Never use cloud AI, even for general questions. Answers may be slower.</span>
          </span>
        </label>
        {error && <InlineAlert>{error}</InlineAlert>}
        {s && (
          <ul className="divide-y divide-border rounded-md border border-border text-[13px]">
            <li className="flex items-center gap-2 px-3 py-2">
              <Cpu className="size-3.5 text-fg-subtle" aria-hidden />
              <span className="flex-1">On-device model <span className="text-fg-subtle">({s.local.chatModel})</span></span>
              <Badge tone={s.local.reachable && s.local.chatModelInstalled ? 'success' : 'warning'}>
                {!s.local.reachable ? 'Not running' : s.local.chatModelInstalled ? 'Ready' : 'Not installed'}
              </Badge>
            </li>
            {s.cloud.map((c) => (
              <li key={c.id} className="flex items-center gap-2 px-3 py-2">
                <Cloud className="size-3.5 text-fg-subtle" aria-hidden />
                <span className="flex-1">{c.name} <span className="text-fg-subtle">({c.model})</span></span>
                <Badge tone={c.configured && !s.localOnly ? 'accent' : 'neutral'}>{!c.configured ? 'No key' : s.localOnly ? 'Off' : 'General questions only'}</Badge>
              </li>
            ))}
          </ul>
        )}
        <p className="text-2xs text-fg-subtle">Cloud providers are used only if you add your own free API key to the <code>.env</code> file on this computer. Google’s free Gemini tier may use what you send to improve its products, which is one more reason NOVA never sends it anything personal.</p>
      </div>
    </Card>
  )
}
