import { Activity, Bot, CalendarDays, CheckSquare, FileText, Receipt, UserRound, Wallet, type LucideIcon } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'
import { useSession } from '../../app/session'
import { Button, Card, EmptyState, ErrorState, LoadingCard, PageHeader, Select } from '../../components/ui/primitives'
import { errorMessage } from '../../lib/api'
import { formatDate, formatLocalDate, formatTime, todayIn, addDays } from '../../lib/format'
import type { ActivityItem, Page } from '../../lib/types'
import { useApi } from '../../lib/useApi'

const LABELS: Record<string, string> = {
  'user.registered': 'Created your NOVA account',
  'task.created': 'Added a task',
  'task.completed': 'Completed a task',
  'task.reopened': 'Reopened a task',
  'task.deleted': 'Deleted a task',
  'calendar.event_created': 'Added a calendar event',
  'calendar.event_deleted': 'Deleted a calendar event',
  'finance.transaction_created': 'Added a transaction',
  'finance.transactions_imported': 'Imported a bank statement',
  'finance.bill_created': 'Recorded a bill',
  'finance.bill_paid': 'Marked a bill as paid',
  'finance.bill_unpaid': 'Marked a bill as unpaid',
  'finance.budget_set': 'Set a budget',
  'document.uploaded': 'Uploaded a document',
  'document.deleted': 'Deleted a document',
  'document.reclassified': 'Changed a document’s type',
  'pipeline.needs_review': 'A bill from a document needs your review',
  'agent.run.completed': 'Ran your agents',
  'agent.run.failed': 'An agent run failed',
  'approval.approved': 'Approved a change an agent proposed',
  'approval.rejected': 'Rejected a change an agent proposed',
  'approval.failed': 'An approved change couldn’t be made',
}

const KIND: Record<ActivityItem['aggregateType'], { icon: LucideIcon; to: string; label: string }> = {
  task: { icon: CheckSquare, to: '/tasks', label: 'Tasks' },
  calendar_event: { icon: CalendarDays, to: '/calendar', label: 'Calendar' },
  transaction: { icon: Wallet, to: '/finance', label: 'Finance' },
  bill: { icon: Receipt, to: '/finance', label: 'Finance' },
  budget: { icon: Wallet, to: '/finance', label: 'Finance' },
  subscription: { icon: Wallet, to: '/finance', label: 'Finance' },
  document: { icon: FileText, to: '/documents', label: 'Documents' },
  user: { icon: UserRound, to: '/settings', label: 'Account' },
  agent_run: { icon: Bot, to: '/agents', label: 'AI Agents' },
  approval: { icon: Bot, to: '/agents', label: 'AI Agents' },
}

const FILTERS = [
  ['', 'Everything'],
  ['task', 'Tasks'],
  ['calendar_event', 'Calendar'],
  ['transaction', 'Transactions'],
  ['bill', 'Bills'],
  ['document', 'Documents'],
  ['agent_run', 'Agent runs'],
  ['approval', 'Approvals'],
] as const

/** Humanises an unknown event type ("finance.bill_paid" → "Bill paid") so new events still read sensibly. */
function activityLabel(type: string) {
  if (LABELS[type]) return LABELS[type]
  const tail = type.split('.').pop() ?? type
  const words = tail.replace(/_/g, ' ')
  return words.charAt(0).toUpperCase() + words.slice(1)
}

export function ActivityPage() {
  const { user } = useSession()
  const tz = user.timezone
  const [filter, setFilter] = useState('')
  const [size, setSize] = useState(50)
  const { data, error, loading, reload } = useApi<Page<ActivityItem>>(`/activity?size=${size}${filter ? `&aggregateType=${filter}` : ''}`)

  const today = todayIn(tz)
  const yesterday = addDays(today, -1)
  const groups: { day: string; items: ActivityItem[] }[] = []
  for (const item of data?.items ?? []) {
    const day = todayIn(tz, new Date(item.occurredAt))
    const last = groups.at(-1)
    if (last?.day === day) last.items.push(item)
    else groups.push({ day, items: [item] })
  }
  const dayLabel = (d: string) => (d === today ? 'Today' : d === yesterday ? 'Yesterday' : formatLocalDate(d, { weekday: 'long', day: 'numeric', month: 'long' }))

  return (
    <div className="mx-auto max-w-[820px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
      <PageHeader
        title="Activity Centre"
        icon={Activity}
        tint="peach"
        description="What changed in your space, and when. New entries can take a moment to appear."
        actions={
          <Select aria-label="Filter activity" value={filter} onChange={(e) => setFilter(e.target.value)} className="w-40">
            {FILTERS.map(([v, l]) => (
              <option key={v} value={v}>
                {l}
              </option>
            ))}
          </Select>
        }
      />

      <div className="mt-6">
        {loading && !data ? (
          <LoadingCard rows={6} />
        ) : error ? (
          <Card>
            <ErrorState description={errorMessage(error)} onRetry={reload} />
          </Card>
        ) : groups.length === 0 ? (
          <Card>
            <EmptyState icon={Activity} tint="peach" title="No activity yet" description="Changes you make to tasks, events, finances and documents will show up here." />
          </Card>
        ) : (
          <div className="space-y-6">
            {groups.map((g) => (
              <section key={g.day} aria-labelledby={`day-${g.day}`}>
                <h2 id={`day-${g.day}`} className="mb-2 text-xs font-medium text-fg-subtle">
                  {dayLabel(g.day)}
                </h2>
                <Card>
                  <ol className="divide-y divide-border">
                    {g.items.map((item) => {
                      const kind = KIND[item.aggregateType] ?? KIND.user
                      const Icon = kind.icon
                      return (
                        <li key={item.id} className="flex items-center gap-3 px-4 py-2.5">
                          <span className="flex size-7 shrink-0 items-center justify-center rounded-md bg-surface-2">
                            <Icon className="size-3.5 text-fg-subtle" aria-hidden />
                          </span>
                          <span className="min-w-0 flex-1 truncate text-xs text-fg">{activityLabel(item.type)}</span>
                          <Link to={kind.to} className="hidden text-2xs text-fg-subtle hover:text-accent sm:inline">
                            {kind.label}
                          </Link>
                          <time dateTime={item.occurredAt} title={formatDate(item.occurredAt, tz, { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' })} className="w-16 shrink-0 text-right text-2xs tabular-nums text-fg-subtle">
                            {formatTime(item.occurredAt, tz)}
                          </time>
                        </li>
                      )
                    })}
                  </ol>
                </Card>
              </section>
            ))}
            {data && data.totalItems > data.items.length && (
              <div className="flex justify-center">
                <Button onClick={() => setSize((s) => Math.min(200, s + 50))}>Show more</Button>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  )
}
