import { createContext, useContext } from 'react'
import type { NovaMood } from '../nova/moods'

export interface Toast {
  id: number
  title: string
  description?: string
  tone?: 'default' | 'success' | 'danger'
  /** Show Nova with this mood. Leave out for plain, serious messages (money, errors you must act on). */
  mood?: NovaMood
  /** Plain wording used when the person picked the calm style. */
  calmTitle?: string
}

interface ToastApi {
  show: (t: Omit<Toast, 'id'>) => void
}

export const ToastContext = createContext<ToastApi | null>(null)

/** Shows a short confirmation. Safe to call outside the provider (tests render pages alone): it does nothing there. */
export function useToast(): ToastApi {
  return useContext(ToastContext) ?? { show: () => {} }
}
