import { Activity, AlertTriangle, RefreshCw, RotateCcw } from 'lucide-react'
import { useEffect, useState, type FormEvent } from 'react'
import { useSession } from '../../app/session'
import { Badge, Button, Card, CardHeader, ErrorState, Field, InlineAlert, Input, LoadingCard } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatDate, formatINR, parseRupeesToMinor } from '../../lib/format'
import type { BillLineage, ExtractionIssue, PipelineOutcome, PipelineOverview, PipelineRun, PipelineStep } from '../../lib/types'
import { useApi, type ApiState } from '../../lib/useApi'

type Tone = 'success' | 'warning' | 'danger' | 'neutral' | 'accent'

const outcomeInfo: Record<PipelineOutcome, { label: string; tone: Tone }> = {
  BILL_CREATED: { label: 'Bill recorded', tone: 'success' },
  NEEDS_REVIEW: { label: 'Needs review', tone: 'warning' },
  DUPLICATE: { label: 'Already recorded', tone: 'neutral' },
  SKIPPED: { label: 'Not a bill', tone: 'neutral' },
  FAILED: { label: 'Failed', tone: 'danger' },
  RUNNING: { label: 'Running', tone: 'accent' },
}

const stepLabel: Record<PipelineStep['step'], string> = {
  CLASSIFY: 'Classify',
  EXTRACT: 'Extract',
  VALIDATE: 'Check',
  DEDUPE: 'Duplicates',
  PERSIST: 'Save',
  REVIEW: 'Your review',
}
const stepTone: Record<PipelineStep['status'], Tone> = { OK: 'success', SKIPPED: 'neutral', QUARANTINED: 'warning', FAILED: 'danger' }
const triggerLabel: Record<PipelineRun['trigger'], string> = { EVENT: 'Automatic', REPLAY: 'Run again', REVIEW: 'After review' }

/** The steps of one run as a readable chain, each with its own result and explanation. */
export function StepChain({ run }: { run: PipelineRun }) {
  return (
    <ol className="mt-2 space-y-1" aria-label="Pipeline steps">
      {run.steps.map((s) => (
        <li key={s.seq} className="flex items-start gap-2 text-2xs">
          <Badge tone={stepTone[s.status]} className="w-[86px] justify-center">
            {stepLabel[s.step]}
          </Badge>
          <span className="pt-0.5 text-fg-muted">
            {s.detail}
            <span className="text-fg-subtle"> · {s.durationMs} ms</span>
          </span>
        </li>
      ))}
    </ol>
  )
}

/**
 * The document → bill pipeline as the user sees it: bills that need their review (nothing is dropped), and how the
 * pipeline has been doing. {@code refreshKey} changes after uploads so new runs appear.
 */
export function PipelinePanel({ refreshKey }: { refreshKey: number }) {
  const issues = useApi<ExtractionIssue[]>('/pipelines/issues')
  const overview = useApi<PipelineOverview>('/pipelines/overview')
  const { reload: reloadIssues } = issues
  const { reload: reloadOverview } = overview

  // Runs happen in the background a moment after an upload; look again shortly.
  useEffect(() => {
    if (refreshKey === 0) return
    const timers = [1500, 4000].map((ms) =>
      window.setTimeout(() => {
        reloadIssues()
        reloadOverview()
      }, ms),
    )
    return () => timers.forEach(window.clearTimeout)
  }, [refreshKey, reloadIssues, reloadOverview])

  function refresh() {
    issues.reload()
    overview.reload()
  }

  return (
    <div className="mt-6 space-y-5">
      {(issues.data?.length ?? 0) > 0 && (
        <Card>
          <CardHeader
            icon={AlertTriangle}
            title={`Bills to review (${issues.data!.length})`}
            description="NOVA found these bills but couldn’t read everything reliably. Check the details and save, or dismiss."
          />
          <ul className="divide-y divide-border">
            {issues.data!.map((i) => (
              <ReviewItem key={`${i.id}:${i.updatedAt}`} issue={i} onDone={refresh} />
            ))}
          </ul>
        </Card>
      )}
      {issues.error ? (
        <Card>
          <ErrorState description={errorMessage(issues.error)} onRetry={issues.reload} />
        </Card>
      ) : null}
      <Health overview={overview} onRefresh={refresh} />
    </div>
  )
}

function ReviewItem({ issue, onDone }: { issue: ExtractionIssue; onDone: () => void }) {
  const x = issue.extracted
  const [provider, setProvider] = useState(x.provider ?? '')
  const [amount, setAmount] = useState(x.amountMinor && x.amountMinor > 0 ? String(x.amountMinor / 100) : '')
  const [dueOn, setDueOn] = useState(x.dueOn ?? '')
  const [accountRef, setAccountRef] = useState(x.accountRef ?? '')
  const [period, setPeriod] = useState(x.billingPeriod ?? '')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()
  const minor = parseRupeesToMinor(amount)
  const base = `rv-${issue.id.slice(-6)}`

  async function save(e: FormEvent) {
    e.preventDefault()
    if (!minor) return setError('Enter an amount like 1,840.')
    setBusy(true)
    setError(undefined)
    try {
      await api.post(`/pipelines/issues/${issue.id}/resolve`, {
        provider: provider.trim(),
        amountMinor: minor,
        dueOn,
        accountRef: accountRef.trim() || undefined,
        billingPeriod: period.trim() || undefined,
      })
      onDone()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  async function dismiss() {
    setBusy(true)
    try {
      await api.post(`/pipelines/issues/${issue.id}/dismiss`)
      onDone()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <li className="px-5 py-4">
      <p className="text-[13px] font-medium text-fg">{issue.documentName ?? 'A deleted document'}</p>
      <ul className="mt-1 list-disc space-y-0.5 pl-5 text-2xs text-fg-muted">
        {issue.reasons.map((r) => (
          <li key={r.code}>{r.message}</li>
        ))}
      </ul>
      <form onSubmit={save} className="mt-3 space-y-3" aria-label={`Review bill from ${issue.documentName ?? 'document'}`}>
        <div className="grid gap-3 sm:grid-cols-3">
          <Field label="Provider" htmlFor={`${base}-prov`} hint={x.providerGuessed ? 'Taken from the heading: please check.' : undefined}>
            <Input id={`${base}-prov`} value={provider} onChange={(e) => setProvider(e.target.value)} required maxLength={100} />
          </Field>
          <Field label="Amount (₹)" htmlFor={`${base}-amt`} hint={x.currencyAssumed ? 'No currency was written; assumed ₹.' : undefined}>
            <Input id={`${base}-amt`} inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} required invalid={amount !== '' && !minor} />
          </Field>
          <Field label="Due date" htmlFor={`${base}-due`}>
            <Input id={`${base}-due`} type="date" value={dueOn} onChange={(e) => setDueOn(e.target.value)} required />
          </Field>
          <Field label="Billing period (optional)" htmlFor={`${base}-period`} hint="e.g. 2026-12">
            <Input id={`${base}-period`} value={period} onChange={(e) => setPeriod(e.target.value)} maxLength={40} />
          </Field>
          <Field label="Account / consumer no. (optional)" htmlFor={`${base}-acct`} className="sm:col-span-2">
            <Input id={`${base}-acct`} value={accountRef} onChange={(e) => setAccountRef(e.target.value)} maxLength={30} autoComplete="off" />
          </Field>
        </div>
        {error && <InlineAlert>{error}</InlineAlert>}
        <div className="flex justify-end gap-2">
          <Button variant="ghost" onClick={dismiss} disabled={busy}>
            Dismiss
          </Button>
          <Button type="submit" variant="primary" disabled={busy || !provider.trim() || !dueOn}>
            {busy ? 'Saving…' : 'Save as bill'}
          </Button>
        </div>
      </form>
    </li>
  )
}

function Health({ overview, onRefresh }: { overview: ApiState<PipelineOverview>; onRefresh: () => void }) {
  const { user } = useSession()
  const [replaying, setReplaying] = useState<string>()
  const [message, setMessage] = useState<{ tone: 'success' | 'danger'; text: string }>()
  const d = overview.data

  async function replay(run: PipelineRun) {
    if (!run.documentId) return
    setReplaying(run.id)
    setMessage(undefined)
    try {
      const r = await api.post<PipelineRun>(`/pipelines/documents/${run.documentId}/replay`)
      setMessage({ tone: 'success', text: `${run.documentName ?? 'Document'}: ${outcomeInfo[r.outcome].label.toLowerCase()}.` })
      onRefresh()
    } catch (e) {
      setMessage({ tone: 'danger', text: errorMessage(e) })
    } finally {
      setReplaying(undefined)
    }
  }

  const count = (o: PipelineOutcome) => d?.byOutcome[o] ?? 0
  return (
    <Card>
      <CardHeader
        icon={Activity}
        title="Bill pipeline"
        description="Every uploaded bill goes through the same steps. Each step is recorded, so you can see where a bill came from."
        action={<Button size="sm" variant="ghost" icon={RefreshCw} onClick={onRefresh} aria-label="Refresh pipeline status" />}
      />
      {overview.loading && !d ? (
        <LoadingCard rows={3} />
      ) : overview.error ? (
        <ErrorState description={errorMessage(overview.error)} onRetry={overview.reload} />
      ) : d && d.runs === 0 ? (
        <p className="px-5 pb-5 text-[13px] text-fg-muted">No runs yet. Upload a bill (PDF or text) and NOVA will try to record it for you.</p>
      ) : d ? (
        <div className="px-5 pb-5">
          <dl className="grid grid-cols-2 gap-3 sm:grid-cols-5">
            {(
              [
                ['Bills recorded', count('BILL_CREATED')],
                ['Needs review', d.openIssues],
                ['Already recorded', count('DUPLICATE')],
                ['Failed', count('FAILED')],
                ['Typical time', d.averageMs == null ? '—' : `${d.averageMs} ms`],
              ] as const
            ).map(([label, value]) => (
              <div key={label} className="rounded-lg bg-surface-2 px-3 py-2">
                <dt className="text-2xs text-fg-subtle">{label}</dt>
                <dd className="text-[15px] font-semibold tabular-nums text-fg">{value}</dd>
              </div>
            ))}
          </dl>
          <p className="mt-2 text-2xs text-fg-subtle">
            Last {d.windowDays} days · {d.runs} runs{d.p95Ms != null && ` · 95% finished within ${d.p95Ms} ms`}
          </p>
          {message && (
            <div className="mt-3">
              <InlineAlert tone={message.tone}>{message.text}</InlineAlert>
            </div>
          )}
          <h3 className="mt-4 text-2xs font-semibold tracking-wide text-fg-subtle uppercase">Recent runs</h3>
          <ul className="mt-1 divide-y divide-border">
            {d.recent.map((r) => (
              <li key={r.id} className="py-3">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="min-w-0 flex-1 truncate text-[13px] font-medium text-fg">{r.documentName ?? 'A deleted document'}</span>
                  <Badge tone={outcomeInfo[r.outcome].tone}>{outcomeInfo[r.outcome].label}</Badge>
                  <span className="text-2xs text-fg-subtle">
                    {triggerLabel[r.trigger]} · {formatDate(r.startedAt, user.timezone, { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })}
                  </span>
                  {r.documentId && r.documentName && r.trigger !== 'REVIEW' && (
                    <Button size="sm" variant="ghost" icon={RotateCcw} disabled={replaying === r.id} onClick={() => replay(r)}>
                      {replaying === r.id ? 'Running…' : 'Run again'}
                    </Button>
                  )}
                </div>
                <StepChain run={r} />
              </li>
            ))}
          </ul>
        </div>
      ) : null}
    </Card>
  )
}

/** Shown on a bill: where it came from. */
export function LineageDetails({ billId }: { billId: string }) {
  const lineage = useApi<BillLineage>(`/pipelines/lineage/bills/${billId}`)
  if (lineage.loading && !lineage.data) return <p className="text-2xs text-fg-subtle">Loading…</p>
  if (lineage.error) return <InlineAlert>{errorMessage(lineage.error)}</InlineAlert>
  const l = lineage.data
  if (!l) return null
  return (
    <div className="text-2xs text-fg-muted">
      <p>
        {l.document ? (
          <>
            Read from <span className="font-medium text-fg">{l.document.filename}</span>
          </>
        ) : l.sourceDocumentId ? (
          'Read from a document that has since been deleted.'
        ) : (
          'Added by hand.'
        )}{' '}
        {formatINR(l.bill.amountMinor)}, due {l.bill.dueOn}.
      </p>
      {l.runs.map((r) => (
        <div key={r.id} className="mt-1">
          <p className="text-fg-subtle">{triggerLabel[r.trigger]}</p>
          <StepChain run={r} />
        </div>
      ))}
    </div>
  )
}
