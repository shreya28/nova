/** Shapes returned by the NOVA API (see docs/API_DESIGN.md and /swagger-ui). */

export interface User {
  id: string
  email: string
  displayName: string
  timezone: string
  locale: string
  /** When true, NOVA never sends anything to cloud AI for this user. */
  aiLocalOnly?: boolean
  createdAt: string
}

export interface AuthResponse {
  accessToken: string
  expiresIn: number
  user: User
}

export interface Page<T> {
  items: T[]
  page: number
  size: number
  totalItems: number
}

export type TaskStatus = 'TODO' | 'IN_PROGRESS' | 'DONE'

export interface Task {
  id: string
  parentTaskId: string | null
  title: string
  notes: string | null
  status: TaskStatus
  priority: number
  dueAt: string | null
  estimatedMinutes: number | null
  recurrenceRule: string | null
  completedAt: string | null
  createdAt: string
  updatedAt: string
  version: number
  dependsOn: string[]
}

export interface TaskDraft {
  title: string
  dueAt: string | null
  priority: number | null
  recurrenceRule: string | null
  estimatedMinutes: number | null
}

export interface CalendarEvent {
  id: string
  title: string
  description: string | null
  location: string | null
  startsAt: string
  endsAt: string
  allDay: boolean
  source: string
  version: number
}

export interface Conflict {
  first: CalendarEvent
  second: CalendarEvent
  overlapStart: string
  overlapEnd: string
}

export interface Slot {
  start: string
  end: string
  minutes: number
}

export type Direction = 'INCOME' | 'EXPENSE'

export interface Transaction {
  id: string
  occurredOn: string
  amountMinor: number
  currency: string
  direction: Direction
  category: string
  description: string
  source: string
}

export interface FinanceSummary {
  month: string
  incomeMinor: number
  expenseMinor: number
  netMinor: number
  byCategory: { category: string; spentMinor: number; budgetMinor: number | null }[]
  trend: { month: string; incomeMinor: number; expenseMinor: number }[]
  subscriptionsMonthlyMinor: number
  billsDueMinor: number
  billsDueCount: number
}

export interface Budget {
  id: string
  category: string
  limitMinor: number
  currency: string
}

export interface Subscription {
  id: string
  name: string
  amountMinor: number
  currency: string
  cadence: 'WEEKLY' | 'MONTHLY' | 'YEARLY'
  nextChargeOn: string
  monthlyMinor: number
  status: 'ACTIVE' | 'CANCELLED'
}

export interface Bill {
  id: string
  provider: string
  amountMinor: number
  currency: string
  dueOn: string
  billingPeriod: string | null
  status: 'DUE' | 'PAID'
  paidOn: string | null
  sourceDocumentId: string | null
  overdue: boolean
}

export interface ImportResult {
  imported: number
  duplicates: number
  errors: string[]
}

export interface NovaDocument {
  id: string
  filename: string
  mimeType: string
  sizeBytes: number
  status: 'UPLOADED' | 'PROCESSED' | 'NEEDS_OCR' | 'FAILED'
  documentType: string | null
  typeConfidence: number | null
  hasText: boolean
  createdAt: string
  updatedAt: string
}

export interface ActivityItem {
  id: string
  type: string
  aggregateType: 'task' | 'calendar_event' | 'transaction' | 'bill' | 'budget' | 'subscription' | 'document' | 'user' | 'agent_run' | 'approval'
  aggregateId: string | null
  occurredAt: string
}

export type DataClass = 'GENERAL' | 'PERSONAL'

export interface AiSource {
  documentId: string
  filename: string
  chunk: number
  excerpt: string
}

export interface ChatMessageView {
  id: string
  role: 'USER' | 'ASSISTANT'
  content: string
  dataClass: DataClass | null
  /** local, groq, gemini, openrouter, or nova (saved without a model). */
  provider: string | null
  model: string | null
  sources: AiSource[]
  createdAt: string
}

export interface ConversationView {
  id: string
  title: string
  dataClass: DataClass
  createdAt: string
  updatedAt: string
}

export interface ConversationThread {
  conversation: ConversationView
  messages: ChatMessageView[]
}

export interface AiStatus {
  local: { reachable: boolean; chatModel: string; chatModelInstalled: boolean; embeddingModel: string; embeddingModelInstalled: boolean }
  cloud: { id: string; name: string; model: string; configured: boolean }[]
  localOnly: boolean
}

export type MemoryCategory = 'GENERAL' | 'PREFERENCE' | 'PERSON' | 'GOAL' | 'ROUTINE'

export interface MemoryItem {
  id: string
  content: string
  category: MemoryCategory
  source: 'USER' | 'CHAT'
  createdAt: string
  updatedAt: string
}

// ---- Agents (Phase 6)

export type ApprovalStatus = 'PENDING' | 'EXECUTING' | 'EXECUTED' | 'REJECTED' | 'EXPIRED' | 'FAILED'
export type StepStatus = 'PLANNED' | 'DONE' | 'AWAITING_APPROVAL' | 'BLOCKED' | 'FAILED'
export type RunStatus = 'RUNNING' | 'COMPLETED' | 'WAITING_APPROVAL' | 'FAILED'

export interface ApprovalView {
  id: string
  runId: string | null
  agent: string
  agentName: string
  tool: string
  summary: string
  warnings: string[]
  status: ApprovalStatus
  result: string | null
  createdAt: string
  expiresAt: string
  decidedAt: string | null
}

export interface StepView {
  ordinal: number
  agent: string
  agentName: string
  tool: string
  permission: 'READ' | 'WRITE' | 'UNKNOWN'
  why: string | null
  status: StepStatus
  result: string | null
  approval: ApprovalView | null
}

export interface RunView {
  id: string
  goal: string
  status: RunStatus
  summary: string | null
  error: string | null
  model: string | null
  createdAt: string
  finishedAt: string | null
  steps: StepView[] | null
}

export interface AgentView {
  key: string
  name: string
  description: string
  live: boolean
  plannedPhase: number | null
  enabled: boolean
  canSwitchOff: boolean
  tools: { name: string; permission: 'READ' | 'WRITE'; description: string }[]
}

/** Insights: "method" always says whether a learned model (ML) or a plain rule (RULES) produced a result. */
export type InsightMethod = 'ML' | 'RULES'

export interface ModelStatus {
  model: string
  label: string
  status: 'TRAINED' | 'INSUFFICIENT_DATA' | 'BELOW_BASELINE' | 'SEASONAL_RATIO' | 'RUN_RATE' | 'NOT_EVALUATED'
  trainedOn: number
  metrics: Record<string, number> | null
  reason: string
  evaluatedAt: string | null
}

export interface TaskSuggestion {
  priority: number | null
  priorityMethod: InsightMethod
  priorityConfidence: number | null
  priorityWhy: string | null
  minutes: number | null
  minutesMethod: InsightMethod
  minutesWhy: string | null
}

export interface AnomalyView {
  transactionId: string
  date: string
  description: string
  category: string
  amountMinor: number
  ratio: number
  typicalMinor: number
  why: string
}

export interface AnomalyReport {
  method: InsightMethod
  status: string
  note: string
  items: AnomalyView[]
}

export interface ForecastView {
  month: string
  spentMinor: number
  forecastMinor: number
  lowMinor: number
  highMinor: number
  method: InsightMethod
  approach: string
  note: string
  historyMonths: number
  backtestMape: number | null
  runRateMape: number | null
  backtestPoints: number | null
}

export interface WorkloadDay {
  date: string
  tasksDue: number
  estimatedTaskMinutes: number
  unestimatedTasks: number
  eventMinutes: number
  freeMinutes: number
  lateEvents: number
  overloaded: boolean
}

export interface Workload {
  from: string
  to: string
  days: WorkloadDay[]
  overdueTasks: number
  note: string
}

export interface Patterns {
  completedLast90Days: number
  byWeekday: Record<string, number>
  byPartOfDay: Record<string, number>
  onTimeRate: number | null
  completedWithDueDate: number
  busiestWeekday: string | null
  busiestPartOfDay: string | null
  note: string
}

export interface InsightsOverview {
  mlEnabled: boolean
  forecast: ForecastView
  anomalies: AnomalyReport
  workload: Workload
  models: ModelStatus[]
}

/* ---------- Data pipelines (Phase 8) ---------- */

export type PipelineOutcome = 'RUNNING' | 'BILL_CREATED' | 'NEEDS_REVIEW' | 'DUPLICATE' | 'SKIPPED' | 'FAILED'

export interface PipelineStep {
  seq: number
  step: 'CLASSIFY' | 'EXTRACT' | 'VALIDATE' | 'DEDUPE' | 'PERSIST' | 'REVIEW'
  status: 'OK' | 'SKIPPED' | 'QUARANTINED' | 'FAILED'
  inputRef: string
  outputRef: string | null
  detail: string | null
  durationMs: number
}

export interface PipelineRun {
  id: string
  pipeline: string
  trigger: 'EVENT' | 'REPLAY' | 'REVIEW'
  inputRef: string
  outputRef: string | null
  outcome: PipelineOutcome
  detail: string | null
  startedAt: string
  durationMs: number | null
  documentId: string | null
  documentName: string | null
  steps: PipelineStep[]
}

export interface PipelineOverview {
  windowDays: number
  runs: number
  byOutcome: Partial<Record<PipelineOutcome, number>>
  averageMs: number | null
  p95Ms: number | null
  openIssues: number
  recent: PipelineRun[]
}

export interface ExtractionIssue {
  id: string
  documentId: string
  documentName: string | null
  reasons: { code: string; message: string }[]
  extracted: {
    provider: string | null
    providerGuessed: boolean
    amountMinor: number | null
    currency: string | null
    currencyAssumed: boolean
    dueOn: string | null
    accountRef: string | null
    billingPeriod: string | null
  }
  status: 'NEEDS_REVIEW' | 'RESOLVED' | 'DISMISSED'
  resolvedBillId: string | null
  createdAt: string
  updatedAt: string
}

export interface BillLineage {
  bill: { id: string; provider: string; amountMinor: number; dueOn: string; billingPeriod: string | null }
  sourceDocumentId: string | null
  document: { id: string; filename: string; documentType: string | null } | null
  runs: PipelineRun[]
}

// ---------- Phase 9: automations, notifications, briefings, scheduling ----------

export type TriggerEvent = 'finance.bill_created' | 'task.created' | 'calendar.event_created' | 'document.uploaded' | 'pipeline.needs_review'
export type ActionType = 'CREATE_TASK' | 'NOTIFY' | 'BRIEFING'
export type FieldType = 'TEXT' | 'NUMBER' | 'BOOLEAN'

export interface Condition {
  field: string
  op: 'equals' | 'contains' | 'gte' | 'lte'
  value: string | number | boolean
}

export interface Automation {
  id: string
  name: string
  triggerType: 'EVENT' | 'SCHEDULE'
  triggerEvent: TriggerEvent | null
  scheduleTime: string | null
  conditions: Condition[]
  actionType: ActionType
  actionParams: Record<string, string | number>
  approvalMode: 'AUTO' | 'ASK'
  status: 'ACTIVE' | 'PAUSED'
  origin: 'USER' | 'AGENT'
  nextRunAt: string | null
  lastRunAt: string | null
  createdAt: string
}

export interface AutomationCatalog {
  events: Record<TriggerEvent, Record<string, FieldType>>
  schedule: Record<string, FieldType>
  actions: ActionType[]
}

export type ExecutionStatus = 'SUCCEEDED' | 'SKIPPED' | 'FAILED' | 'AWAITING_APPROVAL' | 'REJECTED'

export interface AutomationExecution {
  id: string
  automationId: string
  automationName: string
  triggerRef: string
  status: ExecutionStatus
  planned: Record<string, string | number> | null
  detail: string | null
  outputRef: string | null
  startedAt: string
  finishedAt: string | null
}

export interface NovaNotification {
  id: string
  kind: 'REMINDER' | 'BRIEFING' | 'AUTOMATION' | 'REVIEW'
  title: string
  body: string | null
  link: string | null
  deliveredAt: string
  read: boolean
}

export interface Inbox {
  items: NovaNotification[]
  unread: number
  heldForQuietHours: number
}

export interface NotificationSettings {
  quietStart: string | null
  quietEnd: string | null
  timezone: string
}

export interface Briefing {
  date: string
  generatedAt: string
  highlights: string[]
  events: { id: string; title: string; startsAt: string; endsAt: string; allDay: boolean }[]
  tasks: { id: string; title: string; priority: number; dueAt: string | null; overdue: boolean }[]
  overdueTasks: number
  bills: { id: string; provider: string; amountMinor: number; dueOn: string; overdue: boolean }[]
  freeMinutesToday: number | null
  overloadedToday: boolean
  forecast: { month: string; spentMinor: number; forecastMinor: number; lowMinor: number; highMinor: number; method: InsightMethod } | null
  reviewItems: number
}

export interface ScheduleSuggestion {
  taskId: string
  title: string
  start: string
  end: string
  minutes: number
  reason: string
}

export interface ScheduleSuggestions {
  items: ScheduleSuggestion[]
  preferredPartOfDay: string | null
  note: string
}

export interface WhatIf {
  category: string
  months: number
  averageMonthlyMinor: number
  changePercent: number
  monthlyDifferenceMinor: number
  yearlyDifferenceMinor: number
}
