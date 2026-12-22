import { BrainCircuit, Check, Lock, Pencil, Plus, Trash2, X } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { Nova } from '../../components/nova/Nova'
import { Badge, Button, Card, EmptyState, ErrorState, Field, IconButton, InlineAlert, LoadingCard, PageHeader, Select, Textarea } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatDate } from '../../lib/format'
import type { MemoryCategory, MemoryItem } from '../../lib/types'
import { useApi } from '../../lib/useApi'
import { useSession } from '../../app/session'

const CATEGORIES: { value: MemoryCategory; label: string }[] = [
  { value: 'GENERAL', label: 'General' },
  { value: 'PREFERENCE', label: 'Preference' },
  { value: 'PERSON', label: 'Person' },
  { value: 'GOAL', label: 'Goal' },
  { value: 'ROUTINE', label: 'Routine' },
]
const LABEL = Object.fromEntries(CATEGORIES.map((c) => [c.value, c.label])) as Record<MemoryCategory, string>

export function MemoryPage() {
  const { user } = useSession()
  const { data, error, loading, reload, setData } = useApi<MemoryItem[]>('/memory')
  const [content, setContent] = useState('')
  const [category, setCategory] = useState<MemoryCategory>('GENERAL')
  const [busy, setBusy] = useState(false)
  const [formError, setFormError] = useState<string>()
  const [filter, setFilter] = useState<MemoryCategory | ''>('')
  const [editing, setEditing] = useState<{ id: string; content: string; category: MemoryCategory } | null>(null)

  async function add(e: FormEvent) {
    e.preventDefault()
    if (!content.trim()) return
    setBusy(true)
    setFormError(undefined)
    try {
      const m = await api.post<MemoryItem>('/memory', { content: content.trim(), category })
      setData((prev) => [m, ...(prev ?? [])])
      setContent('')
    } catch (err) {
      setFormError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  async function saveEdit() {
    if (!editing) return
    try {
      const m = await api.patch<MemoryItem>(`/memory/${editing.id}`, { content: editing.content.trim(), category: editing.category })
      setData((prev) => prev?.map((x) => (x.id === m.id ? m : x)))
      setEditing(null)
    } catch (err) {
      setFormError(errorMessage(err))
    }
  }

  async function remove(m: MemoryItem) {
    if (!window.confirm(`Forget "${m.content}"? This can't be undone.`)) return
    try {
      await api.delete(`/memory/${m.id}`)
      setData((prev) => prev?.filter((x) => x.id !== m.id))
    } catch (err) {
      setFormError(errorMessage(err))
    }
  }

  const items = (data ?? []).filter((m) => !filter || m.category === filter)

  return (
    <div className="mx-auto max-w-[820px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <PageHeader title="My Memory" icon={BrainCircuit} tint="sky" description="Everything NOVA remembers for you, in one place. Only NOVA’s on-device AI ever reads it." />

      <Card className="mt-6 p-4">
        <form onSubmit={add} className="space-y-3">
          <Field label="Add something for NOVA to remember" htmlFor="mem-content" hint="Tip: in the assistant you can also say “Remember that…”.">
            <Textarea id="mem-content" rows={2} maxLength={500} value={content} onChange={(e) => setContent(e.target.value)} placeholder="e.g. I prefer meetings after 11 am" className="min-h-[60px]" />
          </Field>
          <div className="flex flex-wrap items-end justify-between gap-3">
            <Field label="Category" htmlFor="mem-category">
              <Select id="mem-category" value={category} onChange={(e) => setCategory(e.target.value as MemoryCategory)} className="w-40">
                {CATEGORIES.map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
              </Select>
            </Field>
            <Button type="submit" variant="primary" icon={Plus} disabled={busy || !content.trim()}>Remember</Button>
          </div>
          {formError && <InlineAlert>{formError}</InlineAlert>}
        </form>
      </Card>

      <div className="mt-6 flex items-center justify-between gap-3">
        <p className="flex items-center gap-1.5 text-2xs text-fg-subtle"><Lock className="size-3" aria-hidden />Stored in your NOVA database; never sent to cloud AI{user.aiLocalOnly ? '' : ', even for general questions'}.</p>
        <Select aria-label="Filter memories" value={filter} onChange={(e) => setFilter(e.target.value as MemoryCategory | '')} className="w-36">
          <option value="">All</option>
          {CATEGORIES.map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
        </Select>
      </div>

      <div className="mt-3">
        {loading && !data ? (
          <LoadingCard rows={4} />
        ) : error ? (
          <Card><ErrorState description={errorMessage(error)} onRetry={reload} /></Card>
        ) : items.length === 0 ? (
          <Card><EmptyState icon={BrainCircuit} tint="sky" art={data?.length ? undefined : <Nova mood="thinking" size={80} decorative />} title={data?.length ? 'Nothing in this category' : 'NOVA doesn’t remember anything yet'} description="Memories help the assistant answer personal questions, like birthdays, preferences and routines." /></Card>
        ) : (
          <Card>
            <ul className="divide-y divide-border">
              {items.map((m) => (
                <li key={m.id} className="px-4 py-3">
                  {editing?.id === m.id ? (
                    <div className="space-y-2">
                      <Textarea aria-label="Edit memory" rows={2} maxLength={500} value={editing.content} onChange={(e) => setEditing({ ...editing, content: e.target.value })} className="min-h-[60px]" />
                      <div className="flex items-center gap-2">
                        <Select aria-label="Edit category" value={editing.category} onChange={(e) => setEditing({ ...editing, category: e.target.value as MemoryCategory })} className="w-36">
                          {CATEGORIES.map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
                        </Select>
                        <Button size="sm" variant="primary" icon={Check} onClick={saveEdit} disabled={!editing.content.trim()}>Save</Button>
                        <Button size="sm" icon={X} onClick={() => setEditing(null)}>Cancel</Button>
                      </div>
                    </div>
                  ) : (
                    <div className="flex items-start gap-3">
                      <div className="min-w-0 flex-1">
                        <p className="text-[13.5px] text-fg">{m.content}</p>
                        <p className="mt-1 flex items-center gap-2 text-2xs text-fg-subtle">
                          <Badge>{LABEL[m.category]}</Badge>
                          {m.source === 'CHAT' ? 'From a chat' : 'Added by you'} · {formatDate(m.createdAt, user.timezone, { day: 'numeric', month: 'short', year: 'numeric' })}
                        </p>
                      </div>
                      <IconButton icon={Pencil} label={`Edit "${m.content}"`} onClick={() => setEditing({ id: m.id, content: m.content, category: m.category })} />
                      <IconButton icon={Trash2} label={`Forget "${m.content}"`} onClick={() => remove(m)} />
                    </div>
                  )}
                </li>
              ))}
            </ul>
          </Card>
        )}
      </div>
    </div>
  )
}
