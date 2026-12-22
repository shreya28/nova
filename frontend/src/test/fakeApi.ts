/**
 * In-memory stand-in for the NOVA API used by UI tests. Sample data only (fictional names and amounts).
 * It mirrors the real endpoints' shapes closely enough to exercise the pages; the backend has its own integration tests.
 */
import type { ActivityItem, AgentView, ApprovalView, RunView, StepView, ChatMessageView, ConversationThread, MemoryItem, Bill, CalendarEvent, NovaDocument, Subscription, Task, Transaction, User, InsightsOverview, ExtractionIssue, PipelineRun, Automation, AutomationExecution, NovaNotification, Briefing, ScheduleSuggestion } from '../lib/types'

export const sampleUser: User = {
  id: '01000000-0000-7000-8000-000000000001',
  email: 'aarav@example.com',
  displayName: 'Aarav Mehta',
  timezone: 'Asia/Kolkata',
  locale: 'en-IN',
  createdAt: '2026-12-01T00:00:00Z',
}

interface State {
  signedIn: boolean
  tasks: Task[]
  events: CalendarEvent[]
  transactions: Transaction[]
  bills: Bill[]
  subscriptions: Subscription[]
  documents: NovaDocument[]
  activity: ActivityItem[]
  memories: MemoryItem[]
  conversations: ConversationThread[]
  localOnly: boolean
  /** When set, the assistant stream ends with this error instead of an answer. */
  assistantError: string | null
  agents: AgentView[]
  approvals: ApprovalView[]
  runs: RunView[]
  calls: { method: string; path: string; body?: unknown }[]
  insights: InsightsOverview
  issues: ExtractionIssue[]
  pipelineRuns: PipelineRun[]
  automations: Automation[]
  executions: AutomationExecution[]
  notifications: NovaNotification[]
  quiet: { quietStart: string | null; quietEnd: string | null }
  briefing: Briefing
  suggestions: ScheduleSuggestion[]
}

export function sampleBriefing(): Briefing {
  return {
    date: '2026-12-22', generatedAt: '2026-12-22T02:30:00Z', highlights: ['2 tasks due today.', '1 bill is due in the next 7 days (₹1,840).'], events: [], tasks: [], overdueTasks: 0,
    bills: [], freeMinutesToday: 240, overloadedToday: false, forecast: null, reviewItems: 0,
  }
}

const catalog = {
  events: {
    'finance.bill_created': { provider: 'TEXT', amount: 'NUMBER', dueOn: 'TEXT', fromDocument: 'BOOLEAN' },
    'task.created': { title: 'TEXT', priority: 'NUMBER', dueOn: 'TEXT' },
    'calendar.event_created': { title: 'TEXT', location: 'TEXT', startsOn: 'TEXT', startsAt: 'TEXT' },
    'document.uploaded': { filename: 'TEXT', documentType: 'TEXT' },
    'pipeline.needs_review': { filename: 'TEXT' },
  },
  schedule: { date: 'TEXT', weekday: 'TEXT' },
  actions: ['CREATE_TASK', 'NOTIFY', 'BRIEFING'],
}

let seq = 100
const id = () => `01000000-0000-7000-8000-${String(++seq).padStart(12, '0')}`

export function makeTask(partial: Partial<Task> = {}): Task {
  return {
    id: id(),
    parentTaskId: null,
    title: 'Sample task',
    notes: null,
    status: 'TODO',
    priority: 3,
    dueAt: null,
    estimatedMinutes: null,
    recurrenceRule: null,
    completedAt: null,
    createdAt: '2026-12-01T00:00:00Z',
    updatedAt: '2026-12-01T00:00:00Z',
    version: 0,
    dependsOn: [],
    ...partial,
  }
}

export function sampleAgents(): AgentView[] {
  const live = (key: string, name: string, tools: AgentView['tools'], canSwitchOff = true): AgentView =>
    ({ key, name, description: `${name} (sample description).`, live: true, plannedPhase: null, enabled: true, canSwitchOff, tools })
  const planned = (key: string, name: string, phase: number): AgentView =>
    ({ key, name, description: `${name} (sample description).`, live: false, plannedPhase: phase, enabled: false, canSwitchOff: true, tools: [] })
  return [
    live('orchestrator', 'Orchestrator', [{ name: 'memory.search', permission: 'READ', description: 'search what the user asked NOVA to remember' }], false),
    live('schedule', 'Schedule', [{ name: 'calendar.list', permission: 'READ', description: 'list calendar events' }, { name: 'calendar.createEvent', permission: 'WRITE', description: 'propose a new event' }]),
    live('tasks', 'Task Intelligence', [{ name: 'tasks.create', permission: 'WRITE', description: 'propose a new task' }]),
    live('finance', 'Financial Intelligence', [{ name: 'finance.summary', permission: 'READ', description: 'income, spending by category, budgets' }]),
    live('documents', 'Document Intelligence', [{ name: 'documents.search', permission: 'READ', description: "search the user's documents" }]),
    live('predictive', 'Predictive Intelligence', [{ name: 'insights.forecast', permission: 'READ', description: 'forecast this month' }]),
    live('wellness', 'Wellness & Routine', [{ name: 'wellness.workload', permission: 'READ', description: 'workload for the coming days' }]),
    planned('notification', 'Notification', 9),
  ]
}

export function sampleInsights(): InsightsOverview {
  return {
    mlEnabled: true,
    forecast: { month: '2026-12', spentMinor: 1840000, forecastMinor: 2900000, lowMinor: 2600000, highMinor: 3200000, method: 'ML', approach: 'SEASONAL_RATIO',
      note: 'Based on how your spending usually builds up through a month, checked against your past months.', historyMonths: 5, backtestMape: 0.08, runRateMape: 0.31, backtestPoints: 12 },
    anomalies: { method: 'ML', status: 'TRAINED', note: 'Learned from 140 of your expenses.', items: [
      { transactionId: 'tx-anomaly-1', date: '2026-12-14', description: 'Sample electronics store', category: 'Shopping', amountMinor: 4500000, ratio: 9, typicalMinor: 500000, why: '₹45,000 is 9× your usual Shopping spend (₹5,000).' },
    ] },
    workload: { from: '2026-12-20', to: '2026-12-26', overdueTasks: 0, note: '1 day looks overloaded.', days: [
      { date: '2026-12-21', tasksDue: 3, estimatedTaskMinutes: 180, unestimatedTasks: 1, eventMinutes: 720, freeMinutes: 60, lateEvents: 0, overloaded: true },
      { date: '2026-12-22', tasksDue: 1, estimatedTaskMinutes: 30, unestimatedTasks: 0, eventMinutes: 60, freeMinutes: 720, lateEvents: 0, overloaded: false },
    ] },
    models: [
      { model: 'task-priority', label: 'Priority suggestions', status: 'TRAINED', trainedOn: 42, metrics: { accuracy: 0.71, baselineAccuracy: 0.4, macroF1: 0.6, folds: 5 }, reason: 'ok', evaluatedAt: '2026-12-20T10:00:00Z' },
      { model: 'task-duration', label: 'Time estimates', status: 'INSUFFICIENT_DATA', trainedOn: 0, metrics: null, reason: 'Needs at least 20 tasks with estimates.', evaluatedAt: '2026-12-20T10:00:00Z' },
      { model: 'spending-anomalies', label: 'Unusual spending', status: 'TRAINED', trainedOn: 140, metrics: null, reason: 'Learned from 140 of your expenses.', evaluatedAt: '2026-12-20T10:00:00Z' },
      { model: 'spending-forecast', label: 'Month-end forecast', status: 'SEASONAL_RATIO', trainedOn: 5, metrics: { mape: 0.08, runRateMape: 0.31, points: 12 }, reason: 'ok', evaluatedAt: '2026-12-20T10:00:00Z' },
    ],
  }
}

export function createFakeApi(initial: Partial<State> = {}) {
  const state: State = { signedIn: false, tasks: [], events: [], transactions: [], bills: [], subscriptions: [], documents: [], activity: [], memories: [], conversations: [], localOnly: false, assistantError: null, agents: sampleAgents(), approvals: [], runs: [], calls: [], insights: sampleInsights(), issues: [], pipelineRuns: [], automations: [], executions: [], notifications: [], quiet: { quietStart: null, quietEnd: null }, briefing: sampleBriefing(), suggestions: [], ...initial }

  const json = (status: number, body: unknown) =>
    new Response(status === 204 ? null : JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const problem = (status: number, detail: string, errors: { field: string; message: string }[] = []) => json(status, { title: 'Error', status, detail, errors })
  const auth = () => ({ accessToken: 'test-token', expiresIn: 900, user: sampleUser })

  async function handler(input: RequestInfo | URL, init: RequestInit = {}): Promise<Response> {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const path = url.pathname.replace('/api/v1', '')
    const method = (init.method ?? 'GET').toUpperCase()
    const body = typeof init.body === 'string' ? JSON.parse(init.body) : undefined
    state.calls.push({ method, path: path + url.search, body })
    const authed = state.signedIn && String((init.headers as Record<string, string> | undefined)?.Authorization ?? '').startsWith('Bearer')

    // ---- auth ----
    if (path === '/auth/refresh') return state.signedIn ? json(200, auth()) : problem(401, 'Sign in to continue.')
    if (path === '/auth/login') {
      if (body.password !== 'correct-horse-battery') return problem(401, 'Email or password is incorrect.')
      state.signedIn = true
      return json(200, auth())
    }
    if (path === '/auth/register') {
      if (String(body.password).length < 10) return problem(400, 'Some fields are invalid.', [{ field: 'password', message: 'must be 10 to 128 characters' }])
      state.signedIn = true
      return json(201, auth())
    }
    if (path === '/auth/logout') {
      state.signedIn = false
      return json(204, null)
    }
    if (!authed) return problem(401, 'Sign in to continue.')

    if (path === '/me' && method === 'PATCH') {
      if (typeof body.aiLocalOnly === 'boolean') state.localOnly = body.aiLocalOnly
      return json(200, { ...sampleUser, ...body, aiLocalOnly: state.localOnly })
    }
    if (path === '/me') return json(200, { ...sampleUser, aiLocalOnly: state.localOnly })

    // ---- assistant ----
    if (path === '/assistant/status') {
      return json(200, {
        local: { reachable: true, chatModel: 'granite4.1:3b', chatModelInstalled: true, embeddingModel: 'nomic-embed-text:v1.5', embeddingModelInstalled: true },
        cloud: [{ id: 'groq', name: 'Groq', model: 'openai/gpt-oss-20b', configured: true }, { id: 'gemini', name: 'Google Gemini', model: 'gemini-3.6-flash', configured: false }],
        localOnly: state.localOnly,
      })
    }
    if (path === '/assistant/conversations' && method === 'GET') {
      const items = state.conversations.map((t) => t.conversation)
      return json(200, { items, page: 0, size: 50, totalItems: items.length })
    }
    const conv = path.match(/^\/assistant\/conversations\/([^/]+)$/)
    if (conv) {
      const t = state.conversations.find((c) => c.conversation.id === conv[1])
      if (!t) return problem(404, 'Conversation not found.')
      if (method === 'DELETE') {
        state.conversations = state.conversations.filter((c) => c !== t)
        return json(204, null)
      }
      return json(200, t)
    }
    if (path === '/assistant/messages' && method === 'POST') {
      if (!String(body.content ?? '').trim()) return problem(400, 'Type a message first.')
      const now = new Date().toISOString()
      let t = state.conversations.find((c) => c.conversation.id === body.conversationId)
      const personal = body.privateMode || /\bmy\b|remember/i.test(body.content) || t?.conversation.dataClass === 'PERSONAL'
      const dataClass = personal ? 'PERSONAL' : 'GENERAL'
      if (!t) {
        t = { conversation: { id: id(), title: String(body.content).slice(0, 60), dataClass, createdAt: now, updatedAt: now }, messages: [] }
        state.conversations.unshift(t)
      }
      t.conversation.dataClass = dataClass
      const user: ChatMessageView = { id: id(), role: 'USER', content: body.content, dataClass, provider: null, model: null, sources: [], createdAt: now }
      t.messages.push(user)
      const local = personal || state.localOnly
      const sources = personal && /bill/i.test(body.content) ? [{ documentId: 'doc-1', filename: 'tneb-bill.pdf', chunk: 0, excerpt: 'Payment due date 15 January 2027.' }] : []
      const text = personal ? (sources.length ? 'Your bill is due on **15 January 2027** [1].' : 'Local answer.') : 'Cloud answer.'
      const reply: ChatMessageView = { id: id(), role: 'ASSISTANT', content: text, dataClass, provider: local ? 'local' : 'groq', model: local ? 'granite4.1:3b' : 'openai/gpt-oss-20b', sources, createdAt: now }
      const ev = (name: string, data: unknown) => `event:${name}\ndata:${JSON.stringify(data)}\n\n`
      let stream = ev('start', { conversationId: t.conversation.id, userMessage: user, dataClass, reason: personal ? 'refers to your own data' : 'general question' })
      if (state.assistantError) stream += ev('error', { message: state.assistantError })
      else {
        for (const piece of text.match(/.{1,8}/g) ?? []) stream += ev('text', { t: piece })
        stream += ev('done', reply)
        t.messages.push(reply)
      }
      return new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } })
    }

    // ---- agents ----
    if (path === '/agents' && method === 'GET') return json(200, state.agents)
    const agentKey = path.match(/^\/agents\/([a-z]+)$/)
    if (agentKey && method === 'PATCH') {
      const a = state.agents.find((x) => x.key === agentKey[1])
      if (!a) return problem(404, 'Agent not found.')
      if (!a.canSwitchOff) return problem(400, "The Orchestrator can't be switched off.")
      a.enabled = Boolean(body.enabled)
      return json(200, a)
    }
    if (path.startsWith('/agents/runs') && method === 'GET') {
      const one = path.match(/^\/agents\/runs\/([^/?]+)$/)
      if (one) {
        const r = state.runs.find((x) => x.id === one[1])
        return r ? json(200, r) : problem(404, 'Agent run not found.')
      }
      return json(200, state.runs.map((r) => ({ ...r, steps: null })))
    }
    if (path === '/agents/runs' && method === 'POST') {
      const goal = String(body.goal ?? '').trim()
      if (!goal) return problem(400, 'Tell the agents what you need.')
      const now = new Date().toISOString()
      const runId = id()
      const ev = (name: string, data: unknown) => `event:${name}\ndata:${JSON.stringify(data)}\n\n`
      let step: StepView
      let summary: string
      if (/task/i.test(goal)) {
        const approval: ApprovalView = { id: id(), runId, agent: 'tasks', agentName: 'Task Intelligence', tool: 'tasks.create', summary: 'Add task “Renew passport”, due Fri 15 Jan 2027 18:00',
          warnings: [], status: 'PENDING', result: null, createdAt: now, expiresAt: '2027-01-01T00:00:00Z', decidedAt: null }
        state.approvals.unshift(approval)
        step = { ordinal: 0, agent: 'tasks', agentName: 'Task Intelligence', tool: 'tasks.create', permission: 'WRITE', why: 'The user asked for a task.', status: 'AWAITING_APPROVAL', result: approval.summary + ' (waiting for your approval)', approval }
        summary = "I've prepared 1 change for you to approve. Nothing has changed yet."
      } else {
        step = { ordinal: 0, agent: 'schedule', agentName: 'Schedule', tool: 'calendar.list', permission: 'READ', why: 'Check tomorrow.', status: 'DONE', result: '1 event on Tue 22 Dec.\n- Tue 22 Dec, 10:00–11:00: Project review', approval: null }
        summary = 'Tomorrow you have **Project review** at 10:00.'
      }
      const run: RunView = { id: runId, goal, status: step.approval ? 'WAITING_APPROVAL' : 'COMPLETED', summary, error: null, model: 'granite4.1:3b', createdAt: now, finishedAt: now, steps: [step] }
      state.runs.unshift(run)
      let stream = ev('run', { runId }) + ev('plan', { steps: [{ ...step, status: 'PLANNED', result: null, approval: null }] }) + ev('step', step)
      for (const piece of summary.match(/.{1,10}/g) ?? []) stream += ev('text', { t: piece })
      stream += ev('done', run)
      return new Response(stream, { status: 200, headers: { 'Content-Type': 'text/event-stream' } })
    }
    if (path.startsWith('/approvals') && method === 'GET') {
      const status = url.searchParams.get('status')
      return json(200, state.approvals.filter((a) => !status || a.status === status))
    }
    const decide = path.match(/^\/approvals\/([^/]+)\/(approve|reject)$/)
    if (decide && method === 'POST') {
      const a = state.approvals.find((x) => x.id === decide[1])
      if (!a) return problem(404, 'Approval request not found.')
      if (a.status !== 'PENDING') return problem(409, 'This change was already decided.')
      a.status = decide[2] === 'approve' ? 'EXECUTED' : 'REJECTED'
      a.decidedAt = new Date().toISOString()
      if (a.status === 'EXECUTED') {
        a.result = 'Added the task “Renew passport”.'
        state.tasks.push(makeTask({ title: 'Renew passport' }))
      }
      const run = state.runs.find((r) => r.id === a.runId)
      if (run) run.status = 'COMPLETED'
      return json(200, a)
    }

    // ---- memory ----
    if (path === '/memory' && method === 'GET') return json(200, state.memories)
    if (path === '/memory' && method === 'POST') {
      if (!String(body.content ?? '').trim()) return problem(400, "A memory can't be empty.")
      const now = new Date().toISOString()
      const m: MemoryItem = { id: id(), content: body.content, category: body.category ?? 'GENERAL', source: 'USER', createdAt: now, updatedAt: now }
      state.memories.unshift(m)
      return json(201, m)
    }
    const mem = path.match(/^\/memory\/([^/]+)$/)
    if (mem) {
      const m = state.memories.find((x) => x.id === mem[1])
      if (!m) return problem(404, 'Memory not found.')
      if (method === 'DELETE') {
        state.memories = state.memories.filter((x) => x !== m)
        return json(204, null)
      }
      Object.assign(m, body, { updatedAt: new Date().toISOString() })
      return json(200, m)
    }

    // ---- tasks ----
    if (path === '/tasks' && method === 'GET') {
      const status = url.searchParams.get('status')
      const items = state.tasks.filter((t) => !status || t.status === status)
      return json(200, { items, page: 0, size: 200, totalItems: items.length })
    }
    if (path === '/tasks/parse') {
      const text: string = body.text
      const high = /!high/.test(text)
      return json(200, { title: text.replace(/!high|tomorrow/g, '').trim(), dueAt: /tomorrow/.test(text) ? '2026-12-21T12:30:00Z' : null, priority: high ? 1 : null, recurrenceRule: null, estimatedMinutes: null })
    }
    if (path === '/tasks' && method === 'POST') {
      const t = makeTask({ title: body.title, dueAt: body.dueAt ?? null, priority: body.priority ?? 3 })
      state.tasks.push(t)
      return json(201, t)
    }
    let m = path.match(/^\/tasks\/([^/]+)\/(complete|reopen)$/)
    if (m) {
      const t = state.tasks.find((x) => x.id === m![1])
      if (!t) return problem(404, 'Task not found.')
      if (m[2] === 'complete' && t.dependsOn.some((d) => state.tasks.find((x) => x.id === d)?.status !== 'DONE')) return problem(409, 'Finish the 1 task(s) this one depends on first.')
      Object.assign(t, m[2] === 'complete' ? { status: 'DONE', completedAt: '2026-12-20T05:00:00Z' } : { status: 'TODO', completedAt: null })
      return json(200, t)
    }
    m = path.match(/^\/tasks\/([^/]+)$/)
    if (m && method === 'DELETE') {
      state.tasks = state.tasks.filter((x) => x.id !== m![1])
      return json(204, null)
    }

    // ---- calendar ----
    if (path === '/calendar/events' && method === 'GET') return json(200, state.events)
    if (path === '/calendar/events' && method === 'POST') {
      const e: CalendarEvent = { id: id(), title: body.title, description: null, location: null, startsAt: body.startsAt, endsAt: body.endsAt, allDay: false, source: 'NOVA', version: 0 }
      state.events.push(e)
      return json(201, e)
    }
    if (path === '/calendar/conflicts') return json(200, [])
    if (path === '/calendar/availability') return json(200, [{ start: '2026-12-20T03:30:00Z', end: '2026-12-20T12:30:00Z', minutes: 540 }])

    // ---- finance ----
    if (path === '/finance/categories') return json(200, ['Groceries', 'Dining', 'Transport', 'Other'])
    if (path === '/finance/summary') {
      const expense = state.transactions.filter((t) => t.direction === 'EXPENSE').reduce((s, t) => s + t.amountMinor, 0)
      const income = state.transactions.filter((t) => t.direction === 'INCOME').reduce((s, t) => s + t.amountMinor, 0)
      return json(200, {
        month: '2026-12',
        incomeMinor: income,
        expenseMinor: expense,
        netMinor: income - expense,
        byCategory: expense ? [{ category: 'Groceries', spentMinor: expense, budgetMinor: 500000 }] : [],
        trend: Array.from({ length: 6 }, (_, i) => ({ month: `2026-${String(7 + i).padStart(2, '0')}`, incomeMinor: i === 5 ? income : 0, expenseMinor: i === 5 ? expense : 0 })),
        subscriptionsMonthlyMinor: 0,
        billsDueMinor: state.bills.filter((b) => b.status === 'DUE').reduce((s, b) => s + b.amountMinor, 0),
        billsDueCount: state.bills.filter((b) => b.status === 'DUE').length,
      })
    }
    if (path === '/finance/transactions' && method === 'GET') return json(200, { items: state.transactions, page: 0, size: 200, totalItems: state.transactions.length })
    if (path === '/finance/bills' && method === 'GET') {
      const status = url.searchParams.get('status')
      return json(200, state.bills.filter((b) => !status || b.status === status))
    }
    m = path.match(/^\/finance\/bills\/([^/]+)$/)
    if (m && method === 'PATCH') {
      const b = state.bills.find((x) => x.id === m![1])!
      Object.assign(b, body.paid ? { status: 'PAID', paidOn: '2026-12-20', overdue: false } : { status: 'DUE', paidOn: null })
      return json(200, b)
    }
    if (path === '/finance/subscriptions') return json(200, state.subscriptions)
    if (path === '/finance/budgets') return json(200, [])

    // ---- activity ----
    if (path === '/activity') {
      const agg = url.searchParams.get('aggregateType')
      const items = state.activity.filter((a) => !agg || a.aggregateType === agg)
      return json(200, { items, page: 0, size: 50, totalItems: items.length })
    }

    // ---- documents ----
    if (path === '/documents' && method === 'GET') return json(200, { items: state.documents, page: 0, size: 200, totalItems: state.documents.length })
    m = path.match(/^\/documents\/([^/]+)\/text$/)
    if (m) return json(200, { text: 'City Power (sample)\nAmount due: Rs. 1,840.00' })
    if (path === '/documents/search') {
      return json(200, state.documents.map((d) => ({ document: d, snippet: 'Amount «due» by 15 Jan' })))
    }

    // ---- insights ----
    if (path === '/insights/overview') return json(200, state.insights)
    if (path === '/insights/patterns') {
      return json(200, { completedLast90Days: 24, byWeekday: { Monday: 6, Tuesday: 4, Wednesday: 3, Thursday: 5, Friday: 2, Saturday: 3, Sunday: 1 },
        byPartOfDay: { Morning: 12, Afternoon: 8, Evening: 3, Night: 1 }, onTimeRate: 0.75, completedWithDueDate: 16, busiestWeekday: 'Monday', busiestPartOfDay: 'Morning',
        note: 'You finish most tasks on Mondays, in the morning.' })
    }
    m = path.match(/^\/insights\/anomalies\/([^/]+)\/dismiss$/)
    if (m && method === 'POST') {
      const id = m[1]
      state.insights = { ...state.insights, anomalies: { ...state.insights.anomalies, items: state.insights.anomalies.items.filter((a) => a.transactionId !== id) } }
      return json(204, null)
    }
    if (path === '/insights/task-suggestion' && method === 'POST') {
      return json(200, { priority: 2, priorityMethod: 'ML', priorityConfidence: 0.8, priorityWhy: 'Learned from 42 of your tasks.', minutes: 45, minutesMethod: 'RULES', minutesWhy: 'The middle of your last 5 estimates.' })
    }

    // ---- pipelines ----
    if (path === '/pipelines/issues' && method === 'GET') return json(200, state.issues.filter((i) => i.status === 'NEEDS_REVIEW'))
    m = path.match(/^\/pipelines\/issues\/([^/]+)\/(resolve|dismiss)$/)
    if (m && method === 'POST') {
      const issue = state.issues.find((i) => i.id === m![1])
      if (!issue || issue.status !== 'NEEDS_REVIEW') return problem(409, 'This review item is already closed.')
      if (m[2] === 'dismiss') {
        issue.status = 'DISMISSED'
        return json(204, null)
      }
      const b = body as unknown as { provider: string; amountMinor: number; dueOn: string; billingPeriod?: string }
      const bill: Bill = { id: id(), provider: b.provider, amountMinor: b.amountMinor, currency: 'INR', dueOn: b.dueOn, billingPeriod: b.billingPeriod ?? null, status: 'DUE', paidOn: null, sourceDocumentId: issue.documentId, overdue: false }
      state.bills.push(bill)
      issue.status = 'RESOLVED'
      return json(201, { bill: { id: bill.id, provider: bill.provider, amountMinor: bill.amountMinor, dueOn: bill.dueOn, billingPeriod: bill.billingPeriod }, sourceDocumentId: issue.documentId, document: null, runs: [] })
    }
    if (path === '/pipelines/overview') {
      const byOutcome: Record<string, number> = {}
      state.pipelineRuns.forEach((r) => (byOutcome[r.outcome] = (byOutcome[r.outcome] ?? 0) + 1))
      return json(200, { windowDays: 30, runs: state.pipelineRuns.length, byOutcome, averageMs: state.pipelineRuns.length ? 42 : null, p95Ms: state.pipelineRuns.length ? 80 : null, openIssues: state.issues.filter((i) => i.status === 'NEEDS_REVIEW').length, recent: state.pipelineRuns })
    }
    m = path.match(/^\/pipelines\/documents\/([^/]+)\/replay$/)
    if (m && method === 'POST') {
      const prev = state.pipelineRuns.find((r) => r.documentId === m![1])
      if (!prev) return problem(404, 'Document not found.')
      const run: PipelineRun = { ...prev, id: id(), trigger: 'REPLAY', outcome: 'DUPLICATE', detail: 'A bill from this document is already recorded.' }
      state.pipelineRuns.unshift(run)
      return json(200, run)
    }
    m = path.match(/^\/pipelines\/lineage\/bills\/([^/]+)$/)
    if (m) {
      const bill = state.bills.find((b) => b.id === m![1])
      if (!bill) return problem(404, 'Bill not found.')
      const doc = state.documents.find((d) => d.id === bill.sourceDocumentId)
      return json(200, {
        bill: { id: bill.id, provider: bill.provider, amountMinor: bill.amountMinor, dueOn: bill.dueOn, billingPeriod: bill.billingPeriod },
        sourceDocumentId: bill.sourceDocumentId,
        document: doc ? { id: doc.id, filename: doc.filename, documentType: doc.documentType } : null,
        runs: state.pipelineRuns.filter((r) => r.outputRef === `bill:${bill.id}`),
      })
    }
    // ---- automations ----
    if (path === '/automations/catalog') return json(200, catalog)
    if (path === '/automations' && method === 'GET') return json(200, state.automations)
    if (path === '/automations' && method === 'POST') {
      const b = body as unknown as Omit<Automation, 'id' | 'status' | 'origin' | 'nextRunAt' | 'lastRunAt' | 'createdAt'>
      if (!b.name?.trim()) return problem(400, 'Give the automation a name.', [{ field: 'name', message: 'Give the automation a name.' }])
      const a: Automation = { ...b, id: id(), status: 'ACTIVE', origin: 'USER', nextRunAt: b.triggerType === 'SCHEDULE' ? '2026-12-23T02:30:00Z' : null, lastRunAt: null, createdAt: '2026-12-22T00:00:00Z' }
      state.automations.push(a)
      return json(201, a)
    }
    if (path === '/automations/executions' && method === 'GET') {
      const status = url.searchParams.get('status')
      return json(200, state.executions.filter((e) => !status || e.status === status))
    }
    m = path.match(/^\/automations\/executions\/([^/]+)\/(approve|reject)$/)
    if (m && method === 'POST') {
      const e = state.executions.find((x) => x.id === m![1])
      if (!e) return problem(404, 'Run not found.')
      if (e.status !== 'AWAITING_APPROVAL') return problem(409, 'This run has already been decided.')
      e.status = m[2] === 'approve' ? 'SUCCEEDED' : 'REJECTED'
      if (m[2] === 'approve' && e.planned?.action === 'CREATE_TASK') state.tasks.push(makeTask({ title: String(e.planned.title) }))
      return json(200, e)
    }
    m = path.match(/^\/automations\/([^/]+)(?:\/(pause|resume|run|executions))?$/)
    if (m) {
      const a = state.automations.find((x) => x.id === m![1])
      if (!a) return problem(404, 'Automation not found.')
      if (!m[2] && method === 'DELETE') {
        state.automations = state.automations.filter((x) => x !== a)
        return json(204, null)
      }
      if (!m[2] && method === 'PATCH') {
        Object.assign(a, body)
        return json(200, a)
      }
      if (m[2] === 'pause' || m[2] === 'resume') {
        a.status = m[2] === 'pause' ? 'PAUSED' : 'ACTIVE'
        a.nextRunAt = a.status === 'PAUSED' ? null : a.triggerType === 'SCHEDULE' ? '2026-12-23T02:30:00Z' : null
        return json(200, a)
      }
      if (m[2] === 'run') {
        const e: AutomationExecution = { id: id(), automationId: a.id, automationName: a.name, triggerRef: 'manual:x', status: 'SUCCEEDED', planned: { action: a.actionType }, detail: 'Done: prepare today’s briefing.', outputRef: null, startedAt: '2026-12-22T06:00:00Z', finishedAt: '2026-12-22T06:00:00Z' }
        state.executions.unshift(e)
        a.lastRunAt = e.startedAt
        return json(200, e)
      }
      if (m[2] === 'executions') return json(200, state.executions.filter((e) => e.automationId === a.id))
      return json(200, a)
    }

    // ---- notifications and briefings ----
    if (path === '/notifications' && method === 'GET') return json(200, { items: state.notifications, unread: state.notifications.filter((n) => !n.read).length, heldForQuietHours: 0 })
    if (path === '/notifications/read-all') {
      const marked = state.notifications.filter((n) => !n.read).length
      state.notifications.forEach((n) => (n.read = true))
      return json(200, { marked })
    }
    m = path.match(/^\/notifications\/([^/]+)\/read$/)
    if (m && method === 'POST') {
      const n = state.notifications.find((x) => x.id === m![1])
      if (!n) return problem(404, 'Notification not found.')
      n.read = true
      return json(204, null)
    }
    if (path === '/notifications/settings' && method === 'GET') return json(200, { ...state.quiet, timezone: sampleUser.timezone })
    if (path === '/notifications/settings' && method === 'PUT') {
      const b = body as unknown as { quietStart: string | null; quietEnd: string | null }
      if (!b.quietStart !== !b.quietEnd) return problem(400, 'Set both a start and an end, or neither.')
      state.quiet = { quietStart: b.quietStart ? `${b.quietStart}:00` : null, quietEnd: b.quietEnd ? `${b.quietEnd}:00` : null }
      return json(200, { ...state.quiet, timezone: sampleUser.timezone })
    }
    if (path === '/briefings/today') return json(200, state.briefing)
    if (path === '/insights/schedule-suggestions' && method === 'GET') {
      return json(200, { items: state.suggestions, preferredPartOfDay: null, note: state.suggestions.length ? 'Free time between 9 am and 7 pm, today and the next two days. Nothing is booked until you accept.' : 'No open tasks to schedule.' })
    }
    if (path === '/insights/schedule-suggestions/accept' && method === 'POST') {
      const b = body as unknown as { taskId: string; start: string; end: string }
      const s = state.suggestions.find((x) => x.taskId === b.taskId)
      if (!s) return problem(404, 'Task not found.')
      state.suggestions = state.suggestions.filter((x) => x !== s)
      const ev: CalendarEvent = { id: id(), title: `Focus: ${s.title}`, description: null, location: null, startsAt: b.start, endsAt: b.end, allDay: false, source: 'NOVA', version: 0 }
      state.events.push(ev)
      return json(201, { eventId: ev.id, title: ev.title, start: ev.startsAt, end: ev.endsAt })
    }
    if (path === '/insights/what-if') {
      const category = url.searchParams.get('category') ?? ''
      const change = Number(url.searchParams.get('changePercent'))
      if (category.toLowerCase() !== 'dining') return problem(400, `No spending in “${category}” in the last 3 complete months. Categories: Dining.`)
      const avg = 600000
      return json(200, { category: 'Dining', months: 3, averageMonthlyMinor: avg, changePercent: change, monthlyDifferenceMinor: Math.round((avg * change) / 100), yearlyDifferenceMinor: Math.round((avg * change) / 100) * 12 })
    }
    return problem(404, `No fake for ${method} ${path}`)
  }

  return { handler, state }
}
