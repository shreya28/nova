import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import axe from 'axe-core'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { beforeEach, describe, expect, it } from 'vitest'
import { allNavItems } from '../app/navigation'
import { routes } from '../app/routes'
import { SessionProvider } from '../app/session'
import { ThemeProvider } from '../theme/ThemeProvider'

function renderAt(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(
    <ThemeProvider>
      <SessionProvider>
        <RouterProvider router={router} />
      </SessionProvider>
    </ThemeProvider>,
  )
  return router
}

beforeEach(() => {
  localStorage.clear()
  document.documentElement.classList.remove('dark')
})

describe('routing', () => {
  it('renders the overview with greeting, briefing and sample-data notice', async () => {
    renderAt('/')
    expect(await screen.findByRole('heading', { level: 1, name: /good (morning|afternoon|evening), aarav/i })).toBeInTheDocument()
    expect(screen.getByText('Daily briefing')).toBeInTheDocument()
    expect(screen.getByText(/you're viewing sample data/i)).toBeInTheDocument()
  })

  it.each(allNavItems.filter((i) => i.path !== '/'))('renders $label at $path with an honest in-development state', async (item) => {
    renderAt(item.path)
    const h1 = await screen.findByRole('heading', { level: 1 })
    expect(h1).toHaveTextContent(item.label)
    expect(screen.getByText(new RegExp(`Phase ${item.phase}`))).toBeInTheDocument()
  })

  it('shows not-found for unknown routes', async () => {
    renderAt('/does-not-exist')
    expect(await screen.findByText('Page not found')).toBeInTheDocument()
  })

  it('every sidebar link points at a defined route', () => {
    renderAt('/')
    const nav = screen.getByRole('complementary', { name: 'Primary' })
    const hrefs = within(nav).getAllByRole('link').map((a) => a.getAttribute('href'))
    for (const item of allNavItems) expect(hrefs).toContain(item.path)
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
    await screen.findByText('Daily briefing')
    await user.keyboard('{Control>}k{/Control}')
    const input = await screen.findByRole('combobox', { name: /search pages and actions/i })
    await user.type(input, 'finance')
    await user.keyboard('{Enter}')
    expect(router.state.location.pathname).toBe('/finance')
  })
})

describe('accessibility', () => {
  it.each(['/', '/tasks', '/help'])('has no axe violations on %s', async (path) => {
    renderAt(path)
    await screen.findByRole('heading', { level: 1 })
    // color-contrast needs real layout; it is checked in the browser pass instead.
    const result = await axe.run(document.body, { rules: { 'color-contrast': { enabled: false } } })
    expect(result.violations.map((v) => `${v.id}: ${v.help}`)).toEqual([])
  })
})
