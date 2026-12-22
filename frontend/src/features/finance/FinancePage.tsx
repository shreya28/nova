import clsx from 'clsx'
import { CheckCircle2, ChevronLeft, ChevronRight, Info, PiggyBank, Plus, Receipt, Repeat, ShieldCheck, Trash2, Upload, Wallet } from 'lucide-react'
import { lazy, Suspense, useMemo, useRef, useState, type FormEvent } from 'react'
import { useSession } from '../../app/session'
import { Badge, Button, Card, CardHeader, EmptyState, ErrorState, Field, IconButton, InlineAlert, Input, LoadingCard, PageHeader, Progress, Select, Skeleton } from '../../components/ui/primitives'
import { api, errorMessage } from '../../lib/api'
import { formatINR, formatLocalDate, parseRupeesToMinor, todayIn } from '../../lib/format'
import type { Bill, Budget, Direction, FinanceSummary, ImportResult, Page, Subscription, Transaction } from '../../lib/types'
import { useApi } from '../../lib/useApi'
import { LineageDetails } from '../documents/PipelinePanel'

const CategoryChart = lazy(() => import('../../components/charts/FinanceCharts').then((m) => ({ default: m.CategoryChart })))
const TrendChart = lazy(() => import('../../components/charts/FinanceCharts').then((m) => ({ default: m.TrendChart })))

type Tab = 'overview' | 'transactions' | 'bills' | 'subscriptions' | 'budgets'
const tabs: { id: Tab; label: string }[] = [
  { id: 'overview', label: 'Overview' },
  { id: 'transactions', label: 'Transactions' },
  { id: 'bills', label: 'Bills' },
  { id: 'subscriptions', label: 'Subscriptions' },
  { id: 'budgets', label: 'Budgets' },
]

function shiftMonth(month: string, delta: number) {
  const [y, m] = month.split('-').map(Number)
  const d = new Date(Date.UTC(y, m - 1 + delta, 1))
  return d.toISOString().slice(0, 7)
}

export function FinancePage() {
  const { user } = useSession()
  const today = todayIn(user.timezone)
  const [tab, setTab] = useState<Tab>('overview')
  const [month, setMonth] = useState(today.slice(0, 7))

  return (
    <div className="mx-auto max-w-[1280px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <PageHeader title="My Money" icon={PiggyBank} tint="mint" description="Bills, subscriptions and spending, all in one calm place. Amounts in ₹." />
      <div className="mt-4 flex items-start gap-2.5 rounded-2xl bg-mint/50 px-4 py-3 text-sm text-fg-muted dark:bg-mint/25" role="note">
        <ShieldCheck className="mt-0.5 size-4 shrink-0 text-mint-ink" aria-hidden />
        <p>NOVA only records what you enter or import. It never connects to your bank, never moves money and never pays bills for you.</p>
      </div>

      <div role="tablist" aria-label="Money sections" className="mt-5 flex w-fit max-w-full gap-1 overflow-x-auto rounded-full bg-surface-2 p-1">
        {tabs.map((t) => (
          <button
            key={t.id}
            role="tab"
            type="button"
            id={`tab-${t.id}`}
            aria-selected={tab === t.id}
            aria-controls={`panel-${t.id}`}
            onClick={() => setTab(t.id)}
            className={clsx('h-8 shrink-0 rounded-full px-4 text-sm font-semibold whitespace-nowrap transition-colors', tab === t.id ? 'bg-surface text-fg shadow-card' : 'text-fg-muted hover:text-fg')}
          >
            {t.label}
          </button>
        ))}
      </div>

      <div role="tabpanel" id={`panel-${tab}`} aria-labelledby={`tab-${tab}`} className="mt-5">
        {tab === 'overview' && <Overview month={month} setMonth={setMonth} maxMonth={today.slice(0, 7)} />}
        {tab === 'transactions' && <Transactions today={today} />}
        {tab === 'bills' && <Bills today={today} />}
        {tab === 'subscriptions' && <Subscriptions today={today} />}
        {tab === 'budgets' && <Budgets />}
      </div>
    </div>
  )
}

/* ---------------- Overview ---------------- */

function Overview({ month, setMonth, maxMonth }: { month: string; setMonth: (m: string) => void; maxMonth: string }) {
  const { data, error, loading, reload } = useApi<FinanceSummary>(`/finance/summary?month=${month}`)
  const label = new Date(`${month}-01T00:00:00Z`).toLocaleDateString('en-IN', { month: 'long', year: 'numeric', timeZone: 'UTC' })
  const empty = data && data.incomeMinor === 0 && data.expenseMinor === 0 && data.trend.every((t) => t.incomeMinor === 0 && t.expenseMinor === 0)

  return (
    <div>
      <div className="flex items-center gap-1">
        <IconButton icon={ChevronLeft} label="Previous month" onClick={() => setMonth(shiftMonth(month, -1))} />
        <h2 className="min-w-36 text-center text-sm font-semibold" aria-live="polite">
          {label}
        </h2>
        <IconButton icon={ChevronRight} label="Next month" onClick={() => setMonth(shiftMonth(month, 1))} disabled={month >= maxMonth} />
      </div>
      {loading && !data ? (
        <div className="mt-4">
          <LoadingCard rows={4} />
        </div>
      ) : error ? (
        <Card className="mt-4">
          <ErrorState description={errorMessage(error)} onRetry={reload} />
        </Card>
      ) : data && empty ? (
        <Card className="mt-4">
          <EmptyState tint="mint" icon={Wallet} title="No transactions yet" description="Add a transaction or import a CSV bank statement from the Transactions tab to see your summary." />
        </Card>
      ) : data ? (
        <>
          <dl className="mt-4 grid grid-cols-2 gap-3 lg:grid-cols-4">
            <Stat label="Income" value={formatINR(data.incomeMinor, { whole: true })} />
            <Stat label="Spent" value={formatINR(data.expenseMinor, { whole: true })} />
            <Stat label="Net" value={formatINR(data.netMinor, { whole: true })} tone={data.netMinor < 0 ? 'danger' : 'success'} />
            <Stat label="Bills due" value={formatINR(data.billsDueMinor, { whole: true })} sub={`${data.billsDueCount} unpaid · subscriptions ${formatINR(data.subscriptionsMonthlyMinor, { whole: true })}/mo`} />
          </dl>
          <div className="mt-5 grid gap-5 lg:grid-cols-2">
            <Card>
              <CardHeader title="Spending by category" description="Grey bars show your budget where set." />
              <div className="px-3 pb-4">
                {data.byCategory.length === 0 ? (
                  <p className="px-2 pb-4 text-xs text-fg-subtle">No spending this month.</p>
                ) : (
                  <Suspense fallback={<Skeleton className="h-56" />}>
                    <CategoryChart data={data.byCategory} />
                  </Suspense>
                )}
              </div>
            </Card>
            <Card>
              <CardHeader title="Last six months" />
              <div className="px-3 pb-4">
                <Suspense fallback={<Skeleton className="h-56" />}>
                  <TrendChart data={data.trend} />
                </Suspense>
              </div>
            </Card>
          </div>
          {data.byCategory.some((c) => c.budgetMinor !== null) && (
            <Card className="mt-5">
              <CardHeader title="Budgets this month" />
              <ul className="space-y-3 px-5 pb-5">
                {data.byCategory
                  .filter((c) => c.budgetMinor !== null)
                  .map((c) => {
                    const pct = (c.spentMinor / c.budgetMinor!) * 100
                    return (
                      <li key={c.category}>
                        <div className="mb-1 flex justify-between text-xs">
                          <span className="font-medium text-fg">{c.category}</span>
                          <span className={clsx('tabular-nums', pct > 100 ? 'text-danger' : 'text-fg-subtle')}>
                            {formatINR(c.spentMinor, { whole: true })} of {formatINR(c.budgetMinor!, { whole: true })}
                          </span>
                        </div>
                        <Progress value={pct} tone={pct > 100 ? 'danger' : pct > 85 ? 'warning' : 'accent'} label={`${c.category} budget used`} />
                      </li>
                    )
                  })}
              </ul>
            </Card>
          )}
        </>
      ) : null}
    </div>
  )
}

function Stat({ label, value, sub, tone }: { label: string; value: string; sub?: string; tone?: 'success' | 'danger' }) {
  return (
    <div className="rounded-card border border-border bg-surface px-4 py-3.5 shadow-card">
      <dt className="text-xs text-fg-subtle">{label}</dt>
      <dd className={clsx('mt-1 text-xl font-semibold tracking-tight tabular-nums', tone === 'danger' && 'text-danger', tone === 'success' && 'text-success')}>{value}</dd>
      {sub && <dd className="mt-0.5 text-2xs text-fg-subtle">{sub}</dd>}
    </div>
  )
}

/* ---------------- Transactions ---------------- */

function Transactions({ today }: { today: string }) {
  const [category, setCategory] = useState('')
  const path = `/finance/transactions?size=200${category ? `&category=${encodeURIComponent(category)}` : ''}`
  const tx = useApi<Page<Transaction>>(path)
  const categories = useApi<string[]>('/finance/categories')
  const [adding, setAdding] = useState(false)
  const [importResult, setImportResult] = useState<ImportResult>()
  const [error, setError] = useState<string>()
  const fileRef = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)

  async function importFile(file: File) {
    setBusy(true)
    setError(undefined)
    setImportResult(undefined)
    try {
      setImportResult(await api.upload<ImportResult>('/finance/transactions/import', file))
      tx.reload()
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setBusy(false)
      if (fileRef.current) fileRef.current.value = ''
    }
  }

  async function remove(t: Transaction) {
    if (!window.confirm(`Delete "${t.description}"? This can't be undone.`)) return
    try {
      await api.delete(`/finance/transactions/${t.id}`)
      tx.setData((p) => p && { ...p, items: p.items.filter((x) => x.id !== t.id), totalItems: p.totalItems - 1 })
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div>
      <div className="flex flex-wrap items-end gap-2">
        <Field label="Category" htmlFor="tx-cat" className="w-48">
          <Select id="tx-cat" value={category} onChange={(e) => setCategory(e.target.value)}>
            <option value="">All categories</option>
            {categories.data?.map((c) => (
              <option key={c}>{c}</option>
            ))}
          </Select>
        </Field>
        <div className="ml-auto flex gap-2">
          <input ref={fileRef} type="file" accept=".csv,text/csv" className="sr-only" id="csv-file" aria-label="Import CSV statement" onChange={(e) => e.target.files?.[0] && importFile(e.target.files[0])} />
          <Button icon={Upload} onClick={() => fileRef.current?.click()} disabled={busy}>
            {busy ? 'Importing…' : 'Import CSV'}
          </Button>
          <Button variant="primary" icon={Plus} onClick={() => setAdding((a) => !a)}>
            Add transaction
          </Button>
        </div>
      </div>
      <p className="mt-2 flex items-center gap-1.5 text-2xs text-fg-subtle">
        <Info className="size-3.5" aria-hidden />
        CSV needs a header with date, description and amount (or debit/credit) columns. Re-importing the same file adds nothing twice. Showing the last 90 days.
      </p>

      {error && (
        <div className="mt-3">
          <InlineAlert>{error}</InlineAlert>
        </div>
      )}
      {importResult && (
        <div className="mt-3">
          <InlineAlert tone={importResult.errors.length ? 'warning' : 'success'}>
            Imported {importResult.imported}, skipped {importResult.duplicates} already-imported.
            {importResult.errors.length > 0 && (
              <>
                {' '}
                {importResult.errors.length} row(s) couldn't be read: {importResult.errors.slice(0, 3).join('; ')}
                {importResult.errors.length > 3 && '…'}
              </>
            )}
          </InlineAlert>
        </div>
      )}
      {adding && (
        <div className="mt-3">
          <TransactionForm
            today={today}
            categories={categories.data ?? []}
            onDone={() => {
              setAdding(false)
              tx.reload()
            }}
            onCancel={() => setAdding(false)}
          />
        </div>
      )}

      <div className="mt-3">
        {tx.loading && !tx.data ? (
          <LoadingCard rows={6} />
        ) : tx.error ? (
          <Card>
            <ErrorState description={errorMessage(tx.error)} onRetry={tx.reload} />
          </Card>
        ) : !tx.data?.items.length ? (
          <Card>
            <EmptyState tint="mint" icon={Receipt} title="No transactions in the last 90 days" description="Add one manually or import a CSV statement." />
          </Card>
        ) : (
          <Card className="overflow-x-auto">
            <table className="w-full text-left text-xs">
              <caption className="sr-only">Transactions</caption>
              <thead className="border-b border-border text-2xs uppercase tracking-wide text-fg-subtle">
                <tr>
                  <th scope="col" className="px-4 py-2.5 font-medium">Date</th>
                  <th scope="col" className="px-4 py-2.5 font-medium">Description</th>
                  <th scope="col" className="px-4 py-2.5 font-medium">Category</th>
                  <th scope="col" className="px-4 py-2.5 text-right font-medium">Amount</th>
                  <th scope="col" className="w-10 px-2 py-2.5"><span className="sr-only">Actions</span></th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {tx.data.items.map((t) => (
                  <tr key={t.id} className="group">
                    <td className="px-4 py-2.5 whitespace-nowrap text-fg-subtle tabular-nums">{formatLocalDate(t.occurredOn, { day: 'numeric', month: 'short' })}</td>
                    <td className="max-w-80 truncate px-4 py-2.5 text-fg">{t.description}</td>
                    <td className="px-4 py-2.5">
                      <Badge>{t.category}</Badge>
                    </td>
                    <td className={clsx('px-4 py-2.5 text-right font-medium whitespace-nowrap tabular-nums', t.direction === 'INCOME' ? 'text-success' : 'text-fg')}>
                      {t.direction === 'INCOME' ? '+' : '−'}
                      {formatINR(t.amountMinor)}
                    </td>
                    <td className="px-2 py-1.5">
                      <IconButton icon={Trash2} label={`Delete ${t.description}`} onClick={() => remove(t)} className="opacity-60 group-hover:opacity-100 focus:opacity-100" />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>
        )}
      </div>
    </div>
  )
}

function TransactionForm({ today, categories, onDone, onCancel }: { today: string; categories: string[]; onDone: () => void; onCancel: () => void }) {
  const [direction, setDirection] = useState<Direction>('EXPENSE')
  const [amount, setAmount] = useState('')
  const [description, setDescription] = useState('')
  const [category, setCategory] = useState('')
  const [date, setDate] = useState(today)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()
  const minor = parseRupeesToMinor(amount)

  async function submit(e: FormEvent) {
    e.preventDefault()
    if (!minor) return setError('Enter an amount like 499 or 1,250.50.')
    setBusy(true)
    setError(undefined)
    try {
      await api.post('/finance/transactions', { occurredOn: date, amountMinor: minor, direction, description: description.trim(), category: category || undefined })
      onDone()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card>
      <form onSubmit={submit} className="space-y-3 p-5" aria-label="Add transaction">
        <div className="grid gap-3 sm:grid-cols-5">
          <Field label="Type" htmlFor="t-dir">
            <Select id="t-dir" value={direction} onChange={(e) => setDirection(e.target.value as Direction)}>
              <option value="EXPENSE">Expense</option>
              <option value="INCOME">Income</option>
            </Select>
          </Field>
          <Field label="Amount (₹)" htmlFor="t-amt">
            <Input id="t-amt" inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} required placeholder="0.00" invalid={amount !== '' && !minor} />
          </Field>
          <Field label="Description" htmlFor="t-desc" className="sm:col-span-2">
            <Input id="t-desc" value={description} onChange={(e) => setDescription(e.target.value)} required maxLength={200} />
          </Field>
          <Field label="Date" htmlFor="t-date">
            <Input id="t-date" type="date" value={date} max={today} onChange={(e) => setDate(e.target.value)} required />
          </Field>
        </div>
        <Field label="Category" htmlFor="t-cat" hint="Leave as “Suggest” and NOVA picks one from the description." className="sm:w-60">
          <Select id="t-cat" value={category} onChange={(e) => setCategory(e.target.value)}>
            <option value="">Suggest</option>
            {categories.map((c) => (
              <option key={c}>{c}</option>
            ))}
          </Select>
        </Field>
        {error && <InlineAlert>{error}</InlineAlert>}
        <div className="flex justify-end gap-2">
          <Button variant="ghost" onClick={onCancel}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" disabled={busy || !description.trim()}>
            {busy ? 'Saving…' : 'Save'}
          </Button>
        </div>
      </form>
    </Card>
  )
}

/* ---------------- Bills ---------------- */

function Bills({ today }: { today: string }) {
  const bills = useApi<Bill[]>('/finance/bills')
  const [adding, setAdding] = useState(false)
  const [error, setError] = useState<string>()
  const sorted = useMemo(() => [...(bills.data ?? [])].sort((a, b) => (a.status === b.status ? a.dueOn.localeCompare(b.dueOn) : a.status === 'DUE' ? -1 : 1)), [bills.data])

  async function setPaid(b: Bill, paid: boolean) {
    setError(undefined)
    try {
      const u = await api.patch<Bill>(`/finance/bills/${b.id}`, { paid })
      bills.setData((p) => p?.map((x) => (x.id === u.id ? u : x)))
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function remove(b: Bill) {
    if (!window.confirm(`Delete the ${b.provider} bill? This can't be undone.`)) return
    try {
      await api.delete(`/finance/bills/${b.id}`)
      bills.setData((p) => p?.filter((x) => x.id !== b.id))
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  return (
    <div>
      <div className="flex">
        <Button variant="primary" icon={Plus} className="ml-auto" onClick={() => setAdding((a) => !a)}>
          Add bill
        </Button>
      </div>
      {adding && (
        <div className="mt-3">
          <BillForm
            today={today}
            onDone={() => {
              setAdding(false)
              bills.reload()
            }}
            onCancel={() => setAdding(false)}
          />
        </div>
      )}
      {error && (
        <div className="mt-3">
          <InlineAlert>{error}</InlineAlert>
        </div>
      )}
      <div className="mt-3">
        {bills.loading && !bills.data ? (
          <LoadingCard />
        ) : bills.error ? (
          <Card>
            <ErrorState description={errorMessage(bills.error)} onRetry={bills.reload} />
          </Card>
        ) : sorted.length === 0 ? (
          <Card>
            <EmptyState tint="mint" icon={Receipt} title="No bills" description="Add bills here, or upload a bill on the Documents page and NOVA will record it for you." />
          </Card>
        ) : (
          <Card>
            <ul className="divide-y divide-border">
              {sorted.map((b) => (
                <li key={b.id} className="group flex flex-wrap items-center gap-3 px-4 py-3">
                  <div className="min-w-0 flex-1">
                    <p className={clsx('text-xs font-medium', b.status === 'PAID' ? 'text-fg-subtle' : 'text-fg')}>{b.provider}</p>
                    <p className="text-2xs text-fg-subtle">
                      {b.status === 'PAID' ? `Paid ${b.paidOn ? formatLocalDate(b.paidOn) : ''}` : `Due ${formatLocalDate(b.dueOn)}`}
                      {b.billingPeriod && ` · ${b.billingPeriod}`}
                    </p>
                  </div>
                  {b.overdue && <Badge tone="danger">Overdue</Badge>}
                  <span className="text-xs font-medium tabular-nums">{formatINR(b.amountMinor)}</span>
                  {b.status === 'DUE' ? (
                    <Button size="sm" icon={CheckCircle2} onClick={() => setPaid(b, true)} title="Record that you paid this bill yourself">
                      I’ve paid
                    </Button>
                  ) : (
                    <Button size="sm" variant="ghost" onClick={() => setPaid(b, false)}>
                      Mark unpaid
                    </Button>
                  )}
                  <IconButton icon={Trash2} label={`Delete ${b.provider} bill`} onClick={() => remove(b)} className="opacity-60 group-hover:opacity-100 focus:opacity-100" />
                  {b.sourceDocumentId && (
                    <div className="basis-full">
                      <BillOrigin billId={b.id} />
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

/** Loads where a bill came from only when the user opens it. */
function BillOrigin({ billId }: { billId: string }) {
  const [open, setOpen] = useState(false)
  return (
    <details className="text-2xs" onToggle={(e) => setOpen((e.currentTarget as HTMLDetailsElement).open)}>
      <summary className="cursor-pointer text-fg-subtle hover:text-fg">Where this bill came from</summary>
      <div className="mt-1">{open && <LineageDetails billId={billId} />}</div>
    </details>
  )
}

function BillForm({ today, onDone, onCancel }: { today: string; onDone: () => void; onCancel: () => void }) {
  const [provider, setProvider] = useState('')
  const [amount, setAmount] = useState('')
  const [dueOn, setDueOn] = useState(today)
  const [period, setPeriod] = useState('')
  const [accountRef, setAccountRef] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()
  const minor = parseRupeesToMinor(amount)

  async function submit(e: FormEvent) {
    e.preventDefault()
    if (!minor) return setError('Enter an amount like 1,840.')
    setBusy(true)
    setError(undefined)
    try {
      await api.post('/finance/bills', { provider: provider.trim(), amountMinor: minor, dueOn, billingPeriod: period || undefined, accountRef: accountRef || undefined })
      onDone()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card>
      <form onSubmit={submit} className="space-y-3 p-5" aria-label="Add bill">
        <div className="grid gap-3 sm:grid-cols-3">
          <Field label="Provider" htmlFor="b-prov">
            <Input id="b-prov" value={provider} onChange={(e) => setProvider(e.target.value)} required maxLength={100} />
          </Field>
          <Field label="Amount (₹)" htmlFor="b-amt">
            <Input id="b-amt" inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} required invalid={amount !== '' && !minor} />
          </Field>
          <Field label="Due date" htmlFor="b-due">
            <Input id="b-due" type="date" value={dueOn} onChange={(e) => setDueOn(e.target.value)} required />
          </Field>
          <Field label="Billing period (optional)" htmlFor="b-period" hint="e.g. 2026-12">
            <Input id="b-period" value={period} onChange={(e) => setPeriod(e.target.value)} maxLength={40} />
          </Field>
          <Field label="Account / consumer no. (optional)" htmlFor="b-acct" hint="Stored only as a fingerprint to catch duplicates." className="sm:col-span-2">
            <Input id="b-acct" value={accountRef} onChange={(e) => setAccountRef(e.target.value)} maxLength={64} autoComplete="off" />
          </Field>
        </div>
        {error && <InlineAlert>{error}</InlineAlert>}
        <div className="flex justify-end gap-2">
          <Button variant="ghost" onClick={onCancel}>
            Cancel
          </Button>
          <Button type="submit" variant="primary" disabled={busy || !provider.trim()}>
            {busy ? 'Saving…' : 'Save'}
          </Button>
        </div>
      </form>
    </Card>
  )
}

/* ---------------- Subscriptions ---------------- */

function Subscriptions({ today }: { today: string }) {
  const subs = useApi<Subscription[]>('/finance/subscriptions')
  const [error, setError] = useState<string>()
  const [name, setName] = useState('')
  const [amount, setAmount] = useState('')
  const [cadence, setCadence] = useState<Subscription['cadence']>('MONTHLY')
  const [next, setNext] = useState(today)
  const [busy, setBusy] = useState(false)
  const minor = parseRupeesToMinor(amount)
  const active = subs.data?.filter((s) => s.status === 'ACTIVE') ?? []
  const monthly = active.reduce((sum, s) => sum + s.monthlyMinor, 0)

  async function add(e: FormEvent) {
    e.preventDefault()
    if (!minor) return setError('Enter an amount like 649.')
    setBusy(true)
    setError(undefined)
    try {
      await api.post('/finance/subscriptions', { name: name.trim(), amountMinor: minor, cadence, nextChargeOn: next })
      setName('')
      setAmount('')
      subs.reload()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  async function act(s: Subscription, action: 'cancel' | 'delete') {
    if (action === 'delete' && !window.confirm(`Delete ${s.name}? This can't be undone.`)) return
    setError(undefined)
    try {
      if (action === 'cancel') {
        const u = await api.patch<Subscription>(`/finance/subscriptions/${s.id}`, { cancelled: true })
        subs.setData((p) => p?.map((x) => (x.id === u.id ? u : x)))
      } else {
        await api.delete(`/finance/subscriptions/${s.id}`)
        subs.setData((p) => p?.filter((x) => x.id !== s.id))
      }
    } catch (err) {
      setError(errorMessage(err))
    }
  }

  return (
    <div className="grid gap-5 lg:grid-cols-[1fr_320px]">
      <div>
        {subs.loading && !subs.data ? (
          <LoadingCard />
        ) : subs.error ? (
          <Card>
            <ErrorState description={errorMessage(subs.error)} onRetry={subs.reload} />
          </Card>
        ) : !subs.data?.length ? (
          <Card>
            <EmptyState tint="mint" icon={Repeat} title="No subscriptions" description="Track recurring charges so nothing renews by surprise." />
          </Card>
        ) : (
          <Card>
            <CardHeader title="Subscriptions" description={`${active.length} active · about ${formatINR(monthly, { whole: true })} a month`} />
            <ul className="divide-y divide-border border-t border-border">
              {subs.data.map((s) => (
                <li key={s.id} className="group flex items-center gap-3 px-4 py-3">
                  <div className="min-w-0 flex-1">
                    <p className={clsx('text-xs font-medium', s.status === 'CANCELLED' ? 'text-fg-subtle line-through' : 'text-fg')}>{s.name}</p>
                    <p className="text-2xs text-fg-subtle">
                      {s.status === 'CANCELLED' ? 'Cancelled (in NOVA only — cancel with the provider too)' : `Next charge ${formatLocalDate(s.nextChargeOn)}`} · {s.cadence.toLowerCase()}
                    </p>
                  </div>
                  <span className="text-xs font-medium tabular-nums">{formatINR(s.amountMinor)}</span>
                  {s.status === 'ACTIVE' && (
                    <Button size="sm" variant="ghost" onClick={() => act(s, 'cancel')}>
                      Mark cancelled
                    </Button>
                  )}
                  <IconButton icon={Trash2} label={`Delete ${s.name}`} onClick={() => act(s, 'delete')} className="opacity-60 group-hover:opacity-100 focus:opacity-100" />
                </li>
              ))}
            </ul>
          </Card>
        )}
        {error && (
          <div className="mt-3">
            <InlineAlert>{error}</InlineAlert>
          </div>
        )}
      </div>
      <Card>
        <CardHeader title="Add subscription" />
        <form onSubmit={add} className="space-y-3 px-5 pb-5">
          <Field label="Name" htmlFor="s-name">
            <Input id="s-name" value={name} onChange={(e) => setName(e.target.value)} required maxLength={100} />
          </Field>
          <div className="grid grid-cols-2 gap-3">
            <Field label="Amount (₹)" htmlFor="s-amt">
              <Input id="s-amt" inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} required invalid={amount !== '' && !minor} />
            </Field>
            <Field label="Every" htmlFor="s-cad">
              <Select id="s-cad" value={cadence} onChange={(e) => setCadence(e.target.value as Subscription['cadence'])}>
                <option value="WEEKLY">Week</option>
                <option value="MONTHLY">Month</option>
                <option value="YEARLY">Year</option>
              </Select>
            </Field>
          </div>
          <Field label="Next charge" htmlFor="s-next">
            <Input id="s-next" type="date" value={next} onChange={(e) => setNext(e.target.value)} required />
          </Field>
          <Button type="submit" variant="primary" className="w-full" disabled={busy || !name.trim()}>
            {busy ? 'Adding…' : 'Add'}
          </Button>
        </form>
      </Card>
    </div>
  )
}

/* ---------------- Budgets ---------------- */

function Budgets() {
  const budgets = useApi<Budget[]>('/finance/budgets')
  const categories = useApi<string[]>('/finance/categories')
  const [category, setCategory] = useState('Groceries')
  const [amount, setAmount] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string>()
  const minor = parseRupeesToMinor(amount)

  async function save(e: FormEvent) {
    e.preventDefault()
    if (!minor) return setError('Enter a monthly limit like 8,000.')
    setBusy(true)
    setError(undefined)
    try {
      await api.put('/finance/budgets', { category, limitMinor: minor })
      setAmount('')
      budgets.reload()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  async function remove(b: Budget) {
    try {
      await api.delete(`/finance/budgets/${b.id}`)
      budgets.setData((p) => p?.filter((x) => x.id !== b.id))
    } catch (err) {
      setError(errorMessage(err))
    }
  }

  return (
    <div className="grid gap-5 lg:grid-cols-[1fr_320px]">
      <div>
        {budgets.loading && !budgets.data ? (
          <LoadingCard />
        ) : budgets.error ? (
          <Card>
            <ErrorState description={errorMessage(budgets.error)} onRetry={budgets.reload} />
          </Card>
        ) : !budgets.data?.length ? (
          <Card>
            <EmptyState tint="mint" icon={Wallet} title="No budgets" description="Set a monthly limit per category. Progress shows on the Overview tab." />
          </Card>
        ) : (
          <Card>
            <ul className="divide-y divide-border">
              {budgets.data.map((b) => (
                <li key={b.id} className="group flex items-center gap-3 px-4 py-3">
                  <span className="flex-1 text-xs font-medium">{b.category}</span>
                  <span className="text-xs tabular-nums text-fg-muted">{formatINR(b.limitMinor, { whole: true })} / month</span>
                  <IconButton icon={Trash2} label={`Remove ${b.category} budget`} onClick={() => remove(b)} className="opacity-60 group-hover:opacity-100 focus:opacity-100" />
                </li>
              ))}
            </ul>
          </Card>
        )}
        {error && (
          <div className="mt-3">
            <InlineAlert>{error}</InlineAlert>
          </div>
        )}
      </div>
      <Card>
        <CardHeader title="Set a budget" description="Setting a category again replaces its limit." />
        <form onSubmit={save} className="space-y-3 px-5 pb-5">
          <Field label="Category" htmlFor="bud-cat">
            <Select id="bud-cat" value={category} onChange={(e) => setCategory(e.target.value)}>
              {(categories.data ?? []).filter((c) => !['Salary', 'Income', 'Transfers'].includes(c)).map((c) => (
                <option key={c}>{c}</option>
              ))}
            </Select>
          </Field>
          <Field label="Monthly limit (₹)" htmlFor="bud-amt">
            <Input id="bud-amt" inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} required invalid={amount !== '' && !minor} />
          </Field>
          <Button type="submit" variant="primary" className="w-full" disabled={busy}>
            {busy ? 'Saving…' : 'Save budget'}
          </Button>
        </form>
      </Card>
    </div>
  )
}
