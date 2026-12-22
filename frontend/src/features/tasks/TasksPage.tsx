import clsx from 'clsx'
import { Check, Clock, ListChecks, Lock, Plus, Repeat, Search, Sparkles, Trash2, Wand2 } from 'lucide-react'
import { AnimatePresence, motion } from 'motion/react'
import { useMemo, useState, type FormEvent } from 'react'
import { useSession } from '../../app/session'
import { Badge, Button, Card, EmptyState, ErrorState, Field, IconButton, InlineAlert, Input, LoadingCard, PageHeader, Select, Textarea } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatDate, formatTime, isoToZoned, relativeDue, zonedToIso } from '../../lib/format'
import type { Page, Task, TaskDraft, TaskSuggestion } from '../../lib/types'
import { useApi } from '../../lib/useApi'
import { Nova } from '../../components/nova/Nova'
import { useNova } from '../../components/nova/nova-context'
import { useToast } from '../../components/ui/toast-context'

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
  const nova = useNova()
  const toast = useToast()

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
      if (updated.status === 'DONE') {
        const left = openIds.size - 1
        toast.show({
          title: left === 0 ? 'Every task done. Amazing!' : ['Yay! One less thing to worry about.', 'Done and dusted!', 'Look at you go!'][Math.floor(Math.random() * 3)],
          description: `“${t.title}” is complete.${updated.recurrenceRule ? ' The next one is already lined up.' : ''}`,
          tone: 'success',
          calmTitle: 'Task completed.',
          mood: left === 0 ? 'proud' : 'excited',
        })
        nova.flash(left === 0 ? 'proud' : 'excited', left === 0 ? 'All tasks done. So proud of you!' : 'Nice one! Ticked off.', 4000)
      }
    } catch (e) {
      setActionError(errorMessage(e))
      nova.flash('error', 'Hmm, that didn’t save. Mind trying again?')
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
      <PageHeader title="My Tasks" icon={ListChecks} tint="lavender" description="Everything you need to get done. Just type it the way you’d say it." />

      <QuickAdd timezone={user.timezone} onCreated={reload} />

      <div className="mt-5 flex flex-wrap items-center gap-2">
        <div role="tablist" aria-label="Filter tasks" className="inline-flex rounded-full bg-surface-2 p-1">
          {(['open', 'done', 'all'] as Filter[]).map((f) => (
            <button
              key={f}
              role="tab"
              type="button"
              aria-selected={filter === f}
              onClick={() => setFilter(f)}
              className={clsx('h-8 rounded-full px-4 text-sm font-semibold capitalize transition-colors', filter === f ? 'bg-surface text-fg shadow-card' : 'text-fg-muted hover:text-fg')}
            >
              {f}
            </button>
          ))}
        </div>
        <div className="relative ml-auto w-full sm:w-64">
          <Search className="pointer-events-none absolute top-3 left-3.5 size-4 text-fg-subtle" aria-hidden />
          <Input aria-label="Search tasks" placeholder="Search tasks" value={query} onChange={(e) => setQuery(e.target.value)} className="rounded-full pl-10" />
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
              icon={ListChecks}
              tint="lavender"
              art={!query && filter === 'open' ? <Nova mood="proud" size={88} decorative /> : undefined}
              title={query ? 'No matching tasks' : filter === 'done' ? 'Nothing completed yet' : 'You’re all clear'}
              description={query ? 'Try a different search.' : filter === 'done' ? 'Ticked-off tasks will collect here.' : 'Nothing on your plate. Add a task above whenever you’re ready.'}
            />
          </Card>
        ) : (
          <Card>
            <ul className="divide-y divide-border" aria-label="Tasks">
              <AnimatePresence initial={false}>
              {tasks.map((t) => {
                const blocked = t.status !== 'DONE' && t.dependsOn.some((d) => openIds.has(d))
                return (
                  <motion.li key={t.id} layout="position" exit={{ opacity: 0, x: 32, transition: { duration: 0.25 } }}>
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
                  </motion.li>
                )
              })}
              </AnimatePresence>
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
    <div className="group flex items-start gap-3 px-4 py-3.5 transition-colors hover:bg-surface-hover/60">
      <motion.button
        type="button"
        onClick={onToggle}
        disabled={blocked}
        whileTap={{ scale: 0.8 }}
        aria-label={done ? `Mark "${t.title}" as not done` : `Complete "${t.title}"`}
        title={blocked ? 'Finish the tasks this depends on first' : undefined}
        className={clsx(
          'mt-0.5 flex size-6 shrink-0 items-center justify-center rounded-full border-2 transition-colors disabled:cursor-not-allowed',
          done ? 'border-success bg-success text-white' : blocked ? 'border-border bg-surface-2 text-fg-faint' : 'border-border-strong text-transparent hover:border-success hover:bg-success-soft hover:text-success',
        )}
      >
        {blocked && !done ? <Lock className="size-3" aria-hidden /> : <Check className="size-3.5" strokeWidth={3} aria-hidden />}
      </motion.button>
      <button type="button" onClick={onEdit} aria-expanded={expanded} className="min-w-0 flex-1 text-left">
        <p className={clsx('text-sm font-semibold', done ? 'text-fg-faint line-through decoration-2' : 'text-fg')}>{t.title}</p>
        <div className="mt-1 flex flex-wrap items-center gap-1.5 text-xs text-fg-subtle">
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
  const nova = useNova()

  async function submit(e: FormEvent) {
    e.preventDefault()
    if (!text.trim()) return
    setBusy(true)
    setError(undefined)
    const done = nova.busy('thinking', 'Reading your task…')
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
      done()
      setBusy(false)
    }
  }

  const examples = ['Pay rent on 1st every month !high', 'Call mum tomorrow 7pm', 'Renew passport next Friday ~30m']

  return (
    <form onSubmit={submit} className="mt-5 rounded-card bg-lavender/50 p-3 sm:p-4 dark:bg-lavender/30">
      <div className="flex gap-2">
        <div className="relative flex-1">
          <Wand2 className="pointer-events-none absolute top-3.5 left-4 size-5 text-lavender-ink" aria-hidden />
          <Input
            aria-label="New task"
            placeholder="What do you need to do?"
            value={text}
            onChange={(e) => setText(e.target.value)}
            maxLength={300}
            className="h-12 rounded-full border-transparent pl-12 text-base shadow-card"
          />
        </div>
        <Button type="submit" variant="primary" size="lg" icon={Plus} disabled={busy || !text.trim()}>
          Add
        </Button>
      </div>
      <div className="mt-2.5 flex flex-wrap items-center gap-1.5 text-xs">
        <span className="text-fg-subtle">Try:</span>
        {examples.map((x) => (
          <button key={x} type="button" onClick={() => setText(x)} className="rounded-full bg-surface/80 px-2.5 py-1 font-medium text-lavender-ink hover:bg-surface">
            {x}
          </button>
        ))}
      </div>
      {error && (
        <div className="mt-2">
          <InlineAlert>{error}</InlineAlert>
        </div>
      )}
      {last && !error && (
        <p className="mt-2.5 flex items-center gap-1.5 text-xs font-medium text-lavender-ink" role="status">
          <Sparkles className="size-3.5" aria-hidden />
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
    <form onSubmit={save} className="space-y-3 border-t border-border bg-surface-2/60 px-4 py-4 sm:px-5" aria-label={`Edit ${task.title}`}>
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
          <div className="min-w-0 flex-1 rounded-2xl border border-border bg-surface px-3.5 py-2.5 text-xs" role="status">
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
                      <Badge tone={suggestion.priorityMethod === 'ML' ? 'accent' : 'neutral'}>{suggestion.priorityMethod === 'ML' ? 'Learned from your tasks' : 'Simple rule'}</Badge> {suggestion.priorityWhy}
                    </li>
                  )}
                  {suggestion.minutes != null && (
                    <li>
                      <Badge tone={suggestion.minutesMethod === 'ML' ? 'accent' : 'neutral'}>{suggestion.minutesMethod === 'ML' ? 'Learned from your tasks' : 'Simple rule'}</Badge> {suggestion.minutesWhy}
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
