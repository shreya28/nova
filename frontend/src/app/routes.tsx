import { InsightsPage } from '../features/insights/InsightsPage'
import { AutomationsPage } from '../features/automations/AutomationsPage'
import type { ReactNode } from 'react'
import type { RouteObject } from 'react-router'
import { AppShell } from '../components/layout/AppShell'
import { ActivityPage } from '../features/activity/ActivityPage'
import { AssistantPage } from '../features/assistant/AssistantPage'
import { MemoryPage } from '../features/memory/MemoryPage'
import { AgentsPage } from '../features/agents/AgentsPage'
import { AuthPage } from '../features/auth/AuthPage'
import { CalendarPage } from '../features/calendar/CalendarPage'
import { DocumentsPage } from '../features/documents/DocumentsPage'
import { FinancePage } from '../features/finance/FinancePage'
import { ModulePage, NotFoundPage, RouteError } from '../features/modules/ModulePage'
import { OverviewPage } from '../features/overview/OverviewPage'
import { SettingsPage } from '../features/settings/SettingsPage'
import { TasksPage } from '../features/tasks/TasksPage'
import { allNavItems } from './navigation'
import { RequireAuth } from './RequireAuth'
import { NovaGallery } from '../features/dev/NovaGallery'

/** Modules that are live. Everything else renders an honest "in development" page. */
const livePages: Record<string, ReactNode> = {
  '/tasks': <TasksPage />,
  '/calendar': <CalendarPage />,
  '/finance': <FinancePage />,
  '/documents': <DocumentsPage />,
  '/settings': <SettingsPage />,
  '/activity': <ActivityPage />,
  '/assistant': <AssistantPage />,
  '/memory': <MemoryPage />,
  '/agents': <AgentsPage />,
  '/insights': <InsightsPage />,
  '/automations': <AutomationsPage />,
}

export const routes: RouteObject[] = [
  ...(import.meta.env.DEV ? [{ path: '/_nova', element: <NovaGallery /> }] : []),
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
