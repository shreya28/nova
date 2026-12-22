import clsx from 'clsx'
import { Check } from 'lucide-react'
import { INTERESTS, type Prefs, type Style } from './prefs'

/** Interests and communication style. Both are kept on this device only. */
export function PersonalisationFields({ prefs, onChange }: { prefs: Prefs; onChange: (p: Prefs) => void }) {
  function toggle(i: string) {
    onChange({ ...prefs, interests: prefs.interests.includes(i) ? prefs.interests.filter((x) => x !== i) : [...prefs.interests, i] })
  }
  const styles: { value: Style; label: string; example: string }[] = [
    { value: 'cheerful', label: 'Cheerful', example: '“Yay! One less thing to worry about.”' },
    { value: 'calm', label: 'Calm and simple', example: '“Task completed.”' },
  ]
  return (
    <div className="space-y-5">
      <fieldset>
        <legend className="text-sm font-bold text-fg">What are you into?</legend>
        <p className="text-xs text-fg-subtle">Used to suggest things to ask in Chat. Saved on this device only.</p>
        <div className="mt-2 flex flex-wrap gap-2">
          {INTERESTS.map((i) => {
            const on = prefs.interests.includes(i)
            return (
              <button
                key={i}
                type="button"
                aria-pressed={on}
                onClick={() => toggle(i)}
                className={clsx('inline-flex items-center gap-1 rounded-full px-3.5 py-1.5 text-sm font-semibold transition-colors', on ? 'bg-accent text-accent-fg' : 'bg-surface-2 text-fg-muted hover:bg-lavender/60 hover:text-fg')}
              >
                {on && <Check className="size-3.5" strokeWidth={3} aria-hidden />}
                {i}
              </button>
            )
          })}
        </div>
      </fieldset>
      <fieldset>
        <legend className="text-sm font-bold text-fg">How should NOVA talk to you?</legend>
        <p className="text-xs text-fg-subtle">Changes the little messages NOVA shows. Money is always plain and factual.</p>
        <div className="mt-2 grid gap-2 sm:grid-cols-2">
          {styles.map((s) => (
            <label key={s.value} className={clsx('flex cursor-pointer gap-2.5 rounded-2xl border-2 p-3 transition-colors', prefs.style === s.value ? 'border-accent bg-accent-soft' : 'border-border hover:border-accent/30')}>
              <input type="radio" name="nova-style" value={s.value} checked={prefs.style === s.value} onChange={() => onChange({ ...prefs, style: s.value })} className="mt-1 accent-[var(--color-accent)]" />
              <span>
                <span className="block text-sm font-bold text-fg">{s.label}</span>
                <span className="block text-xs text-fg-subtle">{s.example}</span>
              </span>
            </label>
          ))}
        </div>
      </fieldset>
    </div>
  )
}
