import { lazy, Suspense, type ComponentType, type ReactNode } from 'react'
import { LoadingCard } from '../components/ui/primitives'
import type { RouteObject } from 'react-router'
import { AppShell } from '../components/layout/AppShell'
import { AuthPage } from '../features/auth/AuthPage'
import { ModulePage, NotFoundPage, RouteError } from '../features/modules/ModulePage'
import { OverviewPage } from '../features/overview/OverviewPage'
import { allNavItems } from './navigation'
import { RequireAuth } from './RequireAuth'

/**
 * Pages other than Home and sign-in load on demand, so the first visit downloads less.
 * Home stays in the main bundle because it is the first screen after signing in.
 */
function page(load: () => Promise<{ default: ComponentType }>): ReactNode {
  const Page = lazy(load)
  return (
    <Suspense fallback={<div className="mx-auto max-w-5xl px-4 py-6 sm:px-6 lg:px-8 lg:py-8"><LoadingCard message="Opening…" /></div>}>
      <Page />
    </Suspense>
  )
}
const named = <K extends string>(m: Record<K, ComponentType>, k: K) => ({ default: m[k] })

/** Modules that are live. Everything else renders an honest "in development" page. */
const livePages: Record<string, ReactNode> = {
  '/tasks': page(() => import('../features/tasks/TasksPage').then((m) => named(m, 'TasksPage'))),
  '/calendar': page(() => import('../features/calendar/CalendarPage').then((m) => named(m, 'CalendarPage'))),
  '/finance': page(() => import('../features/finance/FinancePage').then((m) => named(m, 'FinancePage'))),
  '/documents': page(() => import('../features/documents/DocumentsPage').then((m) => named(m, 'DocumentsPage'))),
  '/settings': page(() => import('../features/settings/SettingsPage').then((m) => named(m, 'SettingsPage'))),
  '/activity': page(() => import('../features/activity/ActivityPage').then((m) => named(m, 'ActivityPage'))),
  '/assistant': page(() => import('../features/assistant/AssistantPage').then((m) => named(m, 'AssistantPage'))),
  '/memory': page(() => import('../features/memory/MemoryPage').then((m) => named(m, 'MemoryPage'))),
  '/agents': page(() => import('../features/agents/AgentsPage').then((m) => named(m, 'AgentsPage'))),
  '/insights': page(() => import('../features/insights/InsightsPage').then((m) => named(m, 'InsightsPage'))),
  '/automations': page(() => import('../features/automations/AutomationsPage').then((m) => named(m, 'AutomationsPage'))),
}

export const routes: RouteObject[] = [
  ...(import.meta.env.DEV ? [{ path: '/_nova', element: page(() => import('../features/dev/NovaGallery').then((m) => named(m, 'NovaGallery'))) }] : []),
  { path: '/login', element: <AuthPage mode="login" />, errorElement: <RouteError /> },
  { path: '/register', element: <AuthPage mode="register" />, errorElement: <RouteError /> },
  {
    path: '/',
    element: (
      <RequireAuth>
        <AppShell />
      </RequireAuth>
    ),
    errorElement: <RouteError />,
    children: [
      { index: true, element: <OverviewPage /> },
      ...allNavItems
        .filter((i) => i.path !== '/')
        .map((item) => ({ path: item.path.slice(1), element: livePages[item.path] ?? <ModulePage item={item} /> })),
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]
