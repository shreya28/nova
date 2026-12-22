import { render, screen, waitFor, within } from '@testing-library/react'
import { StrictMode } from 'react'
import userEvent from '@testing-library/user-event'
import axe from 'axe-core'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { allNavItems } from '../app/navigation'
import { routes } from '../app/routes'
import { AuthProvider } from '../app/session'
import { setAccessToken } from '../lib/api'
import type { Bill, NovaDocument, Transaction } from '../lib/types'
import { ThemeProvider } from '../theme/ThemeProvider'
import { createFakeApi, makeTask, sampleInsights, sampleUser } from './fakeApi'

let fake: ReturnType<typeof createFakeApi>

function renderAt(path: string, { authed = true } = {}) {
  if (authed) fake.state.signedIn = true
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  // StrictMode like main.tsx, so double-invoked effects and updaters are caught here too.
  render(
    <StrictMode>
      <ThemeProvider>
        <AuthProvider initial={authed ? { user: sampleUser, accessToken: 'test-token' } : undefined}>
          <RouterProvider router={router} />
        </AuthProvider>
      </ThemeProvider>
    </StrictMode>,
  )
  return router
}

const LIVE = new Set(['/tasks', '/calendar', '/finance', '/documents', '/settings', '/activity', '/assistant', '/memory', '/agents', '/insights'])

beforeEach(() => {
  localStorage.clear()
  document.documentElement.classList.remove('dark')
  fake = createFakeApi()
  vi.stubGlobal('fetch', vi.fn(fake.handler))
})

afterEach(() => {
  vi.unstubAllGlobals()
  setAccessToken(null)
})

describe('authentication', () => {
  it('redirects signed-out visitors to sign in, then returns them to the page they wanted', async () => {
    const user = userEvent.setup()
    const router = renderAt('/finance', { authed: false })
    expect(await screen.findByRole('heading', { level: 1, name: 'Sign in to NOVA' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')

    await user.type(screen.getByLabelText('Email'), 'aarav@example.com')
    await user.type(screen.getByLabelText('Password'), 'wrong-password-1')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Email or password is incorrect.')

    await user.clear(screen.getByLabelText('Password'))
    await user.type(screen.getByLabelText('Password'), 'correct-horse-battery')
    await user.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Finance' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/finance')
  })

  it('shows field-level validation errors from the server on registration', async () => {
    const user = userEvent.setup()
    renderAt('/register', { authed: false })
    await user.type(await screen.findByLabelText('Name'), 'Aarav')
    await user.type(screen.getByLabelText('Email'), 'aarav@example.com')
    await user.type(screen.getByLabelText('Password'), 'short')
    await user.click(screen.getByRole('button', { name: 'Create account' }))
    expect(await screen.findByText('must be 10 to 128 characters')).toBeInTheDocument()
    expect(screen.getByLabelText('Password')).toHaveAttribute('aria-invalid', 'true')
  })

  it('restores a session from the refresh cookie and signs out', async () => {
    const user = userEvent.setup()
    fake.state.signedIn = true
    renderAt('/', { authed: false })
    expect(await screen.findByRole('heading', { level: 1, name: /good (morning|afternoon|evening), aarav/i })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /account menu/i }))
    await user.click(await screen.findByRole('button', { name: 'Sign out' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Sign in to NOVA' })).toBeInTheDocument()
  })
})

describe('routing', () => {
  it.each(allNavItems.filter((i) => i.path !== '/' && !LIVE.has(i.path)))('renders $label as honestly in development (Phase $phase)', async (item) => {
    renderAt(item.path)
    const h1 = await screen.findByRole('heading', { level: 1 })
    expect(h1).toHaveTextContent(item.label)
    expect(screen.getByText(new RegExp(`Phase ${item.phase}`))).toBeInTheDocument()
  })

  it.each([...LIVE])('renders the live %s page', async (path) => {
    renderAt(path)
    const h1 = await screen.findByRole('heading', { level: 1 })
    expect(h1).not.toHaveTextContent(/in development/i)
    expect(screen.queryByText(/is being built/)).not.toBeInTheDocument()
  })

  it('shows not-found for unknown routes', async () => {
    renderAt('/does-not-exist')
    expect(await screen.findByText('Page not found')).toBeInTheDocument()
  })

  it('every sidebar link points at a defined route', async () => {
    renderAt('/')
    const nav = await screen.findByRole('complementary', { name: 'Primary' })
    const hrefs = within(nav).getAllByRole('link').map((a) => a.getAttribute('href'))
    for (const item of allNavItems) expect(hrefs).toContain(item.path)
  })
})

describe('overview', () => {
  it('summarises real data and never shows sample content', async () => {
    fake.state.tasks = [makeTask({ title: 'File GST return', priority: 1, dueAt: '2020-01-01T00:00:00Z' }), makeTask({ title: 'Buy groceries' })]
    fake.state.bills = [{ id: 'b1', provider: 'City Power', amountMinor: 184000, currency: 'INR', dueOn: '2099-01-01', billingPeriod: null, status: 'DUE', paidOn: null, sourceDocumentId: null, overdue: false }]
    renderAt('/')
    // Overdue, so it appears in both "Priority tasks" and "Coming up".
    expect(await screen.findAllByText('File GST return')).toHaveLength(2)
    expect(screen.getByText(/1 overdue task/)).toBeInTheDocument()
    expect(screen.getByText('₹1,840')).toBeInTheDocument()
    expect(screen.queryByText(/sample data/i)).not.toBeInTheDocument()
  })

  it('completes a priority task from the overview', async () => {
    const user = userEvent.setup()
    fake.state.tasks = [makeTask({ title: 'Renew passport', priority: 2 })]
    renderAt('/')
    await user.click(await screen.findByRole('button', { name: 'Complete "Renew passport"' }))
    await waitFor(() => expect(screen.queryByText('Renew passport')).not.toBeInTheDocument())
    expect(fake.state.tasks[0].status).toBe('DONE')
  })
})

describe('tasks', () => {
  it('adds a task from natural language via parse then create', async () => {
    const user = userEvent.setup()
    renderAt('/tasks')
    await screen.findByText('You’re all clear')
    await user.type(screen.getByLabelText('New task'), 'Call the bank tomorrow !high')
    await user.click(screen.getByRole('button', { name: 'Add' }))
    expect(await screen.findByText('Call the bank')).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent(/added “call the bank”.*urgent priority/i)
    const paths = fake.state.calls.map((c) => `${c.method} ${c.path}`)
    expect(paths).toContain('POST /tasks/parse')
    expect(fake.state.calls.find((c) => c.method === 'POST' && c.path === '/tasks')?.body).toMatchObject({ title: 'Call the bank', priority: 1, dueAt: '2026-12-21T12:30:00Z' })
  })

  it('marks blocked tasks and filters completed ones', async () => {
    const user = userEvent.setup()
    const first = makeTask({ title: 'Collect documents' })
    fake.state.tasks = [first, makeTask({ title: 'Submit application', dependsOn: [first.id] }), makeTask({ title: 'Old chore', status: 'DONE', completedAt: '2026-12-01T00:00:00Z' })]
    renderAt('/tasks')
    expect(await screen.findByText('Blocked')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Complete "Submit application"' })).toBeDisabled()
    expect(screen.queryByText('Old chore')).not.toBeInTheDocument()
    await user.click(screen.getByRole('tab', { name: 'done' }))
    expect(await screen.findByText('Old chore')).toBeInTheDocument()
  })
})

describe('finance', () => {
  it('states plainly that NOVA never moves money, and records payments only on request', async () => {
    const user = userEvent.setup()
    fake.state.bills = [{ id: 'b1', provider: 'City Power', amountMinor: 184000, currency: 'INR', dueOn: '2026-12-01', billingPeriod: '2026-11', status: 'DUE', paidOn: null, sourceDocumentId: null, overdue: true } satisfies Bill]
    renderAt('/finance')
    expect(await screen.findByText(/never connects to your bank, never moves money/)).toBeInTheDocument()
    expect(await screen.findByText('No transactions yet')).toBeInTheDocument()
    await user.click(screen.getByRole('tab', { name: 'Bills' }))
    expect(await screen.findByText('Overdue')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'I’ve paid' }))
    expect(await screen.findByText(/^Paid/)).toBeInTheDocument()
    expect(fake.state.calls.find((c) => c.method === 'PATCH')?.body).toEqual({ paid: true })
  })

  it('lists transactions with Indian rupee formatting', async () => {
    const user = userEvent.setup()
    fake.state.transactions = [
      { id: 't1', occurredOn: '2026-12-05', amountMinor: 12345650, currency: 'INR', direction: 'INCOME', category: 'Salary', description: 'Salary credit', source: 'CSV' },
      { id: 't2', occurredOn: '2026-12-06', amountMinor: 45050, currency: 'INR', direction: 'EXPENSE', category: 'Dining', description: 'Dinner', source: 'MANUAL' },
    ] satisfies Transaction[]
    renderAt('/finance')
    await user.click(await screen.findByRole('tab', { name: 'Transactions' }))
    expect(await screen.findByText('+₹1,23,456.50')).toBeInTheDocument()
    expect(screen.getByText('−₹450.50')).toBeInTheDocument()
  })
})

describe('documents', () => {
  it('renders search snippets with highlighted matches and no injected HTML', async () => {
    const user = userEvent.setup()
    fake.state.documents = [
      { id: 'd1', filename: 'power-dec.pdf', mimeType: 'application/pdf', sizeBytes: 20480, status: 'PROCESSED', documentType: 'BILL', typeConfidence: 0.9, hasText: true, createdAt: '2026-12-10T00:00:00Z', updatedAt: '2026-12-10T00:00:00Z' },
    ] satisfies NovaDocument[]
    renderAt('/documents')
    expect(await screen.findByText('power-dec.pdf')).toBeInTheDocument()
    await user.type(screen.getByLabelText('Search document contents'), 'due{Enter}')
    const mark = await screen.findByText('due', { selector: 'mark' })
    expect(mark.tagName).toBe('MARK')
  })

  it('previews extracted text', async () => {
    const user = userEvent.setup()
    fake.state.documents = [
      { id: 'd1', filename: 'power-dec.pdf', mimeType: 'application/pdf', sizeBytes: 20480, status: 'PROCESSED', documentType: 'BILL', typeConfidence: 0.9, hasText: true, createdAt: '2026-12-10T00:00:00Z', updatedAt: '2026-12-10T00:00:00Z' },
    ] satisfies NovaDocument[]
    renderAt('/documents')
    await user.click(await screen.findByRole('button', { name: 'Preview text of power-dec.pdf' }))
    expect(await screen.findByText(/Amount due: Rs\. 1,840\.00/)).toBeInTheDocument()
  })
})

describe('activity', () => {
  it('groups entries by day, labels them in plain language and filters by module', async () => {
    const user = userEvent.setup()
    const now = new Date().toISOString()
    fake.state.activity = [
      { id: 'a1', type: 'task.completed', aggregateType: 'task', aggregateId: 't1', occurredAt: now },
      { id: 'a2', type: 'finance.bill_paid', aggregateType: 'bill', aggregateId: 'b1', occurredAt: now },
      { id: 'a3', type: 'finance.something_new', aggregateType: 'bill', aggregateId: 'b2', occurredAt: '2026-11-02T06:00:00Z' },
    ]
    renderAt('/activity')
    expect(await screen.findByText('Completed a task')).toBeInTheDocument()
    expect(screen.getByText('Marked a bill as paid')).toBeInTheDocument()
    expect(screen.getByText('Something new')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Today' })).toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText('Filter activity'), 'task')
    await waitFor(() => expect(screen.queryByText('Marked a bill as paid')).not.toBeInTheDocument())
    expect(screen.getByText('Completed a task')).toBeInTheDocument()
  })

  it('shows an empty state when nothing has happened yet', async () => {
    renderAt('/activity')
    expect(await screen.findByText('No activity yet')).toBeInTheDocument()
  })
})

describe('assistant', () => {
  it('streams a private answer with sources and an honest on-device label', async () => {
    const user = userEvent.setup()
    renderAt('/assistant')
    await user.type(await screen.findByLabelText('Message NOVA'), 'When is my electricity bill due?{Enter}')
    expect(await screen.findByText('15 January 2027')).toBeInTheDocument()
    expect(screen.getAllByText('On this device').length).toBeGreaterThan(0)
    expect(screen.getByText(/Nothing left your computer/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /tneb-bill\.pdf/ })).toBeInTheDocument()
    expect(screen.getByText(/Private conversation: answered only on this device/)).toBeInTheDocument()
    // Each turn is shown exactly once (no duplicate question or answer).
    const thread = screen.getByRole('list', { name: 'Messages' })
    expect(within(thread).getAllByText('When is my electricity bill due?')).toHaveLength(1)
    expect(within(thread).getAllByText('15 January 2027')).toHaveLength(1)
    // The new conversation appears in the list.
    expect(await within(screen.getByRole('navigation', { name: 'Conversations' })).findByText('When is my electricity bill due?')).toBeInTheDocument()
  })

  it('labels a general answer as cloud AI with no personal data sent', async () => {
    const user = userEvent.setup()
    renderAt('/assistant')
    await user.type(await screen.findByLabelText('Message NOVA'), 'Explain compound interest{Enter}')
    expect(await screen.findByText('Cloud answer.')).toBeInTheDocument()
    expect(screen.getByText(/no personal data was sent/)).toBeInTheDocument()
    const sent = fake.state.calls.find((c) => c.path === '/assistant/messages')
    expect(sent?.body).toMatchObject({ content: 'Explain compound interest', privateMode: false })
  })

  it('can keep a general conversation on the device, and keeps the draft when sending fails', async () => {
    const user = userEvent.setup()
    renderAt('/assistant')
    await user.click(await screen.findByLabelText('Keep this conversation on this device'))
    await user.type(screen.getByLabelText('Message NOVA'), 'Explain compound interest{Enter}')
    expect(await screen.findByText('Local answer.')).toBeInTheDocument()
    expect(fake.state.calls.find((c) => c.path === '/assistant/messages')?.body).toMatchObject({ privateMode: true })

    fake.state.assistantError = "The on-device model isn't running."
    await user.type(screen.getByLabelText('Message NOVA'), 'Another question{Enter}')
    expect(await screen.findByText("The on-device model isn't running.")).toBeInTheDocument()
  })
})

describe('memory', () => {
  it('adds, edits and forgets memories', async () => {
    const user = userEvent.setup()
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    renderAt('/memory')
    expect(await screen.findByText(/doesn’t remember anything yet/)).toBeInTheDocument()
    await user.type(screen.getByLabelText('Add something for NOVA to remember'), 'I prefer meetings after 11 am')
    await user.selectOptions(screen.getByLabelText('Category'), 'PREFERENCE')
    await user.click(screen.getByRole('button', { name: 'Remember' }))
    expect(await screen.findByText('I prefer meetings after 11 am')).toBeInTheDocument()
    expect(fake.state.memories[0].category).toBe('PREFERENCE')

    await user.click(screen.getByRole('button', { name: 'Edit "I prefer meetings after 11 am"' }))
    const box = screen.getByLabelText('Edit memory')
    await user.clear(box)
    await user.type(box, 'I prefer meetings after noon')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('I prefer meetings after noon')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Forget "I prefer meetings after noon"' }))
    await waitFor(() => expect(screen.queryByText('I prefer meetings after noon')).not.toBeInTheDocument())
    expect(fake.state.memories).toHaveLength(0)
  })

  it('lets the user keep all AI on this device from Settings', async () => {
    const user = userEvent.setup()
    renderAt('/settings')
    const box = await screen.findByLabelText(/Keep all AI on this device/)
    expect(box).not.toBeChecked()
    await user.click(box)
    await waitFor(() => expect(fake.state.localOnly).toBe(true))
    expect(await screen.findAllByText('Off')).not.toHaveLength(0)
  })
})

describe('agents', () => {
  it('streams a read-only run with its steps and summary', async () => {
    const user = userEvent.setup()
    renderAt('/agents')
    expect(await screen.findByText('Nothing is waiting. Changes the agents propose appear here until you approve or reject them.')).toBeInTheDocument()
    await user.type(screen.getByLabelText('What should the agents do?'), 'What do I have on tomorrow?{Enter}')
    const steps = await screen.findByRole('list', { name: 'Steps' })
    expect(within(steps).getByText('calendar.list')).toBeInTheDocument()
    expect(within(steps).getByText('Reads')).toBeInTheDocument()
    expect(within(steps).getByText(/Project review/)).toBeInTheDocument()
    expect(await screen.findByText('Project review', { selector: 'strong' })).toBeInTheDocument()
    expect(fake.state.calls.some((c) => c.method === 'POST' && c.path === '/agents/runs')).toBe(true)
  })

  it('shows a proposed change as waiting and only makes it after approval', async () => {
    const user = userEvent.setup()
    renderAt('/agents')
    await user.click(await screen.findByRole('button', { name: 'Add a task to renew my passport by 15 January' }))
    const steps = await screen.findByRole('list', { name: 'Steps' })
    expect(within(steps).getByText('Change: needs approval')).toBeInTheDocument()
    expect(fake.state.tasks).toHaveLength(0)
    // The same request shows in the live run and in the inbox; approving either updates both.
    const approveButtons = await screen.findAllByRole('button', { name: 'Approve: Add task “Renew passport”, due Fri 15 Jan 2027 18:00' })
    expect(approveButtons.length).toBeGreaterThanOrEqual(1)
    await user.click(approveButtons[0])
    expect(await screen.findByText('Approved and done')).toBeInTheDocument()
    expect(fake.state.tasks.map((t) => t.title)).toEqual(['Renew passport'])
    await waitFor(() => expect(screen.queryAllByRole('button', { name: /^Approve:/ })).toHaveLength(0))
  })

  it('lists agents honestly and lets the user switch one off', async () => {
    const user = userEvent.setup()
    renderAt('/agents')
    expect(await screen.findAllByText(/In development · Phase/)).toHaveLength(1)
    expect(screen.getByLabelText('Always on (coordinates the others)')).toBeDisabled()
    const schedule = screen.getByLabelText('Use the Schedule agent')
    expect(schedule).toBeChecked()
    await user.click(schedule)
    await waitFor(() => expect(fake.state.agents.find((a) => a.key === 'schedule')?.enabled).toBe(false))
  })
})

describe('insights', () => {
  it('shows each result with how it was made and lets the user dismiss unusual spending', async () => {
    const user = userEvent.setup()
    renderAt('/insights')
    expect(await screen.findByText('₹29,000')).toBeInTheDocument()
    expect(screen.getByText(/off by 8% on average, against 31% for a straight-line guess/)).toBeInTheDocument()
    expect(screen.getAllByText('Learned from your data')).toHaveLength(2)
    expect(screen.getByText('₹45,000 is 9× your usual Shopping spend (₹5,000).')).toBeInTheDocument()
    expect(screen.getByText('Overloaded')).toBeInTheDocument()
    // Transparency table: evidence against a baseline, or the honest reason a model isn't used.
    const table = screen.getByRole('table')
    expect(within(table).getByText('Right 71% of the time on held-out tasks, against 40% for always guessing your most common priority.')).toBeInTheDocument()
    expect(within(table).getByText('Needs at least 20 tasks with estimates.')).toBeInTheDocument()
    expect(within(table).getByText('5 months')).toBeInTheDocument()
    expect(await screen.findByText('You finish most tasks on Mondays, in the morning.')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Not unusual: hide Sample electronics store' }))
    expect(await screen.findByText('Nothing unusual')).toBeInTheDocument()
    expect(fake.state.calls.some((c) => c.method === 'POST' && c.path === '/insights/anomalies/tx-anomaly-1/dismiss')).toBe(true)
  })

  it('says plainly when only simple rules are in use', async () => {
    fake.state.insights = { ...sampleInsights(), mlEnabled: false, anomalies: { method: 'RULES', status: 'RULES', note: "The ML service isn't available.", items: [] } }
    renderAt('/insights')
    expect(await screen.findByText(/learning service is switched off/)).toBeInTheDocument()
    expect(screen.getAllByText('Simple rule').length).toBeGreaterThanOrEqual(3)
  })

  it('suggests a priority and time in the task editor and applies it only when asked', async () => {
    const user = userEvent.setup()
    fake.state.tasks = [makeTask({ title: 'Prepare sample slides', priority: 3 })]
    renderAt('/tasks')
    await user.click(await screen.findByRole('button', { name: /^Prepare sample slides/, expanded: false }))
    await user.click(screen.getByRole('button', { name: 'Suggest priority and time' }))
    expect(await screen.findByText('High priority · about 45 min')).toBeInTheDocument()
    expect(screen.getByText('Learned from 42 of your tasks.')).toBeInTheDocument()
    expect(screen.getByLabelText('Priority')).toHaveValue('3')
    await user.click(screen.getByRole('button', { name: 'Use suggestion' }))
    expect(screen.getByLabelText('Priority')).toHaveValue('2')
    expect(screen.getByLabelText('Estimate (min)')).toHaveValue(45)
  })
})

describe('interactions', () => {
  it('toggles dark theme and persists the choice', async () => {
    const user = userEvent.setup()
    renderAt('/')
    await user.click(await screen.findByRole('button', { name: /switch to dark theme/i }))
    expect(document.documentElement).toHaveClass('dark')
    expect(localStorage.getItem('nova.theme')).toBe('dark')
    await user.click(screen.getByRole('button', { name: /switch to light theme/i }))
    expect(document.documentElement).not.toHaveClass('dark')
  })

  it('collapses the sidebar and remembers it', async () => {
    const user = userEvent.setup()
    renderAt('/')
    await user.click(await screen.findByRole('button', { name: 'Collapse sidebar' }))
    expect(screen.getByRole('button', { name: 'Expand sidebar' })).toBeInTheDocument()
    expect(localStorage.getItem('nova.sidebar.collapsed')).toBe('1')
  })

  it('opens the command palette with Ctrl+K and navigates', async () => {
    const user = userEvent.setup()
    const router = renderAt('/')
    await screen.findByRole('heading', { level: 1 })
    await user.keyboard('{Control>}k{/Control}')
    const input = await screen.findByRole('combobox', { name: /search pages and actions/i })
    await user.type(input, 'finance')
    await user.keyboard('{Enter}')
    expect(router.state.location.pathname).toBe('/finance')
  })
})

describe('accessibility', () => {
  it.each([
    ['/', true],
    ['/tasks', true],
    ['/calendar', true],
    ['/finance', true],
    ['/documents', true],
    ['/settings', true],
    ['/activity', true],
    ['/assistant', true],
    ['/memory', true],
    ['/agents', true],
    ['/insights', true],
    ['/help', true],
    ['/login', false],
  ] as const)('has no axe violations on %s', async (path, authed) => {
    fake.state.tasks = [makeTask({ title: 'Accessible task', priority: 1, dueAt: '2026-12-21T05:00:00Z' })]
    renderAt(path, { authed })
    await screen.findByRole('heading', { level: 1 })
    await waitFor(() => expect(document.querySelector('[aria-busy="true"]')).toBeNull())
    // color-contrast needs real layout; it is checked in the browser pass instead.
    const result = await axe.run(document.body, { rules: { 'color-contrast': { enabled: false }, 'label-content-name-mismatch': { enabled: true } } })
    expect(result.violations.map((v) => `${v.id}: ${v.help} (${v.nodes.map((n) => n.target.join(' ')).join(', ')})`)).toEqual([])
  })
})
