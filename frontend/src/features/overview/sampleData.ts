/**
 * Built-in SAMPLE data for the Overview preview.
 * Anonymised and fictional. Replaced by live API data as each module lands (Phase 3+).
 */

export const briefing = {
  summary:
    'A focused day: three meetings before 2 pm, then a clear afternoon block. Your electricity bill is due on Monday, and spending on dining is running 18% above your monthly budget.',
  highlights: [
    { label: 'Protect 2–5 pm for the project report — it is your highest-priority task.', tone: 'accent' as const },
    { label: 'Thursday has two overlapping events; the Schedule Agent drafted a fix for you to review.', tone: 'warning' as const },
    { label: 'You completed 92% of planned tasks last week — your best week this month.', tone: 'success' as const },
  ],
}

export const stats = [
  { label: 'Tasks due today', value: '6', delta: '2 high priority', tone: 'neutral' as const },
  { label: 'Focus time planned', value: '3h 40m', delta: '+40m vs. average', tone: 'success' as const },
  { label: 'Spent this month', value: '₹38,420', delta: '64% of ₹60,000 budget', tone: 'neutral' as const },
  { label: 'Bills due this week', value: '2', delta: '₹4,180 total', tone: 'warning' as const },
]

export const schedule = [
  { time: '09:30', end: '10:00', title: 'Daily stand-up', meta: 'Video call', kind: 'meeting' as const },
  { time: '11:00', end: '12:00', title: 'Design review: onboarding', meta: 'Room 4B', kind: 'meeting' as const },
  { time: '13:15', end: '13:45', title: 'Lunch with Priya', meta: 'Café Mocha', kind: 'personal' as const },
  { time: '14:00', end: '17:00', title: 'Focus: quarterly project report', meta: 'Suggested by NOVA', kind: 'focus' as const },
  { time: '18:30', end: '19:30', title: 'Gym', meta: 'Recurring', kind: 'personal' as const },
]

export const priorityTasks = [
  { id: 't1', title: 'Finish quarterly project report', due: 'Today, 6 pm', priority: 1, estimate: '2h 30m', done: false },
  { id: 't2', title: 'Review internship offer letter', due: 'Today', priority: 1, estimate: '30m', done: false },
  { id: 't3', title: 'Book dentist appointment', due: 'Tomorrow', priority: 2, estimate: '10m', done: false },
  { id: 't4', title: 'Renew vehicle insurance', due: 'Fri, 24 Dec', priority: 2, estimate: '20m', done: false },
  { id: 't5', title: 'Send stand-up notes', due: 'Today', priority: 3, estimate: '5m', done: true },
]

export const productivity = [
  { day: 'Mon', planned: 8, completed: 7 },
  { day: 'Tue', planned: 6, completed: 6 },
  { day: 'Wed', planned: 9, completed: 7 },
  { day: 'Thu', planned: 7, completed: 7 },
  { day: 'Fri', planned: 8, completed: 6 },
  { day: 'Sat', planned: 4, completed: 4 },
  { day: 'Sun', planned: 3, completed: 2 },
]

export const spending = [
  { category: 'Rent', amount: 18000, budget: 18000 },
  { category: 'Groceries', amount: 6200, budget: 8000 },
  { category: 'Dining', amount: 5900, budget: 5000 },
  { category: 'Transport', amount: 3100, budget: 4000 },
  { category: 'Subscriptions', amount: 1820, budget: 2000 },
  { category: 'Other', amount: 3400, budget: 6000 },
]

export const deadlines = [
  { title: 'Electricity bill', when: 'Mon, 27 Dec', amount: '₹2,340', kind: 'bill' as const, tone: 'warning' as const },
  { title: 'Broadband bill', when: 'Wed, 29 Dec', amount: '₹1,840', kind: 'bill' as const, tone: 'neutral' as const },
  { title: 'Vehicle insurance renewal', when: 'Fri, 31 Dec', amount: undefined, kind: 'deadline' as const, tone: 'neutral' as const },
  { title: 'Music streaming renews', when: 'Sun, 2 Jan', amount: '₹119', kind: 'subscription' as const, tone: 'neutral' as const },
]

export const agentActivity = [
  { agent: 'Schedule Agent', action: 'Detected a conflict on Thursday and drafted a reschedule', status: 'awaiting' as const, when: '5h ago' },
  { agent: 'Document Agent', action: 'Extracted due date and amount from “Electricity bill – Dec.pdf”', status: 'done' as const, when: 'Yesterday' },
  { agent: 'Finance Agent', action: 'Flagged dining spend 18% above budget', status: 'done' as const, when: 'Yesterday' },
  { agent: 'Task Agent', action: 'Broke “Quarterly report” into 4 subtasks', status: 'done' as const, when: '2 days ago' },
]

export const recommendations = [
  { title: 'Move the gym session to 7 am on Thursday', reason: 'Frees your evening after two late meetings.' },
  { title: 'Cancel an unused subscription', reason: 'No activity on “Cloud Photos Plus” for 3 months — saves ₹130/month.' },
  { title: 'Start the report before lunch', reason: 'You finish deep work 30% faster in the morning.' },
]

export const recentActivity = [
  { text: 'Completed “Send stand-up notes”', when: '09:52' },
  { text: 'Uploaded “Electricity bill – Dec.pdf”', when: 'Yesterday' },
  { text: 'Added expense: Groceries ₹1,240', when: 'Yesterday' },
  { text: 'Approved: monthly budget review automation', when: '2 days ago' },
]
