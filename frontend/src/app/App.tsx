import { createBrowserRouter, RouterProvider } from 'react-router'
import { ThemeProvider } from '../theme/ThemeProvider'
import { routes } from './routes'
import { SessionProvider } from './session'

const router = createBrowserRouter(routes)

export function App() {
  return (
    <ThemeProvider>
      <SessionProvider>
        <RouterProvider router={router} />
      </SessionProvider>
    </ThemeProvider>
  )
}
