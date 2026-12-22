import { Activity, Bot, BrainCircuit, CalendarHeart, FileHeart, Home, ListChecks, MessageCircleHeart, PiggyBank, Settings, Sparkles, Workflow, type LucideIcon } from 'lucide-react'
import type { Tint } from '../components/ui/tints'

export interface NavItem {
  /** Name in the sidebar and page title. */
  label: string
  /** Short name for the mobile tab bar. */
  short: string
  path: string
  icon: LucideIcon
  /** One plain sentence: what you do here. Shown in tooltips, page headers and search. */
  description: string
  /** Area colour: tasks lavender, calendar sky, money mint, documents peach, insights butter, NOVA pink. */
  tint: Tint
  /** Extra words search should match (old names, everyday synonyms). */
  keywords?: string
}

export interface NavSection {
  title?: string
  items: NavItem[]
}

export const navSections: NavSection[] = [
  {
    title: 'Everyday',
    items: [
      { label: 'Home', short: 'Home', path: '/', icon: Home, description: 'Your day, all in one place.', tint: 'pink', keywords: 'overview dashboard today' },
      { label: 'My Tasks', short: 'Tasks', path: '/tasks', icon: ListChecks, description: 'Everything you need to get done.', tint: 'lavender', keywords: 'todo to-do' },
      { label: 'My Calendar', short: 'Calendar', path: '/calendar', icon: CalendarHeart, description: "Know what's happening and when.", tint: 'sky', keywords: 'events schedule meetings' },
      { label: 'My Money', short: 'Money', path: '/finance', icon: PiggyBank, description: 'Bills, subscriptions and spending.', tint: 'mint', keywords: 'finance budget bills expenses spending' },
      { label: 'My Documents', short: 'Docs', path: '/documents', icon: FileHeart, description: 'All your important stuff, organised.', tint: 'peach', keywords: 'files upload pdf' },
      { label: 'My Insights', short: 'Insights', path: '/insights', icon: Sparkles, description: 'Discover patterns and understand yourself.', tint: 'butter' },
    ],
  },
  {
    title: 'NOVA intelligence',
    items: [
      { label: 'Chat with NOVA', short: 'Chat', path: '/assistant', icon: MessageCircleHeart, description: 'Your personal AI companion.', tint: 'pink', keywords: 'assistant ask ai' },
      { label: 'AI Agents', short: 'Agents', path: '/agents', icon: Bot, description: 'Meet the little team working behind the scenes.', tint: 'lavender' },
      { label: 'My Memory', short: 'Memory', path: '/memory', icon: BrainCircuit, description: 'Everything NOVA remembers for you.', tint: 'sky', keywords: 'personal memory facts' },
      { label: 'Automations', short: 'Automations', path: '/automations', icon: Workflow, description: 'Let NOVA handle repetitive things.', tint: 'butter' },
    ],
  },
]

export const footerNav: NavItem[] = [
  { label: 'Activity Centre', short: 'Activity', path: '/activity', icon: Activity, description: 'What changed in your space, and when.', tint: 'peach', keywords: 'history log' },
  { label: 'Settings', short: 'Settings', path: '/settings', icon: Settings, description: 'Your profile, theme, privacy and reminders.', tint: 'lavender' },
]

export const allNavItems: NavItem[] = [...navSections.flatMap((s) => s.items), ...footerNav]

/** Tabs on the phone bottom bar; everything else lives under "More". */
export const mobileTabs = ['/', '/tasks', '/calendar', '/finance', '/assistant']

export function navItemFor(path: string): NavItem {
  return allNavItems.find((i) => i.path === path) ?? allNavItems[0]
}
