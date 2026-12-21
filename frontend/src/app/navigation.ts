import {
  Activity,
  BarChart3,
  Bot,
  BrainCircuit,
  CalendarDays,
  CheckSquare,
  FileText,
  LayoutGrid,
  LifeBuoy,
  Network,
  Settings,
  Sparkles,
  Wallet,
  Workflow,
  type LucideIcon,
} from 'lucide-react'

export interface NavItem {
  label: string
  path: string
  icon: LucideIcon
  /** One-line description used by module pages and the command palette. */
  description: string
  /** Phase in which the module becomes functional (see DEVELOPMENT_ROADMAP.md). */
  phase: number
}

export interface NavSection {
  title?: string
  items: NavItem[]
}

export const navSections: NavSection[] = [
  {
    items: [
      { label: 'Overview', path: '/', icon: LayoutGrid, description: 'Your day at a glance.', phase: 1 },
      { label: 'My Tasks', path: '/tasks', icon: CheckSquare, description: 'Plan, prioritise and finish what matters.', phase: 3 },
      { label: 'Calendar', path: '/calendar', icon: CalendarDays, description: 'Schedule, conflicts and free time.', phase: 3 },
      { label: 'Finance', path: '/finance', icon: Wallet, description: 'Spending, bills, budgets and subscriptions.', phase: 3 },
      { label: 'Documents', path: '/documents', icon: FileText, description: 'Upload, search and extract what is actionable.', phase: 3 },
      { label: 'Insights', path: '/insights', icon: BarChart3, description: 'Trends and predictions from your data.', phase: 7 },
    ],
  },
  {
    title: 'Intelligence',
    items: [
      { label: 'AI Assistant', path: '/assistant', icon: Sparkles, description: 'Ask questions; private ones are answered on this device.', phase: 5 },
      { label: 'AI Agents', path: '/agents', icon: Bot, description: 'Agents that plan with your data on this device and wait for your approval before changing anything.', phase: 6 },
      { label: 'Personal Memory', path: '/memory', icon: BrainCircuit, description: 'Inspect and control what NOVA remembers.', phase: 5 },
      { label: 'Knowledge Graph', path: '/knowledge', icon: Network, description: 'How your tasks, events, documents and money connect.', phase: 8 },
    ],
  },
  {
    title: 'Automation',
    items: [
      { label: 'Automations', path: '/automations', icon: Workflow, description: 'Trigger-based workflows with approvals.', phase: 9 },
      { label: 'Activity History', path: '/activity', icon: Activity, description: 'A record of what changed in your workspace, and when.', phase: 4 },
    ],
  },
]

export const footerNav: NavItem[] = [
  { label: 'Settings', path: '/settings', icon: Settings, description: 'Profile, theme, AI providers and privacy.', phase: 2 },
  { label: 'Help & Support', path: '/help', icon: LifeBuoy, description: 'Guides and keyboard shortcuts.', phase: 1 },
]

export const allNavItems: NavItem[] = [...navSections.flatMap((s) => s.items), ...footerNav]
