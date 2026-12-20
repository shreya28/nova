import { createBrowserRouter, RouterProvider } from 'react-router'
import { ThemeProvider } from '../theme/ThemeProvider'
import { routes } from './routes'
import { AuthProvider } from './session'

const router = createBrowserRouter(routes)

export function App() {
  return (
    <ThemeProvider>
      <AuthProvider>
        <RouterProvider router={router} />
      </AuthProvider>
    </ThemeProvider>
  )
}
