import type { ChatMessageView } from '../../lib/types'

const NAMES: Record<string, string> = { local: 'On this device', groq: 'Groq', gemini: 'Google Gemini', openrouter: 'OpenRouter', nova: 'NOVA' }

/** A short, honest line saying who produced an answer and where the data went. */
export function provenance(m: Pick<ChatMessageView, 'provider' | 'model'>): { label: string; detail: string; local: boolean } {
  const p = m.provider ?? 'local'
  if (p === 'nova') return { label: 'Saved by NOVA', detail: 'No AI model was used.', local: true }
  if (p === 'local') return { label: 'On this device', detail: `${m.model ?? 'Local model'}. Nothing left your computer.`, local: true }
  return { label: NAMES[p] ?? p, detail: `${m.model ?? ''}. General question: no personal data was sent.`.trim(), local: false }
}
