import type { RouteObject } from 'react-router'
import { AppShell } from '../components/layout/AppShell'
import { ModulePage, NotFoundPage, RouteError } from '../features/modules/ModulePage'
import { OverviewPage } from '../features/overview/OverviewPage'
import { allNavItems } from './navigation'

export const routes: RouteObject[] = [
  {
    path: '/',
    element: <AppShell />,
    errorElement: <RouteError />,
    children: [
      { index: true, element: <OverviewPage /> },
      ...allNavItems.filter((i) => i.path !== '/').map((item) => ({ path: item.path.slice(1), element: <ModulePage item={item} /> })),
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]
