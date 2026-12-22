import { MotionConfig } from 'motion/react'
import { createBrowserRouter, RouterProvider } from 'react-router'
import { ToastProvider } from '../components/ui/toast'
import { ThemeProvider } from '../theme/ThemeProvider'
import { routes } from './routes'
import { AuthProvider } from './session'

const router = createBrowserRouter(routes)

export function App() {
  return (
    <MotionConfig reducedMotion="user">
      <ThemeProvider>
        <AuthProvider>
          <ToastProvider>
            <RouterProvider router={router} />
          </ToastProvider>
        </AuthProvider>
      </ThemeProvider>
    </MotionConfig>
  )
}
