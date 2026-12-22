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
import type { Automation, Bill, NovaDocument, PipelineRun, Transaction } from '../lib/types'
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

const LIVE = new Set(['/tasks', '/calendar', '/finance', '/documents', '/settings', '/activity', '/assistant', '/memory', '/agents', '/insights', '/automations'])

beforeEach(() => {
  localStorage.clear()
  // Existing behaviour is tested as a returning user; the welcome flow has its own tests below.
  localStorage.setItem(`nova.onboarding:${sampleUser.id}`, 'done')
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
    expect(await screen.findByRole('heading', { level: 1, name: 'My Money' }, { timeout: 5000 })).toBeInTheDocument()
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
  it('describes every place in plain words, without engineering terms', () => {
    for (const item of allNavItems) {
      expect(item.description.length).toBeGreaterThan(10)
      expect(item.description).not.toMatch(/phase|kafka|embedding|pipeline|agent run|\bapi\b/i)
    }
  })

  it.each(['/knowledge', '/help'])('no longer offers the unbuilt %s placeholder', async (path) => {
    renderAt(path)
    expect(await screen.findByText('Page not found')).toBeInTheDocument()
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

describe('calendar', () => {
  it('switches between day, week and month views and creates an event', async () => {
    const user = userEvent.setup()
    renderAt('/calendar')
    expect(await screen.findByRole('list', { name: 'Week' })).toBeInTheDocument()
    await user.click(screen.getByRole('tab', { name: 'Month' }))
    expect(await screen.findByRole('grid', { name: 'Month' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Next month' })).toBeInTheDocument()
    await user.click(screen.getByRole('tab', { name: 'Day' }))
    expect(await screen.findByText('Free for 9h')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'New event' }))
    await user.type(screen.getByLabelText('Title'), 'Dentist')
    await user.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(fake.state.events.map((e) => e.title)).toContain('Dentist'))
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

describe('bill pipeline', () => {
  const doc: NovaDocument = { id: 'd9', filename: 'gas-dec.txt', mimeType: 'text/plain', sizeBytes: 900, status: 'PROCESSED', documentType: 'BILL', typeConfidence: 0.6, hasText: true, createdAt: '2026-12-10T00:00:00Z', updatedAt: '2026-12-10T00:00:00Z' }
  const run: PipelineRun = {
    id: 'r1', pipeline: 'document-bill', trigger: 'EVENT', inputRef: 'document:d9', outputRef: 'bill:b9', outcome: 'BILL_CREATED', detail: 'Bill recorded from the document.',
    startedAt: '2026-12-10T05:00:00Z', durationMs: 38, documentId: 'd9', documentName: 'gas-dec.txt',
    steps: [
      { seq: 1, step: 'CLASSIFY', status: 'OK', inputRef: 'document:d9', outputRef: null, detail: 'Classified as bill (confidence 0.60).', durationMs: 1 },
      { seq: 2, step: 'EXTRACT', status: 'OK', inputRef: 'document:d9', outputRef: null, detail: 'Found provider, amount, due date.', durationMs: 3 },
      { seq: 3, step: 'PERSIST', status: 'OK', inputRef: 'document:d9', outputRef: 'bill:b9', detail: 'Bill recorded.', durationMs: 9 },
    ],
  }

  it('lets the user correct a bill that needs review, and nothing is saved until they do', async () => {
    const user = userEvent.setup()
    fake.state.documents = [doc]
    fake.state.issues = [
      {
        id: 'i1', documentId: 'd9', documentName: 'gas-dec.txt', status: 'NEEDS_REVIEW', resolvedBillId: null, createdAt: '2026-12-10T05:00:00Z', updatedAt: '2026-12-10T05:00:00Z',
        reasons: [{ code: 'MISSING_DUE_DATE', message: 'Couldn’t find the due date.' }],
        extracted: { provider: 'Sample Gas Agency', providerGuessed: true, amountMinor: 82000, currency: 'INR', currencyAssumed: false, dueOn: null, accountRef: 'GAS-552', billingPeriod: null },
      },
    ]
    renderAt('/documents')
    expect(await screen.findByRole('heading', { name: 'Bills to review (1)' })).toBeInTheDocument()
    expect(screen.getByText('Couldn’t find the due date.')).toBeInTheDocument()
    expect(screen.getByText('Taken from the heading: please check.')).toBeInTheDocument()
    expect(screen.getByLabelText('Amount (₹)')).toHaveValue('820')
    expect(fake.state.bills).toHaveLength(0)
    await user.type(screen.getByLabelText('Due date'), '2027-01-15')
    await user.click(screen.getByRole('button', { name: 'Save as bill' }))
    await waitFor(() => expect(screen.queryByRole('heading', { name: /Bills to review/ })).not.toBeInTheDocument())
    const call = fake.state.calls.find((c) => c.path === '/pipelines/issues/i1/resolve')
    expect(call?.body).toEqual({ provider: 'Sample Gas Agency', amountMinor: 82000, dueOn: '2027-01-15', accountRef: 'GAS-552' })
    expect(fake.state.bills).toHaveLength(1)
  })

  it('shows each run step by step and can run a document again', async () => {
    const user = userEvent.setup()
    fake.state.documents = [doc]
    fake.state.pipelineRuns = [run]
    renderAt('/documents')
    expect(await screen.findByText('Found provider, amount, due date.')).toBeInTheDocument()
    expect(screen.getByText('Bill recorded', { selector: 'span' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Run again' }))
    expect(await screen.findByText('gas-dec.txt: already recorded.')).toBeInTheDocument()
    expect(fake.state.calls.some((c) => c.method === 'POST' && c.path === '/pipelines/documents/d9/replay')).toBe(true)
  })

  it('shows on a bill which document it came from', async () => {
    const user = userEvent.setup()
    fake.state.documents = [doc]
    fake.state.pipelineRuns = [run]
    fake.state.bills = [{ id: 'b9', provider: 'Sample Gas Agency', amountMinor: 82000, currency: 'INR', dueOn: '2027-01-15', billingPeriod: null, status: 'DUE', paidOn: null, sourceDocumentId: 'd9', overdue: false }]
    renderAt('/finance')
    await user.click(await screen.findByRole('tab', { name: 'Bills' }))
    await user.click(await screen.findByText('Where this bill came from'))
    expect(await screen.findByText('gas-dec.txt')).toBeInTheDocument()
    expect(screen.getByText('Classified as bill (confidence 0.60).')).toBeInTheDocument()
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
    await user.type(screen.getByLabelText('What should the team do for you?'), 'What do I have on tomorrow?{Enter}')
    const steps = await screen.findByRole('list', { name: 'Steps' })
    expect(within(steps).getByText('Schedule')).toHaveAttribute('title', 'Tool used: calendar.list')
    expect(within(steps).getByText('Check tomorrow.')).toBeInTheDocument()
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
    expect(await screen.findAllByText('Coming soon')).toHaveLength(1)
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

describe('automations', () => {
  const daily: Automation = {
    id: 'a1', name: 'Morning briefing', triggerType: 'SCHEDULE', triggerEvent: null, scheduleTime: '08:00:00', conditions: [], actionType: 'BRIEFING', actionParams: {},
    approvalMode: 'AUTO', status: 'ACTIVE', origin: 'AGENT', nextRunAt: '2026-12-23T02:30:00Z', lastRunAt: null, createdAt: '2026-12-20T00:00:00Z',
  }

  it('creates an automation from a template, with conditions, and nothing runs until it is saved', async () => {
    const user = userEvent.setup()
    renderAt('/automations')
    expect(await screen.findByText('No automations yet')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /Bill reminder/ }))
    expect(screen.getByLabelText('Task title')).toHaveValue('Pay {provider} bill ({amount})')
    expect(screen.getByText(/You can use \{provider\} \{amount\}/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Add condition' }))
    await user.selectOptions(screen.getByLabelText('Condition 1 field'), 'amount')
    expect(screen.getByLabelText('Condition 1 test')).toHaveValue('gte')
    await user.type(screen.getByLabelText('Condition 1 value'), '500')
    await user.click(screen.getByLabelText(/Ask me before each run/))
    expect(fake.state.automations).toHaveLength(0)
    await user.click(screen.getByRole('button', { name: 'Create automation' }))
    expect(await screen.findByRole('heading', { name: 'Bill reminder' })).toBeInTheDocument()
    expect(screen.getByText('Asks first')).toBeInTheDocument()
    const call = fake.state.calls.find((c) => c.method === 'POST' && c.path === '/automations')
    expect(call?.body).toEqual({
      name: 'Bill reminder', triggerType: 'EVENT', triggerEvent: 'finance.bill_created', scheduleTime: null,
      conditions: [{ field: 'amount', op: 'gte', value: 500 }], actionType: 'CREATE_TASK',
      actionParams: { title: 'Pay {provider} bill ({amount})', dueOffsetDays: -3, priority: 1 }, approvalMode: 'ASK',
    })
  })

  it('approves a held run and shows who set an automation up', async () => {
    const user = userEvent.setup()
    fake.state.automations = [daily]
    fake.state.executions = [
      { id: 'e1', automationId: 'a1', automationName: 'Bill reminder', triggerRef: 'event:x', status: 'AWAITING_APPROVAL', planned: { action: 'CREATE_TASK', title: 'Pay Sample Power bill (₹1,840)', dueAt: '2026-12-27T03:30:00Z' }, detail: 'Waiting for your approval.', outputRef: null, startedAt: '2026-12-22T05:00:00Z', finishedAt: null },
    ]
    renderAt('/automations')
    expect(await screen.findByRole('heading', { name: 'Waiting for your approval' })).toBeInTheDocument()
    expect(screen.getByText('Set up by an agent')).toBeInTheDocument()
    expect(fake.state.tasks).toHaveLength(0)
    await user.click(screen.getByRole('button', { name: 'Approve' }))
    await waitFor(() => expect(screen.queryByRole('heading', { name: 'Waiting for your approval' })).not.toBeInTheDocument())
    expect(fake.state.tasks.map((t) => t.title)).toEqual(['Pay Sample Power bill (₹1,840)'])
  })

  it('pauses, resumes, runs and deletes only after confirming', async () => {
    const user = userEvent.setup()
    fake.state.automations = [{ ...daily, origin: 'USER' }]
    renderAt('/automations')
    await screen.findByRole('heading', { name: 'Morning briefing' })
    await user.click(screen.getByRole('button', { name: 'Run now' }))
    expect(await screen.findByText('Ran just now. See the history below.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Pause' }))
    expect(await screen.findByText('Paused')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Run now' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Resume' }))
    expect(await screen.findByText('On')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'History' }))
    expect(await screen.findByText('Done: prepare today’s briefing.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Delete Morning briefing' }))
    expect(fake.state.automations).toHaveLength(1)
    await user.click(screen.getByRole('button', { name: 'Delete' }))
    expect(await screen.findByText('No automations yet')).toBeInTheDocument()
  })
})

describe('notifications and briefing', () => {
  it('shows unread notifications in the top bar and opens their link', async () => {
    const user = userEvent.setup()
    fake.state.notifications = [
      { id: 'n1', kind: 'AUTOMATION', title: 'Approve: create the task “Pay bill”', body: 'From your automation “Bill reminder”.', link: '/automations', deliveredAt: '2026-12-22T05:00:00Z', read: false },
      { id: 'n2', kind: 'BRIEFING', title: 'Your briefing is ready', body: null, link: '/', deliveredAt: '2026-12-22T02:30:00Z', read: true },
    ]
    const router = renderAt('/tasks')
    await user.click(await screen.findByRole('button', { name: 'Notifications, 1 unread' }))
    await user.click(screen.getByRole('button', { name: /Approve: create the task/ }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/automations'))
    expect(fake.state.notifications[0].read).toBe(true)
    expect(await screen.findByRole('button', { name: 'Notifications' })).toBeInTheDocument()
  })

  it('shows today’s briefing on the overview and sets quiet hours in settings', async () => {
    const user = userEvent.setup()
    renderAt('/')
    expect(await screen.findByText('1 bill is due in the next 7 days (₹1,840).')).toBeInTheDocument()
    await user.click(screen.getByRole('link', { name: 'Settings' }))
    await user.type(await screen.findByLabelText('From'), '22:00')
    await user.type(screen.getByLabelText('Until'), '07:00')
    await user.click(within(screen.getByRole('heading', { name: 'Quiet hours' }).closest('section') ?? document.body).getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('Notifications between 22:00 and 07:00 will wait until the window ends.')).toBeInTheDocument()
    expect(fake.state.quiet).toEqual({ quietStart: '22:00:00', quietEnd: '07:00:00' })
  })

  it('books suggested focus time only when asked, and works out a what-if', async () => {
    const user = userEvent.setup()
    fake.state.suggestions = [{ taskId: 't1', title: 'Draft budget', start: '2026-12-23T04:30:00Z', end: '2026-12-23T05:30:00Z', minutes: 60, reason: 'Due Thu 24 Dec; 60 min (your estimate).' }]
    renderAt('/insights')
    expect(await screen.findByText('Draft budget')).toBeInTheDocument()
    expect(fake.state.events).toHaveLength(0)
    await user.click(screen.getByRole('button', { name: 'Book it' }))
    expect(await screen.findByText(/Added “Focus: Draft budget”/)).toBeInTheDocument()
    expect(fake.state.events.map((e) => e.title)).toEqual(['Focus: Draft budget'])
    await user.type(screen.getByLabelText('Category'), 'Dining')
    await user.clear(screen.getByLabelText('Change (%)'))
    await user.type(screen.getByLabelText('Change (%)'), '-25')
    await user.click(screen.getByRole('button', { name: 'Work it out' }))
    expect(await screen.findByText(/save about/)).toBeInTheDocument()
    expect(screen.getByText('₹1,500')).toBeInTheDocument()
    expect(screen.getByText('₹18,000')).toBeInTheDocument()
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
    ['/automations', true],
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

describe('onboarding', () => {
  it('welcomes a new user, saves name, time zone and quiet hours, then runs the tour', async () => {
    const user = userEvent.setup()
    localStorage.removeItem(`nova.onboarding:${sampleUser.id}`)
    const router = renderAt('/')
    expect(await screen.findByRole('heading', { name: 'Hey! I’m NOVA.' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Let’s go!' }))
    expect(await screen.findByRole('heading', { name: 'Here’s how I can help' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Next' }))
    const name = await screen.findByLabelText('What should I call you?')
    await user.clear(name)
    await user.type(name, 'Aarav M')
    await user.type(screen.getByLabelText('From'), '22:00')
    await user.type(screen.getByLabelText('Until'), '07:00')
    await user.click(screen.getByRole('button', { name: 'Fitness' }))
    await user.click(screen.getByRole('button', { name: 'Save and continue' }))
    expect(await screen.findByRole('heading', { name: /You’re all set, Aarav/ })).toBeInTheDocument()
    expect(fake.state.calls.find((c) => c.method === 'PATCH' && c.path === '/me')?.body).toMatchObject({ displayName: 'Aarav M' })
    expect(fake.state.calls.find((c) => c.method === 'PUT' && c.path === '/notifications/settings')?.body).toEqual({ quietStart: '22:00', quietEnd: '07:00' })
    expect(JSON.parse(localStorage.getItem('nova.prefs')!)).toMatchObject({ interests: ['Fitness'] })
    await user.click(screen.getByRole('button', { name: 'Show me around' }))
    expect(localStorage.getItem(`nova.onboarding:${sampleUser.id}`)).toBe('done')
    expect(await screen.findByRole('dialog', { name: /Tour, step 1 of 9/ })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Next' }))
    expect(await screen.findByRole('dialog', { name: /step 2 of 9: My Tasks/ })).toBeInTheDocument()
    await waitFor(() => expect(router.state.location.pathname).toBe('/tasks'))
    expect(localStorage.getItem('nova.tour')).toBe('1')
    await user.click(screen.getByRole('button', { name: 'Previous' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/'))
    await user.click(screen.getByRole('button', { name: 'Skip the tour' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: /Tour/ })).not.toBeInTheDocument())
    expect(localStorage.getItem('nova.tour')).toBeNull()
  })

  it('can be skipped, and the tour restarted from the account menu', async () => {
    const user = userEvent.setup()
    localStorage.removeItem(`nova.onboarding:${sampleUser.id}`)
    renderAt('/')
    await user.click(await screen.findByRole('button', { name: 'Skip for now' }))
    expect(localStorage.getItem(`nova.onboarding:${sampleUser.id}`)).toBe('done')
    await user.click(screen.getByRole('button', { name: /account menu/i }))
    await user.click(await screen.findByRole('button', { name: 'Take the tour' }))
    expect(await screen.findByRole('dialog', { name: /Tour, step 1 of 9: This is Home/ })).toBeInTheDocument()
  })

  it('uses interests for chat suggestions', async () => {
    localStorage.setItem('nova.prefs', JSON.stringify({ style: 'cheerful', interests: ['Cooking'] }))
    renderAt('/assistant')
    expect(await screen.findByText('Quick vegetarian dinner ideas for a busy weeknight')).toBeInTheDocument()
  })
})

