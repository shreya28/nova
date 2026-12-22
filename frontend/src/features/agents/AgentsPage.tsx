import clsx from 'clsx'
import { AlertTriangle, Ban, Bell, Bot, CalendarHeart, Check, CheckCircle2, ChevronDown, ChevronRight, CircleDashed, Clock, Eye, FileHeart, HeartPulse, ListChecks, Loader2, Lock, Pencil, PiggyBank, Play, ShieldCheck, Sparkles, Square, TrendingUp, X, XCircle, type LucideIcon } from 'lucide-react'
import { useEffect, useRef, useState, type FormEvent, type KeyboardEvent } from 'react'
import { Badge, Button, Card, EmptyState, ErrorState, IconTile, InlineAlert, LoadingCard, PageHeader, Textarea } from '../../components/ui/primitives'
import type { Tint } from '../../components/ui/tints'
import { Nova } from '../../components/nova/Nova'
import { useNova } from '../../components/nova/nova-context'
import { api, errorMessage, postStream } from '../../lib/api'
import { formatDate, formatTime } from '../../lib/format'
import type { AgentView, ApprovalView, RunView, StepView } from '../../lib/types'
import { useApi } from '../../lib/useApi'
import { useSession } from '../../app/session'
import { RichText } from '../assistant/RichText'

const EXAMPLES = [
  'What do I have on tomorrow, and am I free in the afternoon?',
  'Add a task to renew my passport by 15 January',
  'How much have I spent this month, and which bills are due?',
]

interface Live {
  goal: string
  runId?: string
  steps: StepView[]
  text: string
  status: 'planning' | 'working' | 'done' | 'failed'
  error?: string
}

const STEP_LABEL: Record<StepView['status'], string> = {
  PLANNED: 'Waiting',
  DONE: 'Done',
  AWAITING_APPROVAL: 'Needs your approval',
  BLOCKED: 'Blocked',
  FAILED: 'Failed',
}

const RUN_TONE = { COMPLETED: 'success', WAITING_APPROVAL: 'warning', FAILED: 'danger', RUNNING: 'accent' } as const
const RUN_LABEL = { COMPLETED: 'Completed', WAITING_APPROVAL: 'Waiting for approval', FAILED: 'Failed', RUNNING: 'Running' } as const
const APPROVAL_LABEL: Record<ApprovalView['status'], string> = {
  PENDING: 'Waiting for you',
  EXECUTING: 'Being made',
  EXECUTED: 'Approved and done',
  REJECTED: 'Rejected',
  EXPIRED: 'Expired',
  FAILED: "Approved, but couldn't be made",
}

export function AgentsPage() {
  const { user } = useSession()
  const tz = user?.timezone
  const agents = useApi<AgentView[]>('/agents')
  const pending = useApi<ApprovalView[]>('/approvals?status=PENDING')
  const runs = useApi<RunView[]>('/agents/runs?limit=15')
  const [goal, setGoal] = useState('')
  const [live, setLive] = useState<Live | null>(null)
  const [formError, setFormError] = useState<string>()
  const abortRef = useRef<AbortController | null>(null)
  const inputRef = useRef<HTMLTextAreaElement>(null)

  useEffect(() => () => abortRef.current?.abort(), [])

  const running = live?.status === 'planning' || live?.status === 'working'
  const { busy, flash } = useNova()
  // Nova (and an agent card) show as working only while a run is really executing.
  useEffect(() => (running ? busy('working', live?.status === 'planning' ? 'Planning your request…' : 'Working on your request…') : undefined), [running, live?.status, busy])
  const finished = live?.status === 'done' || live?.status === 'failed' ? live.status : null
  useEffect(() => {
    if (finished === 'done') flash('proud', 'All done! Here’s what I found.', 4500)
    if (finished === 'failed') flash('error', 'That run didn’t finish. Details are below.')
  }, [finished, flash])
  // The agent doing the current step: the first planned step while the run is working.
  const activeAgent = live?.status === 'working' ? live.steps.find((s) => s.status === 'PLANNED')?.agent : live?.status === 'planning' ? 'orchestrator' : undefined

  async function start(text: string) {
    const g = text.trim()
    if (!g || running) return
    setFormError(undefined)
    setGoal('')
    const controller = new AbortController()
    abortRef.current = controller
    let current: Live = { goal: g, steps: [], text: '', status: 'planning' }
    const update = (patch: Partial<Live> | ((l: Live) => Partial<Live>)) => {
      current = { ...current, ...(typeof patch === 'function' ? patch(current) : patch) }
      setLive(current)
    }
    setLive(current)
    try {
      await postStream('/agents/runs', { goal: g }, (name, data) => {
        if (name === 'run') update({ runId: (data as { runId: string }).runId })
        else if (name === 'plan') update({ steps: (data as { steps: StepView[] }).steps, status: 'working' })
        else if (name === 'step') {
          const s = data as StepView
          update((l) => ({ steps: l.steps.map((x) => (x.ordinal === s.ordinal ? s : x)) }))
        } else if (name === 'text') update((l) => ({ text: l.text + (data as { t: string }).t }))
        else if (name === 'done') {
          const run = data as RunView
          update({ status: 'done', steps: run.steps ?? current.steps, text: run.summary ?? current.text })
        } else if (name === 'error') update({ status: 'failed', error: (data as { message: string }).message })
      }, controller.signal)
      if (current.status !== 'done' && current.status !== 'failed') update({ status: 'failed', error: 'The connection closed before the agents finished. Check Recent runs in a moment.' })
    } catch (err) {
      if (controller.signal.aborted) {
        update({ status: 'failed', error: 'Stopped watching. The agents finish the run in the background; it will appear under Recent runs.' })
      } else if (current.steps.length === 0 && !current.runId) {
        setLive(null)
        setGoal(g) // never lose what was typed
        setFormError(errorMessage(err))
      } else {
        update({ status: 'failed', error: errorMessage(err) })
      }
    } finally {
      abortRef.current = null
      pending.reload()
      runs.reload()
    }
  }

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    void start(goal)
  }

  function onKey(e: KeyboardEvent<HTMLTextAreaElement>) {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault()
      void start(goal)
    }
  }

  /** Keeps every place an approval appears in step after a decision. */
  function applyDecision(a: ApprovalView) {
    pending.setData((prev) => prev?.filter((x) => x.id !== a.id))
    setLive((l) => l && { ...l, steps: l.steps.map((s) => (s.approval?.id === a.id ? { ...s, approval: a } : s)) })
    runs.reload()
  }

  async function toggleAgent(a: AgentView) {
    try {
      const updated = await api.patch<AgentView>(`/agents/${a.key}`, { enabled: !a.enabled })
      agents.setData((prev) => prev?.map((x) => (x.key === updated.key ? updated : x)))
    } catch (err) {
      setFormError(errorMessage(err))
    }
  }

  const pendingCount = pending.data?.length ?? 0

  return (
    <div className="mx-auto max-w-[980px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <PageHeader title="AI Agents" icon={Bot} tint="lavender"
        description="Meet the little team working behind the scenes. They can look things up straight away, but nothing changes until you approve it." />

      <Card className="mt-6 overflow-hidden">
        <form onSubmit={onSubmit} className="bg-lavender/45 p-4 sm:p-5 dark:bg-lavender/25">
          <div className="flex items-center gap-3">
            <Nova mood={running ? 'working' : 'happy'} size={52} decorative />
            <label htmlFor="agent-goal" className="font-display text-lg font-extrabold text-fg">What should the team do for you?</label>
          </div>
          <div className="mt-2 flex flex-col gap-2 sm:flex-row sm:items-start">
            <Textarea id="agent-goal" ref={inputRef} rows={2} maxLength={1000} value={goal} disabled={running}
              onChange={(e) => setGoal(e.target.value)} onKeyDown={onKey}
              placeholder="e.g. Schedule a dentist appointment on Wednesday at 4pm" className="min-h-[60px] flex-1" />
            {running
              ? <Button icon={Square} onClick={() => abortRef.current?.abort()}>Stop watching</Button>
              : <Button type="submit" variant="primary" icon={Play} disabled={!goal.trim()}>Run</Button>}
          </div>
          <p className="mt-2 flex items-center gap-1.5 text-xs text-fg-muted">
            <Lock className="size-3.5" aria-hidden /> Runs only on this device. Enter to run · Shift+Enter for a new line.
          </p>
        </form>
        {formError && <div className="mx-4 mt-3"><InlineAlert>{formError}</InlineAlert></div>}
        {!live && (
          <div className="flex flex-wrap gap-2 p-4" aria-label="Examples">
            {EXAMPLES.map((ex) => (
              <button key={ex} type="button" onClick={() => void start(ex)}
                className="rounded-full border border-border bg-surface px-3 py-1.5 text-left text-xs font-medium text-fg-muted hover:border-accent/40 hover:bg-lavender/40 hover:text-fg focus-visible:outline-2 focus-visible:outline-accent">
                {ex}
              </button>
            ))}
          </div>
        )}
      </Card>

      {live && <LiveRun live={live} tz={tz} onDecided={applyDecision} onDismiss={running ? undefined : () => setLive(null)} />}

      <section className="mt-6" aria-labelledby="approvals-heading">
        <div className="flex items-center gap-2">
          <h2 id="approvals-heading" className="text-lg font-extrabold text-fg">Waiting for your OK</h2>
          {pendingCount > 0 && <Badge tone="warning">{pendingCount}</Badge>}
        </div>
        <div className="mt-3 space-y-2">
          {pending.loading && !pending.data ? <LoadingCard rows={1} />
            : pending.error ? <ErrorState description={errorMessage(pending.error)} onRetry={pending.reload} />
            : pendingCount === 0 ? <p className="text-sm text-fg-muted">Nothing is waiting. Changes the agents propose appear here until you approve or reject them.</p>
            : pending.data!.map((a) => <ApprovalCard key={a.id} approval={a} tz={tz} onDecided={applyDecision} />)}
        </div>
      </section>

      <section className="mt-8" aria-labelledby="runs-heading">
        <h2 id="runs-heading" className="text-lg font-extrabold text-fg">What the team did recently</h2>
        <div className="mt-3">
          {runs.loading && !runs.data ? <LoadingCard rows={2} />
            : runs.error ? <ErrorState description={errorMessage(runs.error)} onRetry={runs.reload} />
            : !runs.data?.length ? <EmptyState icon={Bot} tint="lavender" title="No jobs yet" description="Ask the team something above. Every job is saved here with each step it took." />
            : <Card className="divide-y divide-border">{runs.data.map((r) => <RunRow key={r.id} run={r} tz={tz} onDecided={applyDecision} />)}</Card>}
        </div>
      </section>

      <section className="mt-8" aria-labelledby="agents-heading">
        <h2 id="agents-heading" className="text-lg font-extrabold text-fg">Meet your team</h2>
        <p className="mt-1 text-sm text-fg-muted">Switch an agent off to stop it being used. Whatever you choose, changes always need your approval, and no agent can move money or share your data.</p>
        <div className="mt-3 grid gap-3 sm:grid-cols-2 [&>*]:min-w-0">
          {agents.loading && !agents.data ? <LoadingCard rows={3} />
            : agents.error ? <ErrorState description={errorMessage(agents.error)} onRetry={agents.reload} />
            : agents.data!.map((a) => <AgentCard key={a.key} agent={a} working={activeAgent === a.key} onToggle={() => void toggleAgent(a)} />)}
        </div>
      </section>
    </div>
  )
}

function LiveRun({ live, tz, onDecided, onDismiss }: { live: Live; tz?: string; onDecided: (a: ApprovalView) => void; onDismiss?: () => void }) {
  return (
    <Card className="mt-4 p-4" aria-live="polite" aria-busy={live.status === 'planning' || live.status === 'working'}>
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <p className="text-xs font-bold text-fg-subtle">You asked</p>
          <p className="mt-0.5 text-sm text-fg">{live.goal}</p>
        </div>
        {onDismiss && <Button size="sm" variant="ghost" icon={X} onClick={onDismiss}>Close</Button>}
      </div>
      {live.status === 'planning' && (
        <p className="mt-4 flex items-center gap-2 text-sm text-fg-subtle">
          <Loader2 className="size-4 animate-spin motion-reduce:animate-none" aria-hidden /> The team lead is planning on this device… this can take 10–30 seconds.
        </p>
      )}
      {live.steps.length > 0 && <StepList steps={live.steps} tz={tz} onDecided={onDecided} />}
      {live.status === 'working' && live.steps.every((s) => s.status !== 'PLANNED') && !live.text && (
        <p className="mt-4 flex items-center gap-2 text-sm text-fg-subtle"><Loader2 className="size-4 animate-spin motion-reduce:animate-none" aria-hidden /> Writing up what the agents found…</p>
      )}
      {live.text && (
        <div className="mt-4 rounded-lg bg-surface-2 p-3 text-sm text-fg">
          <RichText text={live.text} />
        </div>
      )}
      {live.error && <div className="mt-4"><InlineAlert>{live.error}</InlineAlert></div>}
    </Card>
  )
}

function StepList({ steps, tz, onDecided }: { steps: StepView[]; tz?: string; onDecided: (a: ApprovalView) => void }) {
  return (
    <ol className="mt-4 space-y-3" aria-label="Steps">
      {steps.map((s) => (
        <li key={s.ordinal} className="rounded-2xl border border-border p-3">
          <div className="flex flex-wrap items-center gap-2">
            <StepIcon status={s.status} />
            <span className="text-sm font-bold text-fg" title={`Tool used: ${s.tool}`}>{s.agentName}</span>
            <PermissionBadge permission={s.permission} />
            <span className="ml-auto text-xs text-fg-muted">{STEP_LABEL[s.status]}</span>
          </div>
          {s.why && <p className="mt-1 text-xs text-fg-muted">{s.why}</p>}
          {s.result && s.status !== 'AWAITING_APPROVAL' && <p className="mt-2 whitespace-pre-wrap text-sm text-fg-subtle">{s.result}</p>}
          {s.approval && <div className="mt-2"><ApprovalCard approval={s.approval} tz={tz} onDecided={onDecided} compact /></div>}
        </li>
      ))}
    </ol>
  )
}

function StepIcon({ status }: { status: StepView['status'] }) {
  const cls = 'size-4 shrink-0'
  switch (status) {
    case 'DONE': return <CheckCircle2 className={`${cls} text-success`} aria-hidden />
    case 'AWAITING_APPROVAL': return <Clock className={`${cls} text-warning`} aria-hidden />
    case 'BLOCKED': return <Ban className={`${cls} text-fg-muted`} aria-hidden />
    case 'FAILED': return <XCircle className={`${cls} text-danger`} aria-hidden />
    default: return <CircleDashed className={`${cls} text-fg-muted`} aria-hidden />
  }
}

function PermissionBadge({ permission }: { permission: StepView['permission'] }) {
  if (permission === 'READ') return <Badge><Eye className="mr-1 size-3" aria-hidden />Reads</Badge>
  if (permission === 'WRITE') return <Badge tone="warning"><Pencil className="mr-1 size-3" aria-hidden />Change: needs approval</Badge>
  return <Badge tone="danger">Not allowed</Badge>
}

function ApprovalCard({ approval, tz, onDecided, compact }: { approval: ApprovalView; tz?: string; onDecided: (a: ApprovalView) => void; compact?: boolean }) {
  const [busy, setBusy] = useState<'approve' | 'reject' | null>(null)
  const [error, setError] = useState<string>()
  // The latest decision made here wins until the parent passes a newer copy of this approval.
  const [decided, setDecided] = useState<ApprovalView | null>(null)
  const current = decided && decided.id === approval.id && approval.status === 'PENDING' ? decided : approval

  async function decide(kind: 'approve' | 'reject') {
    setBusy(kind)
    setError(undefined)
    try {
      const a = await api.post<ApprovalView>(`/approvals/${current.id}/${kind}`)
      setDecided(a)
      onDecided(a)
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(null)
    }
  }

  const isPending = current.status === 'PENDING'
  return (
    <div className={`rounded-2xl border ${isPending ? 'border-butter-ink/20 bg-butter/60' : 'border-border'} ${compact ? 'p-3' : 'p-4'}`}>
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="min-w-0">
          <p className="text-sm font-medium text-fg">{current.summary}</p>
          <p className="mt-0.5 text-xs text-fg-muted">
            Proposed by {current.agentName} · {formatDate(current.createdAt, tz)} {formatTime(current.createdAt, tz)}
            {isPending && <> · expires {formatDate(current.expiresAt, tz)}</>}
          </p>
        </div>
        {!isPending && <Badge tone={current.status === 'EXECUTED' ? 'success' : current.status === 'FAILED' ? 'danger' : 'neutral'}>{APPROVAL_LABEL[current.status]}</Badge>}
      </div>
      {current.warnings.length > 0 && (
        <ul className="mt-2 space-y-1">
          {current.warnings.map((w) => (
            <li key={w} className="flex items-start gap-1.5 text-xs text-warning"><AlertTriangle className="mt-0.5 size-3.5 shrink-0" aria-hidden />{w}</li>
          ))}
        </ul>
      )}
      {current.result && !isPending && <p className="mt-2 text-xs text-fg-subtle">{current.result}</p>}
      {isPending && (
        <div className="mt-3 flex gap-2">
          <Button size="sm" variant="primary" icon={Check} disabled={busy !== null} onClick={() => void decide('approve')} aria-label={`Approve: ${current.summary}`}>
            {busy === 'approve' ? 'Approving…' : 'Approve'}
          </Button>
          <Button size="sm" icon={X} disabled={busy !== null} onClick={() => void decide('reject')} aria-label={`Reject: ${current.summary}`}>
            {busy === 'reject' ? 'Rejecting…' : 'Reject'}
          </Button>
        </div>
      )}
      {error && <div className="mt-2"><InlineAlert>{error}</InlineAlert></div>}
    </div>
  )
}

function RunRow({ run, tz, onDecided }: { run: RunView; tz?: string; onDecided: (a: ApprovalView) => void }) {
  const [open, setOpen] = useState(false)
  const [detail, setDetail] = useState<RunView | null>(null)
  const [error, setError] = useState<string>()

  async function toggle() {
    const next = !open
    setOpen(next)
    if (next) {
      setError(undefined)
      try {
        setDetail(await api.get<RunView>(`/agents/runs/${run.id}`))
      } catch (err) {
        setError(errorMessage(err))
      }
    }
  }

  return (
    <div className="p-3">
      <button type="button" onClick={() => void toggle()} aria-expanded={open}
        className="flex w-full items-center gap-2 rounded text-left focus-visible:outline-2 focus-visible:outline-accent">
        {open ? <ChevronDown className="size-4 shrink-0 text-fg-muted" aria-hidden /> : <ChevronRight className="size-4 shrink-0 text-fg-muted" aria-hidden />}
        <span className="min-w-0 flex-1 truncate text-sm text-fg">{run.goal}</span>
        <Badge tone={RUN_TONE[run.status]}>{RUN_LABEL[run.status]}</Badge>
        <span className="hidden text-xs text-fg-muted sm:inline">{formatDate(run.createdAt, tz)} {formatTime(run.createdAt, tz)}</span>
      </button>
      {open && (
        <div className="mt-2 pl-6">
          {error ? <InlineAlert>{error}</InlineAlert>
            : !detail ? <LoadingCard rows={1} />
            : (
              <>
                {detail.error && <InlineAlert>{detail.error}</InlineAlert>}
                {detail.steps && detail.steps.length > 0 && <StepList steps={detail.steps} tz={tz} onDecided={onDecided} />}
                {detail.summary && <div className="mt-3 rounded-lg bg-surface-2 p-3 text-sm text-fg"><RichText text={detail.summary} /></div>}
                {detail.model && <p className="mt-2 flex items-center gap-1 text-xs text-fg-muted"><ShieldCheck className="size-3.5" aria-hidden />On this device · {detail.model}</p>}
              </>
            )}
        </div>
      )}
    </div>
  )
}

/** A friendly face for each agent. Unknown agents fall back to the robot. */
const PROFILE: Record<string, { icon: LucideIcon; tint: Tint; role: string }> = {
  orchestrator: { icon: Sparkles, tint: 'pink', role: 'Team lead' },
  schedule: { icon: CalendarHeart, tint: 'sky', role: 'Calendar helper' },
  tasks: { icon: ListChecks, tint: 'lavender', role: 'Task helper' },
  finance: { icon: PiggyBank, tint: 'mint', role: 'Money helper' },
  documents: { icon: FileHeart, tint: 'peach', role: 'Document helper' },
  predictive: { icon: TrendingUp, tint: 'butter', role: 'Pattern spotter' },
  wellness: { icon: HeartPulse, tint: 'pink', role: 'Balance buddy' },
  notification: { icon: Bell, tint: 'sky', role: 'Reminder helper' },
}

function AgentCard({ agent, working, onToggle }: { agent: AgentView; working: boolean; onToggle: () => void }) {
  const id = `agent-${agent.key}`
  const profile = PROFILE[agent.key] ?? { icon: Bot, tint: 'lavender' as Tint, role: 'Helper' }
  const reads = agent.tools.filter((t) => t.permission === 'READ')
  const writes = agent.tools.filter((t) => t.permission === 'WRITE')
  const status = !agent.live ? { label: 'Coming soon', tone: 'neutral' as const } : working ? { label: 'Working right now', tone: 'accent' as const } : agent.enabled ? { label: 'Ready', tone: 'success' as const } : { label: 'Resting', tone: 'neutral' as const }
  return (
    <Card className={clsx('p-4', working && 'ring-2 ring-accent/40')}>
      <div className="flex items-start gap-3">
        <span className={clsx('relative', !agent.enabled && agent.live && 'opacity-60')}>
          <IconTile icon={profile.icon} tint={profile.tint} size="lg" />
          {working && <span className="absolute -top-1 -right-1 size-3 animate-pulse-soft rounded-full bg-accent ring-2 ring-surface" aria-hidden />}
        </span>
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2">
            <h3 className="font-display text-base font-extrabold text-fg">{agent.name}</h3>
            <Badge tone={status.tone}>{status.label}</Badge>
          </div>
          <p className="text-xs font-semibold text-fg-subtle">{profile.role}</p>
          <p className="mt-1.5 text-sm text-fg-muted">{agent.description}</p>
        </div>
      </div>
      {agent.tools.length > 0 && (
        <div className="mt-3 space-y-2" aria-label={`${agent.name} tools`}>
          {reads.length > 0 && (
            <div>
              <p className="flex items-center gap-1 text-xs font-bold text-fg-subtle"><Eye className="size-3.5" aria-hidden />Can look up</p>
              <ul className="mt-1 flex flex-wrap gap-1.5">
                {reads.map((t) => <li key={t.name} className="max-w-full"><Badge className="whitespace-normal! rounded-xl! py-1">{t.description}</Badge></li>)}
              </ul>
            </div>
          )}
          {writes.length > 0 && (
            <div>
              <p className="flex items-center gap-1 text-xs font-bold text-fg-subtle"><Pencil className="size-3.5" aria-hidden />Can suggest changes, always asks you first</p>
              <ul className="mt-1 flex flex-wrap gap-1.5">
                {writes.map((t) => <li key={t.name} className="max-w-full"><Badge tone="warning" className="whitespace-normal! rounded-xl! py-1">{t.description}</Badge></li>)}
              </ul>
            </div>
          )}
        </div>
      )}
      {agent.live && (
        <label htmlFor={id} className="mt-4 flex cursor-pointer items-center gap-3 rounded-2xl bg-surface-2 px-3 py-2.5">
          <span className="relative inline-flex">
            <input id={id} type="checkbox" checked={agent.enabled} disabled={!agent.canSwitchOff} onChange={onToggle} className="peer sr-only" />
            <span aria-hidden className="h-6 w-10 rounded-full bg-border-strong transition-colors peer-checked:bg-accent peer-disabled:opacity-60 peer-focus-visible:ring-4 peer-focus-visible:ring-accent/25" />
            <span aria-hidden className="absolute top-1 left-1 size-4 rounded-full bg-white shadow transition-transform peer-checked:translate-x-4" />
          </span>
          <span className="text-sm font-medium text-fg">{agent.canSwitchOff ? `Use the ${agent.name} agent` : 'Always on (coordinates the others)'}</span>
        </label>
      )}
    </Card>
  )
}
