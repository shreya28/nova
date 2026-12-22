import clsx from 'clsx'
import { CheckCircle2, CheckSquare, Circle, Clock, Lock, Plus, Repeat, Search, Sparkles, Trash2 } from 'lucide-react'
import { useMemo, useState, type FormEvent } from 'react'
import { useSession } from '../../app/session'
import { Badge, Button, Card, EmptyState, ErrorState, Field, IconButton, InlineAlert, Input, LoadingCard, PageHeader, Select, Textarea } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatDate, formatTime, isoToZoned, relativeDue, zonedToIso } from '../../lib/format'
import type { Page, Task, TaskDraft, TaskSuggestion } from '../../lib/types'
import { useApi } from '../../lib/useApi'

type Filter = 'open' | 'done' | 'all'

const priorities: Record<number, { label: string; tone: 'danger' | 'warning' | 'accent' | 'neutral' }> = {
  1: { label: 'Urgent', tone: 'danger' },
  2: { label: 'High', tone: 'warning' },
  3: { label: 'Normal', tone: 'neutral' },
  4: { label: 'Low', tone: 'neutral' },
}

const recurrenceLabel: Record<string, string> = { 'FREQ=DAILY': 'Daily', 'FREQ=WEEKLY': 'Weekly', 'FREQ=MONTHLY': 'Monthly' }

export function TasksPage() {
  const { user } = useSession()
  const [filter, setFilter] = useState<Filter>('open')
  const [query, setQuery] = useState('')
  const path = useMemo(() => {
    const p = new URLSearchParams({ size: '200' })
    if (filter === 'done') p.set('status', 'DONE')
    if (query.trim()) p.set('q', query.trim())
    return `/tasks?${p}`
  }, [filter, query])
  const { data, error, loading, reload, setData } = useApi<Page<Task>>(path)
  const [actionError, setActionError] = useState<string>()
  const [editing, setEditing] = useState<string | null>(null)

  const tasks = useMemo(() => (data?.items ?? []).filter((t) => (filter === 'open' ? t.status !== 'DONE' : true)), [data, filter])
  const openIds = useMemo(() => new Set((data?.items ?? []).filter((t) => t.status !== 'DONE').map((t) => t.id)), [data])

  function replace(t: Task) {
    setData((prev) => prev && { ...prev, items: prev.items.map((x) => (x.id === t.id ? t : x)) })
  }

  async function toggle(t: Task) {
    setActionError(undefined)
    try {
      const updated = await api.post<Task>(`/tasks/${t.id}/${t.status === 'DONE' ? 'reopen' : 'complete'}`)
      replace(updated)
      if (updated.recurrenceRule && updated.status === 'DONE') reload() // next occurrence was created
    } catch (e) {
      setActionError(errorMessage(e))
    }
  }

  async function remove(t: Task) {
    if (!window.confirm(`Delete "${t.title}"? This can't be undone.`)) return
    setActionError(undefined)
    try {
      await api.delete(`/tasks/${t.id}`)
      setData((prev) => prev && { ...prev, items: prev.items.filter((x) => x.id !== t.id), totalItems: prev.totalItems - 1 })
    } catch (e) {
      setActionError(errorMessage(e))
    }
  }

  return (
    <div className="mx-auto max-w-[960px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <PageHeader title="My Tasks" icon={CheckSquare} description="Type naturally: “Pay rent on 1 Jan 9am every month !high ~10m”." />

      <QuickAdd timezone={user.timezone} onCreated={reload} />

      <div className="mt-5 flex flex-wrap items-center gap-2">
        <div role="tablist" aria-label="Filter tasks" className="inline-flex rounded-lg border border-border bg-surface p-0.5 shadow-card">
          {(['open', 'done', 'all'] as Filter[]).map((f) => (
            <button
              key={f}
              role="tab"
              type="button"
              aria-selected={filter === f}
              onClick={() => setFilter(f)}
              className={clsx('h-7 rounded-md px-3 text-xs font-medium capitalize transition-colors', filter === f ? 'bg-accent-soft text-accent' : 'text-fg-muted hover:text-fg')}
            >
              {f}
            </button>
          ))}
        </div>
        <div className="relative ml-auto w-full sm:w-64">
          <Search className="pointer-events-none absolute top-2.5 left-2.5 size-4 text-fg-subtle" aria-hidden />
          <Input aria-label="Search tasks" placeholder="Search tasks" value={query} onChange={(e) => setQuery(e.target.value)} className="pl-8" />
        </div>
      </div>

      {actionError && (
        <div className="mt-3">
          <InlineAlert>{actionError}</InlineAlert>
        </div>
      )}

      <div className="mt-3">
        {loading && !data ? (
          <LoadingCard rows={5} />
        ) : error ? (
          <Card>
            <ErrorState description={errorMessage(error)} onRetry={reload} />
          </Card>
        ) : tasks.length === 0 ? (
          <Card>
            <EmptyState
              icon={CheckSquare}
              title={query ? 'No matching tasks' : filter === 'done' ? 'Nothing completed yet' : 'You’re all clear'}
              description={query ? 'Try a different search.' : 'Add a task above. NOVA understands dates, times, priority and repeats.'}
            />
          </Card>
        ) : (
          <Card>
            <ul className="divide-y divide-border" aria-label="Tasks">
              {tasks.map((t) => {
                const blocked = t.status !== 'DONE' && t.dependsOn.some((d) => openIds.has(d))
                return (
                  <li key={t.id}>
                    <TaskRow task={t} blocked={blocked} timezone={user.timezone} onToggle={() => toggle(t)} onDelete={() => remove(t)} onEdit={() => setEditing(editing === t.id ? null : t.id)} expanded={editing === t.id} />
                    {editing === t.id && (
                      <TaskEditor
                        task={t}
                        timezone={user.timezone}
                        onSaved={(u) => {
                          replace(u)
                          setEditing(null)
                        }}
                        onCancel={() => setEditing(null)}
                      />
                    )}
                  </li>
                )
              })}
            </ul>
          </Card>
        )}
        {data && <p className="mt-2 text-2xs text-fg-subtle">{tasks.length} shown</p>}
      </div>
    </div>
  )
}

function TaskRow({ task: t, blocked, timezone, onToggle, onDelete, onEdit, expanded }: { task: Task; blocked: boolean; timezone: string; onToggle: () => void; onDelete: () => void; onEdit: () => void; expanded: boolean }) {
  const done = t.status === 'DONE'
  const due = t.dueAt ? relativeDue(t.dueAt) : null
  const p = priorities[t.priority]
  return (
    <div className="group flex items-start gap-3 px-4 py-3">
      <button
        type="button"
        onClick={onToggle}
        disabled={blocked}
        aria-label={done ? `Mark "${t.title}" as not done` : `Complete "${t.title}"`}
        title={blocked ? 'Finish the tasks this depends on first' : undefined}
        className="mt-0.5 text-fg-subtle transition-colors hover:text-accent disabled:cursor-not-allowed"
      >
        {done ? <CheckCircle2 className="size-[18px] text-success" aria-hidden /> : blocked ? <Lock className="size-[18px]" aria-hidden /> : <Circle className="size-[18px]" aria-hidden />}
      </button>
      <button type="button" onClick={onEdit} aria-expanded={expanded} className="min-w-0 flex-1 text-left">
        <p className={clsx('text-[13px] font-medium', done ? 'text-fg-subtle line-through' : 'text-fg')}>{t.title}</p>
        <div className="mt-1 flex flex-wrap items-center gap-1.5 text-2xs text-fg-subtle">
          {t.priority <= 2 && !done && <Badge tone={p.tone}>{p.label}</Badge>}
          {blocked && <Badge tone="warning">Blocked</Badge>}
          {t.dueAt && (
            <span className={clsx('inline-flex items-center gap-1', due?.overdue && !done && 'font-medium text-danger')}>
              <Clock className="size-3" aria-hidden />
              {formatDate(t.dueAt, timezone, { weekday: 'short', day: 'numeric', month: 'short' })}, {formatTime(t.dueAt, timezone)}
              {!done && ` · ${due?.label}`}
            </span>
          )}
          {t.recurrenceRule && (
            <span className="inline-flex items-center gap-1">
              <Repeat className="size-3" aria-hidden />
              {recurrenceLabel[t.recurrenceRule.split(';')[0]] ?? 'Repeats'}
            </span>
          )}
          {t.estimatedMinutes && <span>~{t.estimatedMinutes >= 60 ? `${Math.round((t.estimatedMinutes / 60) * 10) / 10}h` : `${t.estimatedMinutes}m`}</span>}
        </div>
      </button>
      <IconButton icon={Trash2} label={`Delete "${t.title}"`} onClick={onDelete} className="opacity-60 group-hover:opacity-100 focus:opacity-100" />
    </div>
  )
}

function QuickAdd({ timezone, onCreated }: { timezone: string; onCreated: () => void }) {
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()
  const [last, setLast] = useState<TaskDraft & { id: string }>()

  async function submit(e: FormEvent) {
    e.preventDefault()
    if (!text.trim()) return
    setBusy(true)
    setError(undefined)
    try {
      const draft = await api.post<TaskDraft>('/tasks/parse', { text: text.trim() })
      const created = await api.post<Task>('/tasks', {
        title: draft.title,
        dueAt: draft.dueAt,
        priority: draft.priority ?? undefined,
        recurrenceRule: draft.recurrenceRule ?? undefined,
        estimatedMinutes: draft.estimatedMinutes ?? undefined,
      })
      setLast({ ...draft, id: created.id })
      setText('')
      onCreated()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={submit} className="mt-5">
      <div className="flex gap-2">
        <Input aria-label="New task" placeholder="Add a task…" value={text} onChange={(e) => setText(e.target.value)} maxLength={300} className="h-10" />
        <Button type="submit" variant="primary" icon={Plus} disabled={busy || !text.trim()} className="h-10">
          Add
        </Button>
      </div>
      {error && (
        <div className="mt-2">
          <InlineAlert>{error}</InlineAlert>
        </div>
      )}
      {last && !error && (
        <p className="mt-2 text-2xs text-fg-subtle" role="status">
          Added “{last.title}”
          {last.dueAt && ` · due ${formatDate(last.dueAt, timezone, { weekday: 'short', day: 'numeric', month: 'short' })} ${formatTime(last.dueAt, timezone)}`}
          {last.priority && ` · ${priorities[last.priority].label.toLowerCase()} priority`}
          {last.recurrenceRule && ` · repeats ${recurrenceLabel[last.recurrenceRule]?.toLowerCase()}`}
        </p>
      )}
    </form>
  )
}

function TaskEditor({ task, timezone, onSaved, onCancel }: { task: Task; timezone: string; onSaved: (t: Task) => void; onCancel: () => void }) {
  const zoned = task.dueAt ? isoToZoned(task.dueAt, timezone) : null
  const [title, setTitle] = useState(task.title)
  const [notes, setNotes] = useState(task.notes ?? '')
  const [priority, setPriority] = useState(String(task.priority))
  const [dueDate, setDueDate] = useState(zoned?.date ?? '')
  const [dueTime, setDueTime] = useState(zoned?.time ?? '18:00')
  const [estimate, setEstimate] = useState(task.estimatedMinutes ? String(task.estimatedMinutes) : '')
  const [recurrence, setRecurrence] = useState(task.recurrenceRule ?? '')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()
  const [suggestion, setSuggestion] = useState<TaskSuggestion>()
  const [suggesting, setSuggesting] = useState(false)
  const id = task.id.slice(-8)

  async function suggest() {
    setSuggesting(true)
    setError(undefined)
    try {
      const dueAt = dueDate ? zonedToIso(dueDate, dueTime || '18:00', timezone) : undefined
      setSuggestion(await api.post<TaskSuggestion>('/insights/task-suggestion', { title: title.trim(), dueAt }))
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setSuggesting(false)
    }
  }

  function applySuggestion(s: TaskSuggestion) {
    if (s.priority) setPriority(String(s.priority))
    if (s.minutes) setEstimate(String(s.minutes))
    setSuggestion(undefined)
  }

  async function save(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(undefined)
    try {
      const body = {
        title: title.trim(),
        notes,
        priority: Number(priority),
        ...(dueDate ? { dueAt: zonedToIso(dueDate, dueTime || '18:00', timezone) } : { clearDueAt: true }),
        ...(estimate ? { estimatedMinutes: Number(estimate) } : { clearEstimate: true }),
        ...(recurrence ? { recurrenceRule: recurrence } : { clearRecurrence: true }),
      }
      onSaved(await api.patch<Task>(`/tasks/${task.id}`, body, { 'If-Match': `"${task.version}"` }))
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={save} className="space-y-3 border-t border-border bg-surface-2/40 px-4 py-4" aria-label={`Edit ${task.title}`}>
      <Field label="Title" htmlFor={`title-${id}`}>
        <Input id={`title-${id}`} value={title} onChange={(e) => setTitle(e.target.value)} required maxLength={200} />
      </Field>
      <div className="grid gap-3 sm:grid-cols-4">
        <Field label="Due date" htmlFor={`date-${id}`}>
          <Input id={`date-${id}`} type="date" value={dueDate} onChange={(e) => setDueDate(e.target.value)} />
        </Field>
        <Field label="Time" htmlFor={`time-${id}`}>
          <Input id={`time-${id}`} type="time" value={dueTime} onChange={(e) => setDueTime(e.target.value)} disabled={!dueDate} />
        </Field>
        <Field label="Priority" htmlFor={`prio-${id}`}>
          <Select id={`prio-${id}`} value={priority} onChange={(e) => setPriority(e.target.value)}>
            {[1, 2, 3, 4].map((p) => (
              <option key={p} value={p}>
                {priorities[p].label}
              </option>
            ))}
          </Select>
        </Field>
        <Field label="Estimate (min)" htmlFor={`est-${id}`}>
          <Input id={`est-${id}`} type="number" min={1} max={10080} value={estimate} onChange={(e) => setEstimate(e.target.value)} />
        </Field>
      </div>
      <div className="flex flex-wrap items-start gap-2">
        <Button size="sm" icon={Sparkles} onClick={suggest} disabled={suggesting || !title.trim()}>
          {suggesting ? 'Suggesting…' : 'Suggest priority and time'}
        </Button>
        {suggestion && (
          <div className="min-w-0 flex-1 rounded-lg border border-border bg-surface px-3 py-2 text-xs" role="status">
            {suggestion.priority == null && suggestion.minutes == null ? (
              <p className="text-fg-muted">No suggestion yet. {suggestion.priorityWhy ?? suggestion.minutesWhy ?? 'Add a few more tasks with priorities and estimates first.'}</p>
            ) : (
              <>
                <p className="font-medium text-fg">
                  {[suggestion.priority && `${priorities[suggestion.priority].label} priority`, suggestion.minutes && `about ${suggestion.minutes} min`].filter(Boolean).join(' · ')}
                </p>
                <ul className="mt-1 space-y-0.5 text-fg-muted">
                  {suggestion.priority != null && (
                    <li>
                      <Badge tone={suggestion.priorityMethod === 'ML' ? 'accent' : 'neutral'}>{suggestion.priorityMethod === 'ML' ? 'Learned' : 'Rule'}</Badge> {suggestion.priorityWhy}
                    </li>
                  )}
                  {suggestion.minutes != null && (
                    <li>
                      <Badge tone={suggestion.minutesMethod === 'ML' ? 'accent' : 'neutral'}>{suggestion.minutesMethod === 'ML' ? 'Learned' : 'Rule'}</Badge> {suggestion.minutesWhy}
                    </li>
                  )}
                </ul>
                <div className="mt-2 flex gap-2">
                  <Button size="sm" variant="primary" onClick={() => applySuggestion(suggestion)}>
                    Use suggestion
                  </Button>
                  <Button size="sm" variant="ghost" onClick={() => setSuggestion(undefined)}>
                    Dismiss
                  </Button>
                </div>
              </>
            )}
          </div>
        )}
      </div>
      <Field label="Repeats" htmlFor={`rec-${id}`}>
        <Select id={`rec-${id}`} value={recurrence} onChange={(e) => setRecurrence(e.target.value)}>
          <option value="">Doesn’t repeat</option>
          <option value="FREQ=DAILY">Daily</option>
          <option value="FREQ=WEEKLY">Weekly</option>
          <option value="FREQ=MONTHLY">Monthly</option>
        </Select>
      </Field>
      <Field label="Notes" htmlFor={`notes-${id}`}>
        <Textarea id={`notes-${id}`} value={notes} onChange={(e) => setNotes(e.target.value)} maxLength={5000} />
      </Field>
      {error && <InlineAlert>{error}</InlineAlert>}
      <div className="flex justify-end gap-2">
        <Button variant="ghost" onClick={onCancel}>
          Cancel
        </Button>
        <Button type="submit" variant="primary" disabled={busy || !title.trim()}>
          {busy ? 'Saving…' : 'Save'}
        </Button>
      </div>
    </form>
  )
}
