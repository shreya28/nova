/** Shapes returned by the NOVA API (see docs/API_DESIGN.md and /swagger-ui). */

export interface User {
  id: string
  email: string
  displayName: string
  timezone: string
  locale: string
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
  aggregateType: 'task' | 'calendar_event' | 'transaction' | 'bill' | 'budget' | 'subscription' | 'document' | 'user'
  aggregateId: string | null
  occurredAt: string
}
