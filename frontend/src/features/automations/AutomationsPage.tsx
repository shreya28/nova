import clsx from 'clsx'
import { Bot, Check, ChevronDown, History, Pause, Play, Plus, ShieldCheck, Sparkles, Trash2, Workflow, X, Zap, type LucideIcon } from 'lucide-react'
import { useState, type FormEvent, type ReactNode } from 'react'
import { Nova } from '../../components/nova/Nova'
import { tintClasses, type Tint } from '../../components/ui/tints'
import { useSession } from '../../app/session'
import { Badge, Button, Card, CardHeader, EmptyState, ErrorState, Field, IconButton, InlineAlert, Input, LoadingCard, PageHeader, Select } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatDate, formatTime } from '../../lib/format'
import type { ActionType, Automation, AutomationCatalog, AutomationExecution, Condition, ExecutionStatus, FieldType, TriggerEvent } from '../../lib/types'
import { useApi } from '../../lib/useApi'

const triggerLabels: Record<TriggerEvent, string> = {
  'finance.bill_created': 'A bill is added',
  'task.created': 'A task is created',
  'calendar.event_created': 'An event is added',
  'document.uploaded': 'A document is uploaded',
  'pipeline.needs_review': 'A bill needs review',
}

const actionLabels: Record<ActionType, string> = {
  CREATE_TASK: 'Create a task',
  NOTIFY: 'Send me an in-app notification',
  BRIEFING: 'Prepare my daily briefing',
}

const opLabels: Record<Condition['op'], string> = { equals: 'is', contains: 'contains', gte: 'is at least', lte: 'is at most' }
const opsFor: Record<FieldType, Condition['op'][]> = { TEXT: ['equals', 'contains'], NUMBER: ['gte', 'lte', 'equals'], BOOLEAN: ['equals'] }

const statusInfo: Record<ExecutionStatus, { label: string; tone: 'success' | 'neutral' | 'danger' | 'warning' | 'accent' }> = {
  SUCCEEDED: { label: 'Done', tone: 'success' },
  SKIPPED: { label: 'Skipped', tone: 'neutral' },
  FAILED: { label: 'Failed', tone: 'danger' },
  AWAITING_APPROVAL: { label: 'Needs approval', tone: 'warning' },
  REJECTED: { label: 'Rejected', tone: 'neutral' },
}

interface Draft {
  name: string
  triggerType: 'EVENT' | 'SCHEDULE'
  triggerEvent: TriggerEvent
  scheduleTime: string
  conditions: Condition[]
  actionType: ActionType
  title: string
  body: string
  dueOffsetDays: string
  priority: string
  approvalMode: 'AUTO' | 'ASK'
}

const blank: Draft = {
  name: '',
  triggerType: 'EVENT',
  triggerEvent: 'finance.bill_created',
  scheduleTime: '08:00',
  conditions: [],
  actionType: 'CREATE_TASK',
  title: '',
  body: '',
  dueOffsetDays: '0',
  priority: '2',
  approvalMode: 'AUTO',
}

/** Ready-made starting points. Each is just a filled-in form the user can change before saving. */
const templates: { label: string; description: string; draft: Draft }[] = [
  {
    label: 'Bill reminder',
    description: 'A task 3 days before every new bill is due.',
    draft: { ...blank, name: 'Bill reminder', title: 'Pay {provider} bill ({amount})', dueOffsetDays: '-3', priority: '1' },
  },
  {
    label: 'Morning briefing',
    description: 'Your day at a glance, every morning at 8.',
    draft: { ...blank, name: 'Morning briefing', triggerType: 'SCHEDULE', actionType: 'BRIEFING' },
  },
  {
    label: 'Review alert',
    description: 'Tell me when a bill couldn’t be read automatically.',
    draft: { ...blank, name: 'Review alert', triggerEvent: 'pipeline.needs_review', actionType: 'NOTIFY', title: 'Check {filename}', body: 'NOVA couldn’t read every detail of this bill.' },
  },
]

function toDraft(a: Automation): Draft {
  return {
    name: a.name,
    triggerType: a.triggerType,
    triggerEvent: a.triggerEvent ?? 'finance.bill_created',
    scheduleTime: a.scheduleTime?.slice(0, 5) ?? '08:00',
    conditions: a.conditions,
    actionType: a.actionType,
    title: String(a.actionParams.title ?? ''),
    body: String(a.actionParams.body ?? ''),
    dueOffsetDays: String(a.actionParams.dueOffsetDays ?? 0),
    priority: String(a.actionParams.priority ?? 2),
    approvalMode: a.approvalMode,
  }
}

function toRequest(d: Draft) {
  const params: Record<string, string | number> = {}
  if (d.actionType === 'CREATE_TASK') Object.assign(params, { title: d.title, dueOffsetDays: Number(d.dueOffsetDays), priority: Number(d.priority) })
  if (d.actionType === 'NOTIFY') Object.assign(params, { title: d.title, ...(d.body.trim() ? { body: d.body } : {}) })
  return {
    name: d.name,
    triggerType: d.triggerType,
    triggerEvent: d.triggerType === 'EVENT' ? d.triggerEvent : null,
    scheduleTime: d.triggerType === 'SCHEDULE' ? d.scheduleTime : null,
    conditions: d.conditions,
    actionType: d.actionType,
    actionParams: params,
    approvalMode: d.approvalMode,
  }
}

function describeTrigger(a: Pick<Automation, 'triggerType' | 'triggerEvent' | 'scheduleTime'>) {
  return a.triggerType === 'SCHEDULE' ? `Every day at ${a.scheduleTime?.slice(0, 5)}` : triggerLabels[a.triggerEvent as TriggerEvent]
}

export function AutomationsPage() {
  const list = useApi<Automation[]>('/automations')
  const catalog = useApi<AutomationCatalog>('/automations/catalog')
  const pending = useApi<AutomationExecution[]>('/automations/executions?status=AWAITING_APPROVAL')
  const [editing, setEditing] = useState<{ id?: string; draft: Draft } | null>(null)

  function refresh() {
    list.reload()
    pending.reload()
  }

  return (
    <div className="mx-auto max-w-5xl space-y-5 px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <PageHeader
        title="Automations"
        icon={Workflow}
        tint="butter"
        description="Let NOVA handle repetitive things. Automations act only inside NOVA and never send anything outside it."
        actions={!editing && <Button variant="primary" icon={Plus} onClick={() => setEditing({ draft: blank })}>New automation</Button>}
      />

      {(pending.data?.length ?? 0) > 0 && <Approvals items={pending.data ?? []} onDone={refresh} />}

      {editing && catalog.data && (
        <Editor
          key={editing.id ?? 'new'}
          id={editing.id}
          initial={editing.draft}
          catalog={catalog.data}
          onCancel={() => setEditing(null)}
          onSaved={() => {
            setEditing(null)
            refresh()
          }}
        />
      )}

      {list.loading && !list.data ? (
        <LoadingCard rows={4} />
      ) : list.error && !list.data ? (
        <Card>
          <ErrorState description={errorMessage(list.error)} onRetry={list.reload} />
        </Card>
      ) : list.data && list.data.length === 0 ? (
        <Card>
          <EmptyState icon={Workflow} tint="butter" art={<Nova mood="happy" size={80} decorative />} title="No automations yet" description="Start from a template below, or build your own little recipe." />
          <div className="grid gap-3 border-t border-border p-4 sm:grid-cols-3">
            {templates.map((t) => (
              <button
                key={t.label}
                type="button"
                onClick={() => setEditing({ draft: t.draft })}
                className="rounded-lg border border-border p-3 text-left transition-colors hover:border-border-strong hover:bg-surface-hover"
              >
                <p className="text-xs font-medium">{t.label}</p>
                <p className="mt-0.5 text-xs text-fg-subtle">{t.description}</p>
              </button>
            ))}
          </div>
        </Card>
      ) : (
        <ul className="space-y-3" aria-label="Your automations">
          {list.data?.map((a) => (
            <AutomationRow key={a.id} a={a} onChanged={refresh} onEdit={() => setEditing({ id: a.id, draft: toDraft(a) })} />
          ))}
        </ul>
      )}
    </div>
  )
}

function Approvals({ items, onDone }: { items: AutomationExecution[]; onDone: () => void }) {
  const [busy, setBusy] = useState<string>()
  const [error, setError] = useState<string>()
  async function decide(id: string, decision: 'approve' | 'reject') {
    setBusy(id)
    setError(undefined)
    try {
      await api.post(`/automations/executions/${id}/${decision}`)
      onDone()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(undefined)
    }
  }
  return (
    <Card className="border-warning/40">
      <CardHeader icon={ShieldCheck} title="Waiting for your approval" description="These automations are set to ask first. Nothing happens until you approve." />
      {error && (
        <div className="px-5 pb-3">
          <InlineAlert>{error}</InlineAlert>
        </div>
      )}
      <ul className="divide-y divide-border border-t border-border">
        {items.map((e) => (
          <li key={e.id} className="flex flex-wrap items-center gap-3 px-5 py-3">
            <div className="min-w-0 flex-1">
              <p className="text-xs font-medium">{String(e.planned?.title ?? 'Run automation')}</p>
              <p className="text-xs text-fg-subtle">
                From “{e.automationName}” · {formatDate(e.startedAt)} {formatTime(e.startedAt)}
                {e.planned?.dueAt ? ` · due ${formatDate(String(e.planned.dueAt))}` : ''}
              </p>
            </div>
            <Button size="sm" variant="primary" icon={Check} disabled={busy === e.id} onClick={() => decide(e.id, 'approve')}>
              Approve
            </Button>
            <Button size="sm" variant="ghost" icon={X} disabled={busy === e.id} onClick={() => decide(e.id, 'reject')}>
              Reject
            </Button>
          </li>
        ))}
      </ul>
    </Card>
  )
}

function AutomationRow({ a, onChanged, onEdit }: { a: Automation; onChanged: () => void; onEdit: () => void }) {
  const { user } = useSession()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()
  const [notice, setNotice] = useState<string>()
  const [showHistory, setShowHistory] = useState(false)
  const [confirmDelete, setConfirmDelete] = useState(false)
  const paused = a.status === 'PAUSED'

  async function act(fn: () => Promise<unknown>, done?: string) {
    setBusy(true)
    setError(undefined)
    setNotice(undefined)
    try {
      await fn()
      if (done) setNotice(done)
      onChanged()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
    }
  }

  return (
    <li>
      <Card className={clsx(paused && 'opacity-75')}>
        <div className="flex flex-wrap items-start gap-3 p-4">
          <span className={clsx('mt-0.5 grid size-10 place-items-center rounded-2xl', paused ? 'bg-surface-2 text-fg-faint' : 'bg-butter text-butter-ink')}>
            <Zap className="size-5" aria-hidden />
          </span>
          <div className="min-w-0 flex-1">
            <div className="flex flex-wrap items-center gap-2">
              <h2 className="font-display text-base font-extrabold">{a.name}</h2>
              <Badge tone={paused ? 'neutral' : 'success'}>{paused ? 'Paused' : 'On'}</Badge>
              {a.approvalMode === 'ASK' && <Badge tone="warning">Asks first</Badge>}
              {a.origin === 'AGENT' && (
                <Badge tone="accent">
                  <Bot className="size-3" aria-hidden />
                  Set up by an agent
                </Badge>
              )}
            </div>
            <p className="mt-2 flex flex-wrap items-center gap-1.5 text-xs text-fg-muted">
              <span className="rounded-full bg-sky px-2.5 py-1 font-bold text-sky-ink">When</span>
              <span>
                {describeTrigger(a).toLowerCase()}
                {a.conditions.length > 0 && ` and ${a.conditions.map((c) => `${c.field} ${opLabels[c.op]} ${String(c.value)}`).join(' and ')}`}
              </span>
              <span className="rounded-full bg-pink px-2.5 py-1 font-bold text-pink-ink">NOVA does</span>
              <span>
                {actionLabels[a.actionType].toLowerCase()}
                {a.actionParams.title ? `: “${a.actionParams.title}”` : ''}
              </span>
            </p>
            <p className="mt-1 text-xs text-fg-subtle">
              {a.lastRunAt ? `Last ran ${formatDate(a.lastRunAt, user.timezone)} ${formatTime(a.lastRunAt, user.timezone)}` : 'Hasn’t run yet'}
              {a.nextRunAt && ` · next ${formatDate(a.nextRunAt, user.timezone)} ${formatTime(a.nextRunAt, user.timezone)}`}
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-1">
            {a.triggerType === 'SCHEDULE' && !paused && (
              <Button size="sm" variant="secondary" icon={Play} disabled={busy} onClick={() => act(() => api.post(`/automations/${a.id}/run`), 'Ran just now. See the history below.')}>
                Run now
              </Button>
            )}
            <Button size="sm" variant="ghost" icon={paused ? Play : Pause} disabled={busy} onClick={() => act(() => api.post(`/automations/${a.id}/${paused ? 'resume' : 'pause'}`))}>
              {paused ? 'Resume' : 'Pause'}
            </Button>
            <Button size="sm" variant="ghost" disabled={busy} onClick={onEdit}>
              Edit
            </Button>
            <IconButton icon={Trash2} label={`Delete ${a.name}`} disabled={busy} onClick={() => setConfirmDelete(true)} />
          </div>
        </div>
        {confirmDelete && (
          <div className="flex flex-wrap items-center gap-2 border-t border-border bg-danger/5 px-4 py-3 text-xs">
            <span className="flex-1">Delete “{a.name}” and its history? This can’t be undone.</span>
            <Button size="sm" variant="danger" disabled={busy} onClick={() => act(() => api.delete(`/automations/${a.id}`))}>
              Delete
            </Button>
            <Button size="sm" variant="ghost" onClick={() => setConfirmDelete(false)}>
              Keep it
            </Button>
          </div>
        )}
        {(error || notice) && <div className="px-4 pb-3">{error ? <InlineAlert>{error}</InlineAlert> : <InlineAlert tone="success">{notice}</InlineAlert>}</div>}
        <div className="border-t border-border">
          <button
            type="button"
            onClick={() => setShowHistory((s) => !s)}
            aria-expanded={showHistory}
            className="flex w-full items-center gap-2 px-4 py-2 text-left text-xs text-fg-subtle hover:text-fg"
          >
            <History className="size-3.5" aria-hidden />
            History
            <ChevronDown className={clsx('ml-auto size-3.5 transition-transform', showHistory && 'rotate-180')} aria-hidden />
          </button>
          {showHistory && <ExecutionHistory id={a.id} />}
        </div>
      </Card>
    </li>
  )
}

function ExecutionHistory({ id }: { id: string }) {
  const { user } = useSession()
  const { data, error, loading } = useApi<AutomationExecution[]>(`/automations/${id}/executions?limit=10`)
  if (loading && !data) return <p className="px-4 pb-3 text-xs text-fg-subtle">Loading…</p>
  if (error) return <p className="px-4 pb-3 text-xs text-danger">{errorMessage(error)}</p>
  if (!data?.length) return <p className="px-4 pb-3 text-xs text-fg-subtle">No runs yet.</p>
  return (
    <ul className="space-y-1.5 px-4 pb-3">
      {data.map((e) => (
        <li key={e.id} className="flex flex-wrap items-center gap-2 text-xs">
          <Badge tone={statusInfo[e.status].tone}>{statusInfo[e.status].label}</Badge>
          <span className="text-fg-subtle">
            {formatDate(e.startedAt, user.timezone)} {formatTime(e.startedAt, user.timezone)}
          </span>
          <span className="min-w-0 flex-1 truncate text-fg-muted">{e.detail}</span>
        </li>
      ))}
    </ul>
  )
}

function Editor({ id, initial, catalog, onCancel, onSaved }: { id?: string; initial: Draft; catalog: AutomationCatalog; onCancel: () => void; onSaved: () => void }) {
  const [d, setD] = useState<Draft>(initial)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()
  const fields = d.triggerType === 'SCHEDULE' ? catalog.schedule : catalog.events[d.triggerEvent]
  const fieldNames = Object.keys(fields)
  const set = (patch: Partial<Draft>) => setD((prev) => ({ ...prev, ...patch }))
  const placeholderHint = fieldNames.map((f) => `{${f}}`).join(' ')

  async function save(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(undefined)
    try {
      if (id) await api.patch(`/automations/${id}`, toRequest(d))
      else await api.post('/automations', toRequest(d))
      onSaved()
    } catch (err) {
      setError(errorMessage(err))
      setBusy(false)
    }
  }

  function setTrigger(value: string) {
    // Conditions refer to the trigger's fields, so they reset when it changes. A briefing needs a daily time.
    if (value === 'SCHEDULE') set({ triggerType: 'SCHEDULE', conditions: [] })
    else set({ triggerType: 'EVENT', triggerEvent: value as TriggerEvent, conditions: [], actionType: d.actionType === 'BRIEFING' ? 'CREATE_TASK' : d.actionType })
  }

  return (
    <Card>
      <CardHeader tint="butter" icon={Workflow} title={id ? 'Edit automation' : 'New automation'} description="Build it like a little recipe: when this happens, NOVA does this, then lets you know." />
      <form onSubmit={save} className="space-y-4 border-t border-border p-5">
        <Field label="Name" htmlFor="auto-name">
          <Input id="auto-name" value={d.name} maxLength={100} required onChange={(e) => set({ name: e.target.value })} />
        </Field>
        <ol className="space-y-0" aria-label="How this automation works">
        <Block step="When" tint="sky" icon={Zap} hint="Something happens, or a time of day arrives.">
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label="What happens" htmlFor="auto-trigger">
            <Select id="auto-trigger" value={d.triggerType === 'SCHEDULE' ? 'SCHEDULE' : d.triggerEvent} onChange={(e) => setTrigger(e.target.value)}>
              {(Object.keys(catalog.events) as TriggerEvent[]).map((t) => (
                <option key={t} value={t}>
                  {triggerLabels[t]}
                </option>
              ))}
              <option value="SCHEDULE">Every day at a set time</option>
            </Select>
          </Field>
          {d.triggerType === 'SCHEDULE' && (
            <Field label="Time" htmlFor="auto-time" hint="In your time zone.">
              <Input id="auto-time" type="time" value={d.scheduleTime} required onChange={(e) => set({ scheduleTime: e.target.value })} />
            </Field>
          )}
        </div>

        <fieldset className="space-y-2">
          <legend className="text-xs font-bold text-fg-muted">Only if (optional)</legend>
          {d.conditions.map((c, i) => {
            const type = fields[c.field] ?? 'TEXT'
            const update = (patch: Partial<Condition>) => set({ conditions: d.conditions.map((x, j) => (j === i ? { ...x, ...patch } : x)) })
            return (
              <div key={i} className="flex flex-wrap items-center gap-2">
                <Select aria-label={`Condition ${i + 1} field`} value={c.field} onChange={(e) => update({ field: e.target.value, op: opsFor[fields[e.target.value] ?? 'TEXT'][0], value: '' })} className="w-40">
                  {fieldNames.map((f) => (
                    <option key={f} value={f}>
                      {f}
                    </option>
                  ))}
                </Select>
                <Select aria-label={`Condition ${i + 1} test`} value={c.op} onChange={(e) => update({ op: e.target.value as Condition['op'] })} className="w-36">
                  {opsFor[type].map((o) => (
                    <option key={o} value={o}>
                      {opLabels[o]}
                    </option>
                  ))}
                </Select>
                {type === 'BOOLEAN' ? (
                  <Select aria-label={`Condition ${i + 1} value`} value={String(c.value)} onChange={(e) => update({ value: e.target.value === 'true' })} className="w-28">
                    <option value="true">yes</option>
                    <option value="false">no</option>
                  </Select>
                ) : (
                  <Input
                    aria-label={`Condition ${i + 1} value`}
                    type={type === 'NUMBER' ? 'number' : 'text'}
                    value={String(c.value)}
                    required
                    onChange={(e) => update({ value: type === 'NUMBER' ? Number(e.target.value) : e.target.value })}
                    className="w-40"
                  />
                )}
                {type === 'NUMBER' && c.field === 'amount' && <span className="text-xs text-fg-subtle">rupees</span>}
                <IconButton icon={X} label={`Remove condition ${i + 1}`} onClick={() => set({ conditions: d.conditions.filter((_, j) => j !== i) })} />
              </div>
            )
          })}
          {d.conditions.length < 5 && (
            <Button
              size="sm"
              variant="ghost"
              icon={Plus}
              onClick={() => set({ conditions: [...d.conditions, { field: fieldNames[0], op: opsFor[fields[fieldNames[0]]][0], value: fields[fieldNames[0]] === 'BOOLEAN' ? true : '' }] })}
            >
              Add condition
            </Button>
          )}
        </fieldset>
        </Block>

        <Block step="NOVA does" tint="pink" icon={Sparkles} hint="What NOVA does for you inside the app. Nothing is sent outside NOVA.">
        <Field label="What NOVA does" htmlFor="auto-action">
          <Select id="auto-action" value={d.actionType} onChange={(e) => set({ actionType: e.target.value as ActionType })}>
            {catalog.actions
              .filter((a) => a !== 'BRIEFING' || d.triggerType === 'SCHEDULE')
              .map((a) => (
                <option key={a} value={a}>
                  {actionLabels[a]}
                </option>
              ))}
          </Select>
        </Field>

        {d.actionType !== 'BRIEFING' && (
          <Field label={d.actionType === 'CREATE_TASK' ? 'Task title' : 'Notification title'} htmlFor="auto-title" hint={`You can use ${placeholderHint}`}>
            <Input id="auto-title" value={d.title} maxLength={200} required onChange={(e) => set({ title: e.target.value })} />
          </Field>
        )}
        {d.actionType === 'NOTIFY' && (
          <Field label="Message (optional)" htmlFor="auto-body">
            <Input id="auto-body" value={d.body} maxLength={500} onChange={(e) => set({ body: e.target.value })} />
          </Field>
        )}
        {d.actionType === 'CREATE_TASK' && (
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              label="Due"
              htmlFor="auto-offset"
              hint={d.triggerType === 'SCHEDULE' ? 'Days after the day it runs.' : 'Days relative to the due or start date (negative = before). Uses today if there is none.'}
            >
              <Input id="auto-offset" type="number" min={-60} max={60} value={d.dueOffsetDays} onChange={(e) => set({ dueOffsetDays: e.target.value })} />
            </Field>
            <Field label="Priority" htmlFor="auto-priority">
              <Select id="auto-priority" value={d.priority} onChange={(e) => set({ priority: e.target.value })}>
                <option value="1">High</option>
                <option value="2">Medium</option>
                <option value="3">Normal</option>
                <option value="4">Low</option>
              </Select>
            </Field>
          </div>
        )}

        </Block>

        <Block step="Then" tint="mint" icon={Check} hint="How it reaches you. Every run is recorded in its history." last>
        <label className="flex items-start gap-2.5 rounded-2xl bg-surface px-3.5 py-3 text-sm">
          <input type="checkbox" className="mt-1 size-4 accent-[var(--color-accent)]" checked={d.approvalMode === 'ASK'} onChange={(e) => set({ approvalMode: e.target.checked ? 'ASK' : 'AUTO' })} />
          <span>
            Ask me before each run
            <span className="block text-xs text-fg-subtle">You’ll see exactly what it will do and can approve or reject it. Otherwise it runs by itself and you’ll find the result in your tasks or notifications.</span>
          </span>
        </label>
        </Block>
        </ol>

        {error && <InlineAlert>{error}</InlineAlert>}
        <div className="flex gap-2">
          <Button type="submit" variant="primary" disabled={busy}>
            {busy ? 'Saving…' : id ? 'Save changes' : 'Create automation'}
          </Button>
          <Button variant="ghost" onClick={onCancel}>
            Cancel
          </Button>
        </div>
      </form>
    </Card>
  )
}

/** One step of the visual builder: a coloured badge on a connecting line, then its fields. */
function Block({ step, tint, icon: Icon, hint, last = false, children }: { step: string; tint: Tint; icon: LucideIcon; hint: string; last?: boolean; children: ReactNode }) {
  const t = tintClasses[tint]
  return (
    <li className="relative pb-5 pl-14 last:pb-0">
      {!last && <span aria-hidden className="absolute top-11 bottom-0 left-[21px] w-0.5 rounded-full bg-border-strong" />}
      <span className={clsx('absolute top-0 left-0 flex size-11 items-center justify-center rounded-2xl', t.bg, t.ink)}>
        <Icon className="size-5" strokeWidth={2.4} aria-hidden />
      </span>
      <div className="rounded-card p-4" style={{ backgroundColor: `color-mix(in srgb, var(--nova-${tint}) 38%, transparent)` }}>
        <p className={clsx('font-display text-sm font-black tracking-wide', t.ink)}>{step}</p>
        <p className="mb-3 text-xs text-fg-subtle">{hint}</p>
        <div className="space-y-4">{children}</div>
      </div>
    </li>
  )
}
